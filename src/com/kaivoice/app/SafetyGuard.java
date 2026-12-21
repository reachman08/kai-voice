package com.kaivoice.app;

import java.util.Locale;

/** 8.5: 오인식이 입력/전송으로 번지지 않게 하는 순수 판정. */
public final class SafetyGuard {
    private SafetyGuard() {}

    private static String compact(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}]+", "");
    }

    private static boolean containsAny(String c, String... words) {
        for (String w : words) if (c.contains(w)) return true;
        return false;
    }

    /** 사용자가 글자 입력/검색/전송을 명시했는가. */
    public static boolean explicitTextEntry(String goal) {
        String c = compact(goal);
        if (c.isEmpty()) return false;
        return containsAny(c,
                "입력해", "입력해줘", "입력해주세요", "써줘", "써주세요",
                "적어줘", "적어주세요", "작성해", "작성해줘", "받아써",
                "받아쓰기", "검색해", "검색해줘", "검색해주세요", "찾아줘",
                "찾아주세요", "보내줘", "보내주세요", "전송해", "전송해줘",
                "메시지보내", "댓글달아", "댓글써", "답장해", "답장보내",
                "type", "write", "searchfor", "sendmessage", "sendit",
                "入力して", "書いて", "検索して", "送って",
                "输入", "写下", "搜索", "发送");
    }

    /** 전송/제출 클릭을 명시했는가 (검색 명시는 검색 제출만 허용). */
    public static boolean explicitSend(String goal) {
        String c = compact(goal);
        return containsAny(c,
                "보내줘", "보내주세요", "전송해", "전송해줘", "전송해주세요",
                "메시지보내", "댓글달아", "댓글써", "답장해", "답장보내",
                "검색해", "검색해줘", "찾아줘",
                "sendmessage", "sendit", "searchfor",
                "送って", "検索して", "发送", "搜索");
    }

    /**
     * 짧고 명령 동사가 없는 애매한 말인가. 예: "미나이 다다".
     * 질문, 숫자 포함 검색어, 앱 이름 단독 호출은 제외한다.
     */
    public static boolean ambiguousShort(String text) {
        if (text == null) return false;
        String t = text.trim();
        String c = compact(t);
        if (c.isEmpty() || c.length() > 10) return false;
        if (t.contains("?") || t.contains("？")) return false;
        for (int i = 0; i < c.length(); i++) {
            if (Character.isDigit(c.charAt(i))) return false;
        }
        if (containsAny(c,
                "유튜브", "youtube", "크롬", "chrome", "인스타", "카카오",
                "제미나이", "gemini", "설정", "카메라", "사진", "음악",
                "날씨", "시간", "홈", "뒤로", "재생", "일시정지", "멈춰",
                "내려", "올려", "열어", "닫아", "검색", "스킵")) return false;
        // 두세 음절짜리 짧은 명사구만 애매한 오인식으로 본다.
        return c.length() <= 8;
    }

    /** 에이전트 동작이 입력/전송 계열인데 명시 지시가 없는가. */
    public static boolean blocksTextAction(String goal, String type,
                                            String actionBlob) {
        if ("type".equals(type) || "set_text".equals(type)
                || "clear_text".equals(type)) {
            return !explicitTextEntry(goal);
        }
        if (("click".equals(type) || "click_xy".equals(type))
                && actionBlob != null) {
            String b = actionBlob.toLowerCase(Locale.ROOT);
            boolean sendLike = containsAny(b,
                    "보내기", "전송", "send", "submit", "검색 실행",
                    "검색 버튼", "search button");
            if (sendLike) return !explicitSend(goal);
        }
        return false;
    }
}
