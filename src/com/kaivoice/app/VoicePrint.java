package com.kaivoice.app;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 간단한 목소리 특징(기본 음높이 pitch) 측정.
 *
 * 안드로이드 SpeechRecognizer는 원본 소리를 앱에 주지 않으므로,
 * 명령 음성 자체를 직접 비교할 수는 없다. 그래서 이 클래스는
 * AudioRecord로 짧게 직접 녹음해 음높이를 재는 "목소리 확인 관문"과
 * 등록(enroll)에만 쓴다. 전문 화자 인식이 아니라 음높이 비교이므로
 * 비슷한 음높이의 다른 사람 목소리는 통과할 수 있다.
 *
 * 4.4 수정: 예전 판정식(best > 1.2 * rms^2)은 자기상관의 최대값이
 * 대략 rms^2라서 거의 통과할 수 없었다. 정규화된 주기성
 * (best / rms^2 > 0.35)으로 바꾸고, 음량 기준도 낮췄다.
 */
public class VoicePrint {

    private static final int SAMPLE_RATE = 16000;

    public static final int OK = 0;
    public static final int TOO_QUIET = 1;   // 소리가 너무 작음
    public static final int NO_PITCH = 2;    // 소리는 들렸지만 목소리 음높이를 못 찾음
    public static final int MIC_ERROR = 3;   // 마이크를 열지 못함

    /** 녹음 결과: 음높이뿐 아니라 실패 이유를 알려줄 수 있는 정보 포함 */
    public static class Result {
        public float pitch = -1f;      // Hz, 실패하면 -1
        public float maxRms = 0f;      // 녹음 중 가장 큰 음량 (0~1)
        public int validFrames = 0;    // 목소리로 판정된 프레임 수
        public int loudFrames = 0;     // 소리가 들린 프레임 수
        public float bestPeriodicity = 0f; // 가장 목소리다웠던 프레임의 주기성
        public int matchedFrames = 0;  // 등록 음높이와 가까운 프레임 수
        public int source = -1;        // 사용한 마이크 소스
        public boolean noiseSuppressor = false;
        public boolean echoCanceler = false;
        public boolean gainControl = false;
        public int error = MIC_ERROR;
    }

    /** 녹음 중 실시간 음량 (화면에 막대로 보여주기용) */
    public static volatile float lastLevel = 0f;

    /**
     * seconds 동안 녹음해 목소리 기본 음높이를 잰다.
     * 마이크 소스는 MIC를 먼저 쓰고(VOICE_RECOGNITION은 기기마다
     * 소리가 작게 들어오는 경우가 있음), 실패하면 다른 소스로 재시도한다.
     */
    public static Result record(int seconds, AtomicBoolean stop) {
        return record(seconds, stop, -1f);
    }

    /**
     * 등록 음높이를 알고 있으면, 시끄러운 환경에서도 그 음높이와 가까운
     * 프레임만 골라 판정한다. 가까운 입소리는 주변 소리보다 크고 주기성이
     * 강하므로, 근접 음성을 우선하는 효과가 있다.
     */
    public static Result record(int seconds, AtomicBoolean stop, float targetPitch) {
        // VOICE_COMMUNICATION은 통화용 잡음 억제/에코 제거가 걸린 소스라
        // 시끄러운 곳에서 가까운 목소리를 살리는 데 유리하다.
        // 기기마다 음량이 작을 수 있어 실패하면 MIC 등으로 재시도한다.
        int[] sources = {MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                MediaRecorder.AudioSource.MIC,
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.DEFAULT};
        Result best = null;
        for (int source : sources) {
            Result r = recordOnce(seconds, stop, source, targetPitch);
            if (r.error == OK) return r;
            // 소리라도 들린 결과를 우선 보관 (실패 이유를 정확히 알리기 위해)
            if (best == null || r.maxRms > best.maxRms) best = r;
            if (stop != null && stop.get()) break;
            // 마이크 자체가 안 열린 경우에만 다음 소스로 바로 재시도.
            // 조용했던 경우는 사용자가 다시 말해야 하므로 여기서 끝낸다.
            if (r.error != MIC_ERROR) break;
        }
        return best != null ? best : new Result();
    }

    /** 예전 코드 호환용: 음높이만 돌려준다. */
    public static float recordPitch(int seconds, AtomicBoolean stop) {
        return record(seconds, stop).pitch;
    }

