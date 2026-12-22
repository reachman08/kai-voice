package com.kaivoice.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Gemini API 호출 (다음 동작 JSON 받기) */
public class GeminiClient {

    // 8.3 모델 분산: 전사와 에이전트를 서로 다른 무료 모델로 나눈다.
    // 한쪽이 한도(429)/서버 바쁨(503)에 걸리면 다른 모델로 바로
    // 전환해 계속 동작한다. 호출 횟수는 줄이지 않는다.
    public static final String MODEL_AGENT = "gemini-3.5-flash-lite";
    public static final String MODEL_TRANSCRIBE = "gemini-3.1-flash-lite";
    private static final int IDX_AGENT = 0;
    private static final int IDX_TRANSCRIBE = 1;
    private static final ModelRouter ROUTER =
            new ModelRouter(MODEL_AGENT, MODEL_TRANSCRIBE);

    public static final String ROLE_AGENT = "agent";
    public static final String ROLE_TRANSCRIBE = "transcribe";

    private static String endpointFor(String model) {
        return "https://generativelanguage.googleapis.com/v1beta/models/"
                + model + ":generateContent";
    }

    private static int primaryIndex(String role) {
        return ROLE_TRANSCRIBE.equals(role) ? IDX_TRANSCRIBE : IDX_AGENT;
    }

    /** HTTP 상태 코드를 담은 예외. 429/503을 글자 검색 없이 구분한다. */
    public static class ApiException extends Exception {
        public final int code;
        public final long cooldownRemainingMs;
        public final String model;
        ApiException(int code, String message, long cooldownRemainingMs) {
            this(code, message, cooldownRemainingMs, "");
        }
        ApiException(int code, String message, long cooldownRemainingMs,
                     String model) {
            super(message);
            this.code = code;
            this.cooldownRemainingMs = cooldownRemainingMs;
            this.model = model == null ? "" : model;
        }
        public boolean isQuota() { return code == 429; }
        public boolean isServerBusy() { return code == 503; }
    }

    /** 모든 모델이 쿨다운 중일 때만 전체 쿨다운이다 (8.3 모델 분산). */
    public static boolean cooldownActive() {
        return ROUTER.allCooling(System.currentTimeMillis());
    }

    /** 가장 먼저 풀리는 모델까지 남은 시간. 쓸 수 있는 모델이 있으면 0. */
    public static long cooldownRemainingMs() {
        return ROUTER.earliestRemainingMs(System.currentTimeMillis());
    }

    /** 전체 쿨다운 이유: 429 한도 / 503 서버 바쁨 / 0 없음. */
    public static int cooldownKind() {
        return ROUTER.earliestKind(System.currentTimeMillis());
    }

    public static long cooldownUntilMs(String model) {
        int i = ROUTER.indexOf(model);
        return i < 0 ? 0L : ROUTER.untilMs(i);
    }

    public static int cooldownKindOf(String model) {
        int i = ROUTER.indexOf(model);
        return i < 0 ? 0 : ROUTER.kind(i, System.currentTimeMillis());
    }

    /** 새 API 키를 저장하면 이전 키의 쿨다운은 풀어준다 (8.3). */
    public static void clearCooldown() {
        ROUTER.clear();
    }

    /** 앱 재시작 뒤 저장해 둔 모델별 쿨다운 종료 시각 복원 (8.3). */
    public static void restoreCooldown(String model, long savedUntilMs,
                                       int kind) {
        int i = ROUTER.indexOf(model);
        if (i >= 0) {
            ROUTER.restore(i, savedUntilMs, kind,
                    System.currentTimeMillis());
        }
    }

    /** 예외가 한도 초과(429)인지. 메시지 글자 검색보다 정확하다. */
    public static boolean isQuotaError(Exception e) {
        return e instanceof ApiException && ((ApiException) e).isQuota();
    }

    public static boolean isServerBusyError(Exception e) {
        return e instanceof ApiException
                && ((ApiException) e).isServerBusy();
    }

    /**
     * 8.1: 한국어 명령 어휘/예시 힌트. 전사·교정 프롬프트에 짧게 넣는다.
     * 7.6 교훈대로 규칙을 길게 늘이지 않고, 흔한 명령 표현과 실제로
     * 오인식된 단어(검색창->설치창 등)만 짚어 준다.
     */
    private static boolean isKorean(String langEnglishName) {
        return langEnglishName != null
                && langEnglishName.toLowerCase(java.util.Locale.ROOT)
                        .contains("korean");
    }

    private static String koreanHint(String langEnglishName) {
        if (!isKorean(langEnglishName)) return "";
        return "흔한 한국어 명령 예시: '유튜브 열어줘', '아래로 내려줘', "
            + "'위로 올려', '위로 올려줘', '아래로 두번 내려', "
            + "'아래로 두 칸 내려', '위로 세번 올려', '조금만 내려', "
            + "'조금만 올려', '살짝 내려줘', '살짝 올려줘', "
            + "'조금만 두번 내려', '위로 조금만 올려', "
            + "'가운데 영상 재생해줘', "
            + "'앞에 보이는 화면 재생', '일시정지', '유튜브 홈 화면으로 가', "
            + "'유튜브 닫아줘', '뒤로 가기', '스킵 버튼 눌러줘', "
            + "'검색창에서 지금 있는 거 지우고 로또 1등 후기 검색해줘'. "
            + "자주 쓰는 어휘: 검색창, 일시정지, 재생, 스크롤, 홈 화면, "
            + "스킵 버튼, 가운데 영상, 조금만, 살짝, "
            + "두번/세번/두 칸/세 칸 같은 횟수 표현. "
            + "'위로 올려/위로 올려줘'와 '조금만/살짝 내려·올려'는 "
            + "빼먹거나 반대 방향으로 바꾸지 말고 그대로 적어. "
            + "오인식 주의: '검색창'을 '설치창'이나 '서치창'으로 듣지 마. "
            + "'유튜브'를 '유투브'로, '일시정지'를 '일시 정지'로 적지 마. "
            + "횟수 표현(두번, 두 칸, 세번)은 빼먹지 말고 그대로 적어. ";
    }

