package com.kaivoice.app;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 8.1: 스크롤 횟수 파싱.
 * "아래로 두번 내려", "아래로 두 칸 내려", "세 번 올려줘", "아래로 3번",
 * "scroll down twice"처럼
 * 지시한 횟수만큼 스크롤한다. 횟수 표현이 없으면 1번이다.
 * 폭주 방지를 위해 최대 {@link #MAX}번까지만 실행한다.
 */
public final class ScrollCount {
    public static final int MAX = 20;

    private ScrollCount() {}

    // 긴 수사부터 먼저 맞춰야 "열다섯"이 "열"로, "다섯"이 잘못 잘리지 않는다.
    private static final String[][] KOREAN = {
            {"스물", "20"}, {"열아홉", "19"}, {"열여덟", "18"},
            {"열일곱", "17"}, {"열여섯", "16"}, {"열다섯", "15"},
            {"열넷", "14"}, {"열셋", "13"}, {"열둘", "12"}, {"열하나", "11"},
            {"열한", "11"}, {"열두", "12"}, {"열세", "13"}, {"열네", "14"},
            {"다섯", "5"}, {"여섯", "6"}, {"일곱", "7"}, {"여덟", "8"},
            {"아홉", "9"}, {"열", "10"}, {"한", "1"}, {"두", "2"},
            {"세", "3"}, {"네", "4"}, {"십", "10"},
    };

    private static final String[][] ENGLISH = {
            {"twenty", "20"}, {"nineteen", "19"}, {"eighteen", "18"},
            {"seventeen", "17"}, {"sixteen", "16"}, {"fifteen", "15"},
            {"fourteen", "14"}, {"thirteen", "13"}, {"twelve", "12"},
            {"eleven", "11"}, {"ten", "10"}, {"nine", "9"}, {"eight", "8"},
            {"seven", "7"}, {"six", "6"}, {"five", "5"}, {"four", "4"},
            {"three", "3"}, {"two", "2"}, {"one", "1"},
    };

    /** 지시한 스크롤 횟수 (없으면 1, 최대 MAX). */
    public static int parse(String goal) {
        int n = parseRequested(goal);
        if (n < 1) return 1;
        return Math.min(n, MAX);
    }

    /** 상한 적용 전, 문장에서 읽은 횟수 (없으면 1). */
    public static int parseRequested(String goal) {
        if (goal == null) return 1;
        String g = goal.toLowerCase(Locale.ROOT);
        String compact = g.replaceAll("[\\s\\p{Punct}]+", "");

        // 숫자: "2번", "3 회", "2칸", "4times", "5 time"
        Matcher m = Pattern.compile("(\\d+)\\s*(?:번|회|칸|times?)").matcher(g);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
                return 1;
            }
        }

        // 한국어 수사 + 번/회/칸: "두번", "세 번", "두 칸", "다섯번만", "열두번"
        for (String[] e : KOREAN) {
            if (compact.contains(e[0] + "번") || compact.contains(e[0] + "회")
                    || compact.contains(e[0] + "칸")) {
                return Integer.parseInt(e[1]);
            }
        }

        // 영어: "twice", "once", "three times"
        if (Pattern.compile("\\btwice\\b").matcher(g).find()) return 2;
        if (Pattern.compile("\\bonce\\b").matcher(g).find()) return 1;
        for (String[] e : ENGLISH) {
            if (Pattern.compile("\\b" + e[0] + "\\s+times?\\b").matcher(g).find()) {
                return Integer.parseInt(e[1]);
            }
        }
        return 1;
    }

    /** 횟수 표현이 문장에 들어 있는지 ("두번", "두 칸", "3번", "twice" 등). */
    public static boolean hasCount(String goal) {
        if (goal == null) return false;
        String g = goal.toLowerCase(Locale.ROOT);
        String compact = g.replaceAll("[\\s\\p{Punct}]+", "");
        if (Pattern.compile("\\d+\\s*(?:번|회|칸|times?)").matcher(g).find()) {
            return true;
        }
        for (String[] e : KOREAN) {
            if (compact.contains(e[0] + "번") || compact.contains(e[0] + "회")
                    || compact.contains(e[0] + "칸")) {
                return true;
            }
        }
        if (Pattern.compile("\\b(?:once|twice)\\b").matcher(g).find()) return true;
        for (String[] e : ENGLISH) {
            if (Pattern.compile("\\b" + e[0] + "\\s+times?\\b").matcher(g).find()) {
                return true;
            }
        }
        return false;
    }
}
