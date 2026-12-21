package com.kaivoice.app;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;

import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 6.0 핵심 교체: SpeechRecognizer 대신 AudioRecord로 직접 녹음한다.
 *
 * SpeechRecognizer가 사용자 목소리를 전혀 인식하지 못하는 문제가 반복돼서,
 * 마이크 소리를 앱이 직접 받아 음량(RMS) 기반 VAD로 말 시작/끝을 잡고,
 * WAV로 만들어 Gemini 오디오 전사에 보낸다. 인식기 자체 삐 소리도 없고,
 * 마이크 음량이 실제로 들어오는지 앱이 직접 확인할 수 있다.
 *
 * 흐름: 듣기 시작 -> 말 시작 대기(프리롤 0.4초 보관) -> 말하는 동안 녹음
 *      -> 침묵 1.2초면 종료(최대 15초) -> WAV 반환.
 * 말이 없으면 NO_SPEECH를 돌려줘서 API를 부르지 않는다(조용한 대기 유지).
 */
public class GeminiRecorder {

    public static final int SAMPLE_RATE = 16000;

    public static final int OK = 0;          // 말소리를 녹음함 (wav 있음)
    public static final int NO_SPEECH = 1;   // 대기 시간 동안 말소리 없음
    public static final int MIC_ERROR = 2;   // 마이크를 열지 못함/소리가 전혀 안 들어옴
    public static final int STOPPED = 3;     // 사용자가 멈춤

    /** 녹음 중 실시간 음량 콜백 (이퀄라이저용, 0~1 정규화 + 원본 RMS) */
    public interface LevelListener {
        void onLevel(float level01, float rms);
    }

    public static class Result {
        public int error = MIC_ERROR;
        public byte[] wav;              // OK일 때만
        public long durationMs = 0;     // WAV 전체 길이
        public long speechMs = 0;       // 말소리로 판정된 구간 길이
        public float maxRms = 0f;       // 가장 큰 프레임 음량 (0~1)
        public float noiseFloor = 0f;   // 추정 주변 소음 수준
        public float pitch = -1f;       // 목소리 확인용 음높이 (못 재면 -1)
        public int source = -1;         // 사용한 마이크 소스
        public boolean noiseSuppressor = false;
        public boolean echoCanceler = false;
        public boolean gainControl = false;
        public float baselineRms = 0f;  // 6.2: 말 시작 직전 배경(영상) 소리 수준
        public float onsetRms = 0f;     // 6.2: 말 시작으로 잡은 프레임 음량
    }

    /**
     * 한 번의 발화를 녹음한다. 블로킹 호출이므로 백그라운드 스레드에서 부른다.
     *
     * @param stop           true가 되면 즉시 중단 (팝업 끄기/종료)
     * @param waitSpeechMs   말 시작을 기다리는 최대 시간. 지나면 NO_SPEECH.
     * @param maxRecordMs    말 시작 후 최대 녹음 시간
     * @param silenceEndMs   이만큼 침묵이 이어지면 발화 종료로 본다
     * @param targetPitch    등록 음높이(목소리 확인용, 없으면 -1)
     * @param listener       실시간 음량 콜백 (없으면 null)
     */
    public static Result recordUtterance(AtomicBoolean stop, long waitSpeechMs,
                                         long maxRecordMs, long silenceEndMs,
                                         float targetPitch, LevelListener listener) {
        return recordUtterance(stop, waitSpeechMs, maxRecordMs, silenceEndMs,
                targetPitch, listener, null);
    }