    private static String systemPrompt(String langEnglishName) {
        return "너는 안드로이드 폰을 세세하게 조작하는 에이전트야. 사용자의 목표와 현재 화면 상세 목록을 보고, "
            + "다음에 할 동작 하나만 JSON으로 답해. 다른 설명은 쓰지 마.\n"
            + "사용자 언어는 " + langEnglishName + "야. reason과 최종 답변(done/fail의 reason)은 반드시 "
            + langEnglishName + " 언어로만 써. 목표나 화면 글자가 다른 언어여도 답변 언어는 바꾸지 마. "
            + "앱 이름 같은 고유명사만 원래 표기를 써도 돼. "
            + "단, 결제/삭제/전송처럼 위험한 동작이면 reason 맨 앞에 '위험'이라고 표시해.\n"
            + "화면 목록 형식: [번호] \"글자\" 종류 상태 bounds=[왼쪽,위,오른쪽,아래] center=(x,y). "
            + "종류에는 버튼/입력칸/스위치/체크박스/슬라이더/스크롤영역/이미지 등이 있고, "
            + "스위치·체크박스는 상태:켜짐/꺼짐이 표시돼. 작은 버튼도 번호나 center 좌표로 정확히 누를 수 있어.\n"
            + "가능한 동작 (하나만):\n"
            + "{\"action\":\"click\",\"index\":3,\"reason\":\"...\"}  번호 요소 클릭\n"
            + "{\"action\":\"click_xy\",\"x\":540,\"y\":1200,\"reason\":\"...\"}  좌표 탭 (작은 버튼/목록에 없는 곳)\n"
            + "{\"action\":\"long_click\",\"index\":3,\"reason\":\"...\"}  길게 누르기\n"
            + "{\"action\":\"long_click_xy\",\"x\":540,\"y\":1200,\"reason\":\"...\"}\n"
            + "{\"action\":\"type\",\"text\":\"입력할 글자\",\"reason\":\"...\"}  입력칸에 이어 쓰기\n"
            + "{\"action\":\"set_text\",\"text\":\"글자\",\"reason\":\"...\"}  입력칸 글자 교체\n"
            + "{\"action\":\"clear_text\",\"reason\":\"...\"}  입력칸 비우기\n"
            + "{\"action\":\"scroll_down\",\"index\":5,\"reason\":\"...\"}  index는 스크롤영역 번호(생략 가능)\n"
            + "{\"action\":\"scroll_up\",\"index\":5,\"reason\":\"...\"}\n"
            + "{\"action\":\"swipe\",\"direction\":\"left\",\"reason\":\"...\"}  left/right/up/down\n"
            + "{\"action\":\"swipe_xy\",\"x1\":900,\"y1\":1000,\"x2\":200,\"y2\":1000,\"reason\":\"...\"}\n"
            + "{\"action\":\"back\",\"reason\":\"...\"} / {\"action\":\"home\",\"reason\":\"...\"} / "
            + "{\"action\":\"recents\",\"reason\":\"...\"}  최근 앱\n"
            + "{\"action\":\"notifications\",\"reason\":\"...\"}  알림창 열기 / "
            + "{\"action\":\"quick_settings\",\"reason\":\"...\"}  빠른 설정(와이파이·밝기 등)\n"
            + "{\"action\":\"open_app\",\"app\":\"YouTube\",\"reason\":\"...\"}  앱 이름으로 열기\n"
            + "{\"action\":\"open_settings\",\"screen\":\"wifi\",\"reason\":\"...\"}  설정 화면 바로 열기. "
            + "screen 값: wifi, bluetooth, sound(볼륨), display(밝기), battery, apps, language, date, "
            + "location, security, accessibility, network, main\n"
            + "{\"action\":\"media_play\",\"reason\":\"...\"} / media_pause / media_next / media_prev  유튜브·음악 재생 제어\n"
            + "{\"action\":\"wait\",\"seconds\":2,\"reason\":\"...\"}\n"
            + "{\"action\":\"done\",\"reason\":\"목표 달성 설명\"}\n"
            + "{\"action\":\"fail\",\"reason\":\"못 하는 이유\"}\n"
            + "규칙: 한 번에 동작 하나만. 앱을 열 때는 open_app, 시스템 설정은 open_settings를 먼저 써. "
            + "스크롤(scroll_down/scroll_up/세로 swipe)은 사용자가 아래로/위로/스크롤이라고 명시적으로 "
            + "지시한 경우에만 해. 그 경우에도 사용자가 말한 횟수만큼만(예: 두번/두 칸이면 "
            + "두 번, 횟수를 말하지 않았으면 딱 한 번) 스크롤하고 바로 done 해. "
            + "'조금만/살짝 내려·올려'는 작은 스크롤 지시이므로 방향과 "
            + "횟수를 그대로 지키고 크게 스크롤하지 마. "
            + "앱 열기·검색 등 다른 목표에서는 절대로 자동으로 스크롤하지 마. "
            + "앱이 열렸으면 스크롤하지 말고 done 해. 사용자가 다음 지시를 할 때까지 기다려. "
            + "open_app/open_settings는 사용자가 앱이나 설정을 열라고 명확히 지시한 경우에만 써. "
            + "목표에 없는 다른 앱을 스스로 열지 마. media_play/media_pause/media_next/media_prev도 "
            + "사용자가 재생·일시정지·다음·이전을 명확히 지시한 경우에만 써. "
            + "목표에 재생이라는 단어가 들어 있다는 이유만으로 media_play를 쓰지 마. "
            + "사용자가 재생하라고 지시하지 않았으면 절대로 재생하지 마. "
            + "home/recents/notifications/quick_settings/lock도 목표에 그 지시가 있을 때만 써. "
            + "스위치/체크박스는 원하는 상태와 다를 때만 클릭해. 검색은 입력칸을 클릭한 뒤 type을 써. "
            + "결제/삭제/전송 버튼은 정말 필요할 때만 누르고 reason 맨 앞에 '위험'이라고 표시해. "
            + "현재 화면 맨 위의 '현재 앱 분류'를 반드시 따라. 영상 앱이면 재생/일시정지는 "
            + "영상 제어이고, 쇼핑/일반 앱이면 '영상 재생' 같은 말로 상품·항목을 클릭하지 마. "
            + "클릭 전에는 번호 요소의 글자가 목표 대상과 맞는지 확인하고, 연속 동작은 "
            + "같은 목표 안에서 자연스럽게 이어서 해. "
            + "목표가 달성됐으면 done.";
    }

