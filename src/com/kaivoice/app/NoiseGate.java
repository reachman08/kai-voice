package com.kaivoice.app;

import java.util.List;

/**
 * 10.0 NoahVoice 방식 소음 게이트.
 * 적응형 소음 바닥 배수, 평평한 소음(팬/모터), 짧은 클릭 판정.
 * 순수 로직이라 단위 테스트로 검증한다.
 */
public class NoiseGate {
    public static final int PASS = 0;
    public static final int FLAT_HUM = 1;
    public static final int TRANSIENT_CLICK = 2;
    public static final int TOO_SHORT = 3;

    /** 미디어 재생 중에는 임계값을 더 높인다 (Noah: 2.2 / 1.65). */
    public static double onsetMultiplier(boolean mediaPlaying) {
        return mediaPlaying ? 2.2 : 1.65;
    }

    /** 미디어 재생 중 긴 발화 제한 (영상 대사 잘라내기). */
    public static long maxSpeechMs(boolean mediaPlaying, long normalMaxMs) {
        if (!mediaPlaying) return normalMaxMs;
        return Math.min(normalMaxMs, 3500L);
    }

    /**
     * 발화 구간 프레임 RMS 목록으로 게이트 판정.
     * crest = max/mean. 평평한 소음은 crest가 낮고 길다.
     * 짧은 클릭은 활성 프레임이 2개 이하(약 60ms 이하)다.
     */
    public static int evaluate(List<Double> frameRms, double activeThreshold) {
        if (frameRms == null || frameRms.isEmpty()) return TOO_SHORT;
        int active = 0;
        double max = 0, sum = 0;
        for (double v : frameRms) {
            if (v > activeThreshold) active++;
            if (v > max) max = v;
            sum += v;
        }
        if (active <= 2) return TRANSIENT_CLICK;
        double mean = sum / frameRms.size();
        double crest = mean > 0 ? max / mean : 0;
        // 0.6초 이상 이어지는데 음량 변화가 거의 없으면 팬/모터 소음
        if (frameRms.size() >= 30 && crest < 1.35) return FLAT_HUM;
        return PASS;
    }

    public static String name(int code) {
        switch (code) {
            case FLAT_HUM: return "flatHum";
            case TRANSIENT_CLICK: return "transientClick";
            case TOO_SHORT: return "tooShort";
            default: return "pass";
        }
    }
}
