package com.kaivoice.app;

import java.util.Locale;

/**
 * 8.8: 현재 앱 분류.
 *
 * "영상 재생"이라고 말했는데 AliExpress 상품 화면이 열린 사례처럼,
 * 같은 명령도 앱 종류에 따라 뜻이 다르다. 영상 앱에서는 재생/일시정지
 * 토글이 맞지만, 쇼핑/일반 앱에서는 상품·게시물을 누르는 오작동이 된다.
 * 그래서 패키지 이름과 화면 단서로 앱을 분류해 명령 경로와 에이전트
 * 프롬프트에 함께 전달한다.
 */
public class AppClassifier {
    public static final int GENERAL = 0;    // 일반 앱
    public static final int VIDEO = 1;      // 영상 앱 (유튜브/넷플릭스 등)
    public static final int SHORT_VIDEO = 2;// 짧은 영상 (릴스/틱톡/쇼츠)
    public static final int SHOPPING = 3;   // 쇼핑 앱
    public static final int MUSIC = 4;      // 음악 앱

    private static final String[] SHORT_VIDEO_PKGS = {
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
            "com.zhiliaoapp.musically.go", "com.ss.android.ugc.aweme",
            "com.google.android.youtube" // 쇼츠 포함, 화면 판정은 별도
    };
    private static final String[] VIDEO_PKGS = {
            "com.google.android.youtube", "com.google.android.apps.youtube.kids",
            "com.instagram.android", "com.netflix.mediaclient",
            "com.disney.disneyplus", "com.amazon.avod.thirdpartyclient",
            "com.hulu.plus", "tv.twitch.android.app", "com.vimeo.android.videoapp",
            "com.dailymotion.dailymotion", "com.coupang.play",
            "net.cj.cjhv.gs.tving", "kr.co.captv.pooqV2", "com.wavve.wavve",
            "com.frograms.wplay", "com.apple.atve.androidtv.appletv",
            "com.plexapp.android", "com.mxtech.videoplayer.ad",
            "org.videolan.vlc", "com.kakao.tv", "com.naver.vapp",
            "com.facebook.katana", "com.twitter.android",
            "com.snapchat.android", "com.pinterest"
    };
    private static final String[] STREAMING_PKGS = {
            "com.netflix.mediaclient", "com.disney.disneyplus",
            "com.amazon.avod.thirdpartyclient", "com.hulu.plus",
            "com.coupang.play", "net.cj.cjhv.gs.tving",
            "kr.co.captv.pooqV2", "com.wavve.wavve", "com.frograms.wplay",
            "com.apple.atve.androidtv.appletv"
    };
    private static final String[] SHOPPING_PKGS = {
            "com.alibaba.aliexpresshd", "com.alibaba.aliexpress",
            "com.amazon.mshop.android.shopping", "com.coupang.mobile",
            "com.ebay.mobile", "com.einnovation.temu", "com.shopee",
            "com.gmarket.mobile", "com.elevenst", "com.lotteon",
            "com.ssg.mobile", "com.tmon", "com.wemakeprice",
            "com.kakao.gift", "com.naver.shopping", "com.oliveyoung",
            "com.musinsa.store", "com.zigzag", "com.ably",
            "jp.co.yahoo.android.ymarket", "com.rakuten.ichiba",
            "com.mercariapp.mercari"
    };
    private static final String[] MUSIC_PKGS = {
            "com.spotify.music", "com.google.android.apps.youtube.music",
            "com.iloen.melon", "com.nhn.android.music", "com.ktmusic.geniemusic",
            "com.apple.android.music", "deezer.android.app"
    };

    private static boolean startsWithAny(String pkg, String... prefixes) {
        if (pkg == null) return false;
        String p = pkg.toLowerCase(Locale.ROOT);
        for (String pre : prefixes) if (p.startsWith(pre)) return true;
        return false;
    }

