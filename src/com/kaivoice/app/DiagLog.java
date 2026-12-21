package com.kaivoice.app;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 진단 기록 (5.4).
 *
 * 실제 폰에서 "말했는데 작동 안 한다"가 생길 때, 추측이 아니라 기록을 보고
 * 어디서 막혔는지 알 수 있게 최근 이벤트를 시간순으로 파일에 남긴다.
 * 앱 안에서 복사/공유할 수 있다. API 키 전체 값은 절대 기록하지 않는다
 * (호출하는 쪽에서 마스킹된 값만 넘긴다). 들은 명령 문장은 기록에 남으므로
 * 복사/공유는 사용자가 버튼을 눌렀을 때만 일어난다.
 */
public final class DiagLog {

    private static final int MAX_BYTES = 64 * 1024;
    private static final int MAX_LINES = 300;
    private static Context appContext;
    private static String lastLine = "";
    private static int repeatCount = 0;
    private static long lastAt = 0;

    private DiagLog() { }

    public static synchronized void init(Context ctx) {
        if (ctx != null) appContext = ctx.getApplicationContext();
    }

    private static File file() {
        if (appContext == null) return null;
        return new File(appContext.getFilesDir(), "diag.log");
    }

    /** 한 줄 기록. 같은 줄이 2초 안에 반복되면 횟수만 세어 스팸을 막는다. */
    public static synchronized void log(String tag, String msg) {
        if (msg == null) return;
        String clean = msg.replace('\n', ' ').trim();
        if (clean.isEmpty()) return;
        if (clean.length() > 300) clean = clean.substring(0, 300) + "…";
        long now = System.currentTimeMillis();
        String key = tag + "|" + clean;
        if (key.equals(lastLine) && now - lastAt < 2000) {
            repeatCount++;
            lastAt = now;
            return;
        }
        StringBuilder sb = new StringBuilder();
        if (repeatCount > 0) {
            sb.append(stamp(lastAt)).append(" [diag] (같은 기록 ")
                    .append(repeatCount).append("번 반복됨)\n");
            repeatCount = 0;
        }
        sb.append(stamp(now)).append(" [").append(tag).append("] ")
                .append(clean).append('\n');
        lastLine = key;
        lastAt = now;
        append(sb.toString());
    }

    private static String stamp(long at) {
        return new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date(at));
    }

    private static void append(String text) {
        File f = file();
        if (f == null) return;
        try (FileOutputStream os = new FileOutputStream(f, true)) {
            os.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            return;
        }
        trimIfNeeded(f);
    }

    /** 파일이 커지면 오래된 줄부터 잘라 최근 기록만 남긴다. */
    private static void trimIfNeeded(File f) {
        try {
            if (f.length() <= MAX_BYTES) return;
            String all = readAll();
            String[] lines = all.split("\n");
            int from = Math.max(0, lines.length - MAX_LINES);
            StringBuilder sb = new StringBuilder();
            for (int i = from; i < lines.length; i++) sb.append(lines[i]).append('\n');
            try (FileOutputStream os = new FileOutputStream(f, false)) {
                os.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) { }
    }

    public static synchronized String readAll() {
        File f = file();
        if (f == null || !f.exists()) return "";
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) Math.min(f.length(), MAX_BYTES * 2L)];
            int n = 0;
            int r;
            while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
            return new String(buf, 0, n, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    /** 화면 표시용: 최근 줄만 */
    public static synchronized String tail(int maxLines) {
        String all = readAll().trim();
        if (all.isEmpty()) return "";
        String[] lines = all.split("\n");
        int from = Math.max(0, lines.length - maxLines);
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < lines.length; i++) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(lines[i]);
        }
        return sb.toString();
    }

    public static synchronized void clear() {
        lastLine = "";
        repeatCount = 0;
        File f = file();
        if (f != null) {
            try { f.delete(); } catch (Exception ignored) { }
        }
    }

    /** 기기/버전 기본 정보 (복사본 맨 위에 붙는다) */
    public static String deviceInfo(Context ctx) {
        String version = "?";
        try {
            version = ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Exception ignored) { }
        return "KaiVoice " + version
                + " / Android " + Build.VERSION.RELEASE
                + " (API " + Build.VERSION.SDK_INT + ")"
                + " / " + Build.MANUFACTURER + " " + Build.MODEL;
    }
}
