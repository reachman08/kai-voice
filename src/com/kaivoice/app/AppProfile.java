package com.kaivoice.app;

import java.util.Locale;

/**
 * 10.0 NoahVoice 방식 앱별 프로필.
 * 숏폼은 가운데 탭, 일반 YouTube·음악은 OS 미디어 키,
 * 잠금 화면/화면 꺼짐에서는 OS 미디어 키만 쓴다.
 */
public class AppProfile {
    public static final int GENERAL = 0;
    public static final int SHORT_FORM = 1;   // Shorts/Reels/TikTok
    public static final int YOUTUBE = 2;
    public static final int MUSIC = 3;
    public static final int STREAMING = 4;

    public static final int ACTION_MEDIA_KEY = 0;
    public static final int ACTION_CENTER_TAP = 1;

    public static int of(String pkg, boolean shortsSurface) {
        if (pkg == null) return GENERAL;
        String p = pkg.toLowerCase(Locale.ROOT);
        if (p.contains("youtube") || p.equals("com.google.android.youtube")) {
            return shortsSurface ? SHORT_FORM : YOUTUBE;
        }
        if (p.contains("instagram") || p.contains("tiktok")
                || p.contains("musically") || p.contains("trill")) {
            return SHORT_FORM;
        }
        if (p.contains("spotify") || p.contains("music")
                || p.contains("melon") || p.contains("genie")
                || p.contains("podcast")) {
            return MUSIC;
        }
        if (p.contains("netflix") || p.contains("disney")
                || p.contains("twitch") || p.contains("coupang.play")
                || p.contains("wavve") || p.contains("tving")) {
            return STREAMING;
        }
        return GENERAL;
    }

    /** 일시정지/재생 실행 방식. 잠금 상태면 무조건 미디어 키. */
    public static int pauseAction(int profile, boolean lockedOrScreenOff) {
        if (lockedOrScreenOff) return ACTION_MEDIA_KEY;
        if (profile == SHORT_FORM) return ACTION_CENTER_TAP;
        return ACTION_MEDIA_KEY;
    }

    public static String label(int profile) {
        switch (profile) {
            case SHORT_FORM: return "shortForm";
            case YOUTUBE: return "youtube";
            case MUSIC: return "music";
            case STREAMING: return "streaming";
            default: return "general";
        }
    }
}
