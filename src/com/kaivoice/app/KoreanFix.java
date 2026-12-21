package com.kaivoice.app;

/**
 * 8.1: 한국어 흔한 오인식 교정 사전.
 * 전사/인식 결과에서 명령·화면 어휘가 비슷하게 잘못 들린 경우만
 * 결정적으로 바로잡는다. 검색어·고유명사는 건드리지 않는 것이 원칙이라
 * 사전은 유튜브 화면 조작에서 실제로 오인식된 표현 중심으로 좁게 유지한다.
 * 예: "설치창에서 지금 있는 거 지우고" -> "검색창에서 지금 있는 거 지우고"
 */
public final class KoreanFix {
    private KoreanFix() {}

    // {오인식, 교정} — 긴 표현부터 적용한다.
    private static final String[][] DICT = {
            // 검색창 계열 (7.6/7.7 로그에서 실제로 오인식됨)
            {"서치 창", "검색창"}, {"서치창", "검색창"},
            {"검새창", "검색창"}, {"검섹창", "검색창"}, {"검색장", "검색창"},
            {"검색찬", "검색창"}, {"검색 창", "검색창"},
            // 유튜브
            {"유투브", "유튜브"}, {"유튜부", "유튜브"}, {"유투부", "유튜브"},
            {"유 튜브", "유튜브"},
            // 일시정지
            {"일시 정지", "일시정지"}, {"일지정지", "일시정지"},
            {"일시정찌", "일시정지"}, {"일시정치", "일시정지"},
            // 재생/열기/닫기
            {"제생해줘", "재생해줘"}, {"재성해줘", "재생해줘"},
            {"열아줘", "열어줘"}, {"여려줘", "열어줘"},
            {"닫어줘", "닫아줘"}, {"다자줘", "닫아줘"},
            // 스크롤 방향
            {"내러줘", "내려줘"}, {"내려저", "내려줘"},
            {"올러줘", "올려줘"}, {"올려저", "올려줘"},
            {"스클롤", "스크롤"}, {"스크로해줘", "스크롤해줘"},
            // 이동
            {"디로가기", "뒤로 가기"}, {"뒤로가기", "뒤로 가기"},
            {"홈화면", "홈 화면"},
            // 스킵
            {"스킵버튼", "스킵 버튼"}, {"건너뛰기버튼", "건너뛰기 버튼"},
            // 앱 이름 표기
            {"인스타그렘", "인스타그램"}, {"인스타그람", "인스타그램"},
            {"카카우톡", "카카오톡"}, {"카카오 톡", "카카오톡"},
    };

    /**
     * 오인식 교정을 적용한다. 한글이 없는 문장은 그대로 둔다.
     * "설치창"은 앱 설치 문맥("설치해", "앱 설치")이 아닐 때만
     * "검색창"으로 고친다 — 유튜브 검색창을 말한 경우가 대부분이었다.
     */
    public static String apply(String text) {
        if (text == null || text.isEmpty()) return text;
        boolean hangul = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '가' && c <= '힣') { hangul = true; break; }
        }
        if (!hangul) return text;
        String out = text;
        String compact = out.replaceAll("\\s+", "");
        if (out.contains("설치창")
                && !compact.contains("설치해") && !compact.contains("설치하")
                && !compact.contains("앱설치") && !compact.contains("설치버튼")) {
            out = out.replace("설치창", "검색창");
        }
        if (out.contains("설치 창")
                && !compact.contains("설치해") && !compact.contains("설치하")
                && !compact.contains("앱설치")) {
            out = out.replace("설치 창", "검색창");
        }
        for (String[] e : DICT) {
            if (out.contains(e[0])) out = out.replace(e[0], e[1]);
        }
        return out;
    }
}
