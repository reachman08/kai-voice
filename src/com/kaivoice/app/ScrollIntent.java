package com.kaivoice.app;

import java.util.Locale;

/**
 * 9.0: 스크롤 방향과 이동량을 한곳에서 판정한다.
 *
 * "위로 올려/위로 올려줘"처럼 위 방향 표현을 아래 방향과 같은
 * 비중으로 인식하고, "조금만/살짝 내려·올려"는 화면 높이의
 * 약 15%만 이동한다. 일반 스크롤은 기존처럼 약 45%다.
 * 횟수 표현은 ScrollCount가 따로 읽으므로, 작은 스크롤도
 * "조금만 두번 내려"처럼 횟수와 조합할 수 있다.
 */
public final class ScrollIntent {
    public static final float NORMAL_FRACTION = 0.45f;
    public static final float SMALL_FRACTION = 0.15f;

    private ScrollIntent() {}

    private static String compact(String goal) {
        return goal == null ? "" : goal.toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}]+", "");
    }

    private static boolean containsAny(String text, String... words) {
        for (String w : words) if (text.contains(w)) return true;
        return false;
    }

    /** 볼륨/밝기 조절이나 업로드 지시는 화면 스크롤이 아니다. */
    private static boolean notScreenScroll(String compact) {
        return containsAny(compact,
                "볼륨", "음량", "소리올려", "소리내려", "밝기올려", "밝기내려",
                "사진올려", "파일올려", "게시물올려", "업로드",
                "인스타그램에올려", "인스타에올려");
    }

    /**
     * 스크롤 방향: 1=아래로(내용을 아래로 이동), -1=위로, 0=없음.
     * "내려가자/올려가자" 같은 대화 표현은 지시로 보지 않는다.
     */
    public static int direction(String goal) {
        if (goal == null) return 0;
        String g = goal.toLowerCase(Locale.ROOT);
        String c = compact(goal);
        if (c.isEmpty() || notScreenScroll(c)) return 0;
        if (c.contains("내려가") || c.contains("올려가")) return 0;

        boolean down = containsAny(c,
                "아래로내려", "밑으로내려", "아래로스크롤", "스크롤내려",
                "조금만내려", "살짝내려", "조금내려", "약간내려",
                "조금만아래로", "살짝아래로", "아래로조금만", "아래로살짝",
                "화면내려", "내려봐")
                || c.equals("내려") || c.equals("아래로") || c.equals("밑으로")
                || c.equals("스크롤")
                || (c.endsWith("내려") && c.length() <= 24)
                || (c.endsWith("내려줘") && c.length() <= 28)
                || (c.endsWith("내려주세요") && c.length() <= 32);
        boolean up = containsAny(c,
                "위로올려", "위쪽으로올려", "위로스크롤", "스크롤올려",
                "조금만올려", "살짝올려", "조금올려", "약간올려",
                "조금만위로", "살짝위로", "위로조금만", "위로살짝",
                "화면올려", "올려봐")
                || c.equals("올려") || c.equals("위로")
                || (c.endsWith("올려") && c.length() <= 24)
                || (c.endsWith("올려줘") && c.length() <= 28)
                || (c.endsWith("올려주세요") && c.length() <= 32);

        // 횟수가 붙으면 동사가 없어도 방향을 읽는다.
        // 예: "아래로 두번", "위로 두번", "조금만 두번 올려".
        if (ScrollCount.hasCount(goal) && c.length() <= 34) {
            boolean downCount = containsAny(c, "아래로", "밑으로", "내려")
                    || (c.contains("스크롤")
                        && !containsAny(c, "위로", "올려"))
                    || (g.contains("scroll") && !g.contains("scroll up"));
            boolean upCount = containsAny(c, "위로", "올려")
                    || g.contains("scroll up");
            if (upCount && !downCount) return -1;
            if (downCount && !upCount) return 1;
            if (upCount) return -1;
            if (downCount) return 1;
        }
        if (up && !down) return -1;
        if (down && !up) return 1;
        if (up) return -1;
        if (down) return 1;

        // 기존 다국어 스크롤 표현 유지.
        String[] downWords = {"scroll down", "please scroll",
                "下にスクロールして", "スクロールして", "向下滚动", "往下滚动",
                "desplaza hacia abajo", "descends", "nach unten scrollen",
                "прокрути вниз", "नीचे स्क्रोल", "cuộn xuống",
                "gulir ke bawah", "เลื่อนลง", "အောက်သို့ ရွှေ့ပါ",
                "aşağı kaydır"};
        String[] upWords = {"scroll up", "上にスクロールして", "向上滚动",
                "往上滚动", "desplaza hacia arriba", "monte",
                "nach oben scrollen", "прокрути вверх", "ऊपर स्क्रोल",
                "cuộn lên", "gulir ke atas", "เลื่อนขึ้น",
                "အပေါ်သို့ ရွှေ့ပါ", "yukarı kaydır"};
        for (String w : upWords) if (g.contains(w)) return -1;
        for (String w : downWords) if (g.contains(w)) return 1;
        return 0;
    }

    /**
     * "조금만/살짝/조금/약간"이 스크롤 동사나 방향 가까이에 있을 때만
     * 작은 스크롤로 본다. "조금만 기다렸다 아래로 내려"처럼 기다림을
     * 뜻하는 조금만까지 작은 이동으로 바꾸지 않기 위해서다.
     */
    public static boolean isSmall(String goal) {
        if (goal == null || direction(goal) == 0) return false;
        String g = goal.toLowerCase(Locale.ROOT);
        if (g.contains("a little") || g.contains("a bit")
                || g.contains("slightly")) {
            return g.contains("scroll") || g.contains("down")
                    || g.contains("up");
        }
        String c = compact(goal);
        String[] small = {"조금만", "살짝", "조금", "약간"};
        String[] verbs = {"내려", "올려", "아래로", "위로", "스크롤"};
        for (String s : small) {
            int at = c.indexOf(s);
            while (at >= 0) {
                int after = at + s.length();
                // "조금만 두번 내려"처럼 횟수가 사이에 있어도 인정한다.
                String tail = c.substring(after,
                        Math.min(c.length(), after + 10));
                for (String v : verbs) {
                    int vAt = tail.indexOf(v);
                    if (vAt >= 0) {
                        String between = tail.substring(0, vAt);
                        if (!between.contains("기다")
                                && !between.contains("있다가")) {
                            return true;
                        }
                    }
                }
                // "아래로 조금만", "위로 살짝" 형태.
                String head = c.substring(Math.max(0, at - 6), at);
                for (String v : verbs) {
                    if (head.endsWith(v)) return true;
                }
                at = c.indexOf(s, at + 1);
            }
        }
        return false;
    }

    /** 한 번에 이동할 화면 높이 비율. */
    public static float fraction(String goal) {
        return isSmall(goal) ? SMALL_FRACTION : NORMAL_FRACTION;
    }
}