    public static JSONObject nextAction(String apiKey, String goal, String history, String screen, String langEnglishName)
            throws Exception {
        String prompt = "목표: " + goal + "\n지금까지 한 동작: " + history
                + "\n현재 화면:\n" + screen + "\n다음 동작을 JSON 하나로 답해.";
        // 일시적 오류면 한 번만 다시 시도해 명령이 통째로 실패하지
        // 않게 한다 (5.4). 키 오류는 재시도해도 소용없어 바로 던지고,
        // 한도 초과(429)도 쿨다운이라 재시도하지 않는다 (8.3).
        Exception last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                String text = generateText(apiKey, systemPrompt(langEnglishName),
                        prompt, 600, true, ROLE_AGENT);
                return parseAction(text);
            } catch (Exception e) {
                last = e;
                String m = e.getMessage() == null ? "" : e.getMessage();
                if (m.contains("API 키가 맞지") || isQuotaError(e)) throw e;
                DiagLog.log("gemini", "nextAction 실패 " + (attempt + 1) + "회: " + m);
                if (attempt == 0) Thread.sleep(1500);
            }
        }
        throw last;
    }

    // 8.6: 화면 판단을 Gemini/Groq 번갈아 나눠 쓴다. 단계마다
    // 제공자가 바뀌어 한도가 나뉘고, 한쪽이 실패하면 다른 쪽으로
    // 바로 전환한다. 호출 횟수는 줄이지 않는다.
    private static final java.util.concurrent.atomic.AtomicInteger
            AGENT_TURN = new java.util.concurrent.atomic.AtomicInteger(0);

    /** 번갈아 순서 결정. 순수 로직이라 단위 테스트 가능. */
    static boolean groqFirstForTurn(int turn) {
        return (turn & 1) == 1;
    }

    public static JSONObject nextActionShared(String geminiKey,
                                              String groqKey, String goal,
                                              String history, String screen,
                                              String langEnglishName)
            throws Exception {
        if (groqKey == null || groqKey.trim().isEmpty()) {
            return nextAction(geminiKey, goal, history, screen,
                    langEnglishName);
        }
        String prompt = "목표: " + goal + "\n지금까지 한 동작: " + history
                + "\n현재 화면:\n" + screen + "\n다음 동작을 JSON 하나로 답해.";
        boolean groqFirst = groqFirstForTurn(AGENT_TURN.getAndIncrement());
        DiagLog.log("agent", "화면 판단 제공자 순서 groqFirst=" + groqFirst);
        Exception firstError;
        try {
            return groqFirst
                    ? GroqClient.nextAction(groqKey.trim(),
                            systemPrompt(langEnglishName), prompt)
                    : nextAction(geminiKey, goal, history, screen,
                            langEnglishName);
        } catch (Exception e) {
            firstError = e;
            DiagLog.log("agent", "화면 판단 전환 groqFirst=" + groqFirst
                    + " error=" + e.getMessage());
        }
        try {
            return groqFirst
                    ? nextAction(geminiKey, goal, history, screen,
                            langEnglishName)
                    : GroqClient.nextAction(groqKey.trim(),
                            systemPrompt(langEnglishName), prompt);
        } catch (Exception secondError) {
            DiagLog.log("agent", "화면 판단 양쪽 실패 first="
                    + firstError.getMessage() + " second="
                    + secondError.getMessage());
            // 한도 오류를 우선해 남은 시간 안내가 뜨게 한다.
            if (isQuotaError(secondError)) throw secondError;
            if (isQuotaError(firstError)) throw firstError;
            throw secondError;
        }
    }

    public static String correctCommand(String apiKey, List<String> candidates,
                                        float[] scores, String recentHistory,
                                        String langEnglishName) throws Exception {
        return correctCommand(apiKey, candidates, scores, recentHistory, langEnglishName, null);
    }

    /**
     * 음성 인식 후보들을 문맥으로 교정한다 (4.8, 4.9 다국어 강화).
     * 후보 중 가장 그럴듯한 명령을 고르고, 앱 이름·고유명사 오인식만 바로잡는다.
     * 어느 언어 후보든 그 언어를 그대로 유지하고, 혼합 언어(예: 한국어 문장 속
     * 영어 앱 이름)도 번역하지 않는다. 새 동작을 지어내지 않고 한 줄만 돌려준다.
     */
    public static String correctCommand(String apiKey, List<String> candidates,
                                        float[] scores, String recentHistory,
                                        String langEnglishName,
                                        String detectedLangEnglishName) throws Exception {
        return correctCommand(apiKey, candidates, scores, recentHistory,
                langEnglishName, detectedLangEnglishName, false);
    }

    /**
     * strictSelectedLanguage=true면 사용자가 고른 언어가 절대 기준이다 (5.3).
     * 예: 한국어로 골랐으면 후보가 영어로 잘못 인식됐어도 한국어 명령으로
     * 해석해 한국어로 돌려준다. 자동(auto)일 때만 후보 언어를 그대로 유지한다.
     */
    public static String correctCommand(String apiKey, List<String> candidates,
                                        float[] scores, String recentHistory,
                                        String langEnglishName,
                                        String detectedLangEnglishName,
                                        boolean strictSelectedLanguage) throws Exception {
        return correctCommand(apiKey, candidates, scores, recentHistory,
                langEnglishName, detectedLangEnglishName, strictSelectedLanguage,
                false, -1f);
    }

    /**
     * 6.3 "내 목소리만 듣기": 후보에 영상·음악·주변 대화가 섞여 있어도
     * 가장 가깝고 또렷한 주인 명령을 우선하고 다른 소리는 무시한다.
     * 등록 음높이는 우선순위 힌트로만 쓰고, 그 이유만으로 버리지 않는다.
     */
    public static String correctCommand(String apiKey, List<String> candidates,
                                        float[] scores, String recentHistory,
                                        String langEnglishName,
                                        String detectedLangEnglishName,
                                        boolean strictSelectedLanguage,
                                        boolean ownVoiceOnly,
                                        float enrolledPitch) throws Exception {
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < candidates.size(); i++) {
            list.append(i + 1).append(". ").append(candidates.get(i));
            if (scores != null && i < scores.length && scores[i] >= 0) {
                list.append(" (신뢰도 ").append(Math.round(scores[i] * 100)).append("%)");
            }
            list.append("\n");
        }
        String detected = (detectedLangEnglishName == null
                || detectedLangEnglishName.trim().isEmpty())
                ? "" : " 음성 인식기가 감지한 언어는 " + detectedLangEnglishName + "야.";
        String langRule = strictSelectedLanguage
            ? "사용자가 고른 언어는 " + langEnglishName + "이고, 이 언어가 절대 기준이야. "
                + "사용자는 " + langEnglishName + "로 말했어. 후보가 다른 언어(예: 영어)로 "
                + "잘못 인식됐으면, " + langEnglishName + " 명령으로 해석해서 "
                + langEnglishName + "로만 답해. 다른 언어로 번역하거나 답하지 마.\n"
                + "규칙:\n"
                + "- 후보 중 사용자가 말했을 가능성이 가장 높은 명령을 골라.\n"
            : "설정된 언어는 " + langEnglishName + "이지만, 사용자는 어느 언어로든 말할 수 있어."
                + detected + "\n"
                + "규칙:\n"
                + "- 후보 중 사용자가 말했을 가능성이 가장 높은 명령을 골라.\n"
                + "- 후보가 실제로 쓰인 언어를 그대로 유지해. 다른 언어로 번역하지 마. "
                + "설정 언어와 후보 언어가 다르면 후보 언어를 믿어.\n";
        String system = "너는 음성 인식 결과를 교정하는 도우미야. 사용자가 안드로이드 폰에 "
            + "음성으로 명령을 말했고, 음성 인식기가 아래 후보들을 냈어. "
            + langRule
            + "- 언어가 섞인 명령(예: 한국어 문장 속 영어 앱 이름 YouTube, 일본어 문장 속 LINE)은 "
            + "섞인 그대로 두고, 앱 이름은 원래 표기로 바로잡아.\n"
            + "- 앱 이름, 사람 이름, 고유명사, 숫자가 잘못 인식됐으면 문맥에 맞게 바로잡아. "
            + "그 언어의 흔한 명령 표현(열어줘/open/開いて/ဖွင့်ပါ 등)으로 오인식을 고쳐도 돼.\n"
            + "- 주변이 시끄러워 후보에 영상 대사, 노래 가사, 주변 사람 대화, 잡음 조각이 섞였을 수 있어. "
            + "폰 주인에게 직접 지시하는 명확한 명령이 있을 때만 그 명령 한 줄로 복원해. "
            + "대화·내레이션·질문·앱 이름 언급만 있고 지시가 없으면 정확히 [NO_SPEECH]라고만 답해. "
            + "애매하면 명령을 만들지 말고 [NO_SPEECH]라고 답해.\n"
            + (ownVoiceOnly
                ? "- 내 목소리만 듣기 원칙: 영상·음악·주변 사람 대화·텔레비전 등 "
                    + "다른 소리는 어느 언어든 전부 무시해. 여러 목소리가 섞이면 "
                    + "폰에 가장 가깝고 또렷하며 폰 주인에게 지시하듯 말하는 "
                    + "목소리의 명령만 골라. 주인 명령인지 영상/주변 소리인지 "
                    + "애매하면 실행하지 않도록 [NO_SPEECH]라고 답해."
                    + (enrolledPitch > 0
                        ? " 등록된 주인 음높이는 약 " + Math.round(enrolledPitch)
                            + "Hz야. 비슷한 음높이의 가까운 목소리를 우선하되, "
                            + "음높이만으로 명령을 버리지는 마."
                        : "")
                    + "\n"
                : "")
            + "- 일시정지 최우선: 후보에 '일시정지/멈춰/정지/pause/stop' 계열이 "
            + "지시로 보이면 어떤 말보다 먼저 그 명령으로 확정해. 오인식된 "
            + "일시정지 변형도 '일시정지'로 바로잡아. 단, 인용·언급이면 [NO_SPEECH]야.\n"
            + "- 사용자가 말하지 않은 동작을 새로 추가하거나 명령을 바꾸지 마.\n"
            + "- 결제·삭제·전송 같은 중요한 단어는 어느 언어든 후보에 있을 때만 유지해. 없으면 만들지 마.\n"
            + "- 애매하면 1번 후보를 그대로 쓰지 말고 [NO_SPEECH]라고 답해.\n"
            + (isKorean(langEnglishName)
                ? "- " + koreanHint(langEnglishName)
                    + "후보의 '설치창/서치창'은 검색 문맥이면 '검색창'으로 바로잡아.\n"
                : "")
            + "- 설명 없이 교정된 명령 한 줄만 답해.";
        String prompt = "최근 명령 기록(문맥 참고용):\n"
            + (recentHistory == null || recentHistory.trim().isEmpty() ? "(없음)" : recentHistory)
            + "\n\n음성 인식 후보:\n" + list
            + "\n교정된 명령 한 줄만 답해.";
        String out = generateText(apiKey, system, prompt, 120, false, 8000, 20000, ROLE_AGENT);
        // 혹시 설명/따옴표/번호가 섞여도 첫 줄만 깨끗하게 뽑는다
        String line = out.trim().split("\\R")[0].trim();
        if (line.contains("[NO_SPEECH]")) return "";
        line = line.replaceFirst("^\\d+[.)]\\s*", "");
        if (line.length() >= 2
                && ((line.startsWith("\"") && line.endsWith("\""))
                || (line.startsWith("“") && line.endsWith("”")))) {
            line = line.substring(1, line.length() - 1).trim();
        }
        return KoreanFix.apply(line);   // 8.1 오인식 사전
    }


    /**
     * 6.6 비전: 사진/화면 이미지를 보고 질문에 답한다.
     * 가게 사진만으로 맛집이라고 단정하지 않고, 보이는 간판·메뉴·분위기와
     * 확인이 필요한 점을 구분한다. 사람 얼굴은 누구인지 식별하지 않는다.
     */
    public static String analyzeImage(String apiKey, byte[] jpeg, String question,
                                      String langEnglishName) throws Exception {
        String system = "너는 KaiVoice의 비전 도우미야. 사용자가 보여준 사진이나 화면을 보고 "
            + "질문에 답해. 답변은 반드시 " + langEnglishName + " 언어로만 써. "
            + "사진에 실제로 보이는 것만 근거로 말하고, 보이지 않는 것은 추측이라고 분명히 밝혀. "
            + "가게 사진이면 간판, 메뉴, 음식, 분위기, 손님/줄 같은 보이는 단서를 설명하되, "
            + "사진만으로 맛집인지 단정하지 말고 맛·평점은 리뷰나 실제 방문으로 확인해야 한다고 알려줘. "
            + "사진 감상을 물으면 구도, 빛, 색, 분위기와 더 좋게 찍는 팁을 짧게 말해. "
            + "인스타그램 감성 편집을 물으면 어떤 톤이 어울리는지 제안해. "
            + "사람이 보이면 누구인지 식별하거나 이름을 추측하지 말고, 표정·옷·상황만 일반적으로 설명해. "
            + "개인정보가 보이는 화면이면 꼭 필요한 내용만 요약하고 민감한 번호는 읽지 마. "
            + "답변은 말풍선에 들어가니 2~5문장으로 짧고 따뜻하게 써.";
        String prompt = question == null || question.trim().isEmpty()
                ? "이 사진이 어떤지 설명해줘." : question.trim();
        JSONObject body = new JSONObject();
        body.put("systemInstruction", new JSONObject()
                .put("parts", new JSONArray().put(new JSONObject().put("text", system))));
        JSONArray parts = new JSONArray();
        parts.put(new JSONObject().put("inlineData", new JSONObject()
                .put("mimeType", "image/jpeg")
                .put("data", android.util.Base64.encodeToString(
                        jpeg, android.util.Base64.NO_WRAP))));
        parts.put(new JSONObject().put("text", prompt));
        body.put("contents", new JSONArray().put(new JSONObject().put("parts", parts)));
        body.put("generationConfig", new JSONObject()
                .put("maxOutputTokens", 500)
                .put("temperature", 0.4));
        String out = postGenerate(apiKey, body, 20000, 60000, ROLE_AGENT);
        return out == null ? "" : out.trim();
    }

    /**
     * 키 유효성 테스트 (5.2): 아주 가벼운 요청 하나를 보내 본다.
     * 성공하면 조용히 돌아오고, 실패하면 쉬운 말 이유를 담은 예외를 던진다.
     * (인터넷 문제 같은 IOException은 그대로 던져서 부르는 쪽에서 안내한다.)
     */
    public static void testKey(String apiKey) throws Exception {
        generateText(apiKey, "짧게 답해.", "OK라고만 답해.", 8, false, ROLE_AGENT);
    }

    private static String generateText(String apiKey, String system, String prompt,
                                       int maxOutputTokens, boolean json,
                                       String role) throws Exception {
        return generateText(apiKey, system, prompt, maxOutputTokens, json,
                20000, 60000, role);
    }

    /**
     * 6.0: 녹음한 WAV를 Gemini 오디오 전사로 명령 한 줄로 바꾼다.
     * generateContent의 parts에 inlineData(audio/wav, base64)와 전사 지시를
     * 함께 보낸다. 말소리가 없거나 주변 소리뿐이면 빈 문자열을 돌려준다.
     */
    public static String transcribe(String apiKey, byte[] wav,
                                    String langEnglishName,
                                    boolean strictSelectedLanguage,
                                    boolean confirmMode) throws Exception {
        return transcribe(apiKey, wav, langEnglishName, strictSelectedLanguage,
                confirmMode, false, -1f, false);
    }

    /**
     * 6.7 "지시 없으면 아무것도 하지 않는다" 전사. 주인 목소리 증거가
     * 있어도 [NO_SPEECH]를 명령으로 바꾸려고 재시도하지 않는다.
     * 영상·음악·주변 대화와 애매한 소리는 [NO_SPEECH]로 남긴다.
     */
    public static String transcribe(String apiKey, byte[] wav,
                                    String langEnglishName,
                                    boolean strictSelectedLanguage,
                                    boolean confirmMode,
                                    boolean ownVoiceOnly,
                                    float enrolledPitch,
                                    boolean ownerEvidence) throws Exception {
        return transcribe(apiKey, wav, langEnglishName, strictSelectedLanguage,
                confirmMode, ownVoiceOnly, enrolledPitch, ownerEvidence, false);
    }

    /**
     * 6.8 pauseProbe=true면 목소리 증거가 약한 녹음에서 "일시정지"
     * 계열인지만 확인한다. 일시정지 지시면 '일시정지'로 답하고,
     * 그 밖의 모든 말은 [NO_SPEECH]로 답해 다른 명령이 실행되지 않게 한다.
     */
    public static String transcribe(String apiKey, byte[] wav,
                                    String langEnglishName,
                                    boolean strictSelectedLanguage,
                                    boolean confirmMode,
                                    boolean ownVoiceOnly,
                                    float enrolledPitch,
                                    boolean ownerEvidence,
                                    boolean pauseProbe) throws Exception {
        // ownerEvidence는 호출 쪽 실행 게이트에서 이미 판정한 값이다.
        // 전사 단계에서 증거를 이유로 배경 대사를 명령으로 끌어내지 않는다.
        return transcribeOnce(apiKey, wav, langEnglishName,
                strictSelectedLanguage, confirmMode, ownVoiceOnly,
                enrolledPitch, ownerEvidence, pauseProbe, false);
    }

    /**
     * 7.2 빈 전사 재시도: 주인 목소리 증거와 충분한 발화가 있는데
     * 첫 전사가 비어 있으면, 같은 녹음을 더 강하게 한 번 더 전사한다.
     * 애매하다는 이유만으로 [NO_SPEECH]로 버리지 말고 들린 말을
     * 그대로 적게 한다. 단, 없는 명령을 지어내지는 않는다.
     */
    public static String transcribeStrongRetry(String apiKey, byte[] wav,
                                    String langEnglishName,
                                    boolean strictSelectedLanguage,
                                    boolean confirmMode,
                                    boolean ownVoiceOnly,
                                    float enrolledPitch) throws Exception {
        return transcribeOnce(apiKey, wav, langEnglishName,
                strictSelectedLanguage, confirmMode, ownVoiceOnly,
                enrolledPitch, true, false, true);
    }

    /**
     * 7.6 빈 전사 마지막 재시도: 시스템 지시 없이 단순한 요청과
     * 다른 생성 설정(temperature 0.2)으로 같은 녹음을 다시 전사한다.
     * 긴 규칙 프롬프트 때문에 모델이 [NO_SPEECH]로 비우는 경우를 피한다.
     * 실행 여부는 호출 쪽 증거·지시 게이트가 다시 판단한다.
     */
    public static String transcribeFallbackSettings(String apiKey, byte[] wav,
                                    String langEnglishName,
                                    boolean strictSelectedLanguage)
            throws Exception {
        String prompt = (strictSelectedLanguage
            ? "이 녹음을 " + langEnglishName + "로 전사해줘. "
                + "가장 가깝고 또렷한 목소리가 말한 내용 한 줄만 써줘. "
                + "말소리가 없으면 [NO_SPEECH]라고 써줘. "
            : "이 녹음을 들린 언어 그대로 전사해줘. "
                + "가장 가깝고 또렷한 목소리가 말한 내용 한 줄만 써줘. "
                + "말소리가 없으면 [NO_SPEECH]라고 써줘. ")
            + koreanHint(langEnglishName);   // 8.1
        JSONObject body = new JSONObject();
        JSONArray parts = new JSONArray();
        parts.put(new JSONObject().put("inlineData", new JSONObject()
                .put("mimeType", "audio/wav")
                .put("data", android.util.Base64.encodeToString(
                        wav, android.util.Base64.NO_WRAP))));
        parts.put(new JSONObject().put("text", prompt));
        body.put("contents", new JSONArray().put(new JSONObject().put("parts", parts)));
        body.put("generationConfig", new JSONObject()
                .put("maxOutputTokens", 120)
                .put("temperature", 0.2));
        String out = postGenerate(apiKey, body, 15000, 45000, ROLE_TRANSCRIBE);
        String line = out == null ? "" : out.trim().split("\\R")[0].trim();
        if (line.length() >= 2
                && ((line.startsWith("\"") && line.endsWith("\""))
                || (line.startsWith("“") && line.endsWith("”")))) {
            line = line.substring(1, line.length() - 1).trim();
        }
        if (line.contains("[NO_SPEECH]")) return "";
        return KoreanFix.apply(line);   // 8.1 오인식 사전
    }


    private static String transcribeOnce(String apiKey, byte[] wav,
                                         String langEnglishName,
                                         boolean strictSelectedLanguage,
                                         boolean confirmMode,
                                         boolean ownVoiceOnly,
                                         float enrolledPitch,
                                         boolean forceOwner,
                                         boolean pauseProbe,
                                         boolean strongRetry) throws Exception {
        String langRule = strictSelectedLanguage
            ? "사용자는 " + langEnglishName + "로 말했어. 전사는 반드시 "
                + langEnglishName + "로만 써. 다른 언어로 번역하지 마. "
            : "사용자가 말한 언어를 그대로 전사해. 번역하지 마. "
                + "기본 언어는 " + langEnglishName + "야. ";
        // 7.6: 프롬프트 단순화. 규칙이 길고 [NO_SPEECH] 조건이 많으면
        // 모델이 실제 명령까지 비워 버리는 일이 연속으로 생겼다.
        // 실행 게이트(주인 목소리 증거)는 호출 쪽에서 이미 통과했으므로,
        // 전사는 가까운 목소리가 말한 내용을 그대로 적는 데 집중한다.
        String system;
        if (pauseProbe) {
            system = "녹음에서 폰 가까이 목소리로 '일시정지/멈춰/정지/pause/stop' "
                + "지시가 들리면 정확히 '일시정지'라고만 답해. "
                + "그 밖의 말은 전부 [NO_SPEECH]라고 답해.";
        } else if (confirmMode) {
            system = "녹음에서 가장 가깝고 또렷한 목소리의 예/아니오 대답을 "
                + "한 줄로 전사해. " + langRule
                + "말소리가 없으면 [NO_SPEECH]라고 답해.";
        } else {
            system = "녹음에서 가장 가깝고 또렷한 목소리가 말한 내용을 "
                + "한 줄로 전사해. " + langRule
                + "앱 이름은 원래 표기로 써 (예: YouTube, LINE, 카카오톡). "
                + "배경 영상·텔레비전·주변 대화 소리는 무시하고, "
                + "폰 가까이 목소리에 집중해. "
                + "'일시정지/멈춰/정지' 지시가 들리면 '일시정지'라고 전사해. "
                + koreanHint(langEnglishName)   // 8.1 한국어 어휘/예시
                + "애매해도 가까운 목소리가 말한 내용은 들린 그대로 적어. "
                + "가까운 목소리가 전혀 없고 배경 소리뿐일 때만 "
                + "[NO_SPEECH]라고 답해. 설명 없이 전사 한 줄만 답해.";
        }
        String prompt = confirmMode
            ? "이 녹음에서 예/아니오 대답을 전사해줘."
            : "이 녹음에서 사용자의 음성 명령을 전사해줘.";
        JSONObject body = new JSONObject();
        body.put("systemInstruction", new JSONObject()
                .put("parts", new JSONArray().put(new JSONObject().put("text", system))));
        JSONArray parts = new JSONArray();
        parts.put(new JSONObject().put("inlineData", new JSONObject()
                .put("mimeType", "audio/wav")
                .put("data", android.util.Base64.encodeToString(
                        wav, android.util.Base64.NO_WRAP))));
        parts.put(new JSONObject().put("text", prompt));
        body.put("contents", new JSONArray().put(new JSONObject().put("parts", parts)));
        JSONObject gen = new JSONObject()
                .put("maxOutputTokens", 200)
                .put("temperature", 0);
        body.put("generationConfig", gen);
        String out = postGenerate(apiKey, body, 15000, 45000, ROLE_TRANSCRIBE);
        String line = out == null ? "" : out.trim().split("\\R")[0].trim();
        if (line.length() >= 2
                && ((line.startsWith("\"") && line.endsWith("\""))
                || (line.startsWith("“") && line.endsWith("”")))) {
            line = line.substring(1, line.length() - 1).trim();
        }
        if (line.contains("[NO_SPEECH]")) return "";
        return KoreanFix.apply(line);   // 8.1 오인식 사전
    }

    private static String generateText(String apiKey, String system, String prompt,
                                       int maxOutputTokens, boolean json,
                                       int connectTimeoutMs, int readTimeoutMs,
                                       String role) throws Exception {
        JSONObject body = new JSONObject();
        body.put("systemInstruction", new JSONObject()
                .put("parts", new JSONArray().put(new JSONObject().put("text", system))));
        body.put("contents", new JSONArray().put(new JSONObject()
                .put("parts", new JSONArray().put(new JSONObject().put("text", prompt)))));
        JSONObject gen = new JSONObject().put("maxOutputTokens", maxOutputTokens);
        if (json) gen.put("responseMimeType", "application/json");
        body.put("generationConfig", gen);
        return postGenerate(apiKey, body, connectTimeoutMs, readTimeoutMs, role);
    }

    /**
     * generateContent 공통 전송/응답 파싱 (텍스트·오디오 전사 공용).
     * 8.3 모델 분산: 역할별 기본 모델부터 시도하고, 429/503/404면
     * 그 모델만 쿨다운 기록한 뒤 다른 모델로 바로 전환한다.
     * 모든 모델이 쿨다운 중일 때만 호출 없이 남은 시간을 알린다.
     */
    private static String postGenerate(String apiKey, JSONObject body,
                                       int connectTimeoutMs, int readTimeoutMs,
                                       String role)
            throws Exception {
        int[] order = ROUTER.candidateOrder(primaryIndex(role));
        ApiException lastFailover = null;
        for (int idx : order) {
            long now = System.currentTimeMillis();
            if (!ROUTER.available(idx, now)) {
                DiagLog.log("gemini", "모델 쿨다운 건너뜀 role=" + role
                        + " model=" + ROUTER.model(idx)
                        + " kind=" + ROUTER.kind(idx, now)
                        + " remainingMs=" + ROUTER.remainingMs(idx, now));
                continue;
            }
            try {
                return postGenerateOnce(apiKey, body, connectTimeoutMs,
                        readTimeoutMs, ROUTER.model(idx));
            } catch (ApiException e) {
                if (e.code != 429 && e.code != 503 && e.code != 404) {
                    throw e;   // 키 오류 등은 전환해도 소용없다
                }
                long delayMs = e.cooldownRemainingMs > 0L
                        ? e.cooldownRemainingMs
                        : (e.code == 503
                                ? ModelRouter.BUSY_COOLDOWN_MS
                                : e.code == 404
                                        ? ModelRouter.UNAVAILABLE_COOLDOWN_MS
                                        : ApiCooldown.DEFAULT_MS);
                ROUTER.recordFailure(idx, e.code, delayMs,
                        System.currentTimeMillis());
                lastFailover = e;
                DiagLog.log("gemini", "모델 전환 role=" + role
                        + " failedModel=" + ROUTER.model(idx)
                        + " code=" + e.code + " cooldownMs=" + delayMs);
            }
        }
        // 모든 모델이 쿨다운 중: 네트워크 호출 없이 남은 시간을 알린다.
        long remaining = ROUTER.earliestRemainingMs(
                System.currentTimeMillis());
        int kind = ROUTER.earliestKind(System.currentTimeMillis());
        DiagLog.log("gemini", "모든 모델 쿨다운 role=" + role
                + " kind=" + kind + " remainingMs=" + remaining);
        if (kind == ModelRouter.KIND_BUSY) {
            throw new ApiException(503, busyMessage(remaining), remaining);
        }
        if (lastFailover != null && lastFailover.code == 503) {
            throw new ApiException(503, busyMessage(remaining), remaining);
        }
        throw new ApiException(429, quotaMessage(remaining), remaining);
    }

    /** 모델 하나에 대한 실제 전송. 429/503/404는 ApiException으로 던진다. */
    private static String postGenerateOnce(String apiKey, JSONObject body,
                                           int connectTimeoutMs,
                                           int readTimeoutMs, String model)
            throws Exception {
        HttpURLConnection conn = (HttpURLConnection)
                new URL(endpointFor(model)).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(connectTimeoutMs);
        conn.setReadTimeout(readTimeoutMs);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("x-goog-api-key", apiKey);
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
                BufferedReader reader = new BufferedReader(new InputStreamReader(
                        stream, StandardCharsets.UTF_8));
                String line;
                while ((line = reader.readLine()) != null) sb.append(line);
                reader.close();
            }
            if (code < 200 || code >= 300) {
                DiagLog.log("gemini", "HTTP " + code + " model=" + model);
                if (code == 429) {
                    long delayMs = ApiCooldown.parseRetryDelayMs(
                            sb.toString(),
                            conn.getHeaderField("Retry-After"));
                    throw new ApiException(429, quotaMessage(delayMs),
                            delayMs, model);
                }
                if (code == 503) {
                    long delayMs = ApiCooldown.parseRetryDelayMsOr(
                            sb.toString(),
                            conn.getHeaderField("Retry-After"),
                            ModelRouter.BUSY_COOLDOWN_MS);
                    throw new ApiException(503, busyMessage(delayMs),
                            delayMs, model);
                }
                if (code == 404) {
                    throw new ApiException(404,
                            "이 모델을 쓸 수 없어 다른 모델로 바꿨어요.",
                            ModelRouter.UNAVAILABLE_COOLDOWN_MS, model);
                }
                throw new ApiException(code,
                        friendlyError(code, sb.toString()), 0L, model);
            }
            JSONObject out = new JSONObject(sb.toString());
            JSONArray candidates = out.optJSONArray("candidates");
            if (candidates == null || candidates.length() == 0) {
                DiagLog.log("gemini", "빈 응답 model=" + model + ": "
                        + sb.toString().substring(0, Math.min(200, sb.length())));
                throw new Exception("AI가 답을 주지 않았어요. 다시 말씀해 주세요.");
            }
            JSONObject content = candidates.getJSONObject(0).optJSONObject("content");
            JSONArray parts = content == null ? null : content.optJSONArray("parts");
            if (parts == null) {
                throw new Exception("AI 답을 읽지 못했어요. 다시 말씀해 주세요.");
            }
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < parts.length(); i++) {
                JSONObject part = parts.getJSONObject(i);
                text.append(part.optString("text"));
                JSONObject at = part.optJSONObject("audioTranscription");
                if (at != null) text.append(at.optString("text"));
            }
            if (text.toString().trim().isEmpty()) {
                DiagLog.log("gemini", "빈 텍스트 응답 model=" + model
                        + " finishReason="
                        + candidates.getJSONObject(0).optString("finishReason")
                        + " parts=" + parts.length());
            }
            return text.toString();
        } finally {
            conn.disconnect();
        }
    }

    /** AI 답에 설명이 섞여도 JSON 부분만 뽑아낸다 */
    static JSONObject parseAction(String text) {
        if (text == null) text = "";
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start >= 0 && end > start) {
            try {
                return new JSONObject(text.substring(start, end + 1));
            } catch (Exception ignored) {
            }
        }
        try {
            return new JSONObject().put("action", "wait").put("seconds", 1)
                    .put("_invalid", true)
                    .put("reason", "답을 다시 확인 중");
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /** 한도 초과 안내. 남은 시간을 그대로 보여준다 (8.3). */
    private static String quotaMessage(long remainingMs) {
        return "무료 사용 한도를 잠시 넘었어요. 약 "
                + ApiCooldown.formatRemainingKo(remainingMs)
                + " 뒤 다시 돼요. 그 동안은 일시정지·스크롤·홈·닫기만 돼요.";
    }

    /** 서버 바쁨 안내 (8.3). */
    private static String busyMessage(long remainingMs) {
        return "AI 서버가 잠시 바빠요. 약 "
                + ApiCooldown.formatRemainingKo(remainingMs)
                + " 뒤 다시 돼요. 그 동안은 일시정지·스크롤·홈·닫기만 돼요.";
    }

    private static String friendlyError(int code, String detail) {
        if (detail != null && (detail.contains("API_KEY_INVALID")
                || detail.contains("API key not valid"))) {
            return "API 키가 맞지 않아요. 키를 복사할 때 앞뒤 글자가 빠지거나 "
                    + "다른 글자가 섞이지 않았는지 확인해 주세요.";
        }
        if (code == 400 || code == 403) {
            return "API 키가 맞지 않는 것 같아요. 설정에서 키를 다시 확인해 주세요. (오류 " + code + ")";
        }
        if (code == 429) {
            return quotaMessage(ApiCooldown.DEFAULT_MS);
        }
        if (code >= 500) {
            return "AI 서버가 잠시 바빠요. 조금 뒤 다시 해주세요. (오류 " + code + ")";
        }
        return "AI 호출에 실패했어요. 인터넷 연결을 확인해 주세요. (오류 " + code + ")";
    }
}
