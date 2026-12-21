package com.kaivoice.app;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;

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
        int[] sources = {MediaRecorder.AudioSource.MIC,
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.DEFAULT};
        Result best = null;
        for (int source : sources) {
            Result r = recordOnce(seconds, stop, source);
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
    private static Result recordOnce(int seconds, AtomicBoolean stop, int source) {
        Result result = new Result();
        int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) return result;
        AudioRecord rec = null;
        AcousticEchoCanceler aec = null;
        AutomaticGainControl agc = null;
        try {
            rec = new AudioRecord(source, SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(minBuf, SAMPLE_RATE));
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) return result;
            // 에코 제거와 자동 음량 조절만 켠다.
            // 잡음 제거(NoiseSuppressor)는 목소리까지 눌러버릴 수 있어 켜지 않는다.
            try {
                if (AcousticEchoCanceler.isAvailable()) {
                    aec = AcousticEchoCanceler.create(rec.getAudioSessionId());
                    if (aec != null) aec.setEnabled(true);
                }
                if (AutomaticGainControl.isAvailable()) {
                    agc = AutomaticGainControl.create(rec.getAudioSessionId());
                    if (agc != null) agc.setEnabled(true);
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
            analyze(all, read, result);
            return result;
        } catch (Exception e) {
            return result;
        } finally {
            lastLevel = 0f;
            try { if (aec != null) aec.release(); } catch (Exception ignored) { }
            try { if (agc != null) agc.release(); } catch (Exception ignored) { }
            try { if (rec != null) rec.release(); } catch (Exception ignored) { }
        }
    }

    /** 프레임마다 음높이를 재고 중앙값을 낸다. 실패 이유도 함께 채운다. */
    static void analyze(short[] samples, int length, Result result) {
        int frame = 2048; // 128ms: 낮은 남자 목소리(60Hz)도 한 주기가 들어감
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
            // 정규화된 주기성: 목소리면 0.35 이상이 보통 (예전 식은 사실상 불가능했음)
            if (bestLag > 0 && best > 0.35 * rms * rms) {
                // 옥타브 오류 방지: 최대값의 97% 이상인 가장 작은 lag를 고른다
                int chosen = bestLag;
                for (int lag = minLag; lag < bestLag; lag++) {
                    if (corr[lag] >= 0.97 * best) { chosen = lag; break; }
                }
                pitches.add((float) SAMPLE_RATE / chosen);
            }
        }
        result.maxRms = maxRms;
        result.loudFrames = loud;
        result.validFrames = pitches.size();
        if (pitches.size() >= 2) {
            Collections.sort(pitches);
            result.pitch = pitches.get(pitches.size() / 2);
            result.error = OK;
        } else if (loud == 0 || maxRms < 0.003f) {
            result.error = TOO_QUIET;
        } else {
            result.error = NO_PITCH;
        }
    }

    /** 음높이 차이가 4반음(약 26%) 이내면 같은 목소리로 본다. */
    public static boolean matches(float enrolled, float heard) {
        if (enrolled <= 0 || heard <= 0) return false;
        double semitones = Math.abs(12.0 * Math.log(heard / enrolled) / Math.log(2.0));
        return semitones <= 4.0;
    }

    /** 두 음높이의 차이(반음). 확인 테스트 결과 표시에 쓴다. */
    public static double semitoneDiff(float a, float b) {
        if (a <= 0 || b <= 0) return -1;
        return Math.abs(12.0 * Math.log(b / a) / Math.log(2.0));
    }
}
