package com.kaivoice.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * 8.3 선택 폴백 + 8.6 화면 판단 나누기: Groq 키를 넣은 경우에만
 * 쓴다. 전사는 Gemini가 막혔을 때 Whisper로, 화면 판단(에이전트)은
 * Gemini와 번갈아 나눠 쓴다. 키가 없으면 Gemini만 쓴다.
 * Groq 자체 쿨다운도 전사/판단 따로 기록한다.
 */
public class GroqClient {

    private static final String ENDPOINT =
            "https://api.groq.com/openai/v1/audio/transcriptions";
    private static final String MODEL = "whisper-large-v3-turbo";
    // Groq는 브라우저가 아닌 User-Agent를 막은 적이 있어(403) 명시한다.
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android) KaiVoice/8.6";

    private static final ApiCooldown COOLDOWN = new ApiCooldown();
    // 8.6: 화면 판단(에이전트) 쿨다운은 전사와 따로 기록한다.
    // 한쪽이 한도에 걸려도 다른 쪽은 계속 쓸 수 있다.
    private static final ApiCooldown AGENT_COOLDOWN = new ApiCooldown();
    public static final String AGENT_MODEL = "openai/gpt-oss-120b";
    private static final String CHAT_ENDPOINT =
            "https://api.groq.com/openai/v1/chat/completions";

    public static class GroqException extends Exception {
        public final int code;
        GroqException(int code, String message) {
            super(message);
            this.code = code;
        }
        public boolean isQuotaOrBusy() { return code == 429 || code == 503; }
    }

    public static boolean cooldownActive() {
        return COOLDOWN.remainingMs(System.currentTimeMillis()) > 0L;
    }

    public static long cooldownRemainingMs() {
        return COOLDOWN.remainingMs(System.currentTimeMillis());
    }

    public static void clearCooldown() {
        COOLDOWN.clear();
        AGENT_COOLDOWN.clear();
    }

    public static boolean agentCooldownActive() {
        return AGENT_COOLDOWN.remainingMs(System.currentTimeMillis()) > 0L;
    }

    /**
     * 8.6: 화면 판단(에이전트)을 Groq chat completions로 한다.
     * Gemini와 같은 시스템 프롬프트를 쓰고 같은 JSON 액션 형식을 받는다.
     * 호출 횟수는 줄이지 않는다. 실패하면 호출 쪽이 Gemini로 전환한다.
     */
    public static JSONObject nextAction(String apiKey, String system,
                                        String prompt) throws Exception {
        long remaining = AGENT_COOLDOWN.remainingMs(
                System.currentTimeMillis());
        if (remaining > 0L) {
            DiagLog.log("groq", "에이전트 쿨다운 중 호출 차단 remainingMs="
                    + remaining);
            throw new GroqException(429,
                    "Groq 화면 판단이 잠시 한도에 걸렸어요. 약 "
                            + ApiCooldown.formatRemainingKo(remaining)
                            + " 뒤 다시 돼요.");
        }
        JSONObject body = buildChatBody(system, prompt);
        HttpURLConnection conn =
                (HttpURLConnection) new URL(CHAT_ENDPOINT).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(60000);
        conn.setRequestProperty("Authorization", "Bearer " + apiKey);
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setDoOutput(true);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        try {
            int code = conn.getResponseCode();
            java.io.InputStream stream = code >= 200 && code < 300
                    ? conn.getInputStream() : conn.getErrorStream();
            StringBuilder sb = new StringBuilder();
            if (stream != null) {
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(stream, StandardCharsets.UTF_8));
                String line;
                while ((line = reader.readLine()) != null) sb.append(line);
                reader.close();
            }
            if (code < 200 || code >= 300) {
                DiagLog.log("groq", "에이전트 HTTP " + code);
                if (code == 429 || code == 503 || code >= 500) {
                    long delayMs = code == 429
                            ? ApiCooldown.parseRetryDelayMs(sb.toString(),
                                    conn.getHeaderField("Retry-After"))
                            : ModelRouter.BUSY_COOLDOWN_MS;
                    AGENT_COOLDOWN.start(System.currentTimeMillis(), delayMs);
                    DiagLog.log("groq", "에이전트 쿨다운 시작 code=" + code
                            + " delayMs=" + delayMs);
                    throw new GroqException(code == 429 ? 429 : 503,
                            code == 429
                                    ? "Groq 무료 한도를 잠시 넘었어요."
                                    : "Groq 서버가 잠시 바빠요.");
                }
                if (code == 401 || code == 403) {
                    throw new GroqException(code,
                            "Groq 키가 맞지 않아요. 설정에서 Groq 키를 "
                                    + "다시 확인해 주세요.");
                }
                throw new GroqException(code,
                        "Groq 화면 판단에 실패했어요. (오류 " + code + ")");
            }
            String text = extractChatText(sb.toString());
            DiagLog.log("groq", "에이전트 판단 성공 model=" + AGENT_MODEL);
            return GeminiClient.parseAction(text);
        } finally {
            conn.disconnect();
        }
    }

    /** chat completions 본문. 순수 로직이라 단위 테스트 가능. */
    static JSONObject buildChatBody(String system, String prompt)
            throws Exception {
        JSONArray messages = new JSONArray();
        messages.put(new JSONObject().put("role", "system")
                .put("content", system));
        messages.put(new JSONObject().put("role", "user")
                .put("content", prompt));
        return new JSONObject()
                .put("model", AGENT_MODEL)
                .put("messages", messages)
                .put("temperature", 0)
                .put("max_tokens", 600)
                .put("response_format",
                        new JSONObject().put("type", "json_object"));
    }

    /** choices[0].message.content 추출. 순수 로직이라 단위 테스트 가능. */
    static String extractChatText(String json) throws Exception {
        JSONArray choices = new JSONObject(json).optJSONArray("choices");
        if (choices == null || choices.length() == 0) {
            throw new Exception("Groq가 답을 주지 않았어요.");
        }
        JSONObject message = choices.getJSONObject(0)
                .optJSONObject("message");
        String text = message == null ? "" : message.optString("content", "");
        if (text.trim().isEmpty()) {
            throw new Exception("Groq 답이 비어 있어요.");
        }
        return text;
    }

    /**
     * 8.4: 저장된 Groq 키가 정상 작동하는지 가벼운 요청으로 확인한다.
     * 모델 목록 조회(GET /models)만 하므로 전사 한도를 쓰지 않는다.
     * 실패 이유는 쉬운 한국어로 던진다.
     */
    public static void testKey(String apiKey) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(
                "https://api.groq.com/openai/v1/models").openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("Authorization", "Bearer " + apiKey);
        conn.setRequestProperty("User-Agent", USER_AGENT);
        try {
            int code = conn.getResponseCode();
            java.io.InputStream stream = code >= 200 && code < 300
                    ? conn.getInputStream() : conn.getErrorStream();
            StringBuilder sb = new StringBuilder();
            if (stream != null) {
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(stream, StandardCharsets.UTF_8));
                String line;
                while ((line = reader.readLine()) != null) sb.append(line);
                reader.close();
            }
            DiagLog.log("groq", "키 테스트 HTTP " + code);
            if (code >= 200 && code < 300) {
                clearCooldown();   // 키가 되면 쿨다운도 풀어준다
                return;
            }
            if (code == 429) {
                long delayMs = ApiCooldown.parseRetryDelayMs(sb.toString(),
                        conn.getHeaderField("Retry-After"));
                COOLDOWN.start(System.currentTimeMillis(), delayMs);
                throw new GroqException(code,
                        "Groq 무료 한도를 잠시 넘었어요. 약 "
                                + ApiCooldown.formatRemainingKo(delayMs)
                                + " 뒤 다시 테스트해 주세요.");
            }
            if (code == 503 || code >= 500) {
                throw new GroqException(code,
                        "Groq 서버가 잠시 바빠요. 조금 뒤 다시 테스트해 주세요. (오류 "
                                + code + ")");
            }
            if (code == 401 || code == 403) {
                if (sb.toString().contains("1010")) {
                    throw new GroqException(code,
                            "Groq 서버가 접속을 막았어요. 인터넷 연결을 확인하고 "
                                    + "조금 뒤 다시 테스트해 주세요.");
                }
                throw new GroqException(code,
                        "Groq 키가 맞지 않아요. 키를 다시 복사해서 "
                                + "저장한 뒤 테스트해 주세요.");
            }
            throw new GroqException(code,
                    "Groq 키 테스트에 실패했어요. (오류 " + code + ")");
        } finally {
            conn.disconnect();
        }
    }

    /**
     * WAV 녹음을 Whisper로 전사한다.
     * languageIso가 null이면 언어를 자동 감지한다.
     * promptHint는 자주 쓰는 명령 어휘를 알려주는 짧은 힌트다.
     */
    public static String transcribe(String apiKey, byte[] wav,
                                    String languageIso,
                                    String promptHint) throws Exception {
        long remaining = cooldownRemainingMs();
        if (remaining > 0L) {
            DiagLog.log("groq", "쿨다운 중 호출 차단 remainingMs=" + remaining);
            throw new GroqException(429,
                    "Groq도 잠시 한도에 걸렸어요. 약 "
                            + ApiCooldown.formatRemainingKo(remaining)
                            + " 뒤 다시 돼요.");
        }
        String boundary = "----KaiVoice" + UUID.randomUUID()
                .toString().replace("-", "");
        byte[] body = buildMultipart(boundary, wav, languageIso, promptHint);
        HttpURLConnection conn =
                (HttpURLConnection) new URL(ENDPOINT).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(45000);
        conn.setRequestProperty("Authorization", "Bearer " + apiKey);
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setRequestProperty("Content-Type",
                "multipart/form-data; boundary=" + boundary);
        conn.setDoOutput(true);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(body);
        }
        try {
            int code = conn.getResponseCode();
            java.io.InputStream stream = code >= 200 && code < 300
                    ? conn.getInputStream() : conn.getErrorStream();
            StringBuilder sb = new StringBuilder();
            if (stream != null) {
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(stream, StandardCharsets.UTF_8));
                String line;
                while ((line = reader.readLine()) != null) sb.append(line);
                reader.close();
            }
            if (code < 200 || code >= 300) {
                DiagLog.log("groq", "HTTP " + code);
                if (code == 429 || code == 503) {
                    long delayMs = code == 429
                            ? ApiCooldown.parseRetryDelayMs(sb.toString(),
                                    conn.getHeaderField("Retry-After"))
                            : ModelRouter.BUSY_COOLDOWN_MS;
                    COOLDOWN.start(System.currentTimeMillis(), delayMs);
                    DiagLog.log("groq", "쿨다운 시작 code=" + code
                            + " delayMs=" + delayMs);
                    throw new GroqException(code, code == 429
                            ? "Groq 무료 한도를 잠시 넘었어요."
                            : "Groq 서버가 잠시 바빠요.");
                }
                if (code == 401 || code == 403) {
                    throw new GroqException(code,
                            "Groq 키가 맞지 않아요. 설정에서 Groq 키를 "
                                    + "다시 확인해 주세요.");
                }
                throw new GroqException(code,
                        "Groq 전사에 실패했어요. (오류 " + code + ")");
            }
            String text = new JSONObject(sb.toString())
                    .optString("text", "").trim();
            DiagLog.log("groq", "전사 성공 text=" + text);
            return KoreanFix.apply(text);
        } finally {
            conn.disconnect();
        }
    }

    /** multipart/form-data 본문. 순수 로직이라 단위 테스트 가능. */
    static byte[] buildMultipart(String boundary, byte[] wav,
                                 String languageIso, String promptHint) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            writeField(out, boundary, "model", MODEL);
            writeField(out, boundary, "response_format", "json");
            writeField(out, boundary, "temperature", "0");
            if (languageIso != null && !languageIso.trim().isEmpty()) {
                writeField(out, boundary, "language", languageIso.trim());
            }
            if (promptHint != null && !promptHint.trim().isEmpty()) {
                writeField(out, boundary, "prompt", promptHint.trim());
            }
            out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(("Content-Disposition: form-data; name=\"file\"; "
                    + "filename=\"command.wav\"\r\n")
                    .getBytes(StandardCharsets.UTF_8));
            out.write("Content-Type: audio/wav\r\n\r\n"
                    .getBytes(StandardCharsets.UTF_8));
            out.write(wav);
            out.write(("\r\n--" + boundary + "--\r\n")
                    .getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            // ByteArrayOutputStream은 실패하지 않는다.
        }
        return out.toByteArray();
    }

    private static void writeField(ByteArrayOutputStream out,
                                   String boundary, String name,
                                   String value) throws Exception {
        out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(("Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
        out.write(value.getBytes(StandardCharsets.UTF_8));
        out.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }
}