    /**
     * @param onSpeechOnset 근접 음성으로 말 시작을 잡는 순간 호출 (6.2).
     *                      호출 쪽에서 오디오 포커스를 잡아 영상 소리를
     *                      덕킹/일시정지 수준으로 낮추는 데 쓴다.
     */
    public static Result recordUtterance(AtomicBoolean stop, long waitSpeechMs,
                                         long maxRecordMs, long silenceEndMs,
                                         float targetPitch, LevelListener listener,
                                         Runnable onSpeechOnset) {
        // VOICE_COMMUNICATION은 통화용 잡음 억제/에코 제거가 걸린 소스라
        // 가까운 목소리를 살리는 데 유리하다. 기기마다 음량이 작을 수 있어
        // 마이크 자체가 안 열리면 다음 소스로 재시도한다.
        int[] sources = {MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                MediaRecorder.AudioSource.MIC,
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.DEFAULT};
        Result best = null;
        for (int source : sources) {
            Result r = recordOnce(stop, waitSpeechMs, maxRecordMs, silenceEndMs,
                    targetPitch, listener, source, onSpeechOnset);
            if (r.error == OK || r.error == NO_SPEECH || r.error == STOPPED) return r;
            if (best == null || r.maxRms > best.maxRms) best = r;
            if (stop != null && stop.get()) break;
            // 마이크를 못 연 경우에만 다른 소스로 재시도한다
        }
        return best != null ? best : new Result();
    }