    @SuppressLint("MissingPermission")
    private static Result recordOnce(int seconds, AtomicBoolean stop, int source,
                                     float targetPitch) {
        Result result = new Result();
        result.source = source;
        int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) return result;
        AudioRecord rec = null;
        AcousticEchoCanceler aec = null;
        AutomaticGainControl agc = null;
        NoiseSuppressor ns = null;
        try {
            rec = new AudioRecord(source, SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(minBuf, SAMPLE_RATE));
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) return result;
            // 시끄러운 환경 대응: 잡음 억제 + 에코 제거 + 자동 음량 조절을
            // 지원되는 기기에서 모두 켠다. SpeechRecognizer에는 원본 소리가
            // 오지 않아 이 효과를 직접 걸 수 없고, 직접 녹음하는 목소리
            // 확인/등록 경로에만 적용된다.
            try {
                if (NoiseSuppressor.isAvailable()) {
                    ns = NoiseSuppressor.create(rec.getAudioSessionId());
                    if (ns != null) {
                        ns.setEnabled(true);
                        result.noiseSuppressor = ns.getEnabled();
                    }
                }
                if (AcousticEchoCanceler.isAvailable()) {
                    aec = AcousticEchoCanceler.create(rec.getAudioSessionId());
                    if (aec != null) {
                        aec.setEnabled(true);
                        result.echoCanceler = aec.getEnabled();
                    }
                }
                if (AutomaticGainControl.isAvailable()) {
                    agc = AutomaticGainControl.create(rec.getAudioSessionId());
                    if (agc != null) {
                        agc.setEnabled(true);
                        result.gainControl = agc.getEnabled();
                    }
                }
            } catch (Exception ignored) { }

