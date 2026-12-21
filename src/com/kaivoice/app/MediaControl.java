package com.kaivoice.app;

import android.content.Context;
import android.media.AudioManager;
import android.view.KeyEvent;

import java.util.Locale;

/**
 * 유튜브 PiP/음악 플레이어 재생 제어: 시스템 미디어 키 이벤트 전송.
 *
 * 6.7: 영상 대사나 주변 대화 속 단어만으로 실행되지 않게, 짧은 단독
 * 명령이거나 미디어 대상 + 지시 표현이 함께 있는 문장만 인정한다.
 * 예: "일시정지", "영상 멈춰줘", "다음 곡 틀어줘", "pause the video".
 * "다음에 보자", "play라는 단어가 나왔다" 같은 말은 명령이 아니다.
 *
 * 6.8: "일시정지" 계열은 어떤 말보다 먼저 알아듣는 최우선 키워드다.
 * isPausePriority는 오인식 변형까지 넓게 잡되, 인용·언급 문장은 제외한다.
 * 실행 쪽에서는 낮은 목소리 증거에서도 일시정지만은 실행한다(되돌리기 쉬운
 * 동작이라서). 다른 명령은 기존 증거 게이트를 그대로 통과해야 한다.
 */
public class MediaControl {
    public static final int NONE = 0, PLAY = 1, PAUSE = 2, NEXT = 3,
            PREV = 4, STOP = 5, PIP = 6;

    public static int parse(String text) {
        if (text == null) return NONE;
        String t = text.trim().toLowerCase(Locale.ROOT);
        String compact = t.replaceAll("[\\s\\p{Punct}]+", "");
        if (compact.isEmpty() || compact.length() > 42) return NONE;

        boolean media = containsAny(t, "음악", "노래", "유튜브", "영상",
                "비디오", "music", "song", "youtube", "video", "曲", "音楽",
                "動画", "视频", "música", "musique");
        boolean directive = containsAny(compact, "해줘", "해주세요", "해라",
                "틀어줘", "넘겨줘", "보여줘", "재생해줘", "멈춰줘",
                "주세요", "부탁", "please", "して", "ください",
                "请", "porfavor", "s'ilteplaît");

        if ((compact.contains("작은화면") || t.contains("pip")
                || t.contains("picture in picture"))
                && (directive || compact.contains("작은화면으로")
                    || compact.equals("작은화면"))) {
            return PIP;
        }

        boolean nextWord = compact.equals("다음") || compact.equals("다음으로")
                || compact.equals("다음거") || compact.equals("다음곡")
                || compact.equals("다음영상") || compact.equals("next")
                || compact.equals("nexttrack") || compact.equals("nextsong")
                || compact.equals("nextvideo");
        if (nextWord || ((media || compact.contains("다음곡")
                || compact.contains("다음영상")) && directive && containsAny(compact,
                "다음곡", "다음영상", "nexttrack", "nextsong", "nextvideo"))) {
            return NEXT;
        }

        boolean prevWord = compact.equals("이전") || compact.equals("이전으로")
                || compact.equals("이전거") || compact.equals("이전곡")
                || compact.equals("이전영상") || compact.equals("previous")
                || compact.equals("prev") || compact.equals("previoustrack")
                || compact.equals("previoussong") || compact.equals("previousvideo");
        if (prevWord || ((media || compact.contains("이전곡")
                || compact.contains("이전영상")) && directive && containsAny(compact,
                "이전곡", "이전영상", "previoustrack", "previoussong",
                "previousvideo"))) {
            return PREV;
        }

        boolean pauseWord = compact.equals("일시정지")
                || compact.equals("일시정지해") || compact.equals("일시정지해줘")
                || compact.equals("멈춰") || compact.equals("멈춰줘")
                || compact.equals("멈추어줘") || compact.equals("정지")
                || compact.equals("정지해") || compact.equals("정지해줘")
                || compact.equals("pause") || compact.equals("pausethevideo")
                || compact.equals("pausethemusic") || compact.equals("stop")
                || compact.equals("一時停止") || compact.equals("止めて")
                || compact.equals("暂停") || compact.equals("pausa")
                || compact.equals("arrête");
        if (pauseWord || (media && (directive || compact.endsWith("멈춰")
                || compact.endsWith("정지") || compact.endsWith("pause"))
                && containsAny(compact, "일시정지", "멈춰", "멈추", "정지",
                        "pause", "一時停止", "止めて", "暂停"))) {
            return PAUSE;
        }
        if (media && directive && (compact.contains("꺼줘")
                || compact.contains("꺼주세요"))) {
            return PAUSE;
        }

        boolean playWord = compact.equals("재생") || compact.equals("재생해")
                || compact.equals("재생해줘") || compact.equals("틀어")
                || compact.equals("틀어줘") || compact.equals("play")
                || compact.equals("resume") || compact.equals("再生")
                || compact.equals("播放") || compact.equals("reproduce")
                || compact.equals("joue");
        if (playWord || (media && (directive || compact.endsWith("재생")
                || compact.endsWith("play"))
                && containsAny(compact, "재생", "틀어", "play", "resume",
                        "再生", "播放", "reproduce"))) {
            return PLAY;
        }
        if (media && directive && (compact.contains("켜줘")
                || compact.contains("켜주세요"))) {
            return PLAY;
        }
        return NONE;
    }


