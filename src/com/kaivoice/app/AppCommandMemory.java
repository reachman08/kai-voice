package com.kaivoice.app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 8.8: 앱마다 자주 쓰는 명령 기억.
 *
 * 같은 말도 앱마다 뜻이 달라서, 성공한 명령을 앱(패키지)별로 따로
 * 세어 둔다. 자주 쓰는 명령은 전사 교정 힌트와 에이전트 프롬프트에
 * 넣어, 그 앱에서는 자연스럽게 알아듣고 실행하게 한다. 기기 안에만
 * 저장하고, 앱당 최대 20개까지만 남긴다.
 *
 * 저장 형식(줄 단위): 패키지 \t 횟수 \t 마지막시각 \t 명령
 */
public class AppCommandMemory {
    public static final int MAX_PER_APP = 20;

    public static class Entry {
        public String pkg;
        public int count;
        public long lastAt;
        public String command;
    }

    public static List<Entry> decode(String raw) {
        List<Entry> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String line : raw.split("\n")) {
            String[] p = line.split("\t", 4);
            if (p.length < 4 || p[0].isEmpty() || p[3].isEmpty()) continue;
            Entry e = new Entry();
            e.pkg = p[0];
            try { e.count = Integer.parseInt(p[1]); } catch (Exception ex) { e.count = 1; }
            try { e.lastAt = Long.parseLong(p[2]); } catch (Exception ex) { e.lastAt = 0; }
            e.command = p[3];
            out.add(e);
        }
        return out;
    }

    public static String encode(List<Entry> entries) {
        StringBuilder sb = new StringBuilder();
        for (Entry e : entries) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(e.pkg).append('\t').append(e.count).append('\t')
                    .append(e.lastAt).append('\t')
                    .append(e.command.replace('\t', ' ').replace('\n', ' '));
        }
        return sb.toString();
    }

    private static String norm(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}]+", "");
    }

    /** 성공한 명령을 해당 앱 기록에 더하고, 앱당 상한을 지킨다. */
    public static List<Entry> record(List<Entry> entries, String pkg,
                                     String command, long now) {
        if (pkg == null || pkg.isEmpty() || command == null
                || command.trim().isEmpty() || command.trim().length() > 80) {
            return entries;
        }
        String cmd = command.trim();
        Entry found = null;
        for (Entry e : entries) {
            if (e.pkg.equals(pkg) && norm(e.command).equals(norm(cmd))) {
                found = e;
                break;
            }
        }
        if (found == null) {
            found = new Entry();
            found.pkg = pkg;
            found.command = cmd;
            found.count = 0;
            entries.add(found);
        }
        found.count++;
        found.lastAt = now;
        found.command = cmd;
        // 앱당 상한: 횟수 적고 오래된 것부터 버린다.
        List<Entry> mine = new ArrayList<>();
        for (Entry e : entries) if (e.pkg.equals(pkg)) mine.add(e);
        if (mine.size() > MAX_PER_APP) {
            Collections.sort(mine, (a, b) -> a.count != b.count
                    ? Integer.compare(a.count, b.count)
                    : Long.compare(a.lastAt, b.lastAt));
            int drop = mine.size() - MAX_PER_APP;
            for (int i = 0; i < drop; i++) entries.remove(mine.get(i));
        }
        return entries;
    }

    /** 해당 앱에서 자주 쓰는 명령 상위 n개 (횟수, 최근 순). */
    public static List<String> topCommands(List<Entry> entries, String pkg,
                                           int n) {
        List<Entry> mine = new ArrayList<>();
        if (pkg != null) {
            for (Entry e : entries) if (e.pkg.equals(pkg)) mine.add(e);
        }
        Collections.sort(mine, (a, b) -> a.count != b.count
                ? Integer.compare(b.count, a.count)
                : Long.compare(b.lastAt, a.lastAt));
        List<String> out = new ArrayList<>();
        for (int i = 0; i < Math.min(n, mine.size()); i++) {
            out.add(mine.get(i).command);
        }
        return out;
    }

    /** 프롬프트/힌트용 한 줄. 기록 없으면 빈 문자열. */
    public static String promptLine(List<Entry> entries, String pkg) {
        List<String> top = topCommands(entries, pkg, 5);
        if (top.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(
                "이 앱에서 사용자가 자주 쓰는 명령: ");
        for (int i = 0; i < top.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append('\'').append(top.get(i)).append('\'');
        }
        sb.append(". 비슷한 말이 들리면 이 명령들로 자연스럽게 해석해.");
        return sb.toString();
    }
}