            rec.startRecording();
            if (rec.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) return result;
            int total = SAMPLE_RATE * seconds;
            short[] all = new short[total];
            int read = 0;
            short[] chunk = new short[1024];
            while (read < total && (stop == null || !stop.get())) {
                int n = rec.read(chunk, 0, Math.min(chunk.length, total - read));
                if (n <= 0) break;
                System.arraycopy(chunk, 0, all, read, n);
                read += n;
                double energy = 0;
                for (int i = 0; i < n; i++) {
                    double v = chunk[i] / 32768.0;
                    energy += v * v;
                }
                lastLevel = (float) Math.sqrt(energy / Math.max(1, n));
            }
            rec.stop();
            lastLevel = 0f;
            if (read < SAMPLE_RATE / 2) return result; // 0.5초도 못 녹음 = 마이크 문제
            analyze(all, read, result, targetPitch);
            return result;
        } catch (Exception e) {
            return result;
        } finally {
            lastLevel = 0f;
            try { if (ns != null) ns.release(); } catch (Exception ignored) { }
            try { if (aec != null) aec.release(); } catch (Exception ignored) { }
            try { if (agc != null) agc.release(); } catch (Exception ignored) { }
            try { if (rec != null) rec.release(); } catch (Exception ignored) { }
        }
    }

    /** 프레임마다 음높이를 재고 중앙값을 낸다. 실패 이유도 함께 채운다. */
    static void analyze(short[] samples, int length, Result result) {
        analyze(samples, length, result, -1f);
    }

    static void analyze(short[] samples, int length, Result result, float targetPitch) {
        int frame = 2048; // 128ms: 낮은 남자 목소리(60Hz)도 한 주기가 들어감
        // 7.6: 프리롤이 아직 짧을 때(예: 1920샘플) 프레임 하나도 안 차는데
        // frames 계산이 1이 돼 배열 밖을 읽던 예외 수정. 짧으면 음높이
        // 판정을 건너뛰고 조용히 돌아간다 (녹음 자체는 계속된다).
        if (samples == null || length < frame) {
            result.maxRms = 0f;
            result.loudFrames = 0;
            result.validFrames = 0;
            result.matchedFrames = 0;
            result.bestPeriodicity = 0f;
            result.error = TOO_QUIET;
            return;
        }
        if (length > samples.length) length = samples.length;
        // 1차: 프레임별 음량을 먼저 재서, 이 녹음 안에서의 상대 기준으로 판정한다.
        // 폰마다 마이크 음량이 달라서 고정 임계값만 쓰면 정상 목소리도
        // "너무 조용하다"고 거부하는 일이 생긴다.
        int frames = Math.max(0, (length - frame) / (frame / 2) + 1);
        double[] frameRms = new double[frames];
        double[] frameMean = new double[frames];
        float maxRms = 0f;
        for (int f = 0; f < frames; f++) {
            int start = f * (frame / 2);
            double mean = 0;
            for (int i = 0; i < frame; i++) mean += samples[start + i] / 32768.0;
            mean /= frame;
            double energy = 0;
            for (int i = 0; i < frame; i++) {
                double v = samples[start + i] / 32768.0 - mean;
                energy += v * v;
            }
            frameMean[f] = mean;
            frameRms[f] = Math.sqrt(energy / frame);
            if (frameRms[f] > maxRms) maxRms = (float) frameRms[f];
        }
        // 상대 기준: 가장 큰 소리의 15% 이상인 프레임을 "소리 들림"으로 본다.
        // 절대 하한은 아주 낮게(0.002) 잡아 조용한 목소리도 통과시킨다.
        double loudThreshold = Math.max(0.002, 0.15 * maxRms);
        List<Float> pitches = new ArrayList<>();
        List<Float> targetPitches = new ArrayList<>();
        float bestPeriodicity = 0f;
        int loud = 0;
        for (int f = 0; f < frames; f++) {
            int start = f * (frame / 2);
            double mean = frameMean[f];
            double rms = frameRms[f];
            if (rms < loudThreshold) continue;
            loud++;

            // 자기상관: lag 40~266 (400Hz~60Hz)
            int minLag = SAMPLE_RATE / 400;
            int maxLag = SAMPLE_RATE / 60;
            double[] corr = new double[maxLag + 1];
            double best = 0;
            int bestLag = -1;
            for (int lag = minLag; lag <= maxLag; lag++) {
                double sum = 0;
                for (int i = 0; i + lag < frame; i++) {
                    sum += (samples[start + i] / 32768.0 - mean)
                            * (samples[start + i + lag] / 32768.0 - mean);
                }
                corr[lag] = sum / (frame - lag);
                if (corr[lag] > best) { best = corr[lag]; bestLag = lag; }
            }
            double periodicity = rms > 0 ? best / (rms * rms) : 0;
            if (periodicity > bestPeriodicity) bestPeriodicity = (float) periodicity;
            // 정규화된 주기성: 조용하면 0.35 이상이 보통이지만, 시끄러운
            // 환경에서는 목소리가 잡음에 섞여 낮아지므로 0.25까지 인정한다.
            if (bestLag > 0 && periodicity > 0.25) {
                // 옥타브 오류 방지: 최대값의 97% 이상인 가장 작은 lag를 고른다
                int chosen = bestLag;
                for (int lag = minLag; lag < bestLag; lag++) {
                    if (corr[lag] >= 0.97 * best) { chosen = lag; break; }
                }
                float pitch = (float) SAMPLE_RATE / chosen;
                pitches.add(pitch);
                // 등록 음높이와 6반음 이내인 프레임은 내 목소리 후보로 따로 모은다.
                if (targetPitch > 0 && semitoneDiff(targetPitch, pitch) <= 6.0) {
                    targetPitches.add(pitch);
                }
            }
        }
        result.maxRms = maxRms;
        result.loudFrames = loud;
        result.validFrames = pitches.size();
        result.bestPeriodicity = bestPeriodicity;
        result.matchedFrames = targetPitches.size();
        // 시끄러운 곳에서는 전체 중앙값이 주변 목소리/잡음에 끌릴 수 있다.
        // 등록 음높이와 가까운 프레임이 2개 이상이면 그쪽 중앙값을 쓴다.
        List<Float> chosenPitches = targetPitches.size() >= 2 ? targetPitches : pitches;
        if (chosenPitches.size() >= 2) {
            Collections.sort(chosenPitches);
            result.pitch = chosenPitches.get(chosenPitches.size() / 2);
            result.error = OK;
        } else if (loud == 0 || maxRms < 0.003f) {
            result.error = TOO_QUIET;
        } else {
            result.error = NO_PITCH;
        }
    }

    /**
     * 음높이 차이가 5반음(약 33%) 이내면 같은 목소리로 본다.
     * 시끄러운 환경에서는 음높이 추정이 흔들리므로 예전 4반음보다 조금 넓게 본다.
     */
    public static boolean matches(float enrolled, float heard) {
        if (enrolled <= 0 || heard <= 0) return false;
        double semitones = Math.abs(12.0 * Math.log(heard / enrolled) / Math.log(2.0));
        return semitones <= 5.0;
    }

    /** 두 음높이의 차이(반음). 확인 테스트 결과 표시에 쓴다. */
    public static double semitoneDiff(float a, float b) {
        if (a <= 0 || b <= 0) return -1;
        return Math.abs(12.0 * Math.log(b / a) / Math.log(2.0));
    }
}