    @SuppressLint("MissingPermission")
    private static Result recordOnce(AtomicBoolean stop, long waitSpeechMs,
                                     long maxRecordMs, long silenceEndMs,
                                     float targetPitch, LevelListener listener,
                                     int source, Runnable onSpeechOnset) {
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
            // 잡음 억제 + 에코 제거 + 자동 음량 조절 (지원 기기에서 모두 켬)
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
            if (rec.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                return result;
            }

            final int frameSamples = SAMPLE_RATE / 50;      // 20ms 프레임
            final long frameMs = 20;
            final int preRollFrames = 20;                   // 말 시작 전 0.4초 보관
            ArrayDeque<short[]> preRoll = new ArrayDeque<>();
            ByteArrayOutputStream pcm = new ByteArrayOutputStream();

            // 주변 소음 수준(노이즈 플로어)을 천천히 따라가며 적응한다.
            // 처음에는 아주 낮게 잡아 작은 목소리도 말 시작으로 인정한다.
            double noiseFloor = 0.004;
            // 6.2: 배경 소리(유튜브 영상 속 대화 등) 수준을 계속 따라가는 기준선.
            // 영상 대사는 이 기준선에 흡수돼 말 시작으로 잡히지 않고,
            // 폰 가까이에서 갑자기 커지는 사용자 목소리만 기준선을 확 넘어
            // 명령 시작으로 잡힌다.
            double baseline = 0.004;
            double onsetBaseline = 0;
            double onsetRms = 0;
            double maxRms = 0;
            boolean speechStarted = false;
            int speechFrames = 0;        // 말소리로 판정된 프레임 수
            int loudRun = 0;             // 연속으로 큰 소리가 난 프레임 수
            long waitedMs = 0;           // 말 시작 대기 시간
            long recordedMs = 0;         // 말 시작 후 녹음 시간
            long silenceMs = 0;          // 마지막 말소리 뒤 침묵 시간
            long totalReadMs = 0;
            boolean anySample = false;

            short[] frame = new short[frameSamples];
            while (true) {
                if (stop != null && stop.get()) {
                    result.error = STOPPED;
                    break;
                }
                int n = readFully(rec, frame);
                if (n <= 0) {
                    // 마이크에서 아무것도 안 읽힘 = 마이크 문제
                    result.error = anySample ? NO_SPEECH : MIC_ERROR;
                    break;
                }
                anySample = true;
                totalReadMs += frameMs;

                double rms = frameRms(frame, n);
                if (rms > maxRms) maxRms = rms;
                if (listener != null) {
                    // 이퀄라이저용: 작은 소리도 보이게 제곱근으로 펼친다
                    float level = (float) Math.min(1.0, Math.sqrt(rms) * 2.2);
                    listener.onLevel(level, (float) rms);
                }

                // 말소리 판정 (6.2): 배경 기준선보다 갑자기 확 커진 소리만
                // 명령 시작으로 본다. 영상 속 대화는 기준선에 흡수되고,
                // 근접 음성은 기준선을 넘어 잡힌다. 조용한 곳에서는 절대
                // 하한(0.007)만 넘어도 작은 목소리가 잡힌다.
                double threshold = Math.max(0.007, baseline * 1.8);
                boolean loud = rms > threshold || rms > 0.07;
                if (!speechStarted) {
                    // 말 시작 전에는 프리롤만 보관하고, 배경 수준을 학습한다.
                    // 후보로 큰 소리가 나는 동안에는 기준선을 얼려서,
                    // 사용자 목소리 시작을 배경으로 학습해 버리지 않는다.
                    preRoll.addLast(frame.clone());
                    while (preRoll.size() > preRollFrames) preRoll.removeFirst();
                    loudRun = loud ? loudRun + 1 : 0;
                    if (loudRun == 0) {
                        baseline = baseline * 0.97 + Math.min(rms, 0.12) * 0.03;
                        if (baseline < 0.002) baseline = 0.002;
                        if (baseline > 0.08) baseline = 0.08;
                        noiseFloor = baseline;
                    }
                    waitedMs += frameMs;
                    if (loudRun >= 3) {
                        // 말 시작: 프리롤부터 WAV에 넣어 첫 음절이 잘리지 않게.
                        // 이 순간 영상 소리를 낮추도록(덕킹) 호출 쪽에 알린다.
                        speechStarted = true;
                        onsetBaseline = baseline;
                        onsetRms = rms;
                        result.baselineRms = (float) onsetBaseline;
                        result.onsetRms = (float) onsetRms;
                        if (onSpeechOnset != null) {
                            try { onSpeechOnset.run(); } catch (Exception ignored) { }
                        }
                        for (short[] pre : preRoll) writePcm(pcm, pre, pre.length);
                        preRoll.clear();
                        speechFrames = loudRun;
                        silenceMs = 0;
                    } else if (waitedMs >= waitSpeechMs) {
                        result.error = maxRms <= 0.0005 ? MIC_ERROR : NO_SPEECH;
                        break;
                    }
                    continue;
                }

                // 말하는 중: 전부 녹음하고, 침묵이 길어지면 종료.
                // 시작 순간 영상 소리가 덕킹돼 배경이 낮아지므로, 종료 판정
                // 기준은 시작 기준보다 낮게 잡아 사용자 목소리가 이어지는
                // 동안 끊기지 않게 한다 (6.2).
                writePcm(pcm, frame, n);
                recordedMs += frameMs;
                boolean speaking = rms > Math.max(0.006, onsetBaseline * 0.55);
                if (speaking) {
                    speechFrames++;
                    silenceMs = 0;
                } else {
                    silenceMs += frameMs;
                    // 침묵 구간 소음으로 플로어를 살짝만 따라간다
                    noiseFloor = noiseFloor * 0.98 + rms * 0.02;
                }
                if (silenceMs >= silenceEndMs && speechFrames * frameMs >= 240) {
                    result.error = OK;
                    break;
                }
                if (recordedMs >= maxRecordMs) {
                    result.error = speechFrames * frameMs >= 240 ? OK : NO_SPEECH;
                    break;
                }
            }

            result.maxRms = (float) maxRms;
            result.noiseFloor = (float) noiseFloor;
            result.speechMs = speechFrames * frameMs;

            if (result.error == OK) {
                byte[] pcmBytes = pcm.toByteArray();
                // 끝부분 긴 침묵은 0.25초만 남기고 잘라 전송량을 줄인다
                int keepSilenceBytes = (int) (SAMPLE_RATE * 0.25) * 2;
                int trimBytes = (int) Math.max(0,
                        (silenceMs - 250) * SAMPLE_RATE / 1000) * 2;
                if (trimBytes > 0 && pcmBytes.length - trimBytes > keepSilenceBytes) {
                    byte[] trimmed = new byte[pcmBytes.length - trimBytes];
                    System.arraycopy(pcmBytes, 0, trimmed, 0, trimmed.length);
                    pcmBytes = trimmed;
                }
                result.durationMs = pcmBytes.length / 2 * 1000L / SAMPLE_RATE;
                result.wav = encodeWav(pcmBytes);
                // 목소리 확인용 음높이 (등록 음높이와 가까운 프레임 우선)
                try {
                    short[] samples = pcmToShorts(pcmBytes);
                    VoicePrint.Result vp = new VoicePrint.Result();
                    VoicePrint.analyze(samples, samples.length, vp, targetPitch);
                    result.pitch = vp.pitch;
                } catch (Exception ignored) { }
            }
            DiagLog.log("rec", "녹음 종료 error=" + result.error
                    + " durationMs=" + result.durationMs
                    + " speechMs=" + result.speechMs
                    + " maxRms=" + String.format(java.util.Locale.US, "%.4f", result.maxRms)
                    + " noiseFloor=" + String.format(java.util.Locale.US, "%.4f", result.noiseFloor)
                    + " baseline=" + String.format(java.util.Locale.US, "%.4f", result.baselineRms)
                    + " onsetRms=" + String.format(java.util.Locale.US, "%.4f", result.onsetRms)
                    + " source=" + source
                    + " ns=" + result.noiseSuppressor
                    + " aec=" + result.echoCanceler
                    + " agc=" + result.gainControl
                    + " totalReadMs=" + totalReadMs);
            return result;
        } catch (Exception e) {
            DiagLog.log("rec", "녹음 예외 source=" + source + " " + e);
            result.error = MIC_ERROR;
            return result;
        } finally {
            try { if (rec != null) rec.stop(); } catch (Exception ignored) { }
            try { if (ns != null) ns.release(); } catch (Exception ignored) { }
            try { if (aec != null) aec.release(); } catch (Exception ignored) { }
            try { if (agc != null) agc.release(); } catch (Exception ignored) { }
            try { if (rec != null) rec.release(); } catch (Exception ignored) { }
        }
    }

    /** 프레임 하나를 꽉 채워 읽는다. 중단/오류면 읽은 만큼만 반환. */
    private static int readFully(AudioRecord rec, short[] frame) {
        int read = 0;
        while (read < frame.length) {
            int n = rec.read(frame, read, frame.length - read);
            if (n <= 0) return read;
            read += n;
        }
        return read;
    }

    private static double frameRms(short[] frame, int n) {
        double mean = 0;
        for (int i = 0; i < n; i++) mean += frame[i] / 32768.0;
        mean /= Math.max(1, n);
        double energy = 0;
        for (int i = 0; i < n; i++) {
            double v = frame[i] / 32768.0 - mean;
            energy += v * v;
        }
        return Math.sqrt(energy / Math.max(1, n));
    }

    private static void writePcm(ByteArrayOutputStream out, short[] samples, int n) {
        for (int i = 0; i < n; i++) {
            out.write(samples[i] & 0xff);
            out.write((samples[i] >> 8) & 0xff);
        }
    }

    private static short[] pcmToShorts(byte[] pcm) {
        short[] samples = new short[pcm.length / 2];
        for (int i = 0; i < samples.length; i++) {
            samples[i] = (short) ((pcm[i * 2] & 0xff) | (pcm[i * 2 + 1] << 8));
        }
        return samples;
    }

    /** 16kHz 모노 16비트 PCM을 WAV 파일 바이트로 감싼다 */
    static byte[] encodeWav(byte[] pcm) {
        int byteRate = SAMPLE_RATE * 2;
        ByteArrayOutputStream out = new ByteArrayOutputStream(44 + pcm.length);
        writeAscii(out, "RIFF");
        writeIntLE(out, 36 + pcm.length);
        writeAscii(out, "WAVE");
        writeAscii(out, "fmt ");
        writeIntLE(out, 16);              // fmt 청크 크기
        writeShortLE(out, 1);             // PCM
        writeShortLE(out, 1);             // 모노
        writeIntLE(out, SAMPLE_RATE);
        writeIntLE(out, byteRate);
        writeShortLE(out, 2);             // 블록 정렬 (16비트 모노)
        writeShortLE(out, 16);            // 비트 수
        writeAscii(out, "data");
        writeIntLE(out, pcm.length);
        out.write(pcm, 0, pcm.length);
        return out.toByteArray();
    }

    private static void writeAscii(ByteArrayOutputStream out, String s) {
        for (int i = 0; i < s.length(); i++) out.write(s.charAt(i));
    }

    private static void writeIntLE(ByteArrayOutputStream out, int v) {
        out.write(v & 0xff);
        out.write((v >> 8) & 0xff);
        out.write((v >> 16) & 0xff);
        out.write((v >> 24) & 0xff);
    }

    private static void writeShortLE(ByteArrayOutputStream out, int v) {
        out.write(v & 0xff);
        out.write((v >> 8) & 0xff);
    }
}
