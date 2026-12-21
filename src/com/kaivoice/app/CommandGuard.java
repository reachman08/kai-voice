package com.kaivoice.app;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;

/**
 * 8.3: 같은 명령 반복 실행 방지 강화.
 *
 * 예전에는 마지막 명령 하나만 6초 동안 비교해서, 전사·실행에
 * 시간이 걸린 뒤 같은 말이 다시 들어오거나 A-B-A 순서로 반복되면
 * 그대로 또 실행됐다. 이제 최근 명령 몇 개를 12초 동안 기억하고,
 * 말투 차이("유튜브 열어줘" / "유튜브 열어")를 같은 명령으로 본다.
 *
 * 스크롤·일시정지·뒤로 가기처럼 사용자가 다시 말할 때마다 한 번씩
 * 더 해야 하는 명령은 부르는 쪽에서 exempt=true로 넘긴다. 그런
 * 명령도 기록은 남기지만 차단하지는 않는다.
 *
 * Android에 의존하지 않는 순수 로직이라 단위 테스트로 검증한다.
 */
public final class CommandGuard {

    public static final long WINDOW_MS = 12_000L;
    private static final int MAX_ENTRIES = 5;

    private static final class Entry {
        final String canonical;
        final long atMs;
        Entry(String canonical, long atMs) {
            this.canonical = canonical;
            this.atMs = atMs;
        }
    }

    private final Deque<Entry> entries = new ArrayDeque<>();

    /**
     * 명령을 기록하고, 최근 같은 명령이 있으면 true(차단)를 돌려준다.
     * 차단된 명령은 시각을 갱신하지 않는다. 갱신하면 같은 말이
     * 반복될 때마다 차단 구간이 늘어나 영영 실행되지 않는다.
     */
    public synchronized boolean checkAndRecord(String text, long nowMs,
                                               boolean exempt) {
        String canon = canonical(text);
        prune(nowMs);
        if (canon.isEmpty()) return false;
        if (!exempt) {
            for (Entry e : entries) {
                if (e.canonical.equals(canon)) return true;
            }
        }
        entries.addLast(new Entry(canon, nowMs));
        while (entries.size() > MAX_ENTRIES) entries.removeFirst();
        return false;
    }

    /** 최근에 같은 명령이 기록돼 있는지 (기록은 하지 않음). */
    public synchronized boolean isRecent(String text, long nowMs) {
        String canon = canonical(text);
        prune(nowMs);
        if (canon.isEmpty()) return false;
        for (Entry e : entries) {
            if (e.canonical.equals(canon)) return true;
        }
        return false;
    }

    /**
     * 기록 하나를 지운다. 잡음/교정 실패로 실행되지 않은 명령은
     * 사용자가 다시 말하면 실행돼야 하므로 기록에서 뺀다.
     */
    public synchronized void remove(String text) {
        String canon = canonical(text);
        entries.removeIf(e -> e.canonical.equals(canon));
    }

    public synchronized void clear() {
        entries.clear();
    }

    private void prune(long nowMs) {
        while (!entries.isEmpty()
                && nowMs - entries.peekFirst().atMs >= WINDOW_MS) {
            entries.removeFirst();
        }
    }

    /**
     * 비교용 표준형: 소문자, 공백·문장부호 제거, 끝의 부탁 말투
     * (해 주세요/해줘/줘/요/해) 제거. 검색어 자체는 바꾸지 않고
     * 중복 비교에만 쓴다.
     */
    public static String canonical(String text) {
        if (text == null) return "";
        String s = text.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}]+", "");
        String[] endings = {"해주세요", "해줘요", "주세요", "해줘",
                "줘요", "해요", "줘", "요", "해", "please"};
        boolean changed = true;
        while (changed && s.length() > 2) {
            changed = false;
            for (String end : endings) {
                if (s.endsWith(end) && s.length() - end.length() >= 2) {
                    s = s.substring(0, s.length() - end.length());
                    changed = true;
                    break;
                }
            }
        }
        return s;
    }
}