    /**
     * 패키지 + 화면 글자 단서로 분류한다. screenText는 null 가능.
     * 알려진 영상/쇼핑 패키지가 화면 단서보다 우선한다.
     */
    public static int classify(String pkg, String screenText) {
        String p = pkg == null ? "" : pkg.toLowerCase(Locale.ROOT);
        if (startsWithAny(p, MUSIC_PKGS)) return MUSIC;
        if (startsWithAny(p, SHOPPING_PKGS)) return SHOPPING;
        boolean instagram = p.startsWith("com.instagram.android");
        boolean tiktok = p.startsWith("com.zhiliaoapp.musically")
                || p.startsWith("com.ss.android.ugc");
        if (tiktok) return SHORT_VIDEO;
        if (instagram) {
            // 인스타그램은 릴스 화면일 때만 짧은 영상, 그 외는 영상 가능 앱.
            return hasReelsClue(screenText) ? SHORT_VIDEO : VIDEO;
        }
        if (startsWithAny(p, VIDEO_PKGS)) return VIDEO;
        // 모르는 앱은 화면 단서로만 판단한다. 쇼핑 단서가 강하면 쇼핑.
        if (hasShoppingClue(screenText) && !hasReelsClue(screenText)) {
            return SHOPPING;
        }
        if (hasReelsClue(screenText)) return SHORT_VIDEO;
        return GENERAL;
    }

    public static boolean hasReelsClue(String s) {
        if (s == null) return false;
        String t = s.toLowerCase(Locale.ROOT);
        return t.contains("릴스") || t.contains("reels") || t.contains("쇼츠")
                || t.contains("shorts") || t.contains("틱톡")
                || t.contains("tiktok");
    }

    public static boolean hasShoppingClue(String s) {
        if (s == null) return false;
        String t = s.toLowerCase(Locale.ROOT);
        int score = 0;
        if (t.contains("장바구니") || t.contains("add to cart")
                || t.contains("カート")) score++;
        if (t.contains("구매하기") || t.contains("buy now")
                || t.contains("今すぐ購入")) score++;
        if (t.contains("배송") || t.contains("free shipping")
                || t.contains("送料")) score++;
        if (t.contains("할인") || t.contains("%off") || t.contains("% off")) score++;
        return score >= 2;
    }

    public static boolean isVideo(int cls) {
        return cls == VIDEO || cls == SHORT_VIDEO;
    }

    public static boolean isStreaming(String pkg) {
        return startsWithAny(pkg, STREAMING_PKGS);
    }

    public static String label(int cls) {
        switch (cls) {
            case VIDEO: return "영상 앱";
            case SHORT_VIDEO: return "짧은 영상 앱(릴스/틱톡/쇼츠)";
            case SHOPPING: return "쇼핑 앱";
            case MUSIC: return "음악 앱";
            default: return "일반 앱";
        }
    }

    /** 에이전트 프롬프트에 넣을 분류 설명. */
    public static String promptLine(String pkg, int cls) {
        String rule;
        switch (cls) {
            case VIDEO:
            case SHORT_VIDEO:
                rule = "영상 재생/일시정지 지시는 이 앱의 영상을 재생/정지하는 "
                        + "것이다. 상품이나 게시물을 여는 클릭으로 바꾸지 마.";
                break;
            case SHOPPING:
                rule = "쇼핑 앱이다. '영상 재생' 같은 말로 상품을 클릭하지 마. "
                        + "목표에 적힌 정확한 버튼/상품만 커서로 눌러.";
                break;
            case MUSIC:
                rule = "음악 앱이다. 재생/일시정지는 음악 제어다.";
                break;
            default:
                rule = "일반 앱이다. '영상 재생' 같은 말로 게시물/항목을 "
                        + "클릭하지 마. 목표에 적힌 정확한 대상만 눌러.";
        }
        return "현재 앱 분류: " + label(cls) + " (패키지 " + pkg + "). " + rule
                + " 클릭 전에는 번호 요소의 글자가 목표 대상과 맞는지 확인하고, "
                + "맞지 않으면 다른 번호를 골라.";
    }

    /** 목표 문장에 이름이 적힌 영상 앱. 없으면 null. */
    public static String namedVideoApp(String goal) {
        if (goal == null) return null;
        String g = goal.toLowerCase(Locale.ROOT);
        if (g.contains("유튜브") || g.contains("youtube")) return "YouTube";
        if (g.contains("인스타그램") || g.contains("인스타")
                || g.contains("instagram") || g.contains("릴스")
                || g.contains("reels")) return "Instagram";
        if (g.contains("틱톡") || g.contains("tiktok")) return "TikTok";
        if (g.contains("넷플릭스") || g.contains("netflix")) return "Netflix";
        if (g.contains("트위치") || g.contains("twitch")) return "Twitch";
        if (g.contains("디즈니") || g.contains("disney")) return "Disney+";
        if (g.contains("쿠팡플레이") || g.contains("coupang play")) return "Coupang Play";
        if (g.contains("티빙") || g.contains("tving")) return "TVING";
        if (g.contains("웨이브") || g.contains("wavve")) return "wavve";
        return null;
    }
}
