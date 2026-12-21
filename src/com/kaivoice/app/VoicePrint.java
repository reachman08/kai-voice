package com.kaivoice.app;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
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
 */
public class VoicePrint {

    private static final int SAMPLE_RATE = 16000;

    /**
     * seconds 동안 녹음해 목소리 기본 음높이(Hz)의 중앙값을 돌려준다.
     * 목소리가 안 들리면 -1. stop이 true가 되면 중단한다.
     */
    @SuppressLint("MissingPermission")
    public static float recordPitch(int seconds, AtomicBoolean stop) {
        int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) return -1f;
        AudioRecord rec = null;
        AcousticEchoCanceler aec = null;
        NoiseSuppressor ns = null;
        try {
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(minBuf, SAMPLE_RATE));
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) return -1f;
            // 에코 제거/잡음 제거를 켤 수 있으면 켠다 (기기마다 다름)
            try {
                if (AcousticEchoCanceler.isAvailable()) {
                    aec = AcousticEchoCanceler.create(rec.getAudioSessionId());
                    if (aec != null) aec.setEnabled(true);
                }
                if (NoiseSuppressor.isAvailable()) {
                    ns = NoiseSuppressor.create(rec.getAudioSessionId());
                    if (ns != null) ns.setEnabled(true);
                }
            } catch (Exception ignored) { }

            rec.startRecording();
            int total = SAMPLE_RATE * seconds;
            short[] all = new short[total];
            int read = 0;
            short[] chunk = new short[1024];
            while (read < total && (stop == null || !stop.get())) {
                int n = rec.read(chunk, 0, Math.min(chunk.length, total - read));
                if (n <= 0) break;
                System.arraycopy(chunk, 0, all, read, n);
                read += n;
            }
            rec.stop();
            return medianPitch(all, read);
        } catch (Exception e) {
            return -1f;
        } finally {
            try { if (aec != null) aec.release(); } catch (Exception ignored) { }
            try { if (ns != null) ns.release(); } catch (Exception ignored) { }
            try { if (rec != null) rec.release(); } catch (Exception ignored) { }
        }
    }

    /** 64ms 프레임마다 자기상관으로 음높이를 재고 중앙값을 낸다. */
    static float medianPitch(short[] samples, int length) {
        int frame = 1024;
        List<Float> pitches = new ArrayList<>();
        for (int start = 0; start + frame <= length; start += frame / 2) {
            // 에너지가 너무 작으면(조용하면) 건너뜀
            double energy = 0;
            for (int i = 0; i < frame; i++) {
                double v = samples[start + i] / 32768.0;
                energy += v * v;
            }
            double rms = Math.sqrt(energy / frame);
            if (rms < 0.02) continue;

            // 자기상관: lag 40~320 (400Hz~50Hz)
            int minLag = SAMPLE_RATE / 400;
            int maxLag = SAMPLE_RATE / 50;
            double best = 0;
            int bestLag = -1;
            for (int lag = minLag; lag <= maxLag; lag++) {
                double sum = 0;
                for (int i = 0; i + lag < frame; i++) {
                    sum += (samples[start + i] / 32768.0) * (samples[start + i + lag] / 32768.0);
                }
                double norm = sum / (frame - lag);
                if (norm > best) { best = norm; bestLag = lag; }
            }
            // 주기성이 약하면 목소리가 아닐 가능성이 큼
            if (bestLag > 0 && best > 0.3 * rms * rms * 4) {
                pitches.add((float) SAMPLE_RATE / bestLag);
            }
        }
        if (pitches.size() < 3) return -1f;
        Collections.sort(pitches);
        return pitches.get(pitches.size() / 2);
    }

    /** 음높이 차이가 4반음(약 26%) 이내면 같은 목소리로 본다. */
    public static boolean matches(float enrolled, float heard) {
        if (enrolled <= 0 || heard <= 0) return false;
        double semitones = Math.abs(12.0 * Math.log(heard / enrolled) / Math.log(2.0));
        return semitones <= 4.0;
    }
}