    /**
     * 6.8 최우선 일시정지 키워드 판정.
     * "일시정지"가 문장 어디에 있어도 짧은 지시면 인정하고, 흔한 오인식
     * (일시 정지/일시정지해/멈춰/정지/스톱/pause/stop 등)도 잡는다.
     * 단, "일시정지라고 말했어" 같은 인용·언급은 명령이 아니다.
     */
    public static boolean isPausePriority(String text) {
        if (text == null) return false;
        String t = text.trim().toLowerCase(Locale.ROOT);
        String compact = t.replaceAll("[\\s\\p{Punct}]+", "");
        if (compact.isEmpty() || compact.length() > 48) return false;
        if (containsAny(t, "라고 말", "라고 했", "라고 해", "대사", "자막",
                "영상에서 말", "단어가 나왔", "he said", "she said",
                "the video says", "the word pause")) {
            return false;
        }
        if (parse(text) == PAUSE) return true;
        // 일시정지 계열 단어가 들어간 짧은 지시 (예: "일시정지 좀 해줘",
        // "유튜브 일시정지", "영상 좀 멈춰봐")
        boolean pauseCore = containsAny(compact, "일시정지", "일시중지",
                "멈춰줘", "멈춰봐", "멈추어", "정지해", "스톱",
                "pause", "一時停止", "止めて", "暂停", "pausa",
                "arrête", "duraklat", "tạm dừng", "หยุดชั่วคราว");
        if (!pauseCore) return false;
        boolean directive = containsAny(compact, "해줘", "해주세요", "해라",
                "좀", "봐", "주세요", "부탁", "please", "して", "ください", "请");
        boolean media = containsAny(t, "음악", "노래", "유튜브", "영상",
                "비디오", "music", "song", "youtube", "video", "曲", "音楽",
                "動画", "视频");
        return directive || (media && compact.length() <= 20)
                || compact.length() <= 12;
    }

    private static boolean containsAny(String text, String... words) {
        for (String word : words) {
            if (text.contains(word)) return true;
        }
        return false;
    }

    public static void send(Context c, int cmd) {
        int code;
        switch (cmd) {
            case PLAY: code = KeyEvent.KEYCODE_MEDIA_PLAY; break;
            case PAUSE: code = KeyEvent.KEYCODE_MEDIA_PAUSE; break;
            case NEXT: code = KeyEvent.KEYCODE_MEDIA_NEXT; break;
            case PREV: code = KeyEvent.KEYCODE_MEDIA_PREVIOUS; break;
            case STOP: code = KeyEvent.KEYCODE_MEDIA_STOP; break;
            default: return;
        }
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }
}
