package com.kaivoice.app;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 8.9: 가운데 영상 후보 안전 판정 (순수 로직, 단위 테스트 가능).
 *
 * 8.8 로그: 유튜브에서 "영상 재생해줘" -> 가운데 후보 2개를 차례로
 * 클릭, playing=false, 결국 AliExpress 상품 화면이 열렸다. 후보 중
 * 하나가 광고/쇼핑 카드였거나, 첫 클릭으로 화면이 바뀐 뒤 두 번째
 * 후보 좌표가 광고/상품 링크를 눌렀을 가능성이 크다.
 *
 * 그래서 후보 라벨(글자/설명/리소스 이름)에 광고·쇼핑 단서가 있으면
 * 후보에서 제외하고, 영상 단서가 뚜렷한 후보만 "안전"으로 표시한다.
 * 재생 확인에 실패했을 때 다음 후보를 누르는 것은 안전 후보뿐이다.
 */
public final class CenterVideoGuard {

    private CenterVideoGuard() { }

    // 광고/쇼핑 링크 단서. 영상 제목에 우연히 들어갈 수 있는 낱말
    // (예: "쇼핑")만으로는 제외하지 않고, 광고 표식·행동 유도 문구·
    // 쇼핑몰 이름처럼 링크 클릭으로 이어지는 단서만 쓴다.
    private static final String[] AD_CLUES = {
            "광고", "sponsored", "프로모션", "promotion",
            "지금 쇼핑", "쇼핑하기", "shop now", "자세히 알아보기",
            "learn more", "웹사이트 방문", "visit site", "visit website",
            "구매하기", "buy now", "앱 설치", "install now",
            "aliexpress", "알리익스프레스", "temu", "테무",
            "adchoices", "광고주", "advertiser",
            "ad_container", "adcontainer", "sponsored_card",
            "shopping_card", "product_card", "promo_card",
            "cta_button", "visit_advertiser",
    };

    // 영상 카드라는 뚜렷한 단서 (조회수/게시 시점/길이 등)
    private static final String[] VIDEO_CLUES = {
            "조회수", "views", "시청", "게시", "ago", "구독자",
            "subscribers", "동영상", "재생 시간", "duration",
            "video_thumbnail", "thumbnail", "watch",
    };

    private static final Pattern DURATION =
            Pattern.compile("\\b\\d{1,2}:\\d{2}(:\\d{2})?\\b");

    private static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }

    /** 광고/쇼핑 링크 단서가 있으면 true (후보 제외 대상) */
    public static boolean isAdOrShopping(String label) {
        String s = norm(label);
        if (s.isEmpty()) return false;
        for (String clue : AD_CLUES) {
            if (s.contains(clue)) return true;
        }
        return false;
    }

    /**
     * 다음 후보로 넘어가도 되는 "안전한" 후보인지.
     * 광고 단서가 없고 영상 단서(조회수/길이 등)가 뚜렷해야 한다.
     * 라벨이 비어 있는 썸네일은 첫 후보로는 쓸 수 있지만,
     * 재생 실패 뒤 다음 후보로 누르기에는 안전하지 않다.
     */
    public static boolean isSafeNext(String label) {
        if (isAdOrShopping(label)) return false;
        String s = norm(label);
        if (s.trim().isEmpty()) return false;
        if (DURATION.matcher(s).find()) return true;
        for (String clue : VIDEO_CLUES) {
            if (s.contains(clue)) return true;
        }
        return false;
    }

    /** 로그용 라벨 요약 (줄바꿈 제거, 길이 제한) */
    public static String summarize(String label, int max) {
        if (label == null) return "";
        String s = label.replaceAll("\\s+", " ").trim();
        if (s.length() > max) s = s.substring(0, max) + "…";
        return s;
    }

    // 8.9 추가 지시: 위의 영상/아래의 영상 구분.
    // -1=위쪽, 0=중앙(명시 지시), 1=아래쪽, 2=위치 지시 없음
    public static final int POS_TOP = -1;
    public static final int POS_CENTER = 0;
    public static final int POS_BOTTOM = 1;
    public static final int POS_ANY = 2;

    private static final String[] TOP_CLUES = {
            "위에보이는", "위쪽", "위의영상", "위에있는", "위영상",
            "상단", "윗쪽", "맨위", "topvideo", "uppervideo",
            "videoontop", "videoabove",
    };
    private static final String[] BOTTOM_CLUES = {
            "아래에보이는", "아래쪽", "아래의영상", "아래에있는",
            "아래영상", "하단", "밑에보이는", "밑의영상", "맨아래",
            "bottomvideo", "lowervideo", "videobelow",
    };

    private static final String[] CENTER_CLUES = {
            "가운데", "중앙", "중간", "centervideo", "middlevideo",
            "videoincenter", "videoinmiddle",
    };

    /**
     * 지시 문장에서 위/중앙/아래 영상 위치를 읽는다.
     * 여럿 말했으면 뒤에 말한 쪽, 위치 말이 없으면 POS_ANY.
     */
    public static int positionOf(String goal) {
        if (goal == null) return POS_ANY;
        String c = goal.toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}]+", "");
        int topAt = -1, bottomAt = -1, centerAt = -1;
        for (String clue : TOP_CLUES) {
            topAt = Math.max(topAt, c.lastIndexOf(clue));
        }
        for (String clue : BOTTOM_CLUES) {
            bottomAt = Math.max(bottomAt, c.lastIndexOf(clue));
        }
        for (String clue : CENTER_CLUES) {
            centerAt = Math.max(centerAt, c.lastIndexOf(clue));
        }
        int best = Math.max(topAt, Math.max(bottomAt, centerAt));
        if (best < 0) return POS_ANY;
        if (best == topAt) return POS_TOP;
        if (best == bottomAt) return POS_BOTTOM;
        return POS_CENTER;
    }

    public static String positionLabel(int pos) {
        return pos == POS_TOP ? "위쪽"
                : pos == POS_BOTTOM ? "아래쪽"
                : pos == POS_CENTER ? "중앙" : "위치 무관";
    }

    /**
     * 후보 중심이 지시한 위치에 있는지.
     * 위=위 절반, 아래=아래 절반, 중앙=화면 중간 1/3 구간.
     */
    public static boolean inPosition(int centerY, int screenH, int pos) {
        if (pos == POS_TOP) return centerY < screenH / 2;
        if (pos == POS_BOTTOM) return centerY >= screenH / 2;
        if (pos == POS_CENTER) {
            return centerY >= screenH / 3 && centerY <= screenH * 2 / 3;
        }
        return true;
    }

    /**
     * 유튜브 시청 화면(영상 페이지)으로 넘어갔는지 화면 단서로 판정.
     * 시청 화면에서는 피드 후보 좌표가 더 이상 유효하지 않으므로
     * 다음 후보를 누르면 안 된다.
     */
    public static boolean looksLikeWatchScreen(String screenClues) {
        String s = norm(screenClues);
        if (s.isEmpty()) return false;
        int hits = 0;
        String[] marks = {"좋아요", "싫어요", "댓글", "공유", "구독",
                "like", "dislike", "comments", "share", "subscribe"};
        for (String m : marks) {
            if (s.contains(m)) hits++;
        }
        return hits >= 3;
    }
}
