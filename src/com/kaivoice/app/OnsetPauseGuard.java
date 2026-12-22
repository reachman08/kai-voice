package com.kaivoice.app;

/**
 * 9.1: 영상 소리 자체에 반응해 재생 직후 일시정지하던 문제 방지.
 *
 * 진단 로그(2026-12-22): "영상 재생" 뒤 1~2초 만에 근접 음성
 * onset으로 일시정지됐고, 그 소리의 음높이는 150~158Hz로 등록
 * 음높이 114Hz와 4.7~5.7반음 차이였다. 전사는 비어 있었고
 * 자동 재개도 하지 않아 영상이 멈춘 채 남았다.
 *
 * 원칙:
 * - 큰 소리(onset/근접 음량)만으로는 절대 일시정지하지 않는다.
 *   주인 음높이와 맞는 증거가 있을 때만 onset 일시정지를 허용한다.
 * - 명시 재생 직후 일정 시간은 영상 소리 onset을 무시한다.
 * - 빈 전사/명령 없음으로 끝나면, 듣기 위해 멈췄던 영상은
 *   원래 재생 중이었을 때 자동으로 다시 재생한다.
 */
public final class OnsetPauseGuard {
    /** 명시 재생 뒤 영상 소리 onset을 무시하는 시간 */
    public static final long PLAY_GRACE_MS = 6000;
    /** 주인 음높이로 인정하는 최대 차이(반음). 영상 소리 4.7~5.7은 제외 */
    public static final double PITCH_MATCH_SEMITONES = 3.5;
    /** 프레임이 적어도 인정하는 더 가까운 차이(반음) */
    public static final double PITCH_CLOSE_SEMITONES = 2.5;
    /** 이보다 다르면 다른 목소리/영상 소리로 본다(반음) */
    public static final double PITCH_MISMATCH_SEMITONES = 4.0;
    /** 영상 볼륨이 높으면 내릴 목표 미디어 볼륨(%) */
    public static final int TARGET_VOLUME_PERCENT = 40;
    /** 이 이상이면 영상 볼륨이 높다고 본다(%) */
    public static final int HIGH_VOLUME_PERCENT = 70;
    /** 마이크에 이만큼 크게 잡히면 영상 소리가 높다고 본다(RMS) */
    public static final float LOUD_VIDEO_RMS = 0.20f;

    private OnsetPauseGuard() {}

    /** 현재 볼륨(%)이 높아서 40%로 내려야 하는지 */
    public static boolean shouldLowerVolume(int currentPercent) {
        return currentPercent >= HIGH_VOLUME_PERCENT;
    }

    /** 마이크에 잡힌 영상 소리가 높아서 볼륨을 내려야 하는지 */
    public static boolean isLoudVideoSound(boolean mediaPlaying,
                                           float maxRms,
                                           boolean pitchMismatch) {
        return mediaPlaying && pitchMismatch && maxRms >= LOUD_VIDEO_RMS;
    }

    /** 최대 단계 기준 40%에 해당하는 볼륨 단계 */
    public static int volumeStepForPercent(int maxStep, int percent) {
        if (maxStep <= 0) return 0;
        int step = Math.round(maxStep * percent / 100f);
        return Math.max(0, Math.min(maxStep, step));
    }

    /**
     * 등록 음높이와 맞는 증거인지. matchedFrames는 6반음 이내
     * 프레임 수라 영상 소리도 많이 잡히므로, 중앙 음높이 차이가
     * 기준 안에 들어올 때만 인정한다.
     */
    public static boolean pitchMatches(float enrolledPitch, float pitch,
                                       int matchedFrames) {
        if (enrolledPitch <= 0 || pitch <= 0) return false;
        double diff = VoicePrint.semitoneDiff(enrolledPitch, pitch);
        return (diff <= PITCH_MATCH_SEMITONES && matchedFrames >= 2)
                || (diff <= PITCH_CLOSE_SEMITONES && matchedFrames >= 1);
    }

    /** 등록 음높이와 확실히 다른 소리인지 (영상 대사 등) */
    public static boolean pitchMismatch(float enrolledPitch, float pitch) {
        if (enrolledPitch <= 0 || pitch <= 0) return false;
        return VoicePrint.semitoneDiff(enrolledPitch, pitch)
                > PITCH_MISMATCH_SEMITONES;
    }

    /**
     * onset에서 미디어를 일시정지해도 되는지.
     * 음높이 증거가 없거나, 명시 재생 직후 유예 시간 안이면 금지.
     * msSinceExplicitPlay가 음수면 최근 명시 재생이 없는 것이다.
     */
    public static boolean shouldPauseOnOnset(float enrolledPitch, float pitch,
                                             int matchedFrames,
                                             long msSinceExplicitPlay) {
        if (msSinceExplicitPlay >= 0
                && msSinceExplicitPlay < PLAY_GRACE_MS) {
            return false;
        }
        return pitchMatches(enrolledPitch, pitch, matchedFrames);
    }

    /** 재생 직후 유예가 아직 남아 있는지 */
    public static boolean inPlayGrace(long msSinceExplicitPlay) {
        return msSinceExplicitPlay >= 0
                && msSinceExplicitPlay < PLAY_GRACE_MS;
    }

    /** 유예가 끝날 때까지 남은 시간(ms). 유예가 없으면 0. */
    public static long playGraceRemainingMs(long msSinceExplicitPlay) {
        if (!inPlayGrace(msSinceExplicitPlay)) return 0;
        return PLAY_GRACE_MS - msSinceExplicitPlay;
    }

    /**
     * 듣기 종료 이유가 "명령 없음"이라 원래 재생 중이던 영상을
     * 자동으로 다시 재생해야 하는지. 명시 일시정지/앱 이동/스크롤
     * 같은 실제 명령 뒤에는 재개하지 않는다.
     */
    public static boolean shouldAutoResume(String reason, boolean wasPlaying,
                                           boolean youtubeHoldActive) {
        if (!wasPlaying || youtubeHoldActive || reason == null) return false;
        switch (reason) {
            case "noCommand":           // 빈 전사
            case "weakOwnerEvidence":   // 주인 증거 약함 = 명령 아님
            case "noSpeech":
            case "recognizerEmpty":
            case "pauseProbeNotPause":  // 일시정지 확인했지만 명령 아님
            case "transcribeError":
            case "transcribeQuota":
                return true;
            default:
                return false;
        }
    }
}
