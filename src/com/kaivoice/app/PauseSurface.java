package com.kaivoice.app;

/**
 * 8.2: 일시정지 방법 판정.
 *
 * 쇼츠/전체화면 영상에서는 KEYCODE_MEDIA_PAUSE가 먹지 않아, 유지 루프가
 * 0.7초마다 키를 반복 전송해도 계속 재생됐다 (8.1 로그: 같은 기록 77번
 * 반복, mediaPlaying 계속 true). 이런 화면은 화면 중앙 탭이 일시정지
 * 토글이라, 재생 중임을 확인한 뒤 딱 한 번만 눌러야 한다. 이미 멈춰
 * 있을 때 누르면 오히려 재생되므로, 상태 확인이 먼저다.
 *
 * 일반 영상/음악은 기존 미디어 키 방식을 유지하되, 역시 재생 상태를
 * 확인하고 한 번만 보낸 뒤 결과를 확인한다. 반복 전송은 금지다.
 */
public class PauseSurface {
    public static final int REGULAR = 0;     // 일반 영상/음악: 미디어 키
    public static final int SHORTS = 1;      // 쇼츠: 화면 중앙 탭
    public static final int FULLSCREEN = 2;  // 전체화면: 화면 중앙 탭

    /**
     * 접근성 트리에서 모은 특징으로 화면 종류를 판정한다.
     *
     * @param youtube       유튜브 앱이 앞에 있는지
     * @param width         화면 너비(px)
     * @param height        화면 높이(px)
     * @param surfaceW      가장 큰 영상 표면 너비 / 화면 너비 (0~1)
     * @param surfaceH      가장 큰 영상 표면 높이 / 화면 높이 (0~1)
     * @param rightRail     오른쪽 세로 버튼(좋아요/싫어요/댓글/공유) 종류 수
     * @param shortsLabel   "Shorts"/"쇼츠" 글자·설명이 있는지
     * @param shortsResource shorts/reel 계열 리소스 이름이 있는지
     */
    public static int classify(boolean youtube, int width, int height,
                               float surfaceW, float surfaceH,
                               int rightRail, boolean shortsLabel,
                               boolean shortsResource) {
        if (!youtube || width <= 0 || height <= 0) return REGULAR;
        boolean landscape = width > height;
        if (landscape) {
            // 가로 전체화면: 영상 표면이 화면을 거의 다 채운다.
            // 가로 피드 탐색 화면은 표면이 작아 여기에 걸리지 않는다.
            if (surfaceW >= 0.80f && surfaceH >= 0.80f) return FULLSCREEN;
            return REGULAR;
        }
        // 세로 쇼츠: 영상 표면이 화면 대부분을 채운다. 일반 시청 화면의
        // 플레이어는 너비는 다 채워도 높이가 화면의 1/4 남짓이라 제외된다.
        if (surfaceW >= 0.88f && surfaceH >= 0.70f) return SHORTS;
        // 표면이 접근성 트리에 안 드러나는 경우의 보조 판정: 오른쪽 세로
        // 버튼 묶음 + 쇼츠 표식. 하단 내비게이션의 "Shorts" 글자만으로는
        // 피드 화면과 구분이 안 되므로 단독으로는 인정하지 않는다.
        if (rightRail >= 3 && (shortsLabel || shortsResource)) return SHORTS;
        if (rightRail >= 3 && surfaceW >= 0.80f && surfaceH >= 0.55f) {
            return SHORTS;
        }
        return REGULAR;
    }

    public static boolean tapToPause(int kind) {
        return kind == SHORTS || kind == FULLSCREEN;
    }

    public static String kindName(int kind) {
        if (kind == SHORTS) return "shorts";
        if (kind == FULLSCREEN) return "fullscreen";
        return "regular";
    }

    /**
     * 중앙 탭 좌표를 오른쪽 버튼 묶음과 아래 제목 영역을 피하는
     * 안전 구간으로 제한한다.
     */
    public static int clampCenterX(int cx, int width) {
        int lo = (int) (width * 0.35f);
        int hi = (int) (width * 0.60f);
        return Math.max(lo, Math.min(hi, cx));
    }

    public static int clampCenterY(int cy, int height) {
        int lo = (int) (height * 0.35f);
        int hi = (int) (height * 0.62f);
        return Math.max(lo, Math.min(hi, cy));
    }

    /**
     * 일시정지 시도 허용 판정 (반복 전송 금지의 핵심).
     *
     * - 재생 중이 아니면 시도하지 않는다 (중앙 탭이 재생 토글이 됨).
     * - 시도/확인 중이면 겹쳐 시도하지 않는다.
     * - 명시 지시는 상태 확인 후 한 번 시도할 수 있다. 자동 유지
     *   루프는 같은 재생 구간에서 한 번만 시도하고, 멈춤이 확인된 뒤
     *   다시 재생이 시작된 새 구간에서만 다시 시도한다.
     */
    public static boolean shouldAttempt(boolean explicit, boolean playing,
                                        boolean inFlight,
                                        boolean episodeAttempted,
                                        boolean lastVerifiedPaused) {
        if (!playing || inFlight) return false;
        if (explicit) return true;
        return !episodeAttempted || lastVerifiedPaused;
    }
}
