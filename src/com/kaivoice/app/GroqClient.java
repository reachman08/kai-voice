package com.kaivoice.app;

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
 * 8.3 선택 폴백: Groq 키를 넣은 경우에만, Gemini 전사가
 * 한도(429)/서버 바쁨(503)으로 막혔을 때 같은 녹음을 Groq
 * Whisper로 전사한다. 키가 없으면 Gemini만 쓴다.
 * Groq 자체 쿨다운도 따로 기록해 막힌 동안 다시 부르지 않는다.
 */
public class GroqClient {

    private static final String ENDPOINT =
            "https://api.groq.com/openai/v1/audio/transcriptions";
    private static final String MODEL = "whisper-large-v3-turbo";
    // Groq는 브라우저가 아닌 User-Agent를 막은 적이 있어(403) 명시한다.
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android) KaiVoice/8.4";

    private static final ApiCooldown COOLDOWN = new ApiCooldown();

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

    public static void clearCooldown() { COOLDOWN.clear(); }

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
