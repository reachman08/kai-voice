package com.kaivoice.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.MediaStore;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * KaiVoice 메인 화면 (음성 전용 기본 흐름).
 * 앱을 열면 자동으로 듣기 시작 -> 명령 실행 -> 다시 자동으로 듣기.
 * "종료/그만/stop" 등으로 멈추고, 위험 동작 확인도 음성(예/아니오)으로 한다.
 * 버튼과 글자 입력은 보조 수단이다.
 */
public class MainActivity extends Activity {

    private static final int NAVY = Color.parseColor("#1B2A6B");
    private static final int BLUE = Color.parseColor("#2563EB");
    private static final int BG = Color.parseColor("#F4F6FB");
    private static final int CARD = Color.WHITE;
    private static final int TEXT = Color.parseColor("#111827");
    private static final int SUB = Color.parseColor("#6B7280");
    private static final int GREEN = Color.parseColor("#059669");
    private static final int RED = Color.parseColor("#DC2626");
    private static final int MAX_STEPS = 20;
    private static final String[] RISKY = {"결제", "구매", "삭제", "전송", "보내기", "송금", "위험",
            "pay", "delete", "send", "buy", "purchase", "remove"};

    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean stopRequested = new AtomicBoolean(false);
    private final AtomicBoolean voiceMode = new AtomicBoolean(false);   // 자동 청취 켜짐
    private final AtomicBoolean listening = new AtomicBoolean(false);
    private volatile CountDownLatch confirmLatch;
    private volatile String riskyConfirmedGoal = "";
    private volatile Boolean confirmAnswer;
    private volatile AlertDialog confirmDialog;
    // 소리 구분 보호 (3.0)
    private final AtomicBoolean mediaPaused = new AtomicBoolean(false);
    private final AtomicBoolean ttsSpeaking = new AtomicBoolean(false);
    private final AtomicBoolean voiceGatePassed = new AtomicBoolean(false);
    private final AtomicBoolean gateRecording = new AtomicBoolean(false);
    private final AtomicBoolean gateStop = new AtomicBoolean(false);
    private volatile long lastOwnSoundAt = 0;
    private AudioManager audioManager;
    private TextView voiceStatusView;
    private Switch voiceSwitch;
    private final Runnable mediaPoll = new Runnable() {
        @Override public void run() {
            checkMediaGuard();
            ui.postDelayed(this, 1000);
        }
    };

    private boolean guardMedia() { return prefs.getBoolean("guard_media", true); }
    private boolean guardNoise() { return prefs.getBoolean("guard_noise", true); }
    private boolean noisyRescue() { return prefs.getBoolean("noisy_rescue", true); }
    private boolean guardConfirm() { return prefs.getBoolean("guard_confirm", false); }
    private boolean guardRisky() { return prefs.getBoolean("guard_risky", true); }
    private boolean ttsEnabled() { return prefs.getBoolean("tts_enabled", false); }
    private boolean floatingCircle() { return prefs.getBoolean("floating_circle", true); }
    private boolean guardVoice() { return prefs.getBoolean("guard_voice", false); }
    // 6.3 원칙: 내 목소리는 어떤 상황이든 집중하고 다른 소리는 무시한다.
    // 기본 켜짐이며, 영상·음악·주변 대화·시끄러운 곳에서도 같은 원칙을
    // VAD, 덕킹, 전사/교정 프롬프트에 일관되게 적용한다.
    private boolean ownVoiceOnly() { return prefs.getBoolean("own_voice_only", true); }
    /** 등록 음높이는 내 목소리만 듣기가 켜져 있으면 별도 스위치 없이 자동 적용 */
    private float activeTargetPitch() {
        return (ownVoiceOnly() || guardVoice()) ? enrolledPitch() : -1f;
    }
    private boolean screenOffListen() { return prefs.getBoolean("screen_off_listen", false); }
    private boolean mediaListen() { return prefs.getBoolean("media_listen", true); }
    private boolean asrCorrect() { return prefs.getBoolean("asr_correct", true); }
    // 6.0: 기본은 AudioRecord 직접 녹음 + Gemini 오디오 전사.
    // 끄면 예전 SpeechRecognizer 방식으로 듣는다(폴백).
    private boolean geminiAudio() { return prefs.getBoolean("gemini_audio", true); }
    private boolean asrLangDetect() {
        // 5.3: 언어를 직접 골랐으면 그 언어로 고정한다. 자동 감지는
        // "자동(폰 언어)"일 때만 동작해, 한국어를 영어로 오인하지 않게 한다.
        return !Lang.isExplicit(langTag())
                && prefs.getBoolean("asr_lang_detect", true);
    }
    // 4.9: 언어 자동 감지 결과와, 이 폰에서 감지가 안 될 때의 세션 내 폴백
    private volatile String detectedLangTag = "";
    private volatile boolean langDetectUnsupported = false;
    private TextView detectedLangView, recogInfoView;
    private TextView updateStatusView;
    private EditText repoInput;
    private float enrolledPitch() { return prefs.getFloat("voice_pitch", -1f); }

    private TextView statusView, logView, historyView, a11yStatusView, langView, overlayStatusView;
    private TextView partialView, micLevelView, langInfoView;   // 4.8 인식 표시
    private EqualizerView eqView;   // 메인 화면 이퀄라이저 (5.0 세그먼트)
    private EqualizerView headerEq; // 헤더 로고 이퀄라이저 (같은 상태로 움직임)
    private Button micButton, stopButton;
    private EditText keyInput, commandInput;
    private EditText groqKeyInput;
    private TextView groqKeyStatusView;
    private Button groqKeyTestButton, groqKeyDeleteButton;
    private final AtomicBoolean groqKeyTesting = new AtomicBoolean(false);
    // 5.2: API 키 저장 상태를 분명히 보여주는 표시와 버튼
    private TextView keyStatusView;
    private Button keyTestButton, keyDeleteButton;
    private final AtomicBoolean keyTesting = new AtomicBoolean(false);

    private SpeechRecognizer recognizer;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    // 4.5: 조용히 듣기. 연속 무음/오류 횟수, 재시작 예약 토큰, 화면 앞 여부
    private volatile int silentFails = 0;
    // 5.9: 사용자가 켠 상태(초록)에서는 쉽게 멈추지 않는다.
    // 말소리/작은 음량/부분 결과가 감지되면 무음 카운터를 즉시 초기화하고,
    // 정말 아무 소리도 없을 때만 10분 뒤 대기 상태로 바꾼다.
    private static final long QUIET_STOP_AFTER_MS = 10L * 60L * 1000L;
    private static final int QUIET_MAX_FAILS = 60;
    private static final float VOICE_RMS_THRESHOLD = -1.5f;
    private volatile long lastVoiceActivityAt = 0;
    private volatile long lastVoiceDiagAt = 0;
    private volatile float sessionMaxRms = -99f;
    private volatile int sessionRmsSamples = 0;
    private volatile boolean sessionSpeechBegan = false;
    private volatile boolean sessionPartialSeen = false;
    private volatile int noMicInputFails = 0;
    private volatile long lastMicWarningAt = 0;
    // 5.1: 한 번 멈추면 시작 버튼(또는 팝업 탭)을 누르기 전까지 그대로 멈춰 있다.
    // 화면 전환/다른 버튼/재청취 예약이 듣기를 자동으로 되살리지 않게 하는 고정 장치.
    private boolean listeningHalted() {
        return prefs.getBoolean("listening_halted", false);
    }
    private void setListeningHalted(boolean halted) {
        prefs.edit().putBoolean("listening_halted", halted).apply();
    }
    private volatile boolean pendingExplicitStart = false;
    // 8.3: 같은 명령 반복 실행 방지 강화. 최근 명령 몇 개를 12초
    // 동안 기억하고 말투 차이를 같은 명령으로 본다 (CommandGuard).
    private final CommandGuard commandGuard = new CommandGuard();
    // 8.3: 한도 쿨다운 말풍선을 너무 자주 띄우지 않기 위한 시각
    private volatile long lastQuotaBubbleAt = 0;
    // 6.7: 실행 전에 들은 명령 말풍선을 한 번만 보여주기 위한 기록
    private volatile String lastHeardBubbleNorm = "";
    private volatile long lastHeardBubbleAt = 0;
    private volatile long lastAmbientBubbleAt = 0;
    private final AtomicBoolean correcting = new AtomicBoolean(false);  // 4.8 후보 교정 중
    private volatile long lastMicUiAt = 0;
    private volatile int restartToken = 0;
    // 7.0: 재청취 예약이 바쁨/배경 제한에 걸려 조용히 버려지지 않게
    // 이유를 말풍선으로 알린 시각과 비전 선택 대화상자 표시 여부
    private volatile long lastRelistenBubbleAt = 0;
    private final AtomicBoolean visionDialogOpen = new AtomicBoolean(false);
    private final AtomicBoolean foreground = new AtomicBoolean(false);
    public static volatile MainActivity instance;
    // 인식기 자체 삐 소리를 잠깐 음소거로 억제할 때, 우리가 음소거한 스트림만 기억
    private final HashSet<Integer> mutedByUs = new HashSet<>();
    private final Runnable unmuteRunnable = this::unmuteRecognizerBeep;
    private final Runnable unmuteMusicRunnable = this::unmuteMusicOnly;
    private volatile long lastMediaOnlyBubbleAt = 0;
    // 5.4: 진단 기록 표시, 인식기 바쁨 연속 횟수(무한 재시작 방지), 확인 듣기 시도 횟수
    private TextView diagView;
    private volatile int busyFails = 0;
    // 5.5: 인식 세션 중복 시작 방지 + 재시작 횟수 진단
    private final AtomicBoolean asrSessionActive = new AtomicBoolean(false);
    private volatile long lastListenStartAt = 0;
    private volatile int asrRestartCount = 0;
    private volatile long lastPartialUiAt = 0;
    private volatile String lastPartialText = "";
    private volatile int confirmListenAttempts = 0;
    private volatile int confirmEmptyCount = 0;
    // 6.0: 직접 녹음 중단 신호와 전사 중 표시 (전사 중에는 재청취하지 않음)
    private final AtomicBoolean recorderStop = new AtomicBoolean(false);
    private final AtomicBoolean transcribing = new AtomicBoolean(false);
    private volatile int transcribeFails = 0;
    private volatile long lastNotHeardBubbleAt = 0;
    private android.media.AudioFocusRequest audioFocusRequest;
    // 6.7 긴급 원칙: 지시 없으면 아무것도 하지 않는다.
    // 듣기 시작 시점에는 미디어를 일시정지/덕킹하지 않는다. 근접 음성
    // 증거가 확인된 onset에서만 한 번 일시정지하고, 명령 종류에 따라
    // 자동 재개를 한 번만 하거나 아예 하지 않는다.
    private final AtomicBoolean mediaPausedForListen = new AtomicBoolean(false);
    private volatile boolean mediaWasPlayingBeforeListenPause = false;
    private volatile long mediaListenPausedAt = 0;
    private volatile String mediaListenPauseReason = "";
    private volatile boolean mediaSuppressAutoResume = false;
    // 9.1: 명시 재생이 확인된 시각. 직후 일정 시간은 영상 소리
    // onset을 무시해, 재생한 영상이 스스로 일시정지되지 않게 한다.
    private volatile long lastExplicitPlayAt = 0;
    // 6.8: 유튜브를 열면 어떤 영상이든 일시정지 상태로 둔다.
    // 사용자가 "재생해줘"라고 지시할 때만 재생한다. hold 기간 동안
    // 자동재생이 시작되면 눌러서 멈추고, 자동 재개도 하지 않는다.
    private final AtomicBoolean youtubePausedHold = new AtomicBoolean(false);
    private volatile long youtubeHoldUntil = 0;
    private volatile int youtubeHoldToken = 0;
    private volatile boolean youtubeHoldAnnounced = false;
    private volatile long youtubeHoldStartedAt = 0;
    private volatile boolean suppressYouTubeHomeOnce = false;   // 6.9 재귀 방지
    // 8.2: 일시정지는 재생 상태 확인 후 한 번만. 쇼츠/전체화면은 중앙
    // 탭, 일반 화면은 미디어 키. 자동 유지 루프가 같은 재생 구간에서
    // 키를 반복 전송하던 문제(8.1 로그 77번 반복)를 막는 상태다.
    private final AtomicBoolean pauseInFlight = new AtomicBoolean(false);
    private volatile boolean pauseEpisodeAttempted = false;
    private volatile boolean pauseLastVerifiedPaused = false;
    private volatile boolean pauseFailLogged = false;
    private volatile long pauseLastActionAt = 0;
    private volatile String currentGoal = "";
    // 8.8: 명령 시작 시점 앱 (앱별 자주 쓰는 명령 기록용)
    private volatile String commandStartPackage = "";

    /** 음성 명령 실행 증거. 증거가 없으면 전사돼도 실행하지 않는다. */
    private static class VoiceEvidence {
        final boolean trusted;
        final boolean mediaPlaying;
        final String source;
        final String reason;
        VoiceEvidence(boolean trusted, boolean mediaPlaying,
                      String source, String reason) {
            this.trusted = trusted;
            this.mediaPlaying = mediaPlaying;
            this.source = source;
            this.reason = reason;
        }
    }
    private volatile VoiceEvidence pendingVoiceEvidence;
    private volatile boolean recognizerMediaPlayingAtStart = false;
    private volatile boolean recognizerVoiceGatePassedAtStart = false;
    private static boolean crashLoggerInstalled = false;


    // 6.6 비전: 사진 선택/카메라/화면 캡처 후 Gemini 분석, 감성 필터 편집
    private static final int REQ_VISION_PICK = 6601;
    private static final int REQ_VISION_CAMERA = 6602;
    private final AtomicBoolean visionBusy = new AtomicBoolean(false);
    private volatile String pendingVisionQuestion = "";
    private volatile boolean pendingVisionEdit = false;
    private volatile File pendingCameraFile;

    private String langTag() { return prefs.getString("language", "auto"); }
    private String t(String key) { return Lang.s(langTag(), key); }

    /** 이퀄라이저 상태 전달: 메인 화면 + 팝업 동시 반영 */
    private void setEq(int state) {
        // 5.3: 멈춰 둔 상태에서는 빨간 OFF로 고정 (초록=켜짐, 빨강=꺼짐)
        final int shown = listeningHalted()
                && (state == EqualizerView.IDLE || state == EqualizerView.LISTENING)
                ? EqualizerView.OFF : state;
        BubbleService.setStatusLight(shown);   // 5.5 상태 라이트 동기화
        ui.post(() -> {
            if (eqView != null) eqView.setState(shown);
            if (headerEq != null) headerEq.setState(shown);
        });
        BubbleService.updateEqualizer(shown, 0f);
    }

    /** 팝업과 듣기 켜짐 상태를 맞추기 위한 저장값 (5.3) */
    private void setVoiceModeOnPref(boolean on) {
        prefs.edit().putBoolean("voice_mode_on", on).apply();
    }

    /**
     * 다른 앱을 쓰는 중에도 듣기를 유지할 수 있는지 (5.3).
     * 사용자가 듣기를 켜 둔 상태(팝업 초록)에서는 팝업이 떠 있는 동안
     * 다른 앱 위에서도 명령을 받아 실행으로 넘어가게 한다.
     */
    private boolean backgroundListenAllowed() {
        return voiceMode.get() && !listeningHalted()
                && (screenOffListen() || floatingCircle());
    }

    private void startKeepAliveSafely() {
        try { KeepAliveService.start(this); } catch (Exception ignored) { }
    }

    /** 6.0: 직접 녹음의 실제 음량(0~1)을 이퀄라이저와 마이크 막대에 반영 */
    private void setEqLevel01(float level, float rms) {
        if (listeningHalted()) return;
        float clamped = Math.max(0f, Math.min(1f, level));
        ui.post(() -> {
            if (eqView != null) eqView.setLevel(clamped);
            if (headerEq != null) headerEq.setLevel(clamped);
        });
        BubbleService.updateEqualizer(EqualizerView.LISTENING, clamped);
        long now = System.currentTimeMillis();
        if (micLevelView != null && now - lastMicUiAt > 150) {
            lastMicUiAt = now;
            int filled = Math.round(clamped * 10f);
            StringBuilder bar = new StringBuilder();
            for (int i = 0; i < 10; i++) bar.append(i < filled ? "█" : "░");
            final String text = rms < 0.006f
                    ? t("mic_low")
                    : String.format(Locale.getDefault(), t("mic_level"), bar.toString());
            ui.post(() -> { if (micLevelView != null) micLevelView.setText(text); });
        }
    }

    /** 실제 목소리 크기(onRmsChanged, 대략 -2~10dB)를 0~1로 바꿔 막대에 반영 */
    private void setEqLevel(float rmsDb) {
        if (listeningHalted()) return;
        float level = Math.max(0f, Math.min(1f, (rmsDb + 2f) / 12f));
        if (eqView != null) eqView.setLevel(level);
        if (headerEq != null) headerEq.setLevel(level);
        BubbleService.updateEqualizer(EqualizerView.LISTENING, level);
        // 마이크 음량 막대 (4.8): 너무 자주 다시 그리지 않게 150ms 간격
        long now = System.currentTimeMillis();
        if (micLevelView != null && now - lastMicUiAt > 150) {
            lastMicUiAt = now;
            int filled = Math.round(level * 10f);
            StringBuilder bar = new StringBuilder();
            for (int i = 0; i < 10; i++) bar.append(i < filled ? "█" : "░");
            final String text = level < 0.18f
                    ? t("mic_low")
                    : String.format(Locale.getDefault(), t("mic_level"), bar.toString());
            ui.post(() -> { if (micLevelView != null) micLevelView.setText(text); });
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("kaivoice", MODE_PRIVATE);
        // 4.2 기본값: 확인 없이 바로 실행, 음성 대답/삐 소리 끔, 동그라미 팝업 켬.
        // 기존 사용자도 한 번만 새 기본값으로 바꾸고, 이후에는 설정에서 자유롭게 켤 수 있다.
        if (!prefs.getBoolean("v42_defaults", false)) {
            prefs.edit()
                    .putBoolean("guard_confirm", false)
                    .putBoolean("guard_risky", false)
                    .putBoolean("tts_enabled", false)
                    .putBoolean("beep_enabled", false)
                    .putBoolean("floating_circle", true)
                    .putBoolean("v42_defaults", true)
                    .apply();
        }
        // 4.3 기본값: 결제·삭제 같은 중요한 동작은 허락받고 실행.
        // 일반 실행 전 확인(guard_confirm)은 꺼진 채로 두고, 위험 동작 확인만 한 번 켠다.
        // 이후에는 설정에서 자유롭게 끌 수 있다.
        if (!prefs.getBoolean("v43_defaults", false)) {
            prefs.edit()
                    .putBoolean("guard_risky", true)
                    .putBoolean("v43_defaults", true)
                    .apply();
        }
        // 4.5 기본값: 완전 무음. 음성 대답/삐 소리를 한 번 꺼서,
        // 지시하지 않았는데 혼자 말하거나 띵띵 소리 내는 일을 없앤다.
        // 음성 대답은 설정에서 다시 켤 수 있다. 삐 소리 기능은 아예 없앴다.
        if (!prefs.getBoolean("v45_defaults", false)) {
            prefs.edit()
                    .putBoolean("tts_enabled", false)
                    .putBoolean("beep_enabled", false)
                    .putBoolean("v45_defaults", true)
                    .apply();
        }
        // 5.1: 이미 쓰던 사용자는 업데이트 후 앱을 열어도 자동으로 듣지 않게
        // 멈춤 상태로 시작한다. 시작 버튼을 누르면 그때부터 듣는다.
        if (!prefs.getBoolean("v51_defaults", false)) {
            if (prefs.getBoolean("onboarded", false)) setListeningHalted(true);
            prefs.edit().putBoolean("v51_defaults", true).apply();
        }
        // 6.3 기본값: "내 목소리만 듣기"를 켜서, 등록 음높이가 있으면
        // 자동 적용하고 다른 소리 때문에 명령을 버리지 않게 한다.
        if (!prefs.getBoolean("v63_defaults", false)) {
            prefs.edit()
                    .putBoolean("own_voice_only", true)
                    .putBoolean("noisy_rescue", true)
                    .putBoolean("v63_defaults", true)
                    .apply();
        }
        instance = this;
        // 8.3 모델 분산: 모델별 쿨다운을 복원한다. 한 모델만 막혀
        // 있으면 다른 모델로 계속 동작한다.
        GeminiClient.restoreCooldown(GeminiClient.MODEL_AGENT,
                prefs.getLong("api_cooldown_until_agent",
                        prefs.getLong("api_cooldown_until", 0L)),
                prefs.getInt("api_cooldown_kind_agent", 429));
        GeminiClient.restoreCooldown(GeminiClient.MODEL_TRANSCRIBE,
                prefs.getLong("api_cooldown_until_transcribe", 0L),
                prefs.getInt("api_cooldown_kind_transcribe", 429));
        DiagLog.init(this);
        installCrashLogger();
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        restoreMutedStreams();   // 지난 실행이 음소거 상태로 죽었으면 소리를 되돌린다 (5.4)
        DiagLog.log("app", "onCreate " + DiagLog.deviceInfo(this)
                + " lang=" + langTag() + " halted=" + listeningHalted()
                + " a11yInstance=" + (PilotAccessibilityService.instance != null)
                + " a11yEnabled=" + accessibilityEnabledInSettings()
                + " overlay=" + BubbleService.canShow(this)
                + " key=" + maskedKey(prefs.getString("api_key", "")));
        ui.postDelayed(mediaPoll, 1000);
        buildUi();
        if (listeningHalted()) {
            setVoiceModeOnPref(false);
            ui.post(() -> micButton.setText(t("start_btn")));
            setStatus(t("stopped"));
            setEq(EqualizerView.OFF);
        }
        if (ttsEnabled()) initTts();   // 음성 대답을 켠 경우에만 TTS 준비
        // 듣기가 켜질 때만 포그라운드 서비스를 시작한다 (5.4: 멈춤 상태 알림/웨이크락 방지)
        checkForUpdate(false);   // GitHub 자동 업데이트 확인 (저장소 입력 시)
        if (!prefs.getBoolean("onboarded", false)) showOnboarding();
    }

    @Override
    protected void onResume() {
        super.onResume();
        foreground.set(true);
        DiagLog.log("app", "onResume halted=" + listeningHalted()
                + " voiceMode=" + voiceMode.get() + " running=" + running.get());
        instance = this;
        // 5.5: 앱을 열면 팝업 복원 (탭해서 끄면 사라지고, 다시 시작은 앱 열기).
        // 앱 화면 안에서는 아래에서 숨기고, 다른 앱으로 나가면 다시 뜬다.
        prefs.edit().putBoolean("circle_dismissed", false).apply();
        refreshA11yStatus();
        refreshKeyStatus();
        refreshDiagView();
        BubbleService.hideCircle(this);   // 앱 화면에서는 팝업을 숨김 (다른 앱 위에서만 표시)
        // 5.1: 멈춰 둔 상태에서는 앱을 다시 열어도 자동으로 듣지 않는다.
        // 팝업을 눌러서 연 경우(listen=true)만 사용자가 시작을 누른 것으로 본다.
        boolean fromPopup = getIntent() != null
                && getIntent().getBooleanExtra("listen", false);
        if (fromPopup) getIntent().removeExtra("listen");
        if (fromPopup && (running.get() || confirmLatch != null)) {
            pendingExplicitStart = true;   // 실행이 끝나면 듣기 시작 (5.3)
        } else if (!running.get() && confirmLatch == null) {
            if (fromPopup) startVoiceModeExplicit();
            else if (!listeningHalted()) startVoiceMode();
            else {
                setVoiceModeOnPref(false);
                ui.post(() -> micButton.setText(t("start_btn")));
                setStatus(t("stopped"));
                setEq(EqualizerView.OFF);
            }
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);   // 팝업 탭으로 다시 열릴 때 listen 표시를 onResume에서 읽는다
    }

    @Override
    protected void onPause() {
        foreground.set(false);
        DiagLog.log("app", "onPause voiceMode=" + voiceMode.get()
                + " halted=" + listeningHalted()
                + " bgListen=" + backgroundListenAllowed());
        // 다른 앱 위에 작은 팝업 표시 (권한이 있을 때만, ✕로 닫았으면 표시 안 함)
        if (floatingCircle() && !prefs.getBoolean("circle_dismissed", false)) {
            BubbleService.showCircle(this);
        }
        // 5.3: 듣기를 켜 둔 상태(팝업 초록)에서는 다른 앱으로 나가도
        // 청취를 유지해, 팝업이 떠 있는 동안 말하면 실행으로 넘어간다.
        // 듣기를 꺼 둔 상태(빨강)에서는 예약된 재청취까지 취소해
        // 배경에서 혼자 다시 듣고 띵띵 소리 내는 일이 없게 한다.
        if (backgroundListenAllowed()) {
            startKeepAliveSafely();
        } else {
            restartToken++;
            gateStop.set(true);
            if (!running.get()) {
                stopListeningOnly();
                if (confirmLatch == null && !visionBusy.get()) {
                    finishListenMedia("onPause");
                }
            }
            unmuteRecognizerBeep();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        DiagLog.log("app", "onDestroy");
        ui.removeCallbacks(mediaPoll);
        gateStop.set(true);
        recorderStop.set(true);   // 6.0: 직접 녹음 중단
        finishListenMedia("onDestroy");
        voiceMode.set(false);
        if (prefs != null) setVoiceModeOnPref(false);
        restartToken++;
        unmuteRecognizerBeep();
        if (recognizer != null) recognizer.destroy();
        if (tts != null) tts.shutdown();
        if (instance == this) instance = null;
        super.onDestroy();
    }

    // ---------- UI ----------

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(rounded(CARD, 16));
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(16), dp(8), dp(16), dp(8));
        c.setLayoutParams(lp);
        c.setElevation(dp(2));
        return c;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(size);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private Button primaryButton(String text, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(17);
        b.setTextColor(Color.WHITE);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(rounded(color, 14));
        b.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56));
        lp.setMargins(0, dp(8), 0, dp(4));
        b.setLayoutParams(lp);
        return b;
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(root);

        // 헤더 (5.0): 네이비->인디고->블루 대각 그라데이션 + 세그먼트 이퀄라이저 로고
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#0A0F2E"),
                        Color.parseColor("#312E81"), BLUE}));
        header.setPadding(dp(24), dp(36), dp(24), dp(28));
        LinearLayout headerText = new LinearLayout(this);
        headerText.setOrientation(LinearLayout.VERTICAL);
        headerText.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        headerText.addView(label("KaiVoice", 30, Color.WHITE, true));
        TextView subtitle = label(t("subtitle"), 15, Color.parseColor("#C7D2FE"), false);
        subtitle.setPadding(0, dp(6), 0, 0);
        headerText.addView(subtitle);
        header.addView(headerText);
        // 살짝 직사각형 유리 상자 안의 세그먼트 이퀄라이저 (앱 아이콘과 같은 모양)
        android.widget.FrameLayout logoBox = new android.widget.FrameLayout(this);
        // 아이보리 블러 유리 상자 (5.1)
        GradientDrawable logoBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.argb(235, 255, 255, 240),
                        Color.argb(220, 250, 243, 224),
                        Color.argb(230, 245, 238, 220)});
        logoBg.setCornerRadius(dp(16));
        logoBg.setStroke(Math.max(1, Math.round(dp(1) * 0.6f)),
                Color.argb(120, 180, 165, 140));
        logoBox.setBackground(logoBg);
        headerEq = new EqualizerView(this);
        EqualizerView logoEq = headerEq;
        android.widget.FrameLayout.LayoutParams logoEqLp =
                new android.widget.FrameLayout.LayoutParams(dp(52), dp(42));
        logoEqLp.gravity = Gravity.CENTER;
        logoBox.addView(logoEq, logoEqLp);
        header.addView(logoBox, new LinearLayout.LayoutParams(dp(72), dp(58)));
        root.addView(header);

        // 큰 듣기 표시: 블록 세그먼트 이퀄라이저 (5.0)
        // 음성 지시 중에는 목소리 크기에 반응해 오르락내리락하고,
        // 조용히 대기 중에는 낮고 잔잔하게 멈춰 있다.
        LinearLayout statusCard = card();
        eqView = new EqualizerView(this);
        LinearLayout.LayoutParams eqLp = new LinearLayout.LayoutParams(dp(220), dp(92));
        eqLp.gravity = Gravity.CENTER_HORIZONTAL;
        eqLp.setMargins(0, dp(6), 0, dp(6));
        statusCard.addView(eqView, eqLp);
        statusCard.addView(label(t("status"), 13, SUB, true));
        statusView = label(t("ready"), 19, TEXT, true);
        statusView.setPadding(0, dp(6), 0, 0);
        // 5.5: 글자 길이가 바뀔 때마다 카드 높이가 변해 화면이 위아래로
        // 움직이던 문제 방지 — 상태/부분결과/음량 줄 높이를 고정한다.
        statusView.setSingleLine(true);
        statusView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        statusView.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(34)));
        statusCard.addView(statusView);
        // 4.8: 듣는 동안 들리는 말(부분 결과)과 마이크 음량을 바로 보여준다
        partialView = label("", 16, BLUE, false);
        partialView.setPadding(0, dp(6), 0, 0);
        partialView.setSingleLine(true);
        partialView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        partialView.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(30)));
        statusCard.addView(partialView);
        micLevelView = label(t("mic_hint"), 13, SUB, false);
        micLevelView.setPadding(0, dp(6), 0, 0);
        micLevelView.setSingleLine(true);
        micLevelView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        micLevelView.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(26)));
        statusCard.addView(micLevelView);
        root.addView(statusCard);

        // 음성 카드 (버튼은 보조: 듣기 시작/멈추기)
        LinearLayout voiceCard = card();
        voiceCard.addView(label(t("voice_cmd"), 13, SUB, true));
        micButton = primaryButton(listeningHalted() || !voiceMode.get()
                ? t("start_btn") : t("stop_btn"), RED);
        micButton.setOnClickListener(v -> {
            if (voiceMode.get()) stopVoiceMode();
            else startVoiceModeExplicit();   // 시작 버튼을 눌렀을 때만 멈춤 해제 (5.1)
        });
        voiceCard.addView(micButton);
        stopButton = primaryButton("⏹", RED);
        stopButton.setVisibility(View.GONE);
        stopButton.setOnClickListener(v -> {
            stopRequested.set(true);
            setStatus(t("stopped"));
        });
        voiceCard.addView(stopButton);
        TextView hint = label(t("hint"), 13, SUB, false);
        hint.setPadding(0, dp(8), 0, 0);
        voiceCard.addView(hint);
        root.addView(voiceCard);

        // 글자 명령 (보조)
        LinearLayout textCard = card();
        textCard.addView(label(t("text_cmd"), 13, SUB, true));
        commandInput = new EditText(this);
        commandInput.setHint("…");
        commandInput.setTextSize(16);
        commandInput.setBackground(rounded(Color.parseColor("#EEF2FF"), 12));
        commandInput.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ilp.setMargins(0, dp(8), 0, 0);
        commandInput.setLayoutParams(ilp);
        textCard.addView(commandInput);
        Button runText = primaryButton(t("run"), NAVY);
        runText.setOnClickListener(v -> {
            String cmd = commandInput.getText().toString().trim();
            if (!cmd.isEmpty()) runCommand(cmd);
        });
        textCard.addView(runText);
        root.addView(textCard);

        // 6.6 비전 카드: 사진/카메라/화면 보고 답하기 + 감성 필터
        LinearLayout visionCard = card();
        visionCard.addView(label(t("vision"), 13, SUB, true));
        TextView visionDesc = label(t("vision_desc"), 13, SUB, false);
        visionDesc.setPadding(0, dp(8), 0, 0);
        visionCard.addView(visionDesc);
        Button visionPick = primaryButton(t("vision_pick"), BLUE);
        visionPick.setOnClickListener(v -> startVisionPick("", false));
        visionCard.addView(visionPick);
        Button visionCamera = primaryButton(t("vision_camera"), NAVY);
        visionCamera.setOnClickListener(v -> startVisionCamera("", false));
        visionCard.addView(visionCamera);
        Button visionScreen = primaryButton(t("vision_screen"), GREEN);
        visionScreen.setOnClickListener(v -> startVisionScreen(""));
        visionCard.addView(visionScreen);
        Button visionEdit = primaryButton(t("vision_edit"), Color.parseColor("#9333EA"));
        visionEdit.setOnClickListener(v -> chooseVisionSource("", true));
        visionCard.addView(visionEdit);
        TextView visionNote = label(t("vision_video_note"), 13, SUB, false);
        visionNote.setPadding(0, dp(8), 0, 0);
        visionCard.addView(visionNote);
        root.addView(visionCard);

        LinearLayout logCard = card();
        logCard.addView(label(t("log"), 13, SUB, true));
        logView = label("—", 14, TEXT, false);
        logView.setPadding(0, dp(8), 0, 0);
        logCard.addView(logView);
        root.addView(logCard);

        LinearLayout histCard = card();
        histCard.addView(label(t("history"), 13, SUB, true));
        historyView = label(prefs.getString("history", "—"), 14, SUB, false);
        historyView.setPadding(0, dp(8), 0, 0);
        histCard.addView(historyView);
        root.addView(histCard);

        // 설정 카드: 언어 + 접근성 + API 키
        LinearLayout setCard = card();
        setCard.addView(label(t("settings"), 13, SUB, true));

        TextView langLabel = label(t("language"), 14, TEXT, true);
        langLabel.setPadding(0, dp(10), 0, 0);
        setCard.addView(langLabel);
        langView = label("", 16, BLUE, true);
        langView.setPadding(0, dp(4), 0, 0);
        setCard.addView(langView);
        langInfoView = label("", 13, GREEN, false);
        langInfoView.setPadding(0, dp(6), 0, 0);
        langInfoView.setVisibility(View.GONE);
        setCard.addView(langInfoView);
        Button langBtn = primaryButton("🌐  " + t("language"), BLUE);
        langBtn.setOnClickListener(v -> showLanguagePicker());
        setCard.addView(langBtn);
        refreshLangView();

        overlayStatusView = label("", 15, TEXT, true);
        overlayStatusView.setPadding(0, dp(14), 0, 0);
        setCard.addView(overlayStatusView);
        Button overlayBtn = primaryButton(t("overlay_btn"), BLUE);
        overlayBtn.setOnClickListener(v -> {
            if (!BubbleService.canShow(this)) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName())));
                } catch (Exception e) {
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
                }
            } else {
                toast(t("overlay_on"));
            }
        });
        setCard.addView(overlayBtn);

        a11yStatusView = label("", 15, TEXT, true);
        a11yStatusView.setPadding(0, dp(14), 0, 0);
        setCard.addView(a11yStatusView);
        Button a11yBtn = primaryButton(t("a11y_btn"), GREEN);
        a11yBtn.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        setCard.addView(a11yBtn);

        TextView keyLabel = label(t("api_key"), 14, TEXT, true);
        keyLabel.setPadding(0, dp(14), 0, 0);
        setCard.addView(keyLabel);
        keyInput = new EditText(this);
        keyInput.setHint("AIza…");
        keyInput.setTextSize(14);
        keyInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyInput.setText(prefs.getString("api_key", ""));
        keyInput.setBackground(rounded(Color.parseColor("#EEF2FF"), 12));
        keyInput.setPadding(dp(14), dp(14), dp(14), dp(14));
        keyInput.setLayoutParams(ilp);
        setCard.addView(keyInput);
        // 5.2: 저장됐는지 한눈에 보이는 상태 표시 (마스킹된 키 + 저장 시간)
        keyStatusView = label("", 15, TEXT, true);
        keyStatusView.setPadding(dp(14), dp(12), dp(14), dp(12));
        keyStatusView.setBackground(rounded(Color.parseColor("#EEF2FF"), 12));
        LinearLayout.LayoutParams kslp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        kslp.setMargins(0, dp(10), 0, 0);
        keyStatusView.setLayoutParams(kslp);
        setCard.addView(keyStatusView);
        keyInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence cs, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence cs, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) { refreshKeyStatus(); }
        });
        Button saveKey = primaryButton("💾  " + t("save_key"), NAVY);
        saveKey.setOnClickListener(v -> saveApiKey());
        setCard.addView(saveKey);
        keyTestButton = primaryButton(t("key_test_btn"), GREEN);
        keyTestButton.setOnClickListener(v -> testApiKey());
        setCard.addView(keyTestButton);
        keyDeleteButton = primaryButton(t("key_delete_btn"), RED);
        keyDeleteButton.setOnClickListener(v -> deleteApiKey());
        setCard.addView(keyDeleteButton);
        refreshKeyStatus();
        TextView keyHint = label(t("key_hint"), 12, SUB, false);
        keyHint.setPadding(0, dp(8), 0, dp(4));
        setCard.addView(keyHint);

        // 8.3 선택: Groq 키를 넣으면 Gemini 전사가 한도/서버 바쁨으로
        // 막혔을 때 Groq Whisper로 전사한다. 안 넣으면 Gemini만 쓴다.
        TextView groqLabel = label(t("groq_api_key"), 14, TEXT, true);
        groqLabel.setPadding(0, dp(14), 0, 0);
        setCard.addView(groqLabel);
        groqKeyInput = new EditText(this);
        groqKeyInput.setHint("gsk_…");
        groqKeyInput.setTextSize(14);
        groqKeyInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        groqKeyInput.setText(prefs.getString("groq_api_key", ""));
        groqKeyInput.setBackground(rounded(Color.parseColor("#EEF2FF"), 12));
        groqKeyInput.setPadding(dp(14), dp(14), dp(14), dp(14));
        groqKeyInput.setLayoutParams(ilp);
        setCard.addView(groqKeyInput);
        groqKeyStatusView = label("", 15, TEXT, true);
        groqKeyStatusView.setPadding(dp(14), dp(12), dp(14), dp(12));
        groqKeyStatusView.setBackground(
                rounded(Color.parseColor("#EEF2FF"), 12));
        LinearLayout.LayoutParams gslp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        gslp.setMargins(0, dp(10), 0, 0);
        groqKeyStatusView.setLayoutParams(gslp);
        setCard.addView(groqKeyStatusView);
        groqKeyInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence cs, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence cs, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) { refreshGroqKeyStatus(); }
        });
        Button saveGroqKey = primaryButton("💾  " + t("groq_save_key"), NAVY);
        saveGroqKey.setOnClickListener(v -> saveGroqKey());
        setCard.addView(saveGroqKey);
        groqKeyTestButton = primaryButton(t("groq_key_test_btn"), GREEN);
        groqKeyTestButton.setOnClickListener(v -> testGroqKey());
        setCard.addView(groqKeyTestButton);
        groqKeyDeleteButton = primaryButton(t("groq_delete_btn"), RED);
        groqKeyDeleteButton.setOnClickListener(v -> deleteGroqKey());
        setCard.addView(groqKeyDeleteButton);
        refreshGroqKeyStatus();
        TextView groqHint = label(t("groq_key_hint"), 12, SUB, false);
        groqHint.setPadding(0, dp(8), 0, dp(4));
        setCard.addView(groqHint);
        root.addView(setCard);

        // 소리 구분 보호 카드 (3.0): 영상·주변 소리 오인 방지
        LinearLayout guardCard = card();
        guardCard.addView(label(t("guard_title"), 15, TEXT, true));
        addGuardSwitch(guardCard, "own_voice_only", "own_voice_only_desc",
                "own_voice_only", true, () -> {
                    if (ownVoiceOnly()) mediaPaused.set(false);
                    refreshVoiceStatus();
                    DiagLog.log("voice", "내 목소리만 듣기=" + ownVoiceOnly()
                            + " enrolledPitch=" + Math.round(enrolledPitch()));
                    // 듣는 중이면 새 원칙으로 바로 다시 듣는다.
                    if (voiceMode.get() && !running.get() && confirmLatch == null
                            && !listeningHalted() && !transcribing.get()) {
                        stopListeningOnly();
                        finishListenMedia("settingsRestart");
                        restartListening(120);
                    }
                });
        addGuardSwitch(guardCard, "guard_media", "guard_media_desc", "guard_media", true, null);
        addGuardSwitch(guardCard, "guard_noise", "guard_noise_desc", "guard_noise", true, null);
        addGuardSwitch(guardCard, "noisy_rescue", "noisy_rescue_desc", "noisy_rescue", true, null);
        addGuardSwitch(guardCard, "guard_confirm", "guard_confirm_desc", "guard_confirm", false, null);
        addGuardSwitch(guardCard, "guard_risky", "guard_risky_desc", "guard_risky", true, null);
        voiceSwitch = addGuardSwitch(guardCard, "guard_voice", "guard_voice_desc", "guard_voice", false,
                () -> {
                    if (guardVoice() && enrolledPitch() <= 0) {
                        prefs.edit().putBoolean("guard_voice", false).apply();
                        if (voiceSwitch != null) voiceSwitch.setChecked(false);
                        toast(t("voice_not_enrolled"));
                    }
                });
        voiceStatusView = label("", 15, TEXT, true);
        voiceStatusView.setPadding(0, dp(12), 0, 0);
        guardCard.addView(voiceStatusView);
        Button enrollBtn = primaryButton(t("voice_enroll"), BLUE);
        enrollBtn.setOnClickListener(v -> enrollVoice());
        guardCard.addView(enrollBtn);
        Button testVoiceBtn = primaryButton(t("voice_test"), GREEN);
        testVoiceBtn.setOnClickListener(v -> testVoice());
        guardCard.addView(testVoiceBtn);
        Button deleteVoiceBtn = primaryButton(t("voice_delete"), SUB);
        deleteVoiceBtn.setOnClickListener(v -> {
            prefs.edit().remove("voice_pitch").putBoolean("guard_voice", false).apply();
            if (voiceSwitch != null) voiceSwitch.setChecked(false);
            refreshVoiceStatus();
            toast(t("saved"));
        });
        guardCard.addView(deleteVoiceBtn);
        refreshVoiceStatus();
        root.addView(guardCard);
        // 8.5: 음성 등록이 없으면 설정에서 등록 안내 말풍선 1회.
        if (enrolledPitch() <= 0
                && !prefs.getBoolean("enroll_guide_shown", false)) {
            prefs.edit().putBoolean("enroll_guide_shown", true).apply();
            ui.postDelayed(() -> addBubble(
                    "내 목소리 등록을 하면 영상 소리와 더 잘 구분해요. "
                    + "설정의 '내 목소리 등록하기'를 눌러 주세요.", false), 800);
            DiagLog.log("voice", "음성 등록 안내 말풍선 1회");
        }

        // 4.0 카드: GitHub 자동 업데이트 + 화면 꺼짐 청취 + 미디어 제어
        LinearLayout v4Card = card();
        v4Card.addView(label("🔄 GitHub 자동 업데이트 · 🌙 화면 꺼짐 · 🎵 미디어 제어 (4.2)", 15, TEXT, true));
        TextView repoLabel = label("GitHub 저장소 (owner/repo) — 기본값: reachman08/kai-voice", 14, TEXT, true);
        repoLabel.setPadding(0, dp(12), 0, 0);
        v4Card.addView(repoLabel);
        repoInput = new EditText(this);
        repoInput.setHint("owner/repo");
        repoInput.setTextSize(15);
        repoInput.setText(prefs.getString("github_repo", "reachman08/kai-voice"));
        repoInput.setBackground(rounded(Color.parseColor("#EEF2FF"), 12));
        repoInput.setPadding(dp(14), dp(14), dp(14), dp(14));
        repoInput.setLayoutParams(ilp);
        v4Card.addView(repoInput);
        Button saveRepo = primaryButton("저장소 저장하기", NAVY);
        saveRepo.setOnClickListener(v -> {
            prefs.edit().putString("github_repo", repoInput.getText().toString().trim()).apply();
            toast(t("saved"));
            checkForUpdate(true);
        });
        v4Card.addView(saveRepo);
        Button checkUpdate = primaryButton("🔄 업데이트 확인하기", BLUE);
        checkUpdate.setOnClickListener(v -> {
            prefs.edit().putString("github_repo", repoInput.getText().toString().trim()).apply();
            checkForUpdate(true);
        });
        v4Card.addView(checkUpdate);
        updateStatusView = label("현재 버전 " + Updater.currentVersion(this)
                + ". 앱을 열 때마다 GitHub에서 새 버전을 확인해요.", 14, SUB, false);
        updateStatusView.setPadding(0, dp(8), 0, 0);
        v4Card.addView(updateStatusView);

        Switch screenOffSwitch = new Switch(this);
        screenOffSwitch.setText("🌙 화면이 꺼져도 음성으로 지시하기");
        screenOffSwitch.setTextSize(16); screenOffSwitch.setTextColor(TEXT);
        screenOffSwitch.setTypeface(Typeface.DEFAULT_BOLD);
        screenOffSwitch.setChecked(screenOffListen());
        screenOffSwitch.setPadding(0, dp(16), 0, 0);
        screenOffSwitch.setOnCheckedChangeListener((b, checked) -> {
            prefs.edit().putBoolean("screen_off_listen", checked).apply();
            if (checked) {
                if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(
                        new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
                // 5.4: 포그라운드 서비스는 실제로 듣는 동안에만 띄운다
                if (voiceMode.get() && !listeningHalted()) startKeepAliveSafely();
                // 5.1: 이 스위치만으로는 듣기를 시작하지 않는다 (시작 버튼을 눌러야 시작)
                toast("화면 꺼짐 청취를 켰어요. 듣기는 시작 버튼을 눌러 주세요.");
                addBubble("🌙 화면이 꺼져도 듣기를 유지해요. 배터리를 더 쓸 수 있어요.", false);
            } else {
                KeepAliveService.stop(this);
                toast("화면 꺼짐 청취를 껐어요.");
            }
        });
        v4Card.addView(screenOffSwitch);
        TextView screenOffDesc = label("켜면 알림이 떠 있고, 화면을 꺼도 듣기를 유지하려고 해요. "
                + "배터리를 더 쓰니 필요할 때만 켜세요. 폰 기종·안드로이드 정책에 따라 "
                + "화면이 꺼지면 음성 인식이 멈출 수도 있어요.", 13, SUB, false);
        screenOffDesc.setPadding(0, dp(4), 0, 0);
        v4Card.addView(screenOffDesc);

        Switch mediaSwitch = new Switch(this);
        mediaSwitch.setText("🎵 영상·음악 재생 중에도 미디어 명령 듣기");
        mediaSwitch.setTextSize(16); mediaSwitch.setTextColor(TEXT);
        mediaSwitch.setTypeface(Typeface.DEFAULT_BOLD);
        mediaSwitch.setChecked(mediaListen());
        mediaSwitch.setPadding(0, dp(16), 0, 0);
        mediaSwitch.setOnCheckedChangeListener((b, checked) -> {
            prefs.edit().putBoolean("media_listen", checked).apply();
            if (checked && mediaPaused.get()) { mediaPaused.set(false); restartListening(120); }
        });
        v4Card.addView(mediaSwitch);
        TextView mediaDesc = label("유튜브 PiP(작은 화면)나 음악이 재생 중일 때 "
                + "\"음악 멈춰\", \"다음 곡\", \"유튜브 재생해\" 같은 미디어 명령만 받아요. "
                + "그 외 말은 영상 소리로 보고 무시해요.", 13, SUB, false);
        mediaDesc.setPadding(0, dp(4), 0, 0);
        v4Card.addView(mediaDesc);
        root.addView(v4Card);

        // 팝업 카드: 작은 팝업 + 말풍선 대답 + 조용히 (음성 대답/삐 소리 기본 꺼짐)
        LinearLayout v42Card = card();
        v42Card.addView(label("🫧 아이보리 유리 팝업 · 🏝️ 얇은 다이나믹 아일랜드 말풍선 (5.3)", 15, TEXT, true));
        TextView v42Desc = label("음성으로 지시하면 허락을 묻지 않고 바로 동작해요. "
                + "대답은 음성이 아니라 말풍선으로 보여줘서 주변에 시끄럽지 않아요. "
                + "다른 앱을 쓸 때는 살짝 직사각형 아이보리 유리 팝업이 화면에 떠 있어요. "
                + "팝업을 누르면 이퀄라이저가 초록색으로 듣기 시작하고, 다시 누르면 빨개지며 꺼져요. ✕ 버튼은 없어요. "
                + "팝업은 끌어서 옮길 수 있고, 길게 누르면 KaiVoice 앱이 열려요. "
                + "듣기 시작/종료 소리는 나지 않고, 조용하면 자동으로 듣기를 멈춰요. "
                + "한 번 멈추면 시작 버튼이나 팝업을 누르기 전까지 다른 버튼을 눌러도 다시 듣지 않아요.", 13, SUB, false);
        v42Desc.setPadding(0, dp(6), 0, 0);
        v42Card.addView(v42Desc);

        Switch circleSwitch = new Switch(this);
        circleSwitch.setText("🫧 작은 유리 팝업 띄우기");
        circleSwitch.setTextSize(16); circleSwitch.setTextColor(TEXT);
        circleSwitch.setTypeface(Typeface.DEFAULT_BOLD);
        circleSwitch.setChecked(floatingCircle());
        circleSwitch.setPadding(0, dp(16), 0, 0);
        circleSwitch.setOnCheckedChangeListener((b, checked) -> {
            prefs.edit().putBoolean("floating_circle", checked).apply();
            if (checked) {
                if (BubbleService.canShow(this)) {
                    toast("다른 앱으로 나가면 팝업이 떠요.");
                } else {
                    toast("먼저 \"다른 앱 위에 표시\" 허용이 필요해요.");
                    try {
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName())));
                    } catch (Exception e) {
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
                    }
                }
            } else {
                BubbleService.hideCircle(this);
                toast("팝업을 껐어요.");
            }
        });
        v42Card.addView(circleSwitch);
        TextView circleDesc = label("켜져 있으면 다른 앱 위에 살짝 직사각형 유리 팝업이 떠요. "
                + "\"다른 앱 위에 표시\" 허용이 필요해요. 위 설정 카드의 말풍선 허용 버튼으로도 켤 수 있어요.", 13, SUB, false);
        circleDesc.setPadding(0, dp(4), 0, 0);
        v42Card.addView(circleDesc);

        TextView islandDesc = label("대답 말풍선은 화면 위쪽 카메라에 가깝게 "
                + "다이나믹 아일랜드 모양으로만 나와요. 아래쪽 말풍선은 없어요. "
                + "글이 길면 알약이 아래로 늘어나고, 끝나면 작게 줄어들며 사라져요.", 13, SUB, false);
        islandDesc.setPadding(0, dp(12), 0, 0);
        v42Card.addView(islandDesc);

        Switch ttsSwitch = new Switch(this);
        ttsSwitch.setText("🔊 음성으로 대답하기");
        ttsSwitch.setTextSize(16); ttsSwitch.setTextColor(TEXT);
        ttsSwitch.setTypeface(Typeface.DEFAULT_BOLD);
        ttsSwitch.setChecked(ttsEnabled());
        ttsSwitch.setPadding(0, dp(16), 0, 0);
        ttsSwitch.setOnCheckedChangeListener((b, checked) -> {
            prefs.edit().putBoolean("tts_enabled", checked).apply();
            if (checked && tts == null) initTts();
            if (!checked && tts != null) { tts.stop(); ttsSpeaking.set(false); }
            toast(checked ? "음성 대답을 켰어요." : "음성 대답을 껐어요. 말풍선으로만 대답해요.");
        });
        v42Card.addView(ttsSwitch);
        TextView ttsDesc = label("기본은 꺼져 있어요. 꺼져 있으면 대답은 말풍선으로만 나와요.", 13, SUB, false);
        ttsDesc.setPadding(0, dp(4), 0, 0);
        v42Card.addView(ttsDesc);

        root.addView(v42Card);

        // 4.8/4.9 카드: 음성 인식 정확도 (모든 언어)
        LinearLayout v48Card = card();
        v48Card.addView(label(t("asr_title"), 15, TEXT, true));
        TextView v48Desc = label(t("asr_desc"), 13, SUB, false);
        v48Desc.setPadding(0, dp(6), 0, 0);
        v48Card.addView(v48Desc);
        recogInfoView = label(String.format(Locale.getDefault(), t("recog_lang_info"),
                Lang.effectiveTag(langTag()), Locale.getDefault().toLanguageTag()), 13, SUB, false);
        recogInfoView.setPadding(0, dp(8), 0, 0);
        v48Card.addView(recogInfoView);
        detectedLangView = label("", 13, SUB, false);
        detectedLangView.setPadding(0, dp(4), 0, 0);
        v48Card.addView(detectedLangView);
        refreshDetectedLangView();
        addGuardSwitch(v48Card, "gemini_audio", "gemini_audio_desc", "gemini_audio", true,
                () -> {
                    // 방식이 바뀌면 듣던 세션을 끊고 새 방식으로 다시 듣는다
                    stopListeningOnly();
                    finishListenMedia("settingsRestart");
                    if (voiceMode.get() && !running.get() && !listeningHalted()) {
                        restartListening(150);
                    }
                });
        addGuardSwitch(v48Card, "asr_lang_detect", "asr_lang_detect_desc", "asr_lang_detect", true,
                () -> {
                    langDetectUnsupported = false;
                    detectedLangTag = "";
                    refreshDetectedLangView();
                    if (voiceMode.get() && !running.get()) {
                        stopListeningOnly();
                        finishListenMedia("settingsRestart");
                        restartListening(150);
                    }
                });
        if (Build.VERSION.SDK_INT < 34) {
            TextView noDetect = label(t("lang_detect_unsupported"), 13, SUB, false);
            noDetect.setPadding(0, dp(4), 0, 0);
            v48Card.addView(noDetect);
        }
        addGuardSwitch(v48Card, "asr_correct", "asr_correct_desc", "asr_correct", true, null);
        root.addView(v48Card);

        // 진단 기록 카드 (7.5: 배터리 절전 항목 제거)
        LinearLayout diagCard = card();
        diagCard.addView(label(t("diag_title"), 15, TEXT, true));
        TextView diagDesc = label(t("diag_desc"), 13, SUB, false);
        diagDesc.setPadding(0, dp(6), 0, 0);
        diagCard.addView(diagDesc);
        diagView = label("", 12, SUB, false);
        diagView.setPadding(dp(12), dp(10), dp(12), dp(10));
        diagView.setBackground(rounded(Color.parseColor("#F8FAFC"), 12));
        LinearLayout.LayoutParams dvlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dvlp.setMargins(0, dp(12), 0, 0);
        diagView.setLayoutParams(dvlp);
        diagCard.addView(diagView);
        Button diagCopy = primaryButton(t("diag_copy"), NAVY);
        diagCopy.setOnClickListener(v -> copyDiagLog());
        diagCard.addView(diagCopy);
        Button diagShare = primaryButton(t("diag_share"), GREEN);
        diagShare.setOnClickListener(v -> shareDiagLog());
        diagCard.addView(diagShare);
        Button diagClear = primaryButton(t("diag_clear"), SUB);
        diagClear.setOnClickListener(v -> {
            DiagLog.clear();
            DiagLog.log("diag", "기록 지움");
            refreshDiagView();
            toast(t("diag_cleared"));
        });
        diagCard.addView(diagClear);
        root.addView(diagCard);
        refreshDiagView();

        TextView footer = label(t("footer"), 12, SUB, false);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(dp(24), dp(16), dp(24), dp(32));
        root.addView(footer);

        setContentView(scroll);
    }

    // ---------- 5.4: 진단 기록 / 배터리 / 접근성 상태 ----------

    /** 죽을 때도 이유가 기록에 남게 (원래 핸들러로 넘겨 동작은 그대로) */
    private void installCrashLogger() {
        if (crashLoggerInstalled) return;
        crashLoggerInstalled = true;
        Thread.UncaughtExceptionHandler prev =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread th, Throwable e) {
                try {
                    DiagLog.log("crash", th.getName() + ": " + e);
                    StackTraceElement[] st = e.getStackTrace();
                    for (int i = 0; i < Math.min(6, st.length); i++) {
                        DiagLog.log("crash", "  at " + st[i]);
                    }
                } catch (Exception ignored) { }
                if (prev != null) prev.uncaughtException(th, e);
            }
        });
    }

    /** 접근성이 설정에서 켜져 있는지 (서비스 인스턴스와 별개로 확인, 5.4) */
    private boolean accessibilityEnabledInSettings() {
        try {
            String enabled = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled == null) return false;
            String mine = getPackageName() + "/"
                    + PilotAccessibilityService.class.getName();
            String mineShort = getPackageName() + "/.PilotAccessibilityService";
            for (String part : enabled.split(":")) {
                if (part.equalsIgnoreCase(mine) || part.equalsIgnoreCase(mineShort)) {
                    return true;
                }
            }
        } catch (Exception ignored) { }
        return false;
    }

    private boolean batteryExempt() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    /** 복사/공유용 진단 전문: 기기 정보 + 현재 상태 + 기록 (키는 마스킹만) */
    private String diagReport() {
        StringBuilder sb = new StringBuilder();
        sb.append(DiagLog.deviceInfo(this)).append('\n');
        sb.append("lang=").append(langTag())
                .append(" effective=").append(Lang.effectiveTag(langTag()))
                .append(" halted=").append(listeningHalted())
                .append(" voiceMode=").append(voiceMode.get())
                .append(" running=").append(running.get())
                .append(" ownVoiceOnly=").append(ownVoiceOnly())
                .append(" enrolledPitch=").append(Math.round(enrolledPitch()))
                .append('\n');
        sb.append("mic=").append(checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED)
                .append(" overlay=").append(BubbleService.canShow(this))
                .append(" a11yInstance=")
                .append(PilotAccessibilityService.instance != null)
                .append(" a11yEnabled=").append(accessibilityEnabledInSettings())
                .append(" batteryExempt=").append(batteryExempt())
                .append(" key=").append(maskedKey(prefs.getString("api_key", "")))
                .append(" keySavedAt=").append(keySavedTimeText())
                .append('\n');
        sb.append("----\n");
        String tail = DiagLog.tail(200);
        sb.append(tail.isEmpty() ? "(기록 없음)" : tail);
        return sb.toString();
    }

    private void refreshDiagView() {
        if (diagView == null) return;
        String tail = DiagLog.tail(30);
        final String text = tail.isEmpty() ? t("diag_empty") : tail;
        ui.post(() -> { if (diagView != null) diagView.setText(text); });
    }

    private void copyDiagLog() {
        try {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("KaiVoice diag", diagReport()));
                toast(t("diag_copied"));
                DiagLog.log("diag", "기록 복사함");
            }
        } catch (Exception e) {
            toast(t("diag_empty"));
        }
    }

    private void shareDiagLog() {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_SUBJECT, "KaiVoice 진단 기록");
            i.putExtra(Intent.EXTRA_TEXT, diagReport());
            startActivity(Intent.createChooser(i, t("diag_share")));
            DiagLog.log("diag", "기록 공유함");
        } catch (Exception e) {
            copyDiagLog();
        }
    }

    private void refreshLangView() {
        String tag = langTag();
        langView.setText("🌐 " + Lang.nativeNameFor(tag)
                + ("auto".equals(tag) ? " (" + Lang.effectiveTag(tag) + ")" : " (" + tag + ")"));
        // 5.7: 직접 고른 언어가 폰 언어와 달라도 의도한 선택이므로
        // 빨간 경고 대신 "선택한 언어로 듣고 있어요" 긍정 안내를 보여준다.
        if (langInfoView != null) {
            String recogLang = Lang.localeFor(tag).getLanguage();
            String phoneLang = Locale.getDefault().getLanguage();
            if (Lang.isExplicit(tag) && !recogLang.equals(phoneLang)) {
                langInfoView.setText(String.format(Locale.getDefault(), t("lang_chosen_ok"),
                        Lang.nativeNameFor(tag)));
                langInfoView.setVisibility(View.VISIBLE);
            } else {
                langInfoView.setVisibility(View.GONE);
            }
        }
        if (recogInfoView != null) {
            recogInfoView.setText(String.format(Locale.getDefault(), t("recog_lang_info"),
                    Lang.effectiveTag(tag), Locale.getDefault().toLanguageTag()));
        }
        refreshDetectedLangView();
    }

    /** 4.9: 감지된 언어를 설정 카드에 표시 */
    private void refreshDetectedLangView() {
        if (detectedLangView == null) return;
        // 5.3: 언어를 직접 골랐으면 감지 결과 대신 고정 언어를 보여준다
        final String text = Lang.isExplicit(langTag())
                ? String.format(Locale.getDefault(), t("lang_fixed"),
                        Lang.displayNameForTag(Lang.effectiveTag(langTag())))
                : detectedLangTag == null || detectedLangTag.isEmpty()
                ? t("detected_lang_none")
                : String.format(Locale.getDefault(), t("detected_lang"),
                        Lang.displayNameForTag(detectedLangTag));
        ui.post(() -> { if (detectedLangView != null) detectedLangView.setText(text); });
    }

    /** 인식 결과/부분 결과에서 감지 언어를 꺼내 저장·표시 (API 34+ 기기만 값을 줌) */
    private void noteDetectedLanguage(Bundle results) {
        // 5.3: 언어를 직접 골랐으면 감지 결과를 무시한다 (선택 언어 우선).
        // 한국어로 골랐는데 "감지된 언어: English" 같은 메시지가 뜨지 않게 한다.
        if (Lang.isExplicit(langTag())) {
            detectedLangTag = Lang.effectiveTag(langTag());
            refreshDetectedLangView();
            return;
        }
        if (results == null || Build.VERSION.SDK_INT < 34) return;
        String tag = results.getString(SpeechRecognizer.DETECTED_LANGUAGE);
        if (tag == null || tag.trim().isEmpty()) return;
        tag = tag.trim();
        if (!tag.equals(detectedLangTag)) {
            detectedLangTag = tag;
            appendLog("🌐 " + String.format(Locale.getDefault(), t("detected_lang"),
                    Lang.displayNameForTag(tag)));
        }
        refreshDetectedLangView();
    }

    /** 보호 기능 스위치 한 줄 (제목 + 쉬운 설명) */
    private Switch addGuardSwitch(LinearLayout card, String titleKey, String descKey,
                                  String prefKey, boolean def, Runnable onChange) {
        Switch sw = new Switch(this);
        sw.setText(t(titleKey));
        sw.setTextSize(16);
        sw.setTextColor(TEXT);
        sw.setTypeface(Typeface.DEFAULT_BOLD);
        sw.setChecked(prefs.getBoolean(prefKey, def));
        sw.setPadding(0, dp(14), 0, 0);
        sw.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean(prefKey, checked).apply();
            if ("guard_media".equals(prefKey) && !checked && mediaPaused.get()) {
                mediaPaused.set(false);
                restartListening(120);
            }
            if (onChange != null) onChange.run();
        });
        card.addView(sw);
        TextView desc = label(t(descKey), 13, SUB, false);
        desc.setPadding(0, dp(4), 0, 0);
        card.addView(desc);
        return sw;
    }

    // ---------- API 키 저장 확인 (5.2) ----------

    /** 키를 앞 4자리·뒤 4자리만 보이게 가린다. 전체 키는 절대 표시하지 않는다. */
    private static String maskedKey(String key) {
        if (key == null) return "";
        String k = key.trim();
        if (k.length() >= 12) return k.substring(0, 4) + "••••" + k.substring(k.length() - 4);
        if (k.length() >= 6) return k.substring(0, 2) + "••••" + k.substring(k.length() - 2);
        return "••••";
    }

    private String keySavedTimeText() {
        long at = prefs.getLong("api_key_saved_at", 0L);
        if (at <= 0) return null;
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                .format(new Date(at));
    }

    /**
     * 저장된 키 상태를 설정 카드에 분명히 표시한다.
     * 키가 없으면 "아직 저장 안 됐어요", 있으면 마스킹된 키와 저장 시간,
     * 입력칸 내용이 저장된 키와 다르면 아직 저장 안 됐다고 알려준다.
     */
    private void refreshKeyStatus() {
        if (keyStatusView == null) return;
        String saved = prefs.getString("api_key", "").trim();
        String input = keyInput == null ? "" : keyInput.getText().toString().trim();
        final String text;
        final int color;
        final int bg;
        if (saved.isEmpty()) {
            text = t("key_not_saved");
            color = RED;
            bg = Color.parseColor("#FEF2F2");
        } else {
            String when = keySavedTimeText();
            String base = when == null
                    ? String.format(Locale.getDefault(), t("key_status_saved_notime"), maskedKey(saved))
                    : String.format(Locale.getDefault(), t("key_status_saved"), maskedKey(saved), when);
            if (!input.isEmpty() && !input.equals(saved)) {
                text = base + "\n" + t("key_unsaved_change");
                color = Color.parseColor("#B45309");
                bg = Color.parseColor("#FFFBEB");
            } else {
                text = base;
                color = GREEN;
                bg = Color.parseColor("#ECFDF5");
            }
        }
        final boolean hasKey = !saved.isEmpty();
        ui.post(() -> {
            if (keyStatusView == null) return;
            keyStatusView.setText(text);
            keyStatusView.setTextColor(color);
            keyStatusView.setBackground(rounded(bg, 12));
            if (keyTestButton != null && !keyTesting.get()) {
                keyTestButton.setEnabled(hasKey);
                keyTestButton.setAlpha(hasKey ? 1f : 0.45f);
            }
            if (keyDeleteButton != null) {
                keyDeleteButton.setEnabled(hasKey);
                keyDeleteButton.setAlpha(hasKey ? 1f : 0.45f);
            }
        });
    }

    /** 키 저장: 실제로 저장됐는지 다시 읽어 확인한 뒤 분명히 알려준다. */
    private void saveApiKey() {
        String key = keyInput == null ? "" : keyInput.getText().toString().trim();
        if (key.isEmpty()) {
            // 빈 칸으로 저장하면 기존 키까지 지워지는 오해를 막는다. 삭제는 삭제 버튼으로.
            toast(t("key_empty_warn"));
            addBubble(t("key_empty_warn"), false);
            setStatus(t("key_empty_warn"));
            refreshKeyStatus();
            return;
        }
        long now = System.currentTimeMillis();
        boolean ok = prefs.edit()
                .putString("api_key", key)
                .putLong("api_key_saved_at", now)
                .remove("api_cooldown_until")
                .remove("api_cooldown_until_agent")
                .remove("api_cooldown_until_transcribe")
                .remove("api_cooldown_kind_agent")
                .remove("api_cooldown_kind_transcribe")
                .commit();
        if (ok) GeminiClient.clearCooldown();   // 8.3: 새 키는 쿨다운 없음
        // 저장한 값을 다시 읽어 정말 들어갔는지 확인
        String reread = prefs.getString("api_key", "").trim();
        refreshKeyStatus();
        if (ok && key.equals(reread)) {
            String msg = t("key_saved_ok") + "\n"
                    + String.format(Locale.getDefault(), t("key_status_saved"),
                            maskedKey(key), keySavedTimeText());
            toast(t("key_saved_ok"));
            addBubble(msg, false);
            setStatus(t("key_saved_ok"));
            appendLog(msg);
        } else {
            DiagLog.log("key", "저장 확인 실패 masked=" + maskedKey(key));
            toast(t("key_save_fail"));
            addBubble(t("key_save_fail"), false);
            setStatus(t("key_save_fail"));
        }
    }

    /** 저장된 키로 Gemini에 가벼운 요청을 보내 정상 작동하는지 확인한다. */
    private void testApiKey() {
        String saved = prefs.getString("api_key", "").trim();
        String input = keyInput == null ? "" : keyInput.getText().toString().trim();
        if (saved.isEmpty()) {
            toast(t("key_not_saved"));
            addBubble(t("key_not_saved"), false);
            refreshKeyStatus();
            return;
        }
        if (!input.isEmpty() && !input.equals(saved)) {
            // 테스트 대상이 저장된 키인지 입력칸 키인지 헷갈리지 않게 먼저 저장하게 한다
            toast(t("key_unsaved_change"));
            addBubble(t("key_unsaved_change"), false);
            refreshKeyStatus();
            return;
        }
        if (!keyTesting.compareAndSet(false, true)) return;
        ui.post(() -> {
            if (keyTestButton != null) {
                keyTestButton.setEnabled(false);
                keyTestButton.setAlpha(0.45f);
                keyTestButton.setText(t("key_testing"));
            }
        });
        setStatus(t("key_testing"));
        addBubble(t("key_testing"), false);
        new Thread(() -> {
            String result;
            boolean success;
            try {
                GeminiClient.testKey(saved);
                success = true;
                result = t("key_test_ok") + "\n"
                        + String.format(Locale.getDefault(),
                                t("key_status_saved_notime").split("\n")[0],
                                maskedKey(saved));
            } catch (Exception e) {
                success = false;
                String reason = GeminiClient.isQuotaError(e)
                        ? quotaBubbleMessage() : e.getMessage();
                if (GeminiClient.isQuotaError(e)) syncCooldownPref();
                if (reason == null || reason.trim().isEmpty()
                        || e instanceof java.io.IOException) {
                    reason = t("key_test_netfail");
                }
                result = String.format(Locale.getDefault(), t("key_test_fail"), reason);
            }
            final String show = result;
            keyTesting.set(false);
            ui.post(() -> {
                if (keyTestButton != null) keyTestButton.setText(t("key_test_btn"));
                refreshKeyStatus();
            });
            toast(show.split("\n")[0]);
            addBubble(show, false);
            setStatus(show.split("\n")[0]);
            appendLog(show);
        }).start();
    }

    /** 저장된 키 삭제: 중요한 동작이라 한 번 확인하고, 지운 뒤 분명히 알려준다. */
    private void deleteApiKey() {
        String saved = prefs.getString("api_key", "").trim();
        if (saved.isEmpty()) {
            toast(t("key_not_saved"));
            addBubble(t("key_not_saved"), false);
            refreshKeyStatus();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(t("key_delete_title"))
                .setMessage(String.format(Locale.getDefault(), t("key_delete_msg"), maskedKey(saved)))
                .setPositiveButton(t("key_delete_btn"), (d, w) -> {
                    prefs.edit().remove("api_key").remove("api_key_saved_at").commit();
                    if (keyInput != null) keyInput.setText("");
                    refreshKeyStatus();
                    toast(t("key_deleted"));
                    addBubble(t("key_deleted") + "\n" + t("key_not_saved"), false);
                    setStatus(t("key_deleted"));
                    appendLog(t("key_deleted"));
                })
                .setNegativeButton(t("no"), null)
                .show();
    }

    // ---------- Groq 키 (8.3 선택 폴백) ----------

    private String groqApiKey() {
        return prefs.getString("groq_api_key", "").trim();
    }

    /** Groq 전사 폴백을 지금 쓸 수 있는지 (키 있음 + Groq 쿨다운 아님). */
    private boolean groqFallbackAvailable() {
        return !groqApiKey().isEmpty() && !GroqClient.cooldownActive();
    }

    private void refreshGroqKeyStatus() {
        if (groqKeyStatusView == null) return;
        String saved = groqApiKey();
        String input = groqKeyInput == null ? ""
                : groqKeyInput.getText().toString().trim();
        final String text;
        final int color;
        final int bg;
        if (saved.isEmpty()) {
            text = t("groq_not_saved");
            color = SUB;
            bg = Color.parseColor("#F3F4F6");
        } else if (!input.isEmpty() && !input.equals(saved)) {
            text = String.format(Locale.getDefault(),
                    t("groq_status_saved"), maskedKey(saved))
                    + "\n" + t("key_unsaved_change");
            color = Color.parseColor("#B45309");
            bg = Color.parseColor("#FFFBEB");
        } else {
            text = String.format(Locale.getDefault(),
                    t("groq_status_saved"), maskedKey(saved));
            color = GREEN;
            bg = Color.parseColor("#ECFDF5");
        }
        final boolean hasKey = !saved.isEmpty();
        ui.post(() -> {
            if (groqKeyStatusView == null) return;
            groqKeyStatusView.setText(text);
            groqKeyStatusView.setTextColor(color);
            groqKeyStatusView.setBackground(rounded(bg, 12));
            if (groqKeyTestButton != null && !groqKeyTesting.get()) {
                groqKeyTestButton.setEnabled(hasKey);
                groqKeyTestButton.setAlpha(hasKey ? 1f : 0.45f);
            }
            if (groqKeyDeleteButton != null) {
                groqKeyDeleteButton.setEnabled(hasKey);
                groqKeyDeleteButton.setAlpha(hasKey ? 1f : 0.45f);
            }
        });
    }

    private void saveGroqKey() {
        String key = groqKeyInput == null ? ""
                : groqKeyInput.getText().toString().trim();
        if (key.isEmpty()) {
            toast(t("key_empty_warn"));
            addBubble(t("key_empty_warn"), false);
            refreshGroqKeyStatus();
            return;
        }
        boolean ok = prefs.edit().putString("groq_api_key", key).commit();
        if (ok) GroqClient.clearCooldown();
        String reread = groqApiKey();
        refreshGroqKeyStatus();
        if (ok && key.equals(reread)) {
            String msg = t("groq_saved_ok") + "\n"
                    + String.format(Locale.getDefault(),
                            t("groq_status_saved"), maskedKey(key));
            toast(t("groq_saved_ok"));
            addBubble(msg, false);
            setStatus(t("groq_saved_ok"));
            appendLog(msg);
        } else {
            DiagLog.log("key", "Groq 키 저장 확인 실패 masked="
                    + maskedKey(key));
            toast(t("key_save_fail"));
            addBubble(t("key_save_fail"), false);
        }
    }

    /** 8.4: 저장된 Groq 키 테스트 (Gemini 키 테스트와 같은 방식). */
    private void testGroqKey() {
        String saved = groqApiKey();
        String input = groqKeyInput == null ? ""
                : groqKeyInput.getText().toString().trim();
        if (saved.isEmpty()) {
            toast(t("groq_not_saved"));
            addBubble(t("groq_not_saved"), false);
            refreshGroqKeyStatus();
            return;
        }
        if (!input.isEmpty() && !input.equals(saved)) {
            toast(t("key_unsaved_change"));
            addBubble(t("key_unsaved_change"), false);
            refreshGroqKeyStatus();
            return;
        }
        if (!groqKeyTesting.compareAndSet(false, true)) return;
        ui.post(() -> {
            if (groqKeyTestButton != null) {
                groqKeyTestButton.setEnabled(false);
                groqKeyTestButton.setAlpha(0.45f);
                groqKeyTestButton.setText(t("groq_key_testing"));
            }
        });
        setStatus(t("groq_key_testing"));
        addBubble(t("groq_key_testing"), false);
        new Thread(() -> {
            String result;
            try {
                GroqClient.testKey(saved);
                result = t("groq_key_test_ok") + "\n"
                        + String.format(Locale.getDefault(),
                                t("groq_status_saved"), maskedKey(saved));
            } catch (Exception e) {
                String reason = e.getMessage();
                if (reason == null || reason.trim().isEmpty()
                        || e instanceof java.io.IOException) {
                    reason = t("key_test_netfail");
                }
                result = String.format(Locale.getDefault(),
                        t("groq_key_test_fail"), reason);
            }
            final String show = result;
            groqKeyTesting.set(false);
            ui.post(() -> {
                if (groqKeyTestButton != null) {
                    groqKeyTestButton.setText(t("groq_key_test_btn"));
                }
                refreshGroqKeyStatus();
            });
            toast(show.split("\n")[0]);
            addBubble(show, false);
            setStatus(show.split("\n")[0]);
            appendLog(show);
        }).start();
    }

    private void deleteGroqKey() {
        String saved = groqApiKey();
        if (saved.isEmpty()) {
            toast(t("groq_not_saved"));
            refreshGroqKeyStatus();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(t("groq_delete_btn"))
                .setMessage(String.format(Locale.getDefault(),
                        t("key_delete_msg"), maskedKey(saved)))
                .setPositiveButton(t("groq_delete_btn"), (d, w) -> {
                    prefs.edit().remove("groq_api_key").commit();
                    if (groqKeyInput != null) groqKeyInput.setText("");
                    GroqClient.clearCooldown();
                    refreshGroqKeyStatus();
                    toast(t("groq_deleted"));
                    addBubble(t("groq_deleted"), false);
                    setStatus(t("groq_deleted"));
                })
                .setNegativeButton(t("no"), null)
                .show();
    }

    private void refreshVoiceStatus() {
        if (voiceStatusView == null) return;
        boolean enrolled = enrolledPitch() > 0;
        if (ownVoiceOnly() && enrolled) {
            voiceStatusView.setText(String.format(Locale.getDefault(),
                    t("own_voice_status_enrolled"), Math.round(enrolledPitch())));
            voiceStatusView.setTextColor(GREEN);
        } else if (ownVoiceOnly()) {
            voiceStatusView.setText(t("own_voice_status_unenrolled"));
            voiceStatusView.setTextColor(GREEN);
        } else {
            voiceStatusView.setText(enrolled
                    ? String.format(Locale.getDefault(), t("voice_pitch_info"),
                            Math.round(enrolledPitch()))
                    : t("voice_not_enrolled"));
            voiceStatusView.setTextColor(enrolled ? GREEN : SUB);
        }
    }

    /** 내 목소리 등록: 5초 녹음해 음높이 저장. 실패하면 이유를 알려주고 다시 시도할 수 있다. */
    private void enrollVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            toast(t("voice_fail_perm"));
            addBubble(t("voice_fail_perm"), false);
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(t("voice_enroll"))
                .setMessage(t("voice_enroll_msg"))
                .setPositiveButton(t("voice_enroll_start"), (d, w) -> recordVoiceForEnroll(1))
                .setNegativeButton(t("no"), null)
                .show();
    }

    /** 등록 녹음 한 번. 실패하면 자동으로 한 번 더 기회를 주고, 그래도 안 되면 이유+다시 시도 버튼. */
    private void recordVoiceForEnroll(int attempt) {
        boolean wasVoice = voiceMode.get();
        voiceMode.set(false);
        stopListeningOnly();
        finishListenMedia("voiceEnroll");
        gateStop.set(false);
        final int seconds = 5;
        final long startedAt = System.currentTimeMillis();
        // 남은 시간과 실시간 음량 막대를 화면에 보여준다 (목소리가 잡히는지 눈으로 확인)
        Runnable ticker = new Runnable() {
            @Override public void run() {
                long leftMs = seconds * 1000L - (System.currentTimeMillis() - startedAt);
                if (leftMs < 0) return;
                int bars = Math.min(10, Math.round(VoicePrint.lastLevel * 120));
                StringBuilder bar = new StringBuilder();
                for (int i = 0; i < 10; i++) bar.append(i < bars ? "█" : "░");
                setStatus(String.format(Locale.getDefault(), t("voice_enroll_rec"),
                        (int) Math.ceil(leftMs / 1000.0)) + "\n🔊 " + bar);
                ui.postDelayed(this, 200);
            }
        };
        ui.post(ticker);
        new Thread(() -> {
            VoicePrint.Result r = VoicePrint.record(seconds, gateStop);
            ui.removeCallbacks(ticker);
            ui.post(() -> {
                if (r.error == VoicePrint.OK && r.pitch > 0) {
                    prefs.edit().putFloat("voice_pitch", r.pitch).apply();
                    refreshVoiceStatus();
                    String msg = t("voice_enroll_done") + " ("
                            + String.format(Locale.getDefault(), t("voice_pitch_info"),
                                    Math.round(r.pitch)) + ")";
                    toast(msg);
                    addBubble(msg, false);
                    setStatus(msg);
                    if (wasVoice) ui.postDelayed(this::startVoiceMode, 1500);
                } else if (attempt < 2) {
                    // 한 번 더 자동으로 기회 주기 (조금 더 크게 말하라고 안내)
                    String msg = voiceFailMessage(r) + "\n" + t("voice_enroll_msg");
                    addBubble(msg, false);
                    setStatus(msg);
                    ui.postDelayed(() -> recordVoiceForEnroll(attempt + 1), 2500);
                } else {
                    String msg = voiceFailMessage(r);
                    toast(msg);
                    addBubble(msg, false);
                    setStatus(msg);
                    new AlertDialog.Builder(this)
                            .setTitle(t("voice_enroll"))
                            .setMessage(msg)
                            .setPositiveButton(t("voice_enroll_retry"),
                                    (d, w) -> recordVoiceForEnroll(1))
                            .setNegativeButton(t("no"), (d, w) -> {
                                if (wasVoice) startVoiceMode();
                            })
                            .show();
                }
            });
        }).start();
    }

    /** 실패 이유를 쉬운 말로 */
    private String voiceFailMessage(VoicePrint.Result r) {
        switch (r.error) {
            case VoicePrint.TOO_QUIET: return t("voice_fail_quiet");
            case VoicePrint.NO_PITCH: return t("voice_fail_nopitch");
            case VoicePrint.MIC_ERROR: return t("voice_fail_mic");
            default: return t("voice_enroll_fail");
        }
    }

    /** 등록 후 확인 테스트: 지금 목소리가 등록한 목소리와 같은지 비교해 보여준다 */
    private void testVoice() {
        if (enrolledPitch() <= 0) {
            toast(t("voice_not_enrolled"));
            addBubble(t("voice_not_enrolled"), false);
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            toast(t("voice_fail_perm"));
            addBubble(t("voice_fail_perm"), false);
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(t("voice_test"))
                .setMessage(t("voice_test_msg"))
                .setPositiveButton(t("voice_enroll_start"), (d, w) -> {
                    boolean wasVoice = voiceMode.get();
                    voiceMode.set(false);
                    stopListeningOnly();
                    finishListenMedia("voiceEnroll");
                    gateStop.set(false);
                    final int seconds = 5;
                    final long startedAt = System.currentTimeMillis();
                    Runnable ticker = new Runnable() {
                        @Override public void run() {
                            long leftMs = seconds * 1000L
                                    - (System.currentTimeMillis() - startedAt);
                            if (leftMs < 0) return;
                            int bars = Math.min(10, Math.round(VoicePrint.lastLevel * 120));
                            StringBuilder bar = new StringBuilder();
                            for (int i = 0; i < 10; i++) bar.append(i < bars ? "█" : "░");
                            setStatus(String.format(Locale.getDefault(), t("voice_enroll_rec"),
                                    (int) Math.ceil(leftMs / 1000.0)) + "\n🔊 " + bar);
                            ui.postDelayed(this, 200);
                        }
                    };
                    ui.post(ticker);
                    new Thread(() -> {
                        VoicePrint.Result r = VoicePrint.record(seconds, gateStop);
                        ui.removeCallbacks(ticker);
                        ui.post(() -> {
                            String msg;
                            if (r.error == VoicePrint.OK && r.pitch > 0) {
                                boolean same = VoicePrint.matches(enrolledPitch(), r.pitch);
                                msg = String.format(Locale.getDefault(),
                                        t(same ? "voice_test_ok" : "voice_test_diff"),
                                        Math.round(enrolledPitch()), Math.round(r.pitch));
                            } else {
                                msg = voiceFailMessage(r);
                            }
                            toast(msg);
                            addBubble(msg, false);
                            setStatus(msg);
                            if (wasVoice) ui.postDelayed(this::startVoiceMode, 2000);
                        });
                    }).start();
                })
                .setNegativeButton(t("no"), null)
                .show();
    }

    private void showLanguagePicker() {
        String[] names = new String[Lang.ENTRIES.length];
        int checked = 0;
        for (int i = 0; i < Lang.ENTRIES.length; i++) {
            names[i] = Lang.ENTRIES[i].nativeName
                    + ("auto".equals(Lang.ENTRIES[i].tag) ? "" : "  ·  " + Lang.ENTRIES[i].englishName);
            if (Lang.ENTRIES[i].tag.equals(langTag())) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle("🌐 " + t("language"))
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    prefs.edit().putString("language", Lang.ENTRIES[which].tag).apply();
                    d.dismiss();
                    applyLanguage();
                })
                .setNegativeButton(t("no"), null)
                .show();
    }

    /** 언어 변경 즉시 적용: UI 다시 그리기 + TTS 언어 + 청취 재시작 */
    private void applyLanguage() {
        detectedLangTag = Lang.isExplicit(langTag())
                ? Lang.effectiveTag(langTag()) : "";
        langDetectUnsupported = false;
        buildUi();
        refreshA11yStatus();
        if (ttsReady) tts.setLanguage(Lang.localeFor(langTag()));
        toast(t("lang_saved"));
        setStatus(t("ready"));
        setEq(listeningHalted() ? EqualizerView.OFF : EqualizerView.IDLE);
        if (voiceMode.get() && !running.get()) {
            // 듣던 세션을 끊어야 새 언어가 바로 적용된다 (5.3)
            stopListeningOnly();
            finishListenMedia("settingsRestart");
            restartListening(150);
        }
    }

    private void refreshA11yStatus() {
        if (overlayStatusView != null) {
            boolean ov = BubbleService.canShow(this);
            overlayStatusView.setText(ov ? t("overlay_on") : t("overlay_off"));
            overlayStatusView.setTextColor(ov ? GREEN : SUB);
        }
        if (a11yStatusView == null) return;
        boolean on = PilotAccessibilityService.instance != null;
        boolean enabled = accessibilityEnabledInSettings();
        a11yStatusView.setText(on ? t("a11y_on")
                : enabled ? t("a11y_not_bound") : t("a11y_off"));
        a11yStatusView.setTextColor(on ? GREEN : RED);
    }

    private void showOnboarding() {
        new AlertDialog.Builder(this)
                .setTitle("KaiVoice 👋")
                .setMessage(t("subtitle") + "\n\n1️⃣ " + t("api_key") + "\n2️⃣ " + t("a11y_btn")
                        + "\n3️⃣ 🌐 " + t("language") + "\n\n" + t("hint"))
                .setPositiveButton("OK", (d, w) ->
                        prefs.edit().putBoolean("onboarded", true).apply())
                .setCancelable(false)
                .show();
    }

    // ---------- 음성 전용: 자동 청취 루프 ----------

    private void initTts() {
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                tts.setLanguage(Lang.localeFor(langTag()));
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) {
                        ttsSpeaking.set(true);
                        stopListeningOnly();   // 자기 목소리를 명령으로 듣지 않게
                    }
                    @Override public void onDone(String id) { ttsFinished(); }
                    @Override public void onError(String id) { ttsFinished(); }
                    @Override public void onError(String id, int code) { ttsFinished(); }
                });
                ttsReady = true;
            }
        });
    }

    private void requestTtsAudioFocus() {
        if (audioManager == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                if (audioFocusRequest == null) {
                    audioFocusRequest = new android.media.AudioFocusRequest.Builder(
                            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                            .setAudioAttributes(new AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                    .build())
                            .setOnAudioFocusChangeListener(change ->
                                    DiagLog.log("audio", "focus change " + change))
                            .build();
                }
                audioManager.requestAudioFocus(audioFocusRequest);
            } else {
                audioManager.requestAudioFocus(null, AudioManager.STREAM_MUSIC,
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
            }
        } catch (Exception e) {
            DiagLog.log("audio", "focus 요청 실패: " + e.getMessage());
        }
    }

    private void abandonTtsAudioFocus() {
        if (audioManager == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 26 && audioFocusRequest != null) {
                audioManager.abandonAudioFocusRequest(audioFocusRequest);
            } else {
                audioManager.abandonAudioFocus(null);
            }
        } catch (Exception ignored) { }
    }


    private boolean isYouTubeGoal(String goal) {
        if (goal == null) return false;
        String g = goal.toLowerCase(Locale.ROOT);
        return g.contains("유튜브") || g.contains("youtube");
    }

    private boolean hasPlayInstruction(String goal) {
        if (goal == null) return false;
        if (MediaControl.parse(goal) == MediaControl.PLAY) return true;
        // 7.4: "화면 재생해 줘"처럼 띄어 말해도 명시 재생 지시다.
        String compact = goal.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}]+", "");
        return containsAnyLower(compact, "재생해", "재생하", "틀어줘", "틀어봐",
                "틀어주세요", "playthe", "playit", "pleaseplay", "playvideo",
                "再生して", "播放");
    }

    /** 유튜브를 여는 지시인데 재생 지시는 없는 경우 (6.8) */
    private boolean isYouTubeOpenWithoutPlay(String goal) {
        return isYouTubeGoal(goal) && hasOpenInstruction(goal)
                && !hasPlayInstruction(goal);
    }

    private boolean youtubeForeground() {
        PilotAccessibilityService svc = PilotAccessibilityService.instance;
        return svc != null
                && "com.google.android.youtube".equals(svc.currentPackage());
    }

    /** 8.8: 현재 앱 분류 (패키지 + 화면 단서) */
    private int currentAppClass() {
        PilotAccessibilityService svc = PilotAccessibilityService.instance;
        if (svc == null) return AppClassifier.GENERAL;
        return AppClassifier.classify(svc.currentPackage(),
                svc.screenClueText());
    }

    private String currentPackageName() {
        PilotAccessibilityService svc = PilotAccessibilityService.instance;
        return svc == null ? "" : svc.currentPackage();
    }

    /** 8.8: 영상 재생 지시 문장인지 (상품 클릭 오작동 차단 판정용) */
    private boolean isVideoPlayGoal(String goal) {
        if (goal == null) return false;
        String c = goal.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}]+", "");
        boolean videoWord = containsAnyLower(c, "영상", "동영상", "화면",
                "릴스", "쇼츠", "video", "reels", "shorts");
        boolean playWord = containsAnyLower(c, "재생", "틀어", "play",
                "再生", "播放");
        return videoWord && playWord;
    }

    /** 8.8: 성공한 명령을 시작 앱 기준으로 기억한다. */
    private void recordAppCommand(String goal) {
        try {
            String pkg = commandStartPackage;
            if (pkg == null || pkg.isEmpty()) pkg = currentPackageName();
            if (pkg == null || pkg.isEmpty()
                    || pkg.equals(getPackageName())) return;
            java.util.List<AppCommandMemory.Entry> entries =
                    AppCommandMemory.decode(
                            prefs.getString("app_cmd_memory", ""));
            AppCommandMemory.record(entries, pkg, goal,
                    System.currentTimeMillis());
            prefs.edit().putString("app_cmd_memory",
                    AppCommandMemory.encode(entries)).apply();
            DiagLog.log("memory", "앱별 명령 기억 pkg=" + pkg
                    + " goal=" + goal + " 자주="
                    + AppCommandMemory.topCommands(entries, pkg, 5));
        } catch (Exception ignored) { }
    }

    /** 8.8: 지금 앱에서 자주 쓰는 명령 한 줄 (프롬프트/교정 힌트용) */
    private String frequentCommandsLine() {
        try {
            return AppCommandMemory.promptLine(
                    AppCommandMemory.decode(
                            prefs.getString("app_cmd_memory", "")),
                    currentPackageName());
        } catch (Exception e) {
            return "";
        }
    }

    private boolean youtubeHoldActive() {
        return youtubePausedHold.get()
                && System.currentTimeMillis() < youtubeHoldUntil;
    }

    /** 8.2: 일시정지 결과 콜백 (paused=멈춤 확인, already=이미 멈춤) */
    private interface PauseCallback {
        void done(boolean paused, boolean alreadyPaused);
    }

    /**
     * 8.2: 일시정지를 한 곳에서, 상태 확인 후 딱 한 번만 실행한다.
     *
     * 쇼츠/전체화면에서는 미디어 일시정지 키가 먹지 않아 유지 루프가
     * 키를 77번 반복 전송해도 계속 재생됐다. 그래서 화면 종류를 판정해
     * 쇼츠/전체화면은 화면 중앙을 한 번 탭하고, 일반 영상/음악은 기존
     * 미디어 키를 한 번 보낸다. 어느 쪽이든 먼저 재생 중인지 확인하고
     * (멈춰 있을 때 중앙 탭하면 오히려 재생된다), 실행 뒤 멈췄는지
     * 확인한다. 실패해도 같은 재생 구간에서 자동 반복하지 않는다.
     * 명시 지시는 그때 상태를 다시 확인하고 한 번 시도할 수 있다.
     */
    /** 10.0: 잠금 화면/화면 꺼짐이면 OS 미디어 키만 쓴다. */
    private boolean lockedOrScreenOff() {
        try {
            android.app.KeyguardManager km = (android.app.KeyguardManager)
                    getSystemService(KEYGUARD_SERVICE);
            android.os.PowerManager pm = (android.os.PowerManager)
                    getSystemService(POWER_SERVICE);
            return (km != null && km.isKeyguardLocked())
                    || (pm != null && !pm.isInteractive());
        } catch (Exception e) {
            return false;
        }
    }

    private void requestPauseOnce(String reason, boolean explicit,
                                  PauseCallback cb) {
        requestPauseOnce(reason, explicit, cb, 0);
    }

    private void requestPauseOnce(String reason, boolean explicit,
                                  PauseCallback cb, int retryCount) {
        if (!otherMediaPlayingRaw()) {
            // 이미 멈춰 있음: 중앙 탭/키를 보내면 토글될 수 있어 아무것도 안 한다.
            pauseEpisodeAttempted = false;
            pauseLastVerifiedPaused = true;
            pauseFailLogged = false;
            DiagLog.log("media", "일시정지 안 함 reason=" + reason
                    + " 이미 멈춰 있음");
            if (cb != null) cb.done(true, true);
            return;
        }
        if (pauseInFlight.get()) {
            DiagLog.log("media", "일시정지 겹침 방지 reason=" + reason
                    + " explicit=" + explicit);
            if (explicit && retryCount < 3 && cb != null) {
                // 진행 중인 시도가 끝난 뒤 상태를 보고, 그래도 재생
                // 중이면 명시 지시로서 한 번만 다시 시도한다. 확인이
                // 길어져도 콜백이 사라지지 않게 몇 번까지 기다린다.
                ui.postDelayed(() -> requestPauseOnce(
                        reason + ":afterInFlight", true, cb,
                        retryCount + 1), 1300);
            } else if (cb != null && !explicit) {
                cb.done(false, false);
            }
            return;
        }
        if (!PauseSurface.shouldAttempt(explicit, true, false,
                pauseEpisodeAttempted, pauseLastVerifiedPaused)) {
            if (!pauseFailLogged) {
                pauseFailLogged = true;
                DiagLog.log("media", "일시정지 자동 반복 안 함 reason="
                        + reason + " (같은 재생 구간에서 이미 시도함)");
            }
            if (cb != null) cb.done(false, false);
            return;
        }
        if (!pauseInFlight.compareAndSet(false, true)) {
            if (cb != null) cb.done(false, false);
            return;
        }
        pauseEpisodeAttempted = true;
        pauseLastVerifiedPaused = false;
        pauseFailLogged = false;
        pauseLastActionAt = System.currentTimeMillis();
        new Thread(() -> {
            boolean paused = false;
            try {
                PilotAccessibilityService svc =
                        PilotAccessibilityService.instance;
                int kind = PauseSurface.REGULAR;
                int tapX = -1, tapY = -1;
                if (svc != null && youtubeForeground()) {
                    int[] surf = svc.youtubePauseSurface();
                    kind = surf[0]; tapX = surf[1]; tapY = surf[2];
                }
                // 8.8: 릴스/틱톡 같은 짧은 영상은 미디어 키가 안 먹는
                // 경우가 많아 화면 중앙 탭 토글을 쓴다. 재생 중일 때만
                // 여기 오므로 토글이 일시정지 방향이다.
                int appCls = currentAppClass();
                String pkg = currentPackageName();
                boolean locked = lockedOrScreenOff();
                int profile = AppProfile.of(pkg,
                        PauseSurface.tapToPause(kind));
                boolean shortVideoTap = svc != null && !locked
                        && AppProfile.pauseAction(profile, locked)
                                == AppProfile.ACTION_CENTER_TAP
                        && !youtubeForeground();
                if (locked) {
                    DiagLog.log("media",
                            "잠금/화면꺼짐: OS 미디어 키만 사용 profile="
                                    + AppProfile.label(profile));
                }
                if (shortVideoTap) {
                    android.util.DisplayMetrics dm =
                            getResources().getDisplayMetrics();
                    tapX = PauseSurface.clampCenterX(
                            dm.widthPixels / 2, dm.widthPixels);
                    tapY = PauseSurface.clampCenterY(
                            dm.heightPixels / 2, dm.heightPixels);
                }
                DiagLog.log("media", "일시정지 앱 분류="
                        + AppClassifier.label(appCls) + " pkg=" + pkg
                        + " shortVideoTap=" + shortVideoTap);
                if (!locked
                        && (PauseSurface.tapToPause(kind) || shortVideoTap)
                        && svc != null) {
                    boolean ok = svc.tap(tapX, tapY);
                    DiagLog.log("media", "일시정지 중앙 탭 1회 reason="
                            + reason + " kind="
                            + PauseSurface.kindName(kind) + " ok=" + ok
                            + " x=" + tapX + " y=" + tapY);
                } else {
                    MediaControl.send(this, MediaControl.PAUSE);
                    DiagLog.log("media", "일시정지 미디어 키 1회 reason="
                            + reason + " kind="
                            + PauseSurface.kindName(kind));
                }
                // 상태 확인: 오디오 구성이 늦게 정리될 수 있어 두 번 본다.
                Thread.sleep(900);
                paused = !otherMediaPlayingRaw();
                if (!paused) {
                    Thread.sleep(700);
                    paused = !otherMediaPlayingRaw();
                }
                // 8.8: 영상 앱에서 미디어 키가 안 먹으면 중앙 탭 한 번.
                // 넷플릭스 같은 스트리밍은 탭이 컨트롤만 띄우므로 제외.
                if (!paused && explicit && svc != null && !locked
                        && AppClassifier.isVideo(appCls)
                        && !AppClassifier.isStreaming(pkg)
                        && !PauseSurface.tapToPause(kind)
                        && !shortVideoTap) {
                    android.util.DisplayMetrics dm =
                            getResources().getDisplayMetrics();
                    int cx = PauseSurface.clampCenterX(
                            dm.widthPixels / 2, dm.widthPixels);
                    int cy = PauseSurface.clampCenterY(
                            dm.heightPixels / 2, dm.heightPixels);
                    boolean ok = svc.tap(cx, cy);
                    DiagLog.log("media", "일시정지 영상 앱 중앙 탭 폴백 ok="
                            + ok + " pkg=" + pkg);
                    Thread.sleep(900);
                    paused = !otherMediaPlayingRaw();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                DiagLog.log("media", "일시정지 예외 reason=" + reason
                        + " " + e.getMessage());
            }
            pauseLastVerifiedPaused = paused;
            pauseInFlight.set(false);
            DiagLog.log("media", "일시정지 확인 reason=" + reason
                    + " paused=" + paused);
            if (cb != null) {
                final boolean result = paused;
                ui.post(() -> cb.done(result, false));
            }
        }).start();
    }

    /**
     * 6.8: 유튜브 자동재생 방지. 일정 기간 0.7초마다 확인해 재생이
     * 시작되면 일시정지 키를 보낸다. 사용자가 재생을 지시하면 해제된다.
     * 기간이 지나면 스스로 풀려서, 사용자가 손으로 재생하는 것을
     * 계속 방해하지 않는다.
     */
    private void startYouTubePausedHold(String reason, long durationMs,
                                        boolean announce) {
        // 7.4: 명시 재생 지시 목표에서는 클릭/스크롤이 자동 일시정지
        // 유지를 걸어 재생을 막으면 안 된다. (이전 목표의 hold가 남아
        // clickInYouTube로 재생을 눌러 멈추던 진단 로그 버그)
        if (hasPlayInstruction(currentGoal)
                && (reason.startsWith("click") || reason.startsWith("tap")
                    || reason.startsWith("scroll"))) {
            DiagLog.log("media", "일시정지 유지 시작 차단 reason=" + reason
                    + " goal=" + currentGoal);
            clearYouTubePausedHold("explicitPlayGoal");
            return;
        }
        youtubePausedHold.set(true);
        youtubeHoldStartedAt = System.currentTimeMillis();
        youtubeHoldUntil = youtubeHoldStartedAt + durationMs;
        final int token = ++youtubeHoldToken;
        if (announce) youtubeHoldAnnounced = false;
        DiagLog.log("media", "유튜브 일시정지 유지 시작 reason=" + reason
                + " durationMs=" + durationMs);
        // 6.9: 열리자마자 재생 중이면 0.7초 기다리지 않고 바로 멈춘다.
        ui.post(() -> enforceYouTubePaused(token, reason));
        ui.postDelayed(() -> enforceYouTubePaused(token, reason), 300);
    }

    private void enforceYouTubePaused(int token, String reason) {
        if (token != youtubeHoldToken || !youtubeHoldActive()) {
            if (token == youtubeHoldToken) youtubePausedHold.set(false);
            return;
        }
        if (otherMediaPlayingRaw()) {
            // 8.2: 같은 재생 구간에서는 한 번만 시도한다. 예전에는
            // 0.7초마다 일시정지 키를 반복 전송해 쇼츠에서 77번까지
            // 쌓였다. 쇼츠/전체화면은 중앙 탭, 일반은 미디어 키 1회.
            boolean willAttempt = PauseSurface.shouldAttempt(false, true,
                    pauseInFlight.get(), pauseEpisodeAttempted,
                    pauseLastVerifiedPaused);
            if (willAttempt) {
                // 자동재생을 멈추려 시도할 때만 유지를 연장한다.
                youtubeHoldUntil = System.currentTimeMillis() + 120000;
                DiagLog.log("media", "유튜브 자동재생 일시정지 시도 reason="
                        + reason);
                requestPauseOnce("hold:" + reason, false, null);
            }
        } else if (!pauseInFlight.get()) {
            // 멈춤이 확인되면 다음 자동재생 구간에서 다시 한 번 시도할 수 있다.
            pauseEpisodeAttempted = false;
            pauseLastVerifiedPaused = true;
            pauseFailLogged = false;
        }
        // 이미 멈춰 있던 경우에도, 유튜브가 떠 있고 소리가 없으면
        // 일시정지 상태로 열었다고 한 번 알려준다.
        if (!youtubeHoldAnnounced && youtubeForeground()
                && !otherMediaPlayingRaw()
                && System.currentTimeMillis() - youtubeHoldStartedAt > 1200) {
            youtubeHoldAnnounced = true;
            String msg = "유튜브는 일시정지 상태로 열었어요. "
                    + "재생하려면 \"재생해줘\"라고 말씀하세요.";
            appendLog("⏸ " + msg);
            addBubble(msg, false);
        }
        ui.postDelayed(() -> enforceYouTubePaused(token, reason), 700);
    }

    /** 사용자가 손으로 유튜브를 누르면 일시정지 유지를 푼다 (6.8) */
    public void onYouTubeManualTouch() {
        // 6.9: 유지 시작 직후의 클릭은 에이전트/화면 전환 클릭일 수
        // 있어 손터치로 보지 않는다.
        if (youtubeHoldActive() && !running.get()
                && System.currentTimeMillis() - youtubeHoldStartedAt > 2000) {
            clearYouTubePausedHold("manualTouch");
        }
    }

    private void clearYouTubePausedHold(String reason) {
        if (youtubePausedHold.getAndSet(false)) {
            youtubeHoldToken++;
            youtubeHoldUntil = 0;
            DiagLog.log("media", "유튜브 일시정지 유지 해제 reason=" + reason);
        }
    }

    /**
     * 6.7: 근접 음성 증거가 확인된 onset에서만 미디어를 일시정지한다.
     * 듣기 시작, 무음, 영상 대사만으로는 절대 호출하지 않는다.
     * 원래 멈춰 있던 미디어는 건드리지 않는다.
     */
    /** 명시 재생/자동 재개가 확인된 시각을 기록한다 (9.1 유예 기준) */
    private void noteExplicitPlay(String reason) {
        lastExplicitPlayAt = System.currentTimeMillis();
        ui.postDelayed(() -> lowerVideoVolumeTo40(reason, false), 600);
        DiagLog.log("media", "명시 재생 기록 reason=" + reason
                + " onsetIgnoreMs=" + OnsetPauseGuard.PLAY_GRACE_MS);
    }

    /**
     * 9.1 추가: 영상 볼륨이 높으면 미디어 볼륨을 40%로 내린다.
     * 시스템 볼륨이 70% 이상이거나, 마이크에 영상 소리가 아주
     * 크게 잡힐 때만 동작한다. 이미 40% 이하면 건드리지 않는다.
     */
    private void lowerVideoVolumeTo40(String reason, boolean force) {
        if (audioManager == null) return;
        try {
            int max = audioManager.getStreamMaxVolume(
                    AudioManager.STREAM_MUSIC);
            int cur = audioManager.getStreamVolume(
                    AudioManager.STREAM_MUSIC);
            if (max <= 0) return;
            int percent = Math.round(cur * 100f / max);
            if (!force && !OnsetPauseGuard.shouldLowerVolume(percent)) {
                DiagLog.log("media", "볼륨 유지 reason=" + reason
                        + " percent=" + percent);
                return;
            }
            int target = OnsetPauseGuard.volumeStepForPercent(max,
                    OnsetPauseGuard.TARGET_VOLUME_PERCENT);
            if (cur <= target) {
                DiagLog.log("media", "볼륨 이미 낮음 reason=" + reason
                        + " percent=" + percent);
                return;
            }
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC,
                    target, 0);
            DiagLog.log("media", "영상 볼륨 40%로 내림 reason=" + reason
                    + " fromPercent=" + percent + " step=" + target
                    + "/" + max);
            addBubble("영상 볼륨이 높아서 40으로 내렸어요.", false);
        } catch (Exception e) {
            DiagLog.log("media", "볼륨 내리기 실패: " + e.getMessage());
        }
    }

    private long msSinceExplicitPlay() {
        return lastExplicitPlayAt > 0
                ? System.currentTimeMillis() - lastExplicitPlayAt : -1;
    }

    private boolean pauseMediaForListening(String reason) {
        if (!"speechOnset".equals(reason)) {
            DiagLog.log("media", "일시정지 차단 reason=" + reason
                    + " (근접 음성 onset이 아님)");
            return false;
        }
        if (mediaPausedForListen.get()) return true;
        // 9.1: 재생 직후 유예 시간에는 영상 소리 onset으로 멈추지
        // 않는다. 녹음기가 주인 음높이를 확인해 호출했어도 마찬가지다.
        // (그 사이 "일시정지"라고 말하면 전사 뒤 명시 명령으로 멈춘다.)
        long sincePlay = msSinceExplicitPlay();
        if (OnsetPauseGuard.inPlayGrace(sincePlay)) {
            DiagLog.log("media", "onset 일시정지 차단 reason=playGrace"
                    + " sincePlayMs=" + sincePlay);
            return false;
        }
        boolean playing = otherMediaPlaying();
        mediaWasPlayingBeforeListenPause = playing;
        if (!playing) {
            DiagLog.log("media", "onset 일시정지 안 함 wasPlaying=false");
            return false;
        }
        // 9.1: 자동 재개 여부는 종료 이유(빈 전사/명령 없음인지)로
        // finishListenMedia에서 정한다. 유튜브 화면이라는 이유만으로
        // 막으면 영상 소리에 멈춘 영상이 멈춘 채 남는다.
        mediaSuppressAutoResume = youtubeHoldActive();
        // 8.2: 쇼츠/전체화면은 중앙 탭, 일반은 미디어 키로 한 번만.
        requestPauseOnce("speechOnset", false, null);
        mediaPausedForListen.set(true);
        mediaListenPausedAt = System.currentTimeMillis();
        mediaListenPauseReason = reason;
        DiagLog.log("media", "근접 음성 onset으로 미디어 일시정지 wasPlaying=true");
        return true;
    }

    /**
     * 6.7: onset에서 일시정지한 미디어를 정확히 한 번만 정리한다.
     * 일시정지/재생/다음/이전 명령이나 다른 앱으로 이동하는 명령은
     * 자동 재개를 하지 않는다. 그 외에는 원래 재생 중이었을 때만
     * 한 번 재개한다.
     */
    private void finishListenMedia(String reason) {
        if (!mediaPausedForListen.getAndSet(false)) return;
        boolean wasPlaying = mediaWasPlayingBeforeListenPause;
        boolean holdActive = youtubeHoldActive() || youtubePausedHold.get();
        boolean suppress = mediaSuppressAutoResume || holdActive;
        mediaWasPlayingBeforeListenPause = false;
        mediaSuppressAutoResume = false;
        long heldMs = mediaListenPausedAt > 0
                ? System.currentTimeMillis() - mediaListenPausedAt : -1;
        // 9.1: 빈 전사/명령 없음으로 끝났으면, 듣기 위해 멈췄던
        // 영상을 원래 재생 중이었을 때 자동으로 다시 재생한다.
        // 명시 일시정지·앱 이동·스크롤 같은 실제 명령 뒤에는
        // 재개하지 않고, 유튜브 일시정지 유지 중에도 재개하지 않는다.
        if (!suppress && OnsetPauseGuard.shouldAutoResume(
                reason, wasPlaying, holdActive)) {
            DiagLog.log("media", "자동 재개 reason=" + reason
                    + " pauseReason=" + mediaListenPauseReason
                    + " heldMs=" + heldMs);
            noteExplicitPlay("autoResume:" + reason);
            new Thread(() -> {
                if (otherMediaPlayingRaw()) return;
                MediaControl.send(this, MediaControl.PLAY);
                try { Thread.sleep(700); } catch (InterruptedException ignored) { }
                if (!otherMediaPlayingRaw()) {
                    // 쇼츠/전체화면처럼 키로 안 풀리면 중앙 탭 한 번.
                    // 재생 중이면 탭이 토글해 멈추므로 상태 확인 뒤에만.
                    PilotAccessibilityService svc =
                            PilotAccessibilityService.instance;
                    if (svc != null && youtubeForeground()) {
                        int[] surf = svc.youtubePauseSurface();
                        boolean tapped = svc.tap(surf[1], surf[2]);
                        DiagLog.log("media", "자동 재개 중앙 탭 ok=" + tapped);
                    }
                }
                DiagLog.log("media", "자동 재개 확인 playing="
                        + otherMediaPlayingRaw());
            }).start();
            return;
        }
        DiagLog.log("media", "자동 재개 안 함 reason=" + reason
                + " pauseReason=" + mediaListenPauseReason
                + " wasPlaying=" + wasPlaying
                + " suppress=" + suppress + " heldMs=" + heldMs);
    }

    private void ttsFinished() {
        ttsSpeaking.set(false);
        abandonTtsAudioFocus();
        setEq(EqualizerView.IDLE);
        lastOwnSoundAt = System.currentTimeMillis();
        // 에코가 사라질 시간을 준 뒤 다시 듣기
        ui.postDelayed(this::maybeResumeListening, 400);
    }

    private void maybeResumeListening() {
        if (listeningHalted()) return;
        if (ttsSpeaking.get() || listening.get() || gateRecording.get()) return;
        if (confirmLatch != null) {
            listenOnce();
        } else if (voiceMode.get() && !running.get()) {
            restartListening(200);
        }
    }

    private void speak(String text) {
        // 음성 대답은 설정에서 켠 경우에만. 기본은 말풍선으로만 (주변에 시끄럽지 않게).
        if (!ttsEnabled()) return;
        if (tts == null) { initTts(); return; }
        if (ttsReady && text != null && !text.isEmpty()) {
            stopListeningOnly();
            requestTtsAudioFocus();
            setEq(EqualizerView.SPEAKING);
            ttsSpeaking.set(true);
            lastOwnSoundAt = System.currentTimeMillis();
            int r = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "kaivoice");
            if (r == TextToSpeech.ERROR) {
                ttsSpeaking.set(false);
                setEq(EqualizerView.IDLE);
            }
        }
    }

    /**
     * 인식기 자체의 시작/종료 삐 소리 억제 (4.5).
     * 안드로이드 음성 인식기는 듣기 시작/끝에 "띵" 소리를 내는데 끄는 공식 방법이 없다.
     * 그래서 그 순간만 미디어/시스템/알림 소리를 잠깐 음소거했다가 곧바로 되돌린다.
     * 원래 음소거돼 있던 스트림은 건드리지 않고, 우리가 음소거한 것만 되돌린다.
     */
    private void muteStreams(int[] streams) {
        if (audioManager == null) return;
        for (int stream : streams) {
            try {
                if (!audioManager.isStreamMute(stream)) {
                    audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0);
                    mutedByUs.add(stream);
                }
            } catch (Exception ignored) { }
        }
        persistMutedStreams();
    }

    /** 우리가 음소거한 스트림을 저장해, 앱이 죽어도 다음 실행에서 되돌릴 수 있게 (5.4) */
    private void persistMutedStreams() {
        StringBuilder sb = new StringBuilder();
        for (int stream : mutedByUs) {
            if (sb.length() > 0) sb.append(',');
            sb.append(stream);
        }
        prefs.edit().putString("muted_streams", sb.toString()).apply();
    }

    private void restoreMutedStreams() {
        String saved = prefs.getString("muted_streams", "");
        if (saved == null || saved.isEmpty() || audioManager == null) return;
        for (String part : saved.split(",")) {
            try {
                int stream = Integer.parseInt(part.trim());
                audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0);
            } catch (Exception ignored) { }
        }
        prefs.edit().remove("muted_streams").apply();
        DiagLog.log("audio", "지난 실행의 음소거 복원: " + saved);
    }

    private void muteRecognizerBeep(long restoreAfterMs) {
        // 6.7: 영상·음악 스트림은 음소거하지 않는다. 폴백 인식기 세션이
        // 반복될 때 영상 소리가 스스로 끊겼다 이어지는 것처럼 들릴 수 있다.
        muteStreams(new int[]{AudioManager.STREAM_SYSTEM,
                AudioManager.STREAM_NOTIFICATION});
        ui.removeCallbacks(unmuteRunnable);
        ui.postDelayed(unmuteRunnable, restoreAfterMs);
    }

    /**
     * 듣는 동안 시스템/알림 소리만 계속 음소거한다 (5.3).
     * 종료/오류 삐 소리는 콜백이 온 뒤에 음소거하면 이미 울린 뒤라,
     * 세션 내내 막아 둬야 띡띡 소리가 안 난다.
     * 미디어 소리는 영상·음악이 끊기지 않게 시작/종료 순간에만 막는다.
     */
    private void muteSystemDuringListening() {
        muteStreams(new int[]{AudioManager.STREAM_SYSTEM,
                AudioManager.STREAM_NOTIFICATION});
    }

    /** 시작 삐 소리가 지난 뒤 미디어 소리만 되돌린다 (시스템은 세션 동안 유지) */
    private void unmuteMusicOnly() {
        if (audioManager != null && mutedByUs.remove(AudioManager.STREAM_MUSIC)) {
            persistMutedStreams();
            try {
                audioManager.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
            } catch (Exception ignored) { }
        }
    }

    private void unmuteRecognizerBeep() {
        ui.removeCallbacks(unmuteRunnable);
        ui.removeCallbacks(unmuteMusicRunnable);
        if (audioManager == null) { mutedByUs.clear(); return; }
        for (int stream : new HashSet<>(mutedByUs)) {
            try {
                audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0);
            } catch (Exception ignored) { }
        }
        mutedByUs.clear();
        if (prefs != null) prefs.edit().remove("muted_streams").apply();
    }

    /** 말소리로 볼 수 있는 신호가 오면 무음 판정을 즉시 초기화한다 (5.9). */
    private void noteVoiceActivity(String source, float rmsDb) {
        long now = System.currentTimeMillis();
        boolean hadSilentFails = silentFails > 0;
        silentFails = 0;
        lastVoiceActivityAt = now;
        if (hadSilentFails || now - lastVoiceDiagAt > 15000) {
            lastVoiceDiagAt = now;
            DiagLog.log("mic", "음성 감지 source=" + source
                    + " rms=" + String.format(Locale.US, "%.1f", rmsDb)
                    + " 무음카운터 초기화");
        }
    }

    private String sessionMicSummary() {
        String max = sessionRmsSamples > 0
                ? String.format(Locale.US, "%.1f", sessionMaxRms) : "없음";
        return "maxRms=" + max + " rmsSamples=" + sessionRmsSamples
                + " speechBegan=" + sessionSpeechBegan
                + " partial=" + sessionPartialSeen;
    }

    /**
     * 세션이 끝날 때 마이크 입력이 실제로 들어왔는지 진단 기록에 남긴다 (5.9).
     * RMS 콜백 자체가 없는 기기는 판정 불가로 보고 경고하지 않는다.
     * RMS는 오는데 계속 바닥값(-2dB 근처)이면 마이크 권한/충돌 안내를 분명히 보여준다.
     */
    private void noteMicSessionEnd(String outcome) {
        boolean permissionGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        boolean noInput = sessionRmsSamples >= 3
                && sessionMaxRms <= -1.9f
                && !sessionSpeechBegan && !sessionPartialSeen;
        DiagLog.log("mic", "세션 종료 outcome=" + outcome + " " + sessionMicSummary()
                + " permission=" + permissionGranted + " noInput=" + noInput
                + " noInput연속=" + (noInput ? noMicInputFails + 1 : 0));
        if (!noInput) {
            noMicInputFails = 0;
            return;
        }
        noMicInputFails++;
        long now = System.currentTimeMillis();
        if (noMicInputFails >= 3 && now - lastMicWarningAt > 120000) {
            lastMicWarningAt = now;
            String msg = permissionGranted ? t("mic_no_input") : t("voice_fail_perm");
            setEq(EqualizerView.WARN);
            setStatus(msg);
            addBubble(msg, false);
            appendLog("🎙 " + msg);
            DiagLog.log("mic", "마이크 입력 없음 안내 표시 permission=" + permissionGranted);
        }
    }

    /**
     * 무음/오류가 이어져도 사용자가 켠 상태에서는 쉽게 멈추지 않는다 (5.9).
     * 음성 시작·작은 음량·부분 결과가 오면 noteVoiceActivity가 카운터를
     * 초기화하므로, 말하고 있는데 조용하다고 멈추는 일이 없어야 한다.
     * 정말 아무 소리도 없는 상태가 10분 이어질 때만 대기 상태로 바꾼다.
     */
    private void onSilentFail() {
        silentFails++;
        long now = System.currentTimeMillis();
        long quietForMs = lastVoiceActivityAt > 0 ? now - lastVoiceActivityAt : 0;
        DiagLog.log("asr", "무음/실패 연속 " + silentFails + "회"
                + " 마지막음성후=" + (quietForMs / 1000) + "초"
                + " 재시작누적=" + asrRestartCount + " busy연속=" + busyFails
                + " " + sessionMicSummary());
        if (silentFails >= QUIET_MAX_FAILS || quietForMs >= QUIET_STOP_AFTER_MS) {
            setEq(EqualizerView.WARN);   // 알릴 것: 주황 라이트
            stopVoiceMode();
            setStatus(t("quiet_stopped"));
            addBubble(t("quiet_stopped"), false);
            appendLog("🎧 " + t("quiet_stopped"));
            return;
        }
        long[] delays = {1000, 1500, 2000, 3000, 5000};
        restartListening(delays[Math.min(silentFails - 1, delays.length - 1)]);
    }

    /**
     * 팝업을 탭해 켠 경우 (5.4): 앱이 이미 살아 있으면 화면을 앞으로
     * 끌어오지 않고 그 자리에서 듣기를 시작한다. 예전에는 탭할 때마다
     * KaiVoice 화면이 튀어나와 쓰던 앱이 가려졌다.
     * @return 직접 시작했으면 true, 앱을 열어야 하면 false
     */
    public static boolean startFromPopup() {
        MainActivity a = instance;
        if (a == null) return false;
        a.ui.post(() -> {
            if (a.running.get() || a.confirmLatch != null) {
                a.pendingExplicitStart = true;
                a.setListeningHalted(false);
            } else {
                a.startVoiceModeExplicit();
            }
        });
        return true;
    }

    /** 팝업을 탭해 끈 경우: 듣기 중지 + 실행 중단 (소리 없이, 팝업은 빨갛게 남음) */
    public static void stopFromPopup() {
        MainActivity a = instance;
        if (a != null) a.ui.post(a::stopAllFromPopup);
    }

    private void stopAllFromPopup() {
        stopRequested.set(true);
        silentFails = 0;
        if (confirmLatch != null) answerConfirm(false);
        if (tts != null) tts.stop();
        ttsSpeaking.set(false);
        KeepAliveService.stop(this);
        stopVoiceMode();
        setStatus(t("popup_off"));
        DiagLog.log("voice", "팝업 탭으로 끔");
        appendLog("⏹ " + t("popup_off"));
    }

    /** 시작 버튼/팝업 탭처럼 사용자가 직접 시작을 누른 경우에만 멈춤을 푼다 (5.1) */
    private void startVoiceModeExplicit() {
        commandGuard.clear();   // 8.3: 직접 다시 시작하면 같은 명령도 새로 받는다
        pendingExplicitStart = true;
        setListeningHalted(false);
        prefs.edit().putBoolean("circle_dismissed", false).apply();
        startVoiceMode();
    }

    private void startVoiceMode() {
        if (listeningHalted()) {   // 멈춰 둔 상태에서는 어떤 자동 경로도 듣기를 되살리지 않음
            ui.post(() -> micButton.setText(t("start_btn")));
            setStatus(t("stopped"));
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        if (geminiAudio()) {
            // 6.0: 직접 녹음 + Gemini 전사는 API 키가 있어야 들을 수 있다.
            // 키가 없으면 조용히 실패하지 않고 분명히 안내하고 멈춘다.
            if (prefs.getString("api_key", "").trim().isEmpty()) {
                setStatus(t("need_key"));
                addBubble(t("need_key") + "\n" + t("popup_off"), false);
                appendLog("⚠️ " + t("need_key"));
                setVoiceModeOnPref(false);
                setListeningHalted(true);
                setEq(EqualizerView.WARN);
                return;
            }
        } else if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            setStatus(t("recog_error"));
            addBubble(t("recog_error"), false);
            setVoiceModeOnPref(false);
            setListeningHalted(true);
            setEq(EqualizerView.OFF);
            return;
        }
        if (voiceMode.get()) {
            // 이미 켜져 있으면 상태/백오프를 초기화하지 않고, 듣고 있지 않을 때만 재개 (5.4)
            if (!listening.get() && !running.get() && confirmLatch == null) {
                restartListening(120);
            }
            return;
        }
        pendingExplicitStart = false;
        busyFails = 0;
        DiagLog.log("voice", "듣기 시작 lang=" + Lang.effectiveTag(langTag())
                + " explicit=" + Lang.isExplicit(langTag()));
        voiceMode.set(true);
        setVoiceModeOnPref(true);
        stopRequested.set(false);
        silentFails = 0;
        noMicInputFails = 0;
        lastVoiceActivityAt = System.currentTimeMillis();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ui.post(() -> micButton.setText(t("stop_btn")));
        setEq(EqualizerView.LISTENING);   // 초록색으로 시작 (5.3)
        setStatus(t("popup_on"));
        if (GeminiClient.cooldownActive()) showQuotaBubble(false);
        startKeepAliveSafely();   // 다른 앱으로 나가도 듣기 유지 (5.3)
        restartListening(120);
    }

    private void stopVoiceMode() {
        // 5.1: 한 번 멈추면 시작 버튼이나 팝업을 누르기 전까지 그대로 멈춰 있다.
        // (종료라고 말했을 때, 팝업 탭, 조용해서 자동 중지, 준비 안 됐을 때도 마찬가지)
        setListeningHalted(true);
        setVoiceModeOnPref(false);
        pendingExplicitStart = false;
        voiceMode.set(false);
        DiagLog.log("voice", "듣기 멈춤 (고정)");
        KeepAliveService.stop(this);   // 멈췄는데 알림/웨이크락이 남지 않게 (5.4)
        restartToken++;   // 예약된 자동 재청취 취소
        mediaPaused.set(false);
        voiceGatePassed.set(false);
        gateStop.set(true);
        stopListeningOnly();
        finishListenMedia("stopVoiceMode");
        unmuteRecognizerBeep();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setEq(EqualizerView.OFF);   // 빨개지며 꺼짐 (5.3)
        ui.post(() -> micButton.setText(t("start_btn")));
        setStatus(t("stopped"));
    }

    private void stopListeningOnly() {
        listening.set(false);
        asrSessionActive.set(false);
        recorderStop.set(true);   // 6.0: 직접 녹음 중이면 즉시 중단
        // 6.7: 여기서 미디어를 재개하지 않는다. 명령 종류가 정해진
        // 종료 지점에서 finishListenMedia를 한 번만 호출한다.
        setEq(EqualizerView.IDLE);
        ui.post(() -> { if (recognizer != null) recognizer.cancel(); });
    }

    /** 6.9: 내 소리 제외 없이 재생 중인지 (유튜브 일시정지 유지 판정용) */
    private boolean otherMediaPlayingRaw() {
        if (audioManager == null) return false;
        try {
            for (AudioPlaybackConfiguration c
                    : audioManager.getActivePlaybackConfigurations()) {
                int usage = c.getAudioAttributes().getUsage();
                if (usage == AudioAttributes.USAGE_MEDIA
                        || usage == AudioAttributes.USAGE_GAME
                        || usage == AudioAttributes.USAGE_UNKNOWN) return true;
            }
            return false;
        } catch (Exception e) {
            return audioManager.isMusicActive();
        }
    }

    /** 다른 앱(유튜브 등)에서 영상·음악 소리가 나는 중인지. 내 TTS/삐 소리는 제외 */
    private boolean otherMediaPlaying() {
        if (audioManager == null) return false;
        // 내 TTS/삐 소리가 나는 동안은 그 소리를 영상 소리로 세지 않음
        boolean ownSound = ttsSpeaking.get()
                || System.currentTimeMillis() - lastOwnSoundAt < 1500;
        if (ownSound) return false;
        try {
            for (AudioPlaybackConfiguration c : audioManager.getActivePlaybackConfigurations()) {
                int usage = c.getAudioAttributes().getUsage();
                if (usage == AudioAttributes.USAGE_MEDIA
                        || usage == AudioAttributes.USAGE_GAME
                        || usage == AudioAttributes.USAGE_UNKNOWN) return true;
            }
            return false;
        } catch (Exception e) {
            return audioManager.isMusicActive();
        }
    }

    /** 영상 소리가 나면 듣기 일시정지, 끝나면 자동 재개 */
    private void checkMediaGuard() {
        if (listeningHalted() || !voiceMode.get() || running.get() || confirmLatch != null) return;
        if (!foreground.get() && !backgroundListenAllowed()) return;  // 꺼진 상태에서는 배경에서 듣지 않음
        if (ownVoiceOnly() || geminiAudio()) {
            // 6.3: 내 목소리만 듣기가 켜져 있으면 영상·음악·주변 대화 중에도
            // 듣기를 멈추지 않는다. 다른 소리는 VAD 기준선/등록 음높이/
            // 전사 프롬프트로 무시하고, 근접 음성이 잡히면 덕킹한다.
            // 직접 녹음+Gemini 전사 경로도 같은 원칙이다 (6.2).
            if (mediaPaused.get()) { mediaPaused.set(false); restartListening(120); }
            return;
        }
        if (!guardMedia() || mediaListen()) {
            // 미디어 명령 듣기가 켜져 있으면 재생 중에도 듣되, 미디어 명령만 실행한다
            if (mediaPaused.get()) { mediaPaused.set(false); restartListening(120); }
            return;
        }
        boolean playing = otherMediaPlaying();
        if (playing && !mediaPaused.get()) {
            mediaPaused.set(true);
            stopListeningOnly();
            setEq(EqualizerView.IDLE);
            setStatus(t("media_paused"));
            addBubble(t("media_paused"), false);
            appendLog("🔇 " + t("media_paused"));
        } else if (playing && listening.get()) {
            stopListeningOnly();
        } else if (!playing && mediaPaused.get()) {
            mediaPaused.set(false);
            setStatus(t("media_resumed"));
            restartListening(120);
        }
    }

    /**
     * 7.0: 명령 종류와 무관하게 실행 뒤 듣기 세션이 반드시 다시 시작되게 한다.
     * 예전에는 재청취 예약 시점이나 실행 시점에 실행 중/교정 중/전사 중/
     * 배경 제한 중 하나라도 걸리면 예약이 조용히 버려져, 한 번 실행한 뒤
     * 다음 지시를 전혀 듣지 못하는 일이 있었다. 이제는 막힌 이유를 기록하고
     * 1.5초 간격으로 계속 다시 시도한다. 오래 막히면 이유를 말풍선으로
     * 알리고, 그래도 안 풀리면 걸린 플래그를 풀어 듣기를 되살린다.
     * 사용자가 멈춰 둔 상태(listeningHalted)나 듣기 꺼짐에서는 되살리지 않는다.
     */
    private void restartListening(long delayMs) {
        if (listeningHalted() || !voiceMode.get()) return;
        final int token = ++restartToken;   // 이전 예약은 무효화 (중복 시작 방지)
        DiagLog.log("asr", "재청취 예약 delay=" + delayMs + "ms token=" + token
                + " 재시작누적=" + asrRestartCount);
        scheduleRelisten(token, delayMs, 0);
    }

    private void scheduleRelisten(final int token, long delayMs, final int attempt) {
        ui.postDelayed(() -> {
            if (token != restartToken) return;   // 더 새 예약이 이어받음
            if (listeningHalted() || !voiceMode.get()) return;   // 사용자가 끔
            String blocked = relistenBlockedReason();
            if (blocked == null) {
                if (attempt > 0) {
                    DiagLog.log("asr", "재청취 재시도 성공 attempt=" + attempt);
                }
                listenOnce();
                return;
            }
            if (attempt == 0 || attempt % 10 == 0) {
                DiagLog.log("asr", "재청취 대기 reason=" + blocked
                        + " attempt=" + attempt + " fg=" + foreground.get());
            }
            long now = System.currentTimeMillis();
            // 배경 제한(팝업 꺼짐 등)은 사용자가 바로 고칠 수 있게 빨리 알린다.
            if ("background".equals(blocked) && attempt >= 2
                    && now - lastRelistenBubbleAt > 60000) {
                lastRelistenBubbleAt = now;
                setEq(EqualizerView.WARN);
                setStatus(t("relisten_blocked_bg"));
                addBubble(t("relisten_blocked_bg"), false);
            } else if (attempt == 120
                    && now - lastRelistenBubbleAt > 60000) {
                // 1분 넘게 실행/전사가 안 끝나면 조용히 죽지 않고 알린다.
                lastRelistenBubbleAt = now;
                setEq(EqualizerView.WARN);
                setStatus(t("relisten_waiting"));
                addBubble(t("relisten_waiting"), false);
            }
            if (attempt >= 600) {
                // 5분 넘게 걸린 플래그는 죽은 것으로 보고 풀어 듣기를 되살린다.
                DiagLog.log("asr", "재청취 강제 복원 reason=" + blocked
                        + " attempt=" + attempt);
                running.set(false);
                correcting.set(false);
                transcribing.set(false);
                visionBusy.set(false);
                visionDialogOpen.set(false);
                mediaPaused.set(false);
                ttsSpeaking.set(false);
                listening.set(false);
                asrSessionActive.set(false);
                setEq(EqualizerView.WARN);
                setStatus(t("relisten_reset"));
                addBubble(t("relisten_reset"), false);
                if (relistenBlockedReason() == null) listenOnce();
                else scheduleRelisten(token, 500, 0);
                return;
            }
            scheduleRelisten(token, 500, attempt + 1);
        }, delayMs);
    }

    /** 재청취를 막는 이유. 막는 것이 없으면 null (7.0) */
    private String relistenBlockedReason() {
        if (confirmLatch != null) return "confirm";
        if (running.get()) return "running";
        if (correcting.get()) return "correcting";
        if (transcribing.get()) return "transcribing";
        if (visionBusy.get() || visionDialogOpen.get()) return "vision";
        if (mediaPaused.get()) return "mediaPaused";
        if (ttsSpeaking.get()) return "tts";
        if (gateRecording.get()) return "voiceGate";
        if (listening.get() || asrSessionActive.get()) return "alreadyListening";
        if (!foreground.get() && !backgroundListenAllowed()) return "background";
        return null;
    }

    /**
     * 듣기 한 번. 6.0부터 기본은 AudioRecord 직접 녹음 + Gemini 오디오 전사이고,
     * 설정에서 끄면 예전 SpeechRecognizer 경로(폴백)로 듣는다.
     */
    private void listenOnce() {
        // 8.3 모델 분산: 모든 Gemini 모델이 쿨다운 중일 때만 기기 내
        // 음성 인식으로 듣는다. Groq 키가 있으면 녹음해 Groq Whisper로
        // 전사할 수 있으니 Gemini 녹음 경로를 유지한다.
        if (GeminiClient.cooldownActive() && !groqFallbackAvailable()) {
            DiagLog.log("asr", "쿨다운 중 기기 내 인식으로 듣기 remainingMs="
                    + GeminiClient.cooldownRemainingMs());
            listenOnceRecognizer();
        } else if (geminiAudio()) listenOnceGemini();
        else listenOnceRecognizer();
    }

    private void listenOnceRecognizer() {
        if (listeningHalted() && confirmLatch == null) return;  // 멈춤 상태에서는 듣지 않음 (5.1)
        if (listening.get() || asrSessionActive.get()) return;  // 세션 중복 시작 금지 (5.5)
        // 5.5: 최소 재시작 간격 — 너무 잦은 시작이 띡띡 소리와 흔들림을 만든다
        long sinceLast = System.currentTimeMillis() - lastListenStartAt;
        if (lastListenStartAt > 0 && sinceLast < 400 && confirmLatch == null) {
            DiagLog.log("asr", "재시작 간격 너무 짧아 연기 " + sinceLast + "ms");
            restartListening(400 - sinceLast);
            return;
        }
        // 배경에서는 듣기가 켜진 경우(팝업 초록)에만 듣는다 (확인 대답 듣기는 예외)
        if (!foreground.get() && !backgroundListenAllowed() && confirmLatch == null) {
            DiagLog.log("asr", "배경 제한으로 인식기 시작 못 함, 재청취 예약으로 넘김");
            restartListening(1000);   // 7.0: 조용히 죽지 않고 이유를 알린다
            return;
        }
        if (ttsSpeaking.get()) {           // 자기 목소리 에코 방지
            ui.postDelayed(this::maybeResumeListening, 500);
            return;
        }
        if (!ownVoiceOnly() && confirmLatch == null && guardMedia()
                && !mediaListen() && otherMediaPlaying()) {
            mediaPaused.set(true);          // 영상 소리 중에는 듣지 않음 (구 방식)
            checkMediaGuard();
            return;
        }
        recognizerMediaPlayingAtStart = otherMediaPlaying();
        recognizerVoiceGatePassedAtStart = voiceGatePassed.get();
        if (confirmLatch == null && enrolledPitch() > 0
                && !voiceGatePassed.get()
                && ((!ownVoiceOnly() && guardVoice())
                    || recognizerMediaPlayingAtStart)) {
            // 폴백 인식기는 원본 음량 증거가 약하다. 미디어 재생 중에는
            // 등록 음높이 관문을 통과한 경우에만 실행 증거로 인정한다.
            doVoiceGate();
            return;
        }
        // 6.7: 듣기 시작 시점에는 미디어를 일시정지/덕킹하지 않는다.
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle p) {
                    // 5.5: 여기서 busyFails를 0으로 되돌리면 바쁨 오류가 나도
                    // 카운터가 매번 리셋돼 무한 재시작(띡띡)할 수 있었다.
                    // 리셋은 실제 인식 결과(onResults)에서만 한다.
                    showListening();
                    // 시작 삐 소리가 지나간 뒤 미디어 소리만 복원.
                    // 시스템/알림은 종료 삐 소리까지 막기 위해 세션 동안 음소거 유지 (5.3)
                    ui.removeCallbacks(unmuteRunnable);
                    ui.removeCallbacks(unmuteMusicRunnable);
                    ui.postDelayed(unmuteMusicRunnable, 700);
                }
                @Override public void onBeginningOfSpeech() {
                    sessionSpeechBegan = true;
                    noteVoiceActivity("beginning", sessionMaxRms);
                }
                @Override public void onRmsChanged(float v) {
                    sessionRmsSamples++;
                    if (v > sessionMaxRms) sessionMaxRms = v;
                    if (v > VOICE_RMS_THRESHOLD) noteVoiceActivity("rms", v);
                    setEqLevel(v);
                }
                @Override public void onBufferReceived(byte[] b) { }
                @Override public void onEndOfSpeech() {
                    listening.set(false);
                    // 세션은 onResults/onError까지 유지해 그 사이 새 세션이
                    // 겹쳐 시작되는 것(바쁨 오류/띡띡)을 막는다 (5.5)
                    setEq(EqualizerView.IDLE);
                    muteRecognizerBeep(900);   // 종료 삐 소리 억제
                }
                @Override public void onError(int error) {
                    voiceGatePassed.set(false);
                    finishListenMedia("recognizerError");
                    noteMicSessionEnd("error:" + error);
                    asrSessionActive.set(false);
                    DiagLog.log("asr", "onError code=" + error
                            + " confirm=" + (confirmLatch != null)
                            + " 재시작누적=" + asrRestartCount
                            + " busy연속=" + busyFails + " 무음연속=" + silentFails);
                    listening.set(false);
                    setEq(EqualizerView.IDLE);
                    muteRecognizerBeep(900);   // 오류 삐 소리 억제
                    // 4.9: 이 폰이 언어 자동 감지를 못 하면, 감지 없이 고른 언어로 다시 듣는다
                    if ((error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED
                            || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
                            && asrLangDetect() && !langDetectUnsupported) {
                        langDetectUnsupported = true;
                        appendLog("🌐 " + t("lang_detect_unsupported"));
                        if (confirmLatch != null) restartListeningForConfirm();
                        else if (voiceMode.get() && !running.get()) restartListening(120);
                        return;
                    }
                    if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED
                            || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) {
                        // 고른 언어를 이 폰이 못 듣는 경우: 조용히 반복하지 않고 이유를 보여준다
                        appendLog("🌐 " + t("lang_detect_unsupported"));
                        addBubble(t("lang_detect_unsupported"), false);
                        stopVoiceMode();
                        return;
                    }
                    if (confirmLatch != null) { restartListeningForConfirm(); return; }
                    if (!voiceMode.get() || running.get() || listeningHalted()) return;
                    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        stopVoiceMode();
                        setStatus(t("voice_fail_perm"));
                        addBubble(t("voice_fail_perm"), false);
                        return;
                    }
                    if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                            || error == SpeechRecognizer.ERROR_CLIENT) {
                        // 인식기가 바쁘면 새로 만들어 다시 듣되, 무한 반복은 막는다 (5.4).
                        // 배경 제한 등으로 계속 실패하면 간격을 늘리고 결국 멈추며
                        // 이유를 말풍선으로 보여준다 (띡띡 소리 무한 반복 방지).
                        busyFails++;
                        setEq(EqualizerView.WARN);
                        DiagLog.log("asr", "오류 " + error + " (busy/client) 연속 "
                                + busyFails + "회 fg=" + foreground.get());
                        appendLog("⚠️ " + t("recog_busy"));
                        setStatus(t("recog_busy"));
                        ui.post(() -> {
                            if (recognizer != null) recognizer.destroy();
                            recognizer = null;
                        });
                        if (busyFails >= 5) {
                            busyFails = 0;
                            setEq(EqualizerView.ERROR);
                            addBubble(t("recog_busy") + "\n" + t("popup_off"), false);
                            stopVoiceMode();
                            return;
                        }
                        long[] busyDelays = {900, 2000, 4000, 8000};
                        restartListening(busyDelays[
                                Math.min(busyFails - 1, busyDelays.length - 1)]);
                        return;
                    }
                    if (error == SpeechRecognizer.ERROR_NETWORK
                            || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                            || error == SpeechRecognizer.ERROR_SERVER
                            || error == SpeechRecognizer.ERROR_AUDIO) {
                        // 네트워크/서버/마이크 오류는 이유를 말풍선으로 분명히 보여준다
                        appendLog("⚠️ " + t("recog_error") + " (" + error + ")");
                        setEq(EqualizerView.WARN);
                        setStatus(t("recog_error"));
                        addBubble(t("recog_error"), false);
                        onSilentFail();
                        return;
                    }
                    // 무음/못 들음(ERROR_NO_MATCH, SPEECH_TIMEOUT 등)이 이어지면
                    // 간격을 늘리고, 계속되면 자동 중지 (띵띵 방지)
                    onSilentFail();
                }
                @Override public void onResults(Bundle results) {
                    noteVoiceActivity("results", sessionMaxRms);
                    noteMicSessionEnd("results");
                    busyFails = 0;
                    asrSessionActive.set(false);
                    listening.set(false);
                    muteRecognizerBeep(900);   // 종료 삐 소리 억제 (5.3)
                    setEq(EqualizerView.IDLE);
                    clearPartial();
                    ArrayList<String> texts = results.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION);
                    if (texts == null || texts.isEmpty()) {
                        voiceGatePassed.set(false);
                        finishListenMedia("recognizerEmpty");
                        if (confirmLatch != null) restartListeningForConfirm();
                        else onSilentFail();
                        return;
                    }
                    float[] scores = results.getFloatArray(
                            SpeechRecognizer.CONFIDENCE_SCORES);
                    noteDetectedLanguage(results);   // 4.9 감지 언어 표시
                    float bestScore = -1f;
                    if (scores != null) {
                        for (float score : scores) bestScore = Math.max(bestScore, score);
                    }
                    boolean mediaPlaying = recognizerMediaPlayingAtStart
                            || otherMediaPlaying();
                    boolean trusted = recognizerVoiceGatePassedAtStart
                            || (!mediaPlaying && sessionSpeechBegan
                                && bestScore >= 0.60f);
                    pendingVoiceEvidence = new VoiceEvidence(trusted, mediaPlaying,
                            "recognizer",
                            recognizerVoiceGatePassedAtStart ? "voiceGate"
                                    : (trusted ? "quietRecognizer"
                                            : "weakRecognizerDuringMedia"));
                    DiagLog.log("voice", "폴백 실행 증거 trusted=" + trusted
                            + " mediaPlaying=" + mediaPlaying
                            + " bestScore=" + bestScore
                            + " speechBegan=" + sessionSpeechBegan
                            + " partial=" + sessionPartialSeen);
                    handleHeardCandidates(texts, scores);
                }
                @Override public void onLanguageDetection(Bundle p) {
                    noteDetectedLanguage(p);   // 4.9: API 34+ 언어 감지 콜백
                }
                @Override public void onPartialResults(Bundle p) {
                    noteDetectedLanguage(p);
                    // 5.5: 부분 결과마다 UI를 다시 그리지 않는다.
                    // 같은 글자는 무시하고, 갱신은 400ms 간격으로 제한해
                    // 화면이 위아래로 흔들리는 것을 막는다.
                    ArrayList<String> texts = p.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION);
                    if (texts != null && !texts.isEmpty()
                            && texts.get(0) != null && !texts.get(0).trim().isEmpty()) {
                        sessionPartialSeen = true;
                        noteVoiceActivity("partial", sessionMaxRms);
                    }
                    if (texts != null && !texts.isEmpty() && partialView != null) {
                        final String heard = texts.get(0);
                        long now = System.currentTimeMillis();
                        if (heard.equals(lastPartialText)) return;
                        if (now - lastPartialUiAt < 400) return;
                        lastPartialText = heard;
                        lastPartialUiAt = now;
                        ui.post(() -> {
                            if (partialView != null) partialView.setText(
                                    String.format(Locale.getDefault(),
                                            t("partial_heard"), heard));
                        });
                    }
                }
                @Override public void onEvent(int ty, Bundle p) { }
            });
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        // 선택한 언어로 정확히 듣는다 (auto면 폰 언어)
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Lang.effectiveTag(langTag()));
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, Lang.effectiveTag(langTag()));
        // 4.8: 부분 결과를 보여주고, 후보를 여러 개 받아 가장 좋은 것을 고른다
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 8); // 시끄러운 곳에서는 후보를 더 받아 AI 교정으로 살린다 (5.9)
        // 온라인 인식이 더 정확하므로 오프라인 우선은 끈다
        intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false);
        // 언어 자동 감지는 "자동(폰 언어)"일 때만 (5.3).
        // 언어를 직접 골랐으면(예: 한국어 ko-KR) 감지/전환을 아예 켜지 않아
        // 한국어가 영어로 오인되지 않게 그 언어로 고정해서 듣는다.
        if (asrLangDetect() && !langDetectUnsupported
                && Build.VERSION.SDK_INT >= 34) {
            ArrayList<String> allowed = Lang.detectionAllowedTags(langTag());
            intent.putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES, allowed);
            intent.putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH,
                    RecognizerIntent.LANGUAGE_SWITCH_BALANCED);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES, allowed);
        }
        // 말이 중간에 끊기지 않게 침묵을 조금 더 기다린다.
        // 예/아니오 확인 대답은 짧으니 더 빨리 확정하되, 언어별로 기준을 맞춘다 (4.9).
        boolean confirming = confirmLatch != null;
        int[] silence = Lang.silenceMillis(langTag(), confirming);
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                silence[0]);
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                silence[1]);
        intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,
                silence[2]);
        // 4.9: 선택 언어(+감지 언어)의 흔한 명령·앱 이름을 힌트로 줘서
        // 어느 언어든 인식률을 올린다 (지원 기기에서만 동작)
        intent.putExtra(RecognizerIntent.EXTRA_BIASING_STRINGS,
                Lang.biasingStringsFor(langTag(),
                        Lang.isExplicit(langTag()) ? null : detectedLangTag));
        sessionMaxRms = -99f;
        sessionRmsSamples = 0;
        sessionSpeechBegan = false;
        sessionPartialSeen = false;
        if (lastVoiceActivityAt == 0) lastVoiceActivityAt = System.currentTimeMillis();
        listening.set(true);
        asrSessionActive.set(true);
        lastListenStartAt = System.currentTimeMillis();
        asrRestartCount++;
        DiagLog.log("asr", "listenOnce #" + asrRestartCount
                + " lang=" + Lang.effectiveTag(langTag())
                + " fg=" + foreground.get() + " confirm=" + confirming
                + " busy연속=" + busyFails + " 무음연속=" + silentFails);
        showListening();
        muteRecognizerBeep(2500);   // 시작 삐 소리 억제 (준비되면 미디어만 복원)
        muteSystemDuringListening();   // 종료/오류 삐 소리까지 세션 내내 억제 (5.3)
        Runnable startRecognizer = () -> {
        try {
            recognizer.startListening(intent);
        } catch (Exception e) {
            listening.set(false);
            asrSessionActive.set(false);
            busyFails++;
            DiagLog.log("asr", "startListening 예외 " + e
                    + " busy연속=" + busyFails + " 재시작누적=" + asrRestartCount);
            muteRecognizerBeep(700);
            ui.post(() -> {
                if (recognizer != null) recognizer.destroy();
                recognizer = null;
            });
            appendLog("⚠️ " + t("recog_busy"));
            setEq(busyFails >= 5 ? EqualizerView.ERROR : EqualizerView.WARN);
            setStatus(t("recog_busy"));
            if (confirmLatch != null) restartListeningForConfirm();
            else if (busyFails >= 5) {
                busyFails = 0;
                addBubble(t("recog_busy") + "\n" + t("popup_off"), false);
                stopVoiceMode();
            } else {
                long[] busyDelays = {1500, 3000, 6000, 10000};
                restartListening(busyDelays[
                        Math.min(busyFails - 1, busyDelays.length - 1)]);
            }
        }
        };
        startRecognizer.run();
    }

    /**
     * 6.0 핵심: AudioRecord로 직접 녹음해 Gemini 오디오 전사로 명령을 받는다.
     * SpeechRecognizer가 목소리를 전혀 인식하지 못하는 문제를 우회한다.
     * 녹음 스레드에서 VAD로 발화를 잡고, 전사 결과를 기존 명령 실행
     * 경로(handleHeardCandidates)에 그대로 투입한다. 확인(예/아니오)
     * 대답 듣기도 같은 경로를 쓴다.
     */
    private void listenOnceGemini() {
        if (GeminiClient.cooldownActive() && !groqFallbackAvailable()) {
            listenOnceRecognizer();
            return;
        }
        if (listeningHalted() && confirmLatch == null) return;
        if (listening.get() || asrSessionActive.get() || transcribing.get()) return;
        if (!foreground.get() && !backgroundListenAllowed() && confirmLatch == null) {
            DiagLog.log("rec", "배경 제한으로 녹음 시작 못 함, 재청취 예약으로 넘김");
            restartListening(1000);   // 7.0: 조용히 죽지 않고 이유를 알린다
            return;
        }
        if (ttsSpeaking.get()) {           // 자기 목소리 에코 방지
            ui.postDelayed(this::maybeResumeListening, 500);
            return;
        }
        // 6.7: 영상 속 대화 중이어도 듣기는 하되, 듣기 시작만으로
        // 미디어를 멈추거나 명령을 실행하지 않는다.
        final String apiKey = prefs.getString("api_key", "").trim();
        if (apiKey.isEmpty()) {
            // 키가 없으면 전사할 수 없다. 분명히 안내하고 멈춘다.
            setEq(EqualizerView.WARN);
            setStatus(t("need_key"));
            addBubble(t("need_key") + "\n" + t("popup_off"), false);
            appendLog("⚠️ " + t("need_key"));
            DiagLog.log("rec", "API 키 없음 - 듣기 중단");
            if (confirmLatch != null) answerConfirm(false);
            stopVoiceMode();
            return;
        }
        final boolean confirming = confirmLatch != null;
        sessionMaxRms = -99f;
        sessionRmsSamples = 0;
        sessionSpeechBegan = false;
        sessionPartialSeen = false;
        if (lastVoiceActivityAt == 0) lastVoiceActivityAt = System.currentTimeMillis();
        listening.set(true);
        asrSessionActive.set(true);
        recorderStop.set(false);
        lastListenStartAt = System.currentTimeMillis();
        asrRestartCount++;
        // 6.7 핵심: 미디어 재생 중이어도 듣기 시작 시점에는 일시정지/
        // 덕킹하지 않는다. 근접 음성 증거가 있는 onset에서만 멈춘다.
        final boolean mediaPlayingAtStart = otherMediaPlaying();
        DiagLog.log("rec", "listenOnceGemini #" + asrRestartCount
                + " lang=" + Lang.effectiveTag(langTag())
                + " fg=" + foreground.get() + " confirm=" + confirming
                + " mediaPlaying=" + mediaPlayingAtStart
                + " ownVoiceOnly=" + ownVoiceOnly()
                + " enrolledPitch=" + Math.round(enrolledPitch())
                + " 무음연속=" + silentFails);
        showListening();
        // 8.7 반응 속도: 확인 대답 침묵 0.65초, 일반 명령 침묵 0.8초에
        // 종료해 전사를 더 빨리 시작한다 (호출 횟수는 그대로).
        final long waitMs = confirming ? 10000 : 30000;
        final long maxMs = confirming ? 6000 : 15000;
        final long silenceMs = confirming ? 650 : 800;
        new Thread(() -> {
            GeminiRecorder.Result r = GeminiRecorder.recordUtterance(
                    recorderStop, waitMs, maxMs, silenceMs,
                    activeTargetPitch(),
                    (level, rms) -> {
                        sessionRmsSamples++;
                        float rmsDb = rms > 0.0001f
                                ? (float) (20 * Math.log10(rms)) : -80f;
                        if (rmsDb > sessionMaxRms) sessionMaxRms = rmsDb;
                        if (rms > 0.010f) {
                            sessionSpeechBegan = true;
                            noteVoiceActivity("rec-rms", rmsDb);
                        }
                        setEqLevel01(level, rms);
                    },
                    () -> pauseMediaForListening("speechOnset"),
                    ownVoiceOnly(), mediaPlayingAtStart,
                    OnsetPauseGuard.playGraceRemainingMs(
                            msSinceExplicitPlay()));
            listening.set(false);
            asrSessionActive.set(false);
            handleRecordedUtterance(apiKey, r, confirming);
        }).start();
    }

    /** 녹음 결과 처리: 전사해서 기존 명령 경로에 투입하거나, 이유를 분명히 보여준다 */
    private void handleRecordedUtterance(String apiKey, GeminiRecorder.Result r,
                                         boolean confirming) {
        DiagLog.log("rec", "녹음 결과 error=" + r.error
                + " durationMs=" + r.durationMs + " speechMs=" + r.speechMs
                + " maxRms=" + String.format(Locale.US, "%.4f", r.maxRms)
                + " pitch=" + Math.round(r.pitch)
                + " baseline=" + String.format(Locale.US, "%.4f", r.baselineRms)
                + " onsetRms=" + String.format(Locale.US, "%.4f", r.onsetRms)
                + " onsetDetected=" + r.onsetDetected
                + " onsetWaitMs=" + r.onsetWaitMs
                + " mediaPlayingAtStart=" + r.mediaPlayingAtStart
                + " ownerEvidence=" + r.ownerEvidence
                + " proximalEvidence=" + r.proximalEvidence
                + " pitchEvidence=" + r.pitchEvidence
                + " onsetRatio=" + String.format(Locale.US, "%.2f", r.onsetRatio)
                + " peakRatio=" + String.format(Locale.US, "%.2f", r.peakRatio)
                + " evidenceReason=" + r.evidenceReason
                + " mediaPausedForListen=" + mediaPausedForListen.get()
                + " confirm=" + confirming);
        if (r.error == GeminiRecorder.STOPPED) {
            finishListenMedia("stopped");
            setEq(EqualizerView.IDLE);
            // 7.0: 명령 실행 중 중단된 경우에만 완료 경로가 재청취한다.
            // 그 외(배경 전환 등)에는 여기서 다시 예약해 조용히 죽지 않게 한다.
            if (voiceMode.get() && !listeningHalted() && !running.get()
                    && confirmLatch == null) {
                restartListening(200);
            }
            return;
        }
        if (r.error == GeminiRecorder.MIC_ERROR) {
            finishListenMedia("micError");
            // 마이크 소리가 전혀 안 들어옴: 권한/충돌 안내를 분명히 보여준다
            boolean permissionGranted = checkSelfPermission(
                    Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
            String msg = permissionGranted ? t("mic_no_input") : t("voice_fail_perm");
            setEq(EqualizerView.WARN);
            setStatus(msg);
            appendLog("🎙 " + msg);
            DiagLog.log("rec", "마이크 입력 없음 permission=" + permissionGranted
                    + " maxRms=" + String.format(Locale.US, "%.4f", r.maxRms));
            if (!permissionGranted) {
                addBubble(msg, false);
                if (confirmLatch != null) answerConfirm(false);
                stopVoiceMode();
                return;
            }
            if (confirmLatch != null) { restartListeningForConfirm(); return; }
            busyFails++;
            if (busyFails >= 5) {
                busyFails = 0;
                setEq(EqualizerView.ERROR);
                addBubble(msg + "\n" + t("popup_off"), false);
                stopVoiceMode();
                return;
            }
            if (busyFails == 2) addBubble(msg, false);
            long[] delays = {1500, 3000, 6000, 10000};
            restartListening(delays[Math.min(busyFails - 1, delays.length - 1)]);
            return;
        }
        if (r.error == GeminiRecorder.NO_SPEECH || r.wav == null) {
            finishListenMedia("noSpeech");
            // 말이 없었으면 API를 부르지 않고 조용히 다시 대기한다
            setEq(EqualizerView.IDLE);
            if (confirmLatch != null) restartListeningForConfirm();
            else if (voiceMode.get() && !running.get()) onSilentFail();
            return;
        }
        busyFails = 0;
        noteVoiceActivity("rec-speech", sessionMaxRms);
        if (enrolledPitch() > 0 && r.pitch > 0) {
            double diff = VoicePrint.semitoneDiff(enrolledPitch(), r.pitch);
            DiagLog.log("voice", "발화 음높이 증거 pitch=" + Math.round(r.pitch)
                    + " enrolled=" + Math.round(enrolledPitch())
                    + " diffSemitones=" + String.format(Locale.US, "%.1f", diff)
                    + " matchedFrames=" + r.matchedPitchFrames
                    + " validFrames=" + r.validPitchFrames
                    + " ownerEvidence=" + r.ownerEvidence
                    + " evidenceReason=" + r.evidenceReason);
        }
        // 9.1 추가: 마이크에 영상 소리가 아주 크게 잡히고 주인
        // 음높이와 다르면, 영상 볼륨이 높은 것으로 보고 40%로 내린다.
        if (OnsetPauseGuard.isLoudVideoSound(r.mediaPlayingAtStart,
                r.maxRms, OnsetPauseGuard.pitchMismatch(
                        enrolledPitch(), r.pitch))) {
            lowerVideoVolumeTo40("loudVideoMic maxRms="
                    + String.format(Locale.US, "%.3f", r.maxRms), true);
        }
        if (!r.mediaPlayingAtStart && !mediaPausedForListen.get()
                && otherMediaPlaying()
                && !r.proximalEvidence && !r.pitchEvidence) {
            // 듣는 도중 영상이 시작된 경우도 미디어 중 증거 기준을 적용한다.
            r.ownerEvidence = false;
            r.evidenceReason = "mediaStartedWeak";
        }
        // 10.0 Noah 소음 게이트: 평평한 소음/짧은 클릭은 전사도
        // 실행도 하지 않는다. 주인 음높이 증거가 있으면 통과.
        if (r.ambientGate != NoiseGate.PASS && !r.pitchEvidence
                && !confirming) {
            finishListenMedia("ambientGate");
            setEq(EqualizerView.IDLE);
            DiagLog.log("voice", "소음 게이트 차단 reason="
                    + r.ambientReason);
            restartListening(200);
            return;
        }
        // 6.8 일시정지 최우선 확인: 증거가 약해도 미디어 재생 중 낮은
        // 문턱(pauseProbeEvidence)을 넘으면 전사해서 "일시정지" 계열인
        // 경우에만 실행한다. 다른 명령은 아래에서 실행하지 않는다.
        final boolean pauseProbe = !confirming && !r.ownerEvidence
                && (r.pauseProbeEvidence
                    || (otherMediaPlaying() && r.onsetRatio >= 1.45f
                        && r.onsetRms >= 0.014f));
        if (pauseProbe) {
            DiagLog.log("voice", "일시정지 최우선 확인 전사 reason="
                    + r.evidenceReason
                    + " onsetRatio=" + String.format(Locale.US, "%.2f", r.onsetRatio)
                    + " peakRatio=" + String.format(Locale.US, "%.2f", r.peakRatio));
        }
        // 6.7 실행 게이트: 근접 음량 급증/등록 음높이 증거가 없으면
        // 전사 API도 부르지 않고 아무것도 실행하지 않는다. 영상 대사나
        // 주변 대화가 앱 열기·재생/정지로 이어지는 경로를 여기서 끊는다.
        // (6.8: 일시정지 확인 모드만 예외)
        if (!r.ownerEvidence && !pauseProbe) {
            finishListenMedia("weakOwnerEvidence");
            setEq(EqualizerView.IDLE);
            setStatus(t("ambient_ignored"));
            appendLog("🔇 " + t("ambient_ignored")
                    + " (" + r.evidenceReason + ")");
            DiagLog.log("voice", "실행 차단: 주인 목소리 증거 약함 reason="
                    + r.evidenceReason + " mediaPlaying=" + r.mediaPlayingAtStart
                    + " onsetRatio=" + String.format(Locale.US, "%.2f", r.onsetRatio)
                    + " peakRatio=" + String.format(Locale.US, "%.2f", r.peakRatio));
            long nowMs = System.currentTimeMillis();
            if (nowMs - lastAmbientBubbleAt > 20000) {
                lastAmbientBubbleAt = nowMs;
                addBubble(t("ambient_ignored"), false);
            }
            if (confirmLatch != null) restartListeningForConfirm();
            else restartListening(200);
            return;
        }
        // 전사 중: 파란 라이트(THINKING)로 작동 중임을 보여준다
        transcribing.set(true);
        setEq(EqualizerView.THINKING);
        setStatus(t("transcribing"));
        final byte[] wav = r.wav;
        new Thread(() -> {
            String text = null;
            String errorMsg = null;
            boolean quotaError = false;
            boolean busyError = false;
            boolean emptyRetried = false;
            // 전사 재시도는 원래대로: 서버 오류면 같은 녹음으로
            // 최대 두 번 더 (1.2초, 2.5초 간격). 8.3 모델 분산으로
            // 한 모델이 429/503이면 다른 모델로 먼저 전환되고,
            // 모든 모델이 막혔을 때만 여기로 온다. Groq 키가 있으면
            // 재시도 대신 Groq Whisper 폴백으로 바로 넘어간다.
            // 10.0 Noah 방식: Groq 키가 있으면 Whisper로 먼저
            // 받아쓴다. 실패/빈 결과면 아래 Gemini 경로로 폴백한다.
            // 호출 횟수는 줄이지 않는다.
            if (groqFallbackAvailable()) {
                try {
                    String iso0 = Lang.isExplicit(langTag())
                            ? Lang.effectiveTag(langTag()).split("-")[0]
                            : null;
                    String hint0 = null;
                    if (!pauseProbe && "ko".equals(iso0)) {
                        hint0 = confirming
                                ? "예, 아니오, 네, 아니요"
                                : "유튜브 열어줘, 아래로 내려줘, 위로 올려, "
                                    + "아래로 두번 내려, 조금만 내려, "
                                    + "일시정지, 재생해줘, 홈 화면으로 가, "
                                    + "유튜브 닫아줘, 뒤로 가기, 스킵 버튼 눌러줘";
                    }
                    String w = GroqClient.transcribe(groqApiKey(), wav,
                            iso0, hint0);
                    if (w != null && !w.trim().isEmpty()) {
                        text = w;
                        DiagLog.log("groq", "Whisper 우선 전사 성공");
                    } else {
                        DiagLog.log("groq", "Whisper 빈 결과, Gemini 폴백");
                    }
                } catch (Exception we) {
                    DiagLog.log("groq", "Whisper 우선 실패, Gemini 폴백: "
                            + we.getMessage());
                }
            }
            for (int attempt = 0; text == null && attempt < 3; attempt++) {
            try {
                text = GeminiClient.transcribe(apiKey, wav,
                        Lang.englishNameFor(langTag()),
                        Lang.isExplicit(langTag()), confirming,
                        ownVoiceOnly(), enrolledPitch(), r.ownerEvidence,
                        pauseProbe);
                // 7.2: 주인 목소리 증거 있고 발화가 충분한데 전사가
                // 비면, 같은 녹음으로 한 번 더 강하게 전사한다.
                if ((text == null || text.trim().isEmpty())
                        && !pauseProbe && r.ownerEvidence
                        && r.speechMs >= 400
                        && !GeminiClient.cooldownActive()) {
                    emptyRetried = true;
                    DiagLog.log("rec", "빈 전사 재시도 speechMs=" + r.speechMs
                            + " maxRms=" + String.format(Locale.US, "%.4f", r.maxRms)
                            + " evidenceReason=" + r.evidenceReason);
                    text = GeminiClient.transcribeStrongRetry(apiKey, wav,
                            Lang.englishNameFor(langTag()),
                            Lang.isExplicit(langTag()), confirming,
                            ownVoiceOnly(), enrolledPitch());
                    DiagLog.log("rec", "빈 전사 재시도 결과 text="
                            + (text == null ? "(null)" : text)
                            + " wavBytes=" + r.wavBytes
                            + " wavOk=" + r.wavOk
                            + " durationMs=" + r.durationMs);
                    // 7.6: 그래도 비면 시스템 지시 없는 다른 설정으로
                    // 한 번 더 전사한다 (확인 대답 듣기는 제외).
                    if ((text == null || text.trim().isEmpty())
                            && !confirming
                            && !GeminiClient.cooldownActive()) {
                        text = GeminiClient.transcribeFallbackSettings(
                                apiKey, wav,
                                Lang.englishNameFor(langTag()),
                                Lang.isExplicit(langTag()));
                        DiagLog.log("rec", "빈 전사 다른 설정 재시도 결과 text="
                                + (text == null ? "(null)" : text));
                    }
                }
                errorMsg = null;
                break;
            } catch (Exception e) {
                errorMsg = e.getMessage() != null ? e.getMessage() : t("recog_error");
                quotaError = GeminiClient.isQuotaError(e);
                busyError = GeminiClient.isServerBusyError(e)
                        || errorMsg.contains("서버가 잠시 바빠요");
                int code = e instanceof GeminiClient.ApiException
                        ? ((GeminiClient.ApiException) e).code : 0;
                boolean retryable = code == 500 || code == 502
                        || code == 503 || code == 504 || busyError;
                // Groq 폴백이 가능하면 재시도 기다리지 않고 바로 넘긴다.
                if (quotaError || busyError) {
                    if (groqFallbackAvailable()) break;
                }
                if (quotaError || !retryable || attempt >= 2) break;
                DiagLog.log("rec", "전사 서버 오류 같은 녹음 재시도 attempt="
                        + (attempt + 1) + " error=" + errorMsg);
                appendLog("🔁 AI 서버가 바빠서 같은 녹음으로 다시 들어요…");
                try { Thread.sleep(attempt == 0 ? 1200 : 2500); }
                catch (InterruptedException ignored) { break; }
            }
            }
            // 8.3 Groq 폴백: Gemini 모든 모델이 한도/서버 바쁨으로
            // 막혔고 Groq 키가 있으면 같은 녹음을 Whisper로 전사한다.
            if (errorMsg != null && (quotaError || busyError)
                    && groqFallbackAvailable()) {
                try {
                    String iso = Lang.isExplicit(langTag())
                            ? Lang.effectiveTag(langTag()).split("-")[0]
                            : null;
                    String hint = null;
                    if (!pauseProbe && "ko".equals(iso)) {
                        hint = confirming
                                ? "예, 아니오, 네, 아니요"
                                : "유튜브 열어줘, 아래로 내려줘, 위로 올려, "
                                    + "위로 올려줘, 아래로 두번 내려, 조금만 내려, "
                                    + "조금만 올려, 살짝 내려줘, 살짝 올려줘, 일시정지, "
                                    + "재생해줘, 홈 화면으로 가, 유튜브 닫아줘, "
                                    + "뒤로 가기, 스킵 버튼 눌러줘, 검색창";
                    }
                    DiagLog.log("groq", "Gemini 막혀 Groq Whisper 폴백 "
                            + "quota=" + quotaError + " busy=" + busyError);
                    String groqText = GroqClient.transcribe(
                            groqApiKey(), wav, iso, hint);
                    text = groqText;
                    errorMsg = null;
                    quotaError = false;
                    busyError = false;
                    appendLog("🎙 Groq로 알아들었어요: " + groqText);
                } catch (Exception ge) {
                    DiagLog.log("groq", "폴백 실패: " + ge.getMessage());
                }
            }
            syncCooldownPref();
            transcribing.set(false);
            // 전사하는 동안 사용자가 멈췄으면(팝업 끄기/종료) 실행하지 않는다
            if (confirming && confirmLatch == null) {
                finishListenMedia("confirmDone");
                DiagLog.log("rec", "확인 전사 도착했지만 확인이 이미 끝나 버림");
                return;
            }
            if (!confirming && (listeningHalted() || !voiceMode.get())) {
                finishListenMedia("halted");
                DiagLog.log("rec", "전사 도착했지만 듣기가 멈춰 있어 실행 안 함");
                addBubble(t("popup_off"), false);
                return;
            }
            DiagLog.log("rec", "전사 결과 confirm=" + confirming
                    + " ownerEvidence=" + r.ownerEvidence
                    + " text=" + (text == null ? "(오류)" : text)
                    + (errorMsg != null ? " error=" + errorMsg : ""));
            if (errorMsg != null && quotaError) {
                // 8.3: 한도 초과면 재시도하지 않는다. 남은 시간을
                // 말풍선으로 알리고, 기기 내 인식으로 간단한 로컬
                // 명령만 받는 상태로 넘어간다 (listenOnce가 라우팅).
                finishListenMedia("transcribeQuota");
                transcribeFails = 0;
                showQuotaBubble(true);
                if (confirmLatch != null) restartListeningForConfirm();
                else if (voiceMode.get() && !running.get()
                        && !listeningHalted()) {
                    restartListening(200);
                }
                return;
            }
            if (errorMsg != null) {
                finishListenMedia("transcribeError");
                transcribeFails++;
                setEq(EqualizerView.WARN);
                setStatus(errorMsg);
                appendLog("⚠️ " + errorMsg);
                if (errorMsg.contains("API 키가 맞지")) {
                    addBubble(errorMsg + "\n" + t("popup_off"), false);
                    if (confirmLatch != null) answerConfirm(false);
                    stopVoiceMode();
                    return;
                }
                if (transcribeFails == 1 || transcribeFails % 3 == 0) {
                    addBubble(errorMsg, false);
                }
                if (confirmLatch != null) restartListeningForConfirm();
                else if (voiceMode.get() && !running.get() && !listeningHalted()) {
                    long[] delays = {1500, 3000, 6000, 10000};
                    restartListening(delays[
                            Math.min(transcribeFails - 1, delays.length - 1)]);
                }
                return;
            }
            transcribeFails = 0;
            if (text == null || text.trim().isEmpty()) {
                finishListenMedia("noCommand");   // 영상 대사뿐이면 한 번만 재생 복귀
                // 소리는 있었지만 명령으로 들리지 않음.
                // 영상 소리 중이면 조용히 다시 듣고, 말풍선은 너무 자주 띄우지 않는다
                // (주변 대화/TV 소리마다 말풍선이 반복되는 것 방지).
                boolean mediaPlaying = pauseProbe
                        || (guardMedia() && otherMediaPlaying());
                setEq(mediaPlaying ? EqualizerView.IDLE : EqualizerView.WARN);
                // 7.2: 재시도까지 비면 이유를 분명히 표시한다.
                String emptyMsg = emptyRetried
                        ? t("empty_transcript") : t("not_heard");
                setStatus(emptyMsg);
                long nowMs = System.currentTimeMillis();
                if (emptyRetried) {
                    lastNotHeardBubbleAt = nowMs;
                    addBubble(emptyMsg, false);
                    DiagLog.log("rec", "빈 전사 최종: 재시도해도 비어 있음 speechMs="
                            + r.speechMs + " evidenceReason=" + r.evidenceReason);
                } else if (!mediaPlaying && nowMs - lastNotHeardBubbleAt > 15000) {
                    lastNotHeardBubbleAt = nowMs;
                    addBubble(t("not_heard"), false);
                }
                appendLog("🗣 " + emptyMsg);
                if (confirmLatch != null) {
                    // 8.5: 위험 확인 빈 전사는 최대 2회. 그 뒤 취소하고
                    // 일반 듣기로 돌아간다 (무한 확인 금지).
                    if (++confirmEmptyCount >= 2) {
                        DiagLog.log("confirm",
                                "확인 빈 전사 2회, 취소하고 일반 듣기 복귀");
                        addBubble("확인 대답을 못 들어서 취소했어요.", false);
                        answerConfirm(false);
                        restartListening(200);
                    } else {
                        restartListeningForConfirm();
                    }
                }
                else restartListening(200);
                return;
            }
            final String heard = text.trim();
            sessionPartialSeen = true;
            if (partialView != null) ui.post(() -> {
                if (partialView != null) partialView.setText(
                        String.format(Locale.getDefault(), t("partial_heard"), heard));
            });
            setEq(EqualizerView.IDLE);
            if (pauseProbe) {
                // 6.8: 낮은 증거에서는 일시정지만 실행한다.
                ui.post(() -> {
                    if (MediaControl.isPausePriority(heard)) {
                        executePriorityPause(heard, "pauseProbe");
                    } else {
                        DiagLog.log("voice", "일시정지 확인 모드에서 다른 말이라 실행 안 함: "
                                + heard);
                        finishListenMedia("pauseProbeNotPause");
                        restartListening(200);
                    }
                });
                return;
            }
            ArrayList<String> texts = new ArrayList<>();
            texts.add(heard);
            pendingVoiceEvidence = new VoiceEvidence(r.ownerEvidence,
                    r.mediaPlayingAtStart, "geminiRecorder", r.evidenceReason);
            // 6.7: 여기서 미디어를 재개하지 않는다. handleHeardCandidates가
            // 증거·명확한 지시·명령 종류를 확인한 뒤 한 번만 정리한다.
            ui.post(() -> handleHeardCandidates(texts, null));
        }).start();
    }

    private void showListening() {
        setEq(EqualizerView.LISTENING);
        ui.post(() -> statusView.setText(t("listening")));
    }

    private void clearPartial() {
        lastPartialText = "";
        if (partialView != null) ui.post(() -> {
            if (partialView != null) partialView.setText("");
        });
    }

    /** 내 목소리 확인 관문: 짧게 녹음해 등록 음높이와 비교 */
    private void doVoiceGate() {
        if (gateRecording.get() || !voiceMode.get() || running.get()) return;
        gateRecording.set(true);
        gateStop.set(false);
        setEq(EqualizerView.LISTENING);
        BubbleService.updateEqualizer(EqualizerView.LISTENING, 0.35f);
        ui.post(() -> statusView.setText(t("voice_gate")));
        new Thread(() -> {
            // 등록 음높이를 알려줘서, 시끄러운 환경에서도 그 음높이와 가까운
            // 프레임만 골라 판정하게 한다. 가까운 입소리 우선 (5.9).
            VoicePrint.Result r = VoicePrint.record(3, gateStop, enrolledPitch());
            float pitch = r.pitch;
            double diff = VoicePrint.semitoneDiff(enrolledPitch(), pitch);
            DiagLog.log("voice", "목소리 관문 pitch=" + Math.round(pitch)
                    + " enrolled=" + Math.round(enrolledPitch())
                    + " diffSemitones=" + String.format(Locale.US, "%.1f", diff)
                    + " maxRms=" + String.format(Locale.US, "%.3f", r.maxRms)
                    + " validFrames=" + r.validFrames
                    + " matchedFrames=" + r.matchedFrames
                    + " periodicity=" + String.format(Locale.US, "%.2f", r.bestPeriodicity)
                    + " source=" + r.source
                    + " ns=" + r.noiseSuppressor + " aec=" + r.echoCanceler
                    + " agc=" + r.gainControl + " error=" + r.error);
            gateRecording.set(false);
            if (!voiceMode.get() || running.get()) return;
            boolean pitchEvidence = r.matchedFrames >= 2
                    || (pitch > 0 && diff <= 4.0 && r.matchedFrames >= 1);
            if (pitchEvidence) {
                silentFails = 0;
                lastVoiceActivityAt = System.currentTimeMillis();
                voiceGatePassed.set(true);
                setStatus(t("voice_match"));
                ui.post(this::listenOnce);
            } else if (pitch > 0 || r.maxRms >= 0.01f) {
                // 6.7: 크게 들렸다는 이유만으로 관문을 통과시키지 않는다.
                // 영상 대사도 크게 들릴 수 있기 때문이다.
                appendLog("🚫 " + t("ambient_ignored"));
                setStatus(t("ambient_ignored"));
                long nowMs = System.currentTimeMillis();
                if (nowMs - lastAmbientBubbleAt > 20000) {
                    lastAmbientBubbleAt = nowMs;
                    addBubble(t("ambient_ignored"), false);
                }
                ui.post(this::onSilentFail);
            } else if (pitch > 0) {
                appendLog("🚫 " + t("voice_mismatch"));
                addBubble(t("voice_mismatch"), false);
                ui.post(this::onSilentFail);
            } else {
                addBubble(t("not_heard"), false);
                ui.post(this::onSilentFail);
            }
        }).start();
    }

    /** 흔한 명령 단어가 들어 있으면 명령다운 후보로 본다 (여러 언어, 5.9) */
    private boolean looksLikeCommand(String text) {
        if (text == null) return false;
        String x = text.toLowerCase(Locale.ROOT);
        String[] words = {"열어", "검색", "재생", "멈춰", "켜줘", "꺼줘", "전화", "보내",
                "아래로 내려", "위로 올려", "조금만 내려", "조금만 올려",
                "살짝 내려", "살짝 올려", "스크롤",
                "open", "search", "play", "stop", "call", "send", "turn on", "turn off",
                "開いて", "検索", "再生", "止めて", "電話", "打开", "搜索", "播放", "停止",
                "abre", "busca", "reproduce", "ouvre", "cherche", "öffne", "suche",
                "mở", "tìm", "phát", "ဖွင့်", "ရှာ", "ဖွင့်ပါ"};
        for (String w : words) if (x.contains(w)) return true;
        return false;
    }


    private boolean containsAnyLower(String text, String... words) {
        String x = text == null ? "" : text.toLowerCase(Locale.ROOT);
        for (String word : words) if (x.contains(word)) return true;
        return false;
    }

    /**
     * 6.7: 앱 열기 같은 큰 동작은 명확한 지시 문장일 때만 실행한다.
     * 앱 이름 언급, 영상 대사, 주변 대화만으로는 실행하지 않는다.
     */
    /** 영상 대사 인용·언급인지 (6.9: 이것만은 실행 시도도 하지 않는다) */
    private boolean isQuotedMention(String text) {
        if (text == null) return false;
        String x = text.trim().toLowerCase(Locale.ROOT);
        return containsAnyLower(x, "라고 말", "라고 했", "대사", "자막",
                "영상에서 말", "단어가 나왔",
                "he said", "she said", "the video says");
    }

    private boolean isExplicitVoiceCommand(String text) {
        if (text == null) return false;
        String x = text.trim().toLowerCase(Locale.ROOT);
        String compact = x.replaceAll("[\\s\\p{Punct}]+", "");
        if (compact.isEmpty() || compact.length() > 160) return false;
        if (isQuotedMention(text)) return false;
        if (MediaControl.parse(text) != MediaControl.NONE) return true;
        if (MediaControl.isPausePriority(text)) return true;   // 6.8 최우선
        if (Lang.isStopWord(text)) return true;
        if (isPureScrollGoal(text)) return true;
        // 7.9: 제어 동사가 들어간 문장은 명시 지시다. 검색어로 오인 금지.
        if (isControlCommand(text)) return true;
        if (containsAnyLower(x,
                "이 사진 어때", "사진 어때", "이 가게 맛집", "맛집이야",
                "화면 보고", "이 화면 어때", "지금 화면 어때",
                "감성적으로 해줘", "감성적으로 편집", "감성적으로 바꿔줘",
                "포토샵해줘", "인스타그램에 올리고 싶", "인스타에 올리고 싶")) {
            return true;
        }
        if (containsAnyLower(compact,
                "열어줘", "열어주세요", "열어라", "켜줘", "켜주세요",
                "꺼줘", "꺼주세요", "검색해", "찾아줘", "찾아주세요",
                "보여줘", "보여주세요", "알려줘", "알려주세요",
                "눌러줘", "눌러주세요", "실행해", "실행해줘",
                "보내줘", "보내주세요", "전화해", "전화해줘",
                "찍어줘", "찍어주세요", "편집해", "편집해줘",
                "올려줘", "올려주세요", "내려줘", "내려주세요",
                "이동해", "들어가줘", "확인해줘", "설명해줘",
                "분석해줘", "키워줘", "줄여줘", "바꿔줘", "걸어줘",
                "맞춰줘", "시작해줘", "멈춰줘", "그만해줘",
                "스크롤해줘",
                // 6.9: 이동 지시 ("유튜브 홈 화면으로 가" 등)
                "홈화면", "홈으로", "홈에가", "메인화면", "처음화면",
                "으로가", "로가줘", "가줘", "가주세요", "돌아가",
                "뒤로가", "앞으로가", "나가줘", "들어가", "이동해줘",
                // 6.9: 지시 동사가 들어간 문장은 지시로 인정
                "열어", "보여", "틀어", "내려", "올려", "눌러",
                "해줘", "해주세요", "해봐", "좀해")) {
            return true;
        }
        // 6.9: "~으로 가", "~해"처럼 지시로 끝나는 짧은 문장
        if (compact.length() >= 3 && compact.length() <= 40
                && (compact.endsWith("으로가") || compact.endsWith("로가")
                    || compact.endsWith("가자") || compact.endsWith("해줘")
                    || compact.endsWith("주세요"))) {
            return true;
        }
        if (containsAnyLower(x, "go home", "go to ", "take me to",
                "back to home", "home screen")) {
            return true;
        }
        if (containsAnyLower(x,
                "please open", "please search", "please play", "please pause",
                "please show", "please call", "please send", "please turn",
                "please scroll", "please take", "please edit", "please post",
                "can you open", "can you search", "can you show",
                "could you open", "could you search", "could you show")) {
            return true;
        }
        String[] englishImperatives = {"open ", "search ", "play ", "pause ",
                "show ", "call ", "send ", "turn on ", "turn off ",
                "scroll ", "take ", "edit ", "post ", "launch "};
        for (String word : englishImperatives) {
            if (x.startsWith(word)) return true;
        }
        return containsAnyLower(x,
                "開いて", "検索して", "見せて", "教えて", "撮って",
                "編集して", "ください", "打开", "搜索", "给我看",
                "告诉我", "拍一下", "编辑", "请打开", "请搜索",
                "abre ", "busca ", "reproduce ", "muestra ",
                "ouvre ", "cherche ", "montre ", "öffne ", "suche ",
                "zeige ", "ဖွင့်ပါ", "ရှာပါ", "ပြပါ", "ပြောပါ");
    }

    private boolean hasOpenInstruction(String goal) {
        return containsAnyLower(goal,
                "열어", "켜줘", "켜주세요", "실행해", "들어가",
                "open", "launch", "開いて", "打开", "abre", "ouvre",
                "öffne", "ဖွင့်", "설정", "settings", "設定", "设置");
    }

    /**
     * 7.1: 미디어 동작별로 명시 지시가 따로 있어야 한다.
     * "재생"이라는 단어가 목표에 들어 있다는 이유만으로 media_play를
     * 허용하지 않는다. 재생은 "재생해줘/틀어줘" 같은 지시형일 때만.
     */
    private boolean hasMediaInstruction(String goal, String type) {
        int parsed = MediaControl.parse(goal);
        if ("media_play".equals(type)) {
            return parsed == MediaControl.PLAY && hasPlayInstruction(goal);
        }
        if ("media_pause".equals(type)) {
            return parsed == MediaControl.PAUSE
                    || MediaControl.isPausePriority(goal);
        }
        if ("media_next".equals(type)) return parsed == MediaControl.NEXT;
        if ("media_prev".equals(type)) return parsed == MediaControl.PREV;
        return false;
    }

    private boolean hasSystemNavigationInstruction(String goal, String type) {
        if ("home".equals(type)) {
            return containsAnyLower(goal, "홈", "home", "ホーム", "主页");
        }
        if ("recents".equals(type)) {
            return containsAnyLower(goal, "최근 앱", "recents", "recent apps",
                    "最近", "最近应用");
        }
        if ("notifications".equals(type)) {
            return containsAnyLower(goal, "알림", "notification", "通知");
        }
        if ("quick_settings".equals(type)) {
            return containsAnyLower(goal, "빠른 설정", "quick settings",
                    "クイック設定", "快速设置", "와이파이", "블루투스",
                    "밝기", "볼륨", "wifi", "bluetooth", "brightness", "volume");
        }
        if ("lock".equals(type)) {
            return containsAnyLower(goal, "잠가", "잠금", "lock", "ロック", "锁定");
        }
        return true;
    }

    /** 실행 전에 들은 명령을 말풍선으로 한 번만 보여준다 (6.7). */
    private void showHeardBubbleOnce(String text) {
        if (text == null || text.trim().isEmpty()) return;
        String norm = normalizeCommand(text);
        long now = System.currentTimeMillis();
        if (norm.equals(lastHeardBubbleNorm) && now - lastHeardBubbleAt < 8000) {
            return;
        }
        lastHeardBubbleNorm = norm;
        lastHeardBubbleAt = now;
        addBubble(text.trim(), true);
    }

    private void blockHeardCommand(String text, String message, String reason) {
        finishListenMedia(reason);
        voiceGatePassed.set(false);
        setEq(EqualizerView.IDLE);
        setStatus(message);
        appendLog("🚫 " + message);
        DiagLog.log("voice", "실행 차단 reason=" + reason + " text=" + text);
        long now = System.currentTimeMillis();
        if (now - lastAmbientBubbleAt > 10000) {
            lastAmbientBubbleAt = now;
            addBubble(message, false);
        }
        if (voiceMode.get() && !running.get() && !listeningHalted()) {
            restartListening(200);
        }
    }

    /** 확인 대답은 정확한 예/아니오만 인정한다. "예쁜", "그래도"는 아니다. */
    private Boolean parseConfirmAnswer(String text) {
        if (text == null) return null;
        String compact = text.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}]+", "");
        String[] no = {"아니오", "아니", "취소", "하지마", "하지마세요",
                "no", "nope", "いいえ", "やめて", "否", "不", "不要",
                "non", "nein", "нет", "नहीं", "لا", "không", "tidak",
                "ไม่", "မဟုတ်ဘူး", "hindi", "hayır", "nee", "nie",
                "ні", "না", "نہیں", "نه"};
        for (String word : no) if (compact.equals(word)) return Boolean.FALSE;
        String[] yes = {"예", "네", "응", "그래", "실행", "실행해",
                "실행해줘", "해줘", "yes", "yeah", "ok", "okay",
                "はい", "うん", "是", "好", "可以", "sí", "si", "oui",
                "ja", "да", "हाँ", "نعم", "có", "ya", "ใช่",
                "ဟုတ်ကဲ့", "oo", "evet", "sì", "tak", "так",
                "হ্যাঁ", "ہاں", "بله"};
        for (String word : yes) if (compact.equals(word)) return Boolean.TRUE;
        return null;
    }


    /**
     * 6.8: 일시정지는 어떤 말보다 먼저, 낮은 증거에서도 실행한다.
     * 멈추는 동작은 되돌리기 쉽고, 영상 소리 때문에 명령이 묻히는
     * 상황을 끊는 것이 목적이다. 실행 뒤 자동 재개는 하지 않는다.
     */
    private void executePriorityPause(String heard, String reason) {
        voiceGatePassed.set(false);
        silentFails = 0;
        showHeardBubbleOnce(heard);
        saveHistory(heard);
        mediaSuppressAutoResume = true;
        if (youtubeForeground() || isYouTubeGoal(heard)
                || isYouTubeGoal(currentGoal)) {
            startYouTubePausedHold("priorityPause", 120000, false);
        }
        finishListenMedia(reason);
        DiagLog.log("media", "일시정지 최우선 실행 reason=" + reason
                + " heard=" + heard);
        // 8.2: 상태 확인 후 한 번만 (쇼츠/전체화면 중앙 탭, 일반 키).
        // 완료 말풍선은 멈춤이 확인된 뒤에만 보여준다.
        requestPauseOnce("priorityPause:" + reason, true,
                (paused, already) -> {
                    String msg = paused ? "일시정지했어요."
                            : "일시정지를 시도했지만 아직 재생 중이에요. "
                              + "다시 말씀해 주세요.";
                    appendLog((paused ? "⏸ " : "❌ ") + msg);
                    setStatus(msg);
                    addBubble(msg, false);
                });
        if (voiceMode.get() && !listeningHalted()) restartListening(250);
    }

    /** 들은 말 처리: 증거와 명확한 지시를 확인한 뒤에만 실행한다 (6.7). */
    private void handleHeardCandidates(ArrayList<String> rawTexts, float[] rawScores) {
        final VoiceEvidence evidence = pendingVoiceEvidence;
        pendingVoiceEvidence = null;
        // 이미 실행 중이면 새 명령을 겹쳐 실행하지 않는다. 단, 6.8
        // 일시정지 최우선: 증거가 약해도 일시정지만은 영상만 멈춘다.
        if ((running.get() || correcting.get()) && confirmLatch == null) {
            String first = rawTexts != null && !rawTexts.isEmpty()
                    ? rawTexts.get(0) : "";
            if (MediaControl.isPausePriority(first)) {
                executePriorityPause(first, "pauseWhileRunning");
                return;
            }
            voiceGatePassed.set(false);
            finishListenMedia("alreadyRunning");
            appendLog("⏭ " + t("already_running"));
            setStatus(t("already_running"));
            addBubble(t("already_running"), false);
            restartListening(250);   // 7.0: 실행이 끝나면 반드시 다시 듣는다
            return;
        }
        // 빈 후보·중복 제거 (순서 유지), 점수도 같이 정리
        ArrayList<String> texts = new ArrayList<>();
        ArrayList<Float> scoreList = new ArrayList<>();
        for (int i = 0; i < rawTexts.size(); i++) {
            // 8.1: 한국어 오인식 사전 (설치창->검색창 등). 전사 경로와
            // 폰 음성 인식 폴백 경로 모두 여기서 한 번 더 바로잡는다.
            String tx = rawTexts.get(i) == null ? ""
                    : KoreanFix.apply(rawTexts.get(i).trim());
            if (tx.isEmpty() || texts.contains(tx)) continue;
            texts.add(tx);
            scoreList.add(rawScores != null && i < rawScores.length ? rawScores[i] : -1f);
        }
        if (texts.isEmpty()) {
            voiceGatePassed.set(false);
            finishListenMedia("emptyCandidates");
            onSilentFail();
            return;
        }
        float[] scores = new float[scoreList.size()];
        int bestIdx = 0;
        double bestRank = -1;
        for (int i = 0; i < scores.length; i++) {
            scores[i] = scoreList.get(i);
            // 시끄러운 곳에서는 신뢰도만 믿으면 짧은 잡음 후보가 이길 수 있다.
            // 명령다운 길이와 흔한 명령 단어를 함께 봐서 근접 음성 후보를 살린다.
            String cand = texts.get(i);
            int cp = cand.codePointCount(0, cand.length());
            double rank = (scores[i] >= 0 ? scores[i] : 0.45)
                    + Math.min(cp, 24) * 0.008
                    + (looksLikeCommand(cand) ? 0.12 : 0)
                    + (isExplicitVoiceCommand(cand) ? 0.25 : 0)
                    // 6.8: 일시정지 후보는 어떤 말보다 먼저 고른다.
                    + (MediaControl.isPausePriority(cand) ? 1.0 : 0);
            if (rank > bestRank) { bestRank = rank; bestIdx = i; }
        }
        String text = texts.get(bestIdx);
        float confidence = scores[bestIdx];
        StringBuilder candLog = new StringBuilder();
        for (int i = 0; i < texts.size(); i++) {
            if (i > 0) candLog.append(" / ");
            candLog.append(texts.get(i));
            if (scores[i] >= 0) candLog.append(" (").append(Math.round(scores[i] * 100)).append("%)");
        }
        appendLog("🗣 " + String.format(Locale.getDefault(), t("asr_candidates"), candLog.toString()));

        if (confirmLatch != null) {
            if (evidence == null || !evidence.trusted) {
                appendLog("🔇 " + t("ambient_ignored") + " (" + text + ")");
                setStatus(t("ambient_ignored"));
                DiagLog.log("confirm", "확인 대답 차단: 증거 약함 text=" + text
                        + " evidence=" + (evidence == null ? "none"
                                : evidence.source + "/" + evidence.reason));
                long now = System.currentTimeMillis();
                if (now - lastAmbientBubbleAt > 10000) {
                    lastAmbientBubbleAt = now;
                    addBubble(String.format(Locale.getDefault(),
                            t("heard_not_executed"), text), false);
                }
                restartListeningForConfirm();
                return;
            }
            for (String cand : texts) {
                Boolean yn = parseConfirmAnswer(cand);
                if (yn != null) {
                    showHeardBubbleOnce(cand);
                    answerConfirm(yn);
                    return;
                }
            }
            setStatus("❓ " + t("confirm_msg"));
            addBubble(t("confirm_msg"), false);
            restartListeningForConfirm();
            return;
        }
        // 6.8 일시정지 최우선: 증거가 약해도 일시정지 계열은 실행한다.
        // 다른 명령은 아래 게이트를 그대로 통과해야 한다.
        String pauseCandidate = null;
        for (String cand : texts) {
            if (MediaControl.isPausePriority(cand)) {
                pauseCandidate = cand;
                break;
            }
        }
        if (pauseCandidate != null
                && (evidence == null || !evidence.trusted
                    || pauseCandidate.equals(text))) {
            executePriorityPause(pauseCandidate, "priorityPauseHeard");
            return;
        }
        // 6.7 핵심 게이트 1: 주인 목소리 증거가 없으면 전사돼도 실행 금지.
        if (evidence == null || !evidence.trusted) {
            blockHeardCommand(text,
                    String.format(Locale.getDefault(),
                            t("heard_not_executed"), text),
                    "weakOwnerEvidence");
            return;
        }
        // 6.9: 주인 목소리 증거를 통과했으면, 지시가 애매해도 거부
        // 말풍선으로 끝내지 않는다. 들은 말을 보여주고 실행을 시도한다.
        // 영상 대사 인용·언급만은 시도도 하지 않는다.
        if (!isExplicitVoiceCommand(text)) {
            if (isQuotedMention(text)) {
                blockHeardCommand(text,
                        String.format(Locale.getDefault(),
                                t("unclear_command"), text),
                        "quotedMention");
                return;
            }
            // 8.5: 짧고 애매한 오인식("미나이 다다")은 실행하지 않고
            // 다시 듣는다. 유튜브 화면의 검색어 명사구는 예외.
            if (SafetyGuard.ambiguousShort(text) && !youtubeForeground()) {
                commandGuard.remove(text);
                blockHeardCommand(text,
                        String.format(Locale.getDefault(),
                                t("unclear_command"), text),
                        "ambiguousShort");
                return;
            }
            DiagLog.log("voice", "애매한 지시지만 주인 증거로 실행 시도: " + text);
            appendLog("🗣 이렇게 들었어요, 실행해볼게요: " + text);
            showHeardBubbleOnce(text);
        }
        // 8.3: 한도 쿨다운 중에는 기기 내 인식으로 들은 간단한 로컬
        // 명령(일시정지·스크롤·홈·닫기)만 처리한다. 그 밖의 명령은
        // API를 부르지 않고 남은 시간을 말풍선으로 알린다.
        if (GeminiClient.cooldownActive()) {
            if (handleCooldownLocalCommand(text, false)) return;
            blockQuotaCommand(text);
            return;
        }
        // 8.3: 중복 검사는 진입점에서 한 번만. 아래 로컬/미디어/
        // 에이전트 경로가 같은 명령을 다시 검사해 스스로 막지 않게 한다.
        if (isDuplicateCommand(text)) {
            voiceGatePassed.set(false);
            return;
        }
        // 7.9: 닫기/뒤로 가기는 검색·에이전트보다 먼저 로컬 1회 실행.
        if (isCloseAppGoal(text) || isBackGoal(text)) {
            if (handleCloseOrBackGoal(text)) return;
        }
        // 7.4: 스킵 버튼도 에이전트 없이 로컬로 찾아 누른다.
        if (isSkipGoal(text)) {
            silentFails = 0;
            voiceGatePassed.set(false);
            if (handleSkipGoal(text)) return;
        }
        // 7.3: 가운데/보이는 화면 재생은 일반 미디어 재생 키나
        // 에이전트 루프로 새지 않게, 여기서 먼저 로컬 처리한다.
        if (isCenterVideoGoal(text)) {
            silentFails = 0;
            voiceGatePassed.set(false);
            if (handleCenterVideoGoal(text)) return;
        }
        int mediaCmd = MediaControl.parse(text);
        if (mediaCmd != MediaControl.NONE) {
            silentFails = 0;
            voiceGatePassed.set(false);
            handleMediaCommand(text, mediaCmd);
            return;
        }
        if (Lang.isStopWord(text)) {
            showHeardBubbleOnce(text);
            stopVoiceMode();   // 종료 지시 후 미디어는 한 번만 복원
            return;
        }
        // 잡음 거르기 (4.8 완화, 4.9 언어 공정성): 짧은 진짜 명령까지 버리지 않게
        // 기준을 낮추고, 다른 후보가 또렷하면 버리지 않는다.
        // 글자 수는 코드포인트로 세고(미얀마어 결합 문자·이모지 등),
        // 공백 없이 쓰는 언어(중국어·일본어·태국어·미얀마어)는 짧은 명령이
        // 정상이라 길이 기준을 더 낮춘다. 신뢰도 점수는 언어마다 분포가 달라
        // 기준을 조금 더 낮춰 특정 언어가 불리하지 않게 한다.
        boolean noiseSuspect = false;
        if (guardNoise()) {
            String trimmed = text.trim();
            int cp = trimmed.codePointCount(0, trimmed.length());
            boolean noSpace = Lang.noSpaceScript(langTag())
                    || (detectedLangTag != null && !detectedLangTag.isEmpty()
                        && Lang.noSpaceScript(detectedLangTag));
            boolean tooShort = cp <= 1 && confidence >= 0 && confidence < 0.5f;
            boolean unclear = confidence >= 0 && confidence < 0.20f;
            boolean shortUnclear = !trimmed.contains(" ")
                    && cp <= (noSpace ? 2 : 4)
                    && confidence >= 0 && confidence < 0.30f;
            boolean hasClearAlternative = false;
            boolean commandLike = cp >= 2 || looksLikeCommand(trimmed);
            for (int i = 0; i < texts.size(); i++) {
                String alt = texts.get(i).trim();
                if (alt.codePointCount(0, alt.length()) >= 2) commandLike = true;
                if (alt.codePointCount(0, alt.length()) >= 2
                        && (scores[i] < 0 || scores[i] >= 0.30f)) {
                    hasClearAlternative = true;
                    break;
                }
            }
            if ((tooShort || unclear || shortUnclear) && !hasClearAlternative) {
                if (noisyRescue() && commandLike) {
                    // 증거와 명확한 지시를 이미 통과한 후보만 AI 교정으로
                    // 확인한다. 교정 결과가 애매하면 실행하지 않는다.
                    noiseSuspect = true;
                    appendLog("🎙 " + t("noisy_rescue_status") + ": " + text);
                    DiagLog.log("asr", "잡음 속 명시 명령 교정 confidence="
                            + String.format(Locale.US, "%.2f", confidence)
                            + " candidates=" + texts.size() + " " + sessionMicSummary());
                    setStatus(t("noisy_rescue_status"));
                } else {
                    commandGuard.remove(text);   // 8.3: 실행 안 됐으니 다시 말하면 받는다
                    blockHeardCommand(text,
                            String.format(Locale.getDefault(),
                                    t("heard_not_executed"), text),
                            "noiseSuspect");
                    if (micLevelView != null) ui.post(() -> {
                        if (micLevelView != null) micLevelView.setText(t("mic_low"));
                    });
                    return;
                }
            }
        }
        silentFails = 0;              // 진짜 명령을 받았으니 무음 카운터 초기화
        voiceGatePassed.set(false);   // 다음 명령은 목소리 확인부터 다시
        // 4.8: 후보가 여럿이거나 신뢰도가 낮으면 AI가 문맥으로 교정 (기본 켜짐).
        // 미디어/종료/예아니오는 위에서 바로 처리해 빠르게 반응한다.
        // 8.3: 모든 모델이 쿨다운 중일 때만 교정하지 않는다.
        String apiKey = prefs.getString("api_key", "").trim();
        boolean needCorrect = !apiKey.isEmpty()
                && !GeminiClient.cooldownActive()
                && (noiseSuspect
                    || (asrCorrect()
                        && (texts.size() > 1 || (confidence >= 0 && confidence < 0.75f))));
        showHeardBubbleOnce(text);   // 실행 전 들은 명령 표시 (6.7)
        if (needCorrect) {
            correctThenRun(apiKey, texts, scores, text);
        } else {
            dispatchCommand(text);
        }
    }

    private String normalizeCommand(String text) {
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}]+", " ").trim();
    }

    /**
     * 같은 명령이 짧은 시간에 또 들어오면 중복 실행으로 보고 막는다.
     * 8.3: 최근 명령 몇 개를 12초 동안 기억하고, 말투 차이
     * ("유튜브 열어줘"/"유튜브 열어")도 같은 명령으로 본다.
     * 일시정지·스크롤·뒤로 가기·종료는 다시 말할 때마다 한 번씩
     * 더 해야 하므로 예외다. 검사는 진입점에서 한 번만 한다.
     */
    private boolean isDuplicateCommand(String text) {
        boolean exempt = MediaControl.isPausePriority(text)
                || isPureScrollGoal(text) || isBackGoal(text)
                || Lang.isStopWord(text);
        boolean blocked = commandGuard.checkAndRecord(
                text, System.currentTimeMillis(), exempt);
        if (!blocked) return false;
        finishListenMedia("duplicateCommand");
        appendLog("⏭ " + t("duplicate_cmd") + ": " + text);
        setStatus(t("duplicate_cmd"));
        addBubble(t("duplicate_cmd"), false);
        DiagLog.log("voice", "중복 명령 차단: " + text);
        if (voiceMode.get() && !running.get()) restartListening(1000);
        return true;
    }

    // ---------- 8.3 무료 한도 쿨다운 ----------

    /** 남은 쿨다운 시간을 선택 언어로: "45초" / "2분 10초" (올림). */
    private String quotaRemainingText() {
        long sec = Math.max(1L,
                (GeminiClient.cooldownRemainingMs() + 999L) / 1000L);
        if (sec < 60L) {
            return String.format(Locale.getDefault(), t("quota_sec"), sec);
        }
        long min = sec / 60L;
        long rest = sec % 60L;
        if (rest == 0L) {
            return String.format(Locale.getDefault(), t("quota_min"), min);
        }
        return String.format(Locale.getDefault(),
                t("quota_min_sec"), min, rest);
    }

    private String quotaBubbleMessage() {
        String key = GeminiClient.cooldownKind() == 503
                ? "busy_cooldown" : "quota_cooldown";
        return String.format(Locale.getDefault(),
                t(key), quotaRemainingText());
    }

    /** 모델별 쿨다운을 저장해 앱을 다시 켜도 그대로 이어지게 한다. */
    private void syncCooldownPref() {
        prefs.edit()
                .putLong("api_cooldown_until_agent",
                        GeminiClient.cooldownUntilMs(
                                GeminiClient.MODEL_AGENT))
                .putInt("api_cooldown_kind_agent",
                        GeminiClient.cooldownKindOf(
                                GeminiClient.MODEL_AGENT))
                .putLong("api_cooldown_until_transcribe",
                        GeminiClient.cooldownUntilMs(
                                GeminiClient.MODEL_TRANSCRIBE))
                .putInt("api_cooldown_kind_transcribe",
                        GeminiClient.cooldownKindOf(
                                GeminiClient.MODEL_TRANSCRIBE))
                .apply();
    }

    /**
     * 한도 쿨다운 말풍선. 남은 시간을 보여준다.
     * force=false면 10초에 한 번만 띄워 말풍선이 반복되지 않게 한다.
     */
    private void showQuotaBubble(boolean force) {
        syncCooldownPref();
        long now = System.currentTimeMillis();
        if (!force && now - lastQuotaBubbleAt < 10000L) return;
        lastQuotaBubbleAt = now;
        String msg = quotaBubbleMessage();
        setEq(EqualizerView.WARN);
        setStatus(msg);
        appendLog("⏳ " + msg);
        addBubble(msg, false);
        DiagLog.log("gemini", "쿨다운 말풍선 remainingMs="
                + GeminiClient.cooldownRemainingMs());
    }

    /** 쿨다운 중 API가 필요한 명령: 실행하지 않고 남은 시간을 알린다. */
    private void blockQuotaCommand(String text) {
        finishListenMedia("quotaCooldown");
        voiceGatePassed.set(false);
        DiagLog.log("gemini", "쿨다운 중 명령 차단: " + text
                + " remainingMs=" + GeminiClient.cooldownRemainingMs());
        showQuotaBubble(false);
        if (voiceMode.get() && !running.get() && !listeningHalted()) {
            restartListening(200);
        }
    }

    /** 시스템 홈 이동 지시인지 ("홈으로 가", "홈 화면으로 가"). */
    private boolean isSystemHomeGoal(String goal) {
        if (goal == null || isQuotedMention(goal)) return false;
        String c = compactGoal(goal);
        return c.equals("홈으로가") || c.equals("홈화면으로가")
                || c.equals("홈으로") || c.equals("홈화면")
                || c.equals("홈으로가줘") || c.equals("홈화면으로가줘")
                || c.equals("메인화면으로가") || c.equals("gohome")
                || c.equals("homescreen") || c.equals("ホームに戻って");
    }

    /** 시스템 홈으로 로컬 이동 (재생 중이면 한 번 멈추고 나간다). */
    private boolean handleSystemHomeGoal(String goal) {
        if (!isSystemHomeGoal(goal)) return false;
        PilotAccessibilityService svc = PilotAccessibilityService.instance;
        currentGoal = goal;
        showHeardBubbleOnce(goal);
        saveHistory(goal);
        silentFails = 0;
        voiceGatePassed.set(false);
        mediaSuppressAutoResume = true;
        clearYouTubePausedHold("systemHomeGoal");
        requestPauseOnce("systemHomeGoal", true, (paused, already) -> {
            boolean ok = svc != null && svc.pressHome();
            String msg = ok ? "홈 화면으로 갔어요."
                    : "홈으로 가지 못했어요. 화면 조작(접근성)을 확인해 주세요.";
            DiagLog.log("control", "시스템 홈 로컬 실행 ok=" + ok
                    + " goal=" + goal);
            appendLog((ok ? "🏠 " : "❌ ") + msg);
            setStatus(msg);
            addBubble(msg, false);
            finishListenMedia("systemHomeGoal");
            speak(msg);
            if (voiceMode.get() && !listeningHalted()) {
                restartListening(200);
            }
        });
        return true;
    }

    /**
     * 8.3: 쿨다운 중 기기 내 음성 인식으로 처리할 수 있는 간단한
     * 로컬 명령인지 실행까지 한다. 일시정지·스크롤·홈·닫기
     * (+뒤로 가기·종료)만 허용하고, 그 밖은 false를 돌려준다.
     * alreadyRecorded=true면 중복 검사를 이미 한 명령이라 다시
     * 검사하지 않는다 (교정 실패 후 원문 실행 경로).
     */
    private boolean handleCooldownLocalCommand(String text,
                                               boolean alreadyRecorded) {
        if (Lang.isStopWord(text)) {
            showHeardBubbleOnce(text);
            stopVoiceMode();
            return true;
        }
        if (MediaControl.isPausePriority(text)) {
            executePriorityPause(text, "quotaLocalPause");
            return true;
        }
        boolean local = isCloseAppGoal(text) || isBackGoal(text)
                || isPureScrollGoal(text) || isYouTubeHomeGoal(text)
                || isSystemHomeGoal(text);
        if (!local) return false;
        if (!alreadyRecorded && isDuplicateCommand(text)) return true;
        silentFails = 0;
        voiceGatePassed.set(false);
        showHeardBubbleOnce(text);
        if (isCloseAppGoal(text) || isBackGoal(text)) {
            return handleCloseOrBackGoal(text);
        }
        if (isPureScrollGoal(text)) {
            handleScrollCommand(text, true);
            return true;
        }
        if (isYouTubeHomeGoal(text)) {
            if (handleYouTubeHomeGoal(text)) return true;
            // 홈 탭을 못 찾으면 쿨다운 중에는 에이전트로 넘기지 않는다.
            blockQuotaCommand(text);
            return true;
        }
        return handleSystemHomeGoal(text);
    }

    /**
     * 7.3: "가운데/보이는 화면 재생" 모든 표현 변형과
     * "유튜브 열어서 가운데 보이는 화면 재생해줘" 복합 지시인지.
     * "가운데 화면", "앞에 보이는 가운데 화면"처럼 가운데/중앙/중간/
     * 보이는 + 화면/영상이면, 유튜브 앞 화면 감지가 실패해도
     * 에이전트로 넘기지 않고 로컬 가운데 영상 클릭으로 처리한다.
     * (순서 실행이 유튜브를 먼저 열어준다.)
     */
    private boolean isCenterVideoGoal(String goal) {
        if (goal == null) return false;
        if (isQuotedMention(goal)) return false;
        String compact = goal.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}]+", "");
        if (containsAnyLower(compact, "어때", "보고답", "설명해", "분석해")) {
            return false;   // 비전 질문은 기존 경로
        }
        boolean screenOrVideo = containsAnyLower(compact,
                "화면", "영상", "동영상", "video", "screen");
        if (!screenOrVideo) return false;
        // 7.4: "화면 재생해 줘", "영상 재생해 줘"처럼 가운데 표현이
        // 없어도 화면/영상 재생 지시는 로컬 처리한다. 예전에는 이
        // 표현이 에이전트로 새서 hold에 막혀 재생이 안 됐다.
        boolean playVerb = containsAnyLower(compact,
                "재생해", "재생하", "틀어", "play", "再生", "播放")
                // 7.9: "앞에 보이는 화면 재생"처럼 재생으로 끝나는 짧은 지시
                || compact.endsWith("재생");
        if (playVerb && !containsAnyLower(compact, "음악", "노래", "music", "song")) {
            return true;
        }
        boolean verb = containsAnyLower(compact,
                "열어", "눌러", "클릭", "켜줘", "켜",
                "open", "tap");
        if (!verb) return false;
        boolean strongCenter = containsAnyLower(compact,
                "가운데", "중앙", "중간", "보이는", "앞에보이는",
                "center", "middle", "infront", "onscreen");
        if (strongCenter) return true;
        // 약한 표현(이 화면/지금 화면)은 유튜브 맥락에서만
        if (!youtubeForeground() && !isYouTubeGoal(goal)) return false;
        return containsAnyLower(compact,
                "지금보이는화면", "지금화면", "현재화면", "보이는화면",
                "이화면", "이영상", "currentvideo", "thisvideo");
    }

    /** 7.4: 광고 스킵 버튼 지시인지 */
    private boolean isSkipGoal(String goal) {
        if (goal == null || isQuotedMention(goal)) return false;
        String compact = goal.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}]+", "");
        if (compact.length() > 40) return false;
        boolean skipWord = containsAnyLower(compact,
                "스킵", "skip", "건너뛰", "건너뛰기", "광고넘겨", "광고건너");
        if (!skipWord) return false;
        return containsAnyLower(compact,
                "눌러", "눌러줘", "해줘", "해주세요", "버튼", "skip",
                "건너뛰어", "건너뛰줘", "넘겨줘");
    }

    /**
     * 7.4: 스킵 버튼을 로컬로 찾아 누른다. 에이전트 루프로 가면
     * 클릭 뒤 hold가 걸려 본 영상이 멈추는 일이 있었다. 명시 지시이므로
     * 실행 전에 일시정지 유지를 풀고, 못 찾으면 이유를 말풍선으로 알린다.
     */
    private boolean handleSkipGoal(String goal) {
        if (!isSkipGoal(goal)) return false;
        PilotAccessibilityService svc = PilotAccessibilityService.instance;
        if (svc == null) {
            String msg = t("need_a11y");
            setStatus(msg);
            addBubble(msg, false);
            DiagLog.log("media", "스킵 실패: 접근성 없음 goal=" + goal);
            if (voiceMode.get() && !listeningHalted()) restartListening(200);
            return true;
        }
        if (!running.compareAndSet(false, true)) {
            addBubble(t("already_running"), false);
            restartListening(250);
            return true;
        }
        currentGoal = goal;
        stopListeningOnly();
        saveHistory(goal);
        showHeardBubbleOnce(goal);
        setEq(EqualizerView.THINKING);
        setStatus(t("running"));
        appendLog("⏭ " + goal);
        mediaSuppressAutoResume = true;
        clearYouTubePausedHold("skipGoal");
        new Thread(() -> {
            boolean ok = false;
            try {
                // 스킵 버튼은 광고 시작 몇 초 뒤에 나타날 수 있어 잠깐 기다리며 찾는다.
                long deadline = System.currentTimeMillis() + 4000;
                while (!ok && System.currentTimeMillis() < deadline) {
                    ok = svc.clickByTextContains(
                            "광고 건너뛰기", "건너뛰기", "스킵", "Skip ad",
                            "Skip", "スキップ", "跳过广告", "跳过");
                    if (!ok) Thread.sleep(500);
                }
                DiagLog.log("media", "스킵 버튼 클릭 ok=" + ok + " goal=" + goal);
                if (ok) {
                    Thread.sleep(800);
                    if (!otherMediaPlayingRaw()) {
                        MediaControl.send(this, MediaControl.PLAY);
                        Thread.sleep(700);
                    }
                }
            } catch (InterruptedException ignored) {
            } catch (Exception e) {
                DiagLog.log("media", "스킵 예외: " + e.getMessage());
            }
            running.set(false);
            String msg = t(ok ? "skip_done" : "skip_not_found");
            final boolean finalOk = ok;
            ui.post(() -> {
                setStatus(msg);
                if (!ttsEnabled()) {
                    setEq(finalOk ? EqualizerView.IDLE : EqualizerView.WARN);
                }
            });
            appendLog((ok ? "✅ " : "❌ ") + msg);
            addBubble(msg, false);
            finishListenMedia("skipDone");
            speak(msg);
            silentFails = 0;
            if (voiceMode.get() && !listeningHalted()) {
                restartListening(ttsEnabled() ? 800 : 120);
            }
        }).start();
        return true;
    }

    /**
     * 7.3: 복합 지시를 순서대로 로컬 실행한다.
     * 유튜브가 안 열려 있으면 먼저 열고, 화면이 뜰 때까지 기다린 뒤
     * 가운데 영상을 눌러 재생/열기한다. 완료 말풍선은 실제 동작
     * (유튜브 표시 + 클릭, 재생 지시면 재생 시작) 확인 후에만 띄우고,
     * 실패하면 이유를 말풍선으로 보여준다.
     */
    /**
     * 8.8: 유튜브가 아닌 영상 앱(인스타 릴스/틱톡/넷플릭스 등) 재생.
     * 이미 재생 중이면 건드리지 않고, 미디어 키 -> (스트리밍 제외)
     * 중앙 탭 한 번 순서로 시도하고 실제 재생을 확인한다.
     */
    private boolean playCurrentVideoApp(PilotAccessibilityService svc)
            throws InterruptedException {
        if (otherMediaPlayingRaw()) return true;
        MediaControl.send(this, MediaControl.PLAY);
        long deadline = System.currentTimeMillis() + 1800;
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(300);
            if (otherMediaPlayingRaw()) return true;
        }
        String pkg = currentPackageName();
        if (svc != null && !AppClassifier.isStreaming(pkg)) {
            android.util.DisplayMetrics dm =
                    getResources().getDisplayMetrics();
            int cx = PauseSurface.clampCenterX(
                    dm.widthPixels / 2, dm.widthPixels);
            int cy = PauseSurface.clampCenterY(
                    dm.heightPixels / 2, dm.heightPixels);
            boolean tapped = svc.tap(cx, cy);
            DiagLog.log("media", "영상 앱 중앙 탭 재생 pkg=" + pkg
                    + " ok=" + tapped);
            deadline = System.currentTimeMillis() + 2500;
            while (System.currentTimeMillis() < deadline) {
                Thread.sleep(350);
                if (otherMediaPlayingRaw()) return true;
            }
        }
        return otherMediaPlayingRaw();
    }

    private boolean handleCenterVideoGoal(String goal) {
        if (!isCenterVideoGoal(goal)) return false;
        PilotAccessibilityService svc = PilotAccessibilityService.instance;
        // 8.8: 앱 분류 게이트. 쇼핑/일반 앱에서 "영상 재생"은 상품·
        // 게시물 클릭이 아니다. 영상 앱 이름이 적혀 있을 때만 그 앱을
        // 열어 재생하고, 아니면 누르지 않고 이유를 알려준다.
        if (svc != null) {
            int cls = currentAppClass();
            String named = AppClassifier.namedVideoApp(goal);
            DiagLog.log("media", "영상 재생 앱 분류="
                    + AppClassifier.label(cls) + " pkg="
                    + currentPackageName() + " named=" + named
                    + " goal=" + goal);
            if (!AppClassifier.isVideo(cls)
                    && cls != AppClassifier.MUSIC && named == null) {
                String msg = "지금은 " + AppClassifier.label(cls)
                        + "이라 영상 재생으로 상품이나 항목을 누르지 않았어요. "
                        + "유튜브 영상을 재생하려면 \"유튜브 영상 재생해줘\"라고 "
                        + "말씀해 주세요.";
                currentGoal = goal;
                showHeardBubbleOnce(goal);
                setStatus(msg);
                appendLog("⏸ " + msg);
                addBubble(msg, false);
                finishListenMedia("videoPlayBlockedGeneralApp");
                if (voiceMode.get() && !listeningHalted()) {
                    restartListening(250);
                }
                return true;
            }
        }
        if (svc == null) {
            String msg = t("need_a11y");
            setStatus(msg);
            addBubble(msg, false);
            DiagLog.log("media", "가운데 영상 실패: 접근성 없음 goal=" + goal);
            if (voiceMode.get() && !listeningHalted()) restartListening(200);
            return true;
        }
        if (!running.compareAndSet(false, true)) {
            addBubble(t("already_running"), false);
            restartListening(250);
            return true;
        }
        boolean play = hasPlayInstruction(goal)
                || goal.replaceAll("[\\s\\p{Punct}]+", "").contains("재생");
        currentGoal = goal;
        stopListeningOnly();
        saveHistory(goal);
        showHeardBubbleOnce(goal);
        setEq(EqualizerView.THINKING);
        setStatus(t("running"));
        appendLog("▶ " + goal);
        DiagLog.log("media", "가운데 영상 로컬 처리 play=" + play
                + " youtubeForeground=" + youtubeForeground()
                + " goal=" + goal);
        mediaSuppressAutoResume = true;
        if (play) {
            clearYouTubePausedHold("centerVideoPlay");
        }
        new Thread(() -> {
            String failReason = null;
            boolean ok = false;
            try {
                // 7.4: "화면 재생해 줘"를 다른 앱에서 말했는데 유튜브를
                // 여는 일은 없게, 유튜브/가운데 표현이 있을 때만 연다.
                String compactGoal = goal.trim().toLowerCase(Locale.ROOT)
                        .replaceAll("[\\s\\p{Punct}]+", "");
                int videoPos = CenterVideoGuard.positionOf(goal);
                boolean wantsYouTube = isYouTubeGoal(goal)
                        || videoPos != CenterVideoGuard.POS_ANY
                        || containsAnyLower(compactGoal, "가운데", "중앙", "중간",
                                "보이는", "center", "middle");
                String namedApp = AppClassifier.namedVideoApp(goal);
                int fgCls = currentAppClass();
                if (play && AppClassifier.isVideo(fgCls)
                        && !youtubeForeground()) {
                    // 8.8: 인스타 릴스/틱톡/넷플릭스 등 지금 영상 앱 재생
                    ok = playCurrentVideoApp(svc);
                    DiagLog.log("media", "영상 앱 재생 ok=" + ok
                            + " pkg=" + currentPackageName());
                    if (!ok) failReason = t("center_video_fail_play");
                } else if (play && namedApp != null
                        && !"YouTube".equals(namedApp)
                        && !AppClassifier.isVideo(fgCls)) {
                    // 8.8: 이름 적힌 영상 앱을 열어 재생
                    boolean launched = openApp(namedApp);
                    DiagLog.log("media", "영상 앱 열기 app=" + namedApp
                            + " launched=" + launched);
                    long deadline = System.currentTimeMillis() + 8000;
                    while (!AppClassifier.isVideo(currentAppClass())
                            && System.currentTimeMillis() < deadline) {
                        Thread.sleep(300);
                    }
                    if (!AppClassifier.isVideo(currentAppClass())) {
                        failReason = t("center_video_fail_open");
                    } else {
                        Thread.sleep(1200);
                        ok = playCurrentVideoApp(svc);
                        if (!ok) failReason = t("center_video_fail_play");
                    }
                } else if (!youtubeForeground() && play && !wantsYouTube) {
                    // 지금 앱의 화면/영상을 그대로 재생한다.
                    MediaControl.send(this, MediaControl.PLAY);
                    long deadline = System.currentTimeMillis() + 3000;
                    boolean playing = otherMediaPlayingRaw();
                    while (!playing && System.currentTimeMillis() < deadline) {
                        Thread.sleep(350);
                        playing = otherMediaPlayingRaw();
                    }
                    DiagLog.log("media", "화면 재생 로컬 키 playing=" + playing
                            + " goal=" + goal);
                    ok = playing;
                    if (!ok) failReason = t("center_video_fail_play");
                } else if (!youtubeForeground()) {
                    // 1) 유튜브 열기 (이미 떠 있으면 건너뜀)
                    boolean launched = openApp("유튜브");
                    DiagLog.log("media", "복합 지시: 유튜브 열기 launched="
                            + launched);
                    long deadline = System.currentTimeMillis() + 8000;
                    while (!youtubeForeground()
                            && System.currentTimeMillis() < deadline) {
                        Thread.sleep(300);
                    }
                    if (!youtubeForeground()) {
                        failReason = t("center_video_fail_open");
                    } else {
                        Thread.sleep(1500);   // 화면/썸네일 로딩 대기
                    }
                }
                if (failReason == null && !ok) {
                    if (!play) {
                        startYouTubePausedHold("centerVideoOpen", 120000, false);
                    }
                    // 2) 가운데 영상 클릭 (7.7: 고정 좌표 대신 접근성
                    // 트리에서 중앙에 가장 가까운 큰 영상 카드 후보를
                    // 순서대로 눌러 본다. 7.6 로그에서 썸네일이 고정
                    // 좌표보다 아래에 있어 빗나갔다.)
                    android.util.DisplayMetrics dm =
                            getResources().getDisplayMetrics();
                    java.util.List<int[]> cands =
                            svc.centerVideoCandidates(videoPos);
                    DiagLog.log("media", "영상 위치 지시="
                            + CenterVideoGuard.positionLabel(videoPos)
                            + " goal=" + goal);
                    boolean tapped = false;
                    boolean playingNow = false;
                    boolean leftYouTube = false;
                    if (cands.isEmpty()) {
                        // 8.9: 광고 제외 후 후보가 없으면 고정 좌표를
                        // 누르지 않는다 (광고/상품 링크를 누를 수 있음).
                        DiagLog.log("media",
                                "가운데 영상 안전 후보 없음, 고정 좌표 누르지 않음");
                        failReason = t("center_video_no_safe");
                    }
                    for (int ci = 0; ci < cands.size() && !playingNow
                            && !leftYouTube; ci++) {
                        int[] c = cands.get(ci);
                        boolean safe = c.length > 4 && c[4] == 1;
                        if (ci > 0) {
                            // 8.9: 재생 확인 실패 뒤에는 무조건 다음
                            // 후보를 누르지 않는다. 안전 후보(영상 단서
                            // 뚜렷)이고, 아직 유튜브 피드 화면이며,
                            // 그 후보가 지금 화면에도 있을 때만 누른다.
                            // 시청 화면으로 넘어갔으면 피드 좌표는
                            // 무효라 광고/댓글을 누를 수 있다.
                            if (!safe) {
                                DiagLog.log("media",
                                        "가운데 영상 다음 후보 중단: 안전 후보 아님 idx="
                                                + ci);
                                break;
                            }
                            if (!youtubeForeground()
                                    || CenterVideoGuard.looksLikeWatchScreen(
                                            svc.screenClueText())) {
                                DiagLog.log("media",
                                        "가운데 영상 다음 후보 중단: 화면 바뀜 fg="
                                                + currentPackageName());
                                break;
                            }
                            boolean stillThere = false;
                            for (int[] now : svc.centerVideoCandidates(videoPos)) {
                                if (Math.abs(now[0] - c[0])
                                            < dm.widthPixels * 0.2
                                        && Math.abs(now[1] - c[1])
                                            < dm.heightPixels * 0.12) {
                                    stillThere = true; break;
                                }
                            }
                            if (!stillThere) {
                                DiagLog.log("media",
                                        "가운데 영상 다음 후보 중단: 후보 사라짐 idx="
                                                + ci);
                                break;
                            }
                        }
                        boolean t1 = svc.tap(c[0], c[1]);
                        tapped = tapped || t1;
                        DiagLog.log("media", "가운데 영상 후보 클릭 idx=" + ci
                                + " ok=" + t1 + " x=" + c[0] + " y=" + c[1]
                                + " w=" + c[2] + " h=" + c[3]
                                + " safe=" + safe);
                        if (!play) {
                            Thread.sleep(700);
                            if (!youtubeForeground()) leftYouTube = true;
                            break;
                        }
                        long dl = System.currentTimeMillis() + 2500;
                        while (System.currentTimeMillis() < dl) {
                            Thread.sleep(400);
                            if (otherMediaPlayingRaw()) {
                                playingNow = true; break;
                            }
                            // 8.9: 클릭 후 유튜브가 아니면 광고/외부
                            // 링크로 넘어간 것. 즉시 중단한다.
                            if (!youtubeForeground()) {
                                leftYouTube = true; break;
                            }
                        }
                        DiagLog.log("media", "가운데 영상 후보 재생 확인 idx="
                                + ci + " playing=" + playingNow
                                + " fg=" + currentPackageName());
                        if (!playingNow && !leftYouTube
                                && ci + 1 < cands.size()
                                && youtubeForeground()
                                && !CenterVideoGuard.looksLikeWatchScreen(
                                        svc.screenClueText())) {
                            // 다음 후보로 넘어가기 전 재생 키 한 번
                            MediaControl.send(this, MediaControl.PLAY);
                            Thread.sleep(700);
                            playingNow = otherMediaPlayingRaw();
                            if (!youtubeForeground()) leftYouTube = true;
                        }
                    }
                    if (leftYouTube) {
                        // 8.9: 유튜브 밖으로 나갔으면 뒤로 가서
                        // 돌아오고, 다음 후보/재생 키는 보내지 않는다.
                        String leftPkg = currentPackageName();
                        boolean back = svc.pressBack();
                        Thread.sleep(900);
                        DiagLog.log("media",
                                "가운데 영상 유튜브 이탈 중단 leftPkg=" + leftPkg
                                        + " back=" + back
                                        + " fg=" + currentPackageName());
                        failReason = t("center_video_left");
                    } else if (failReason == null && !tapped
                            && !cands.isEmpty()) {
                        failReason = t("center_video_fail_tap");
                    } else if (play && playingNow) {
                        ok = true;
                    } else if (play && failReason == null) {

                        // 3) 재생 시작 확인 후에만 완료.
                        // 7.6: 클릭 후에도 playing=false면 재생 키를
                        // 간격을 두고 추가 전송하고, 그래도 안 되면
                        // 가운데를 한 번 더 눌러 재생 오버레이를 깨운다.
                        boolean playing = false;
                        for (int step = 0; step < 6 && !playing; step++) {
                            Thread.sleep(step == 0 ? 900 : 1100);
                            // 8.9: 유튜브 밖이면 재생 키/재클릭 중단+복귀
                            if (!youtubeForeground()) {
                                String leftPkg = currentPackageName();
                                boolean back = svc.pressBack();
                                Thread.sleep(900);
                                DiagLog.log("media",
                                        "가운데 영상 유튜브 이탈 중단(재생 확인) leftPkg="
                                                + leftPkg + " back=" + back
                                                + " fg=" + currentPackageName());
                                failReason = t("center_video_left");
                                break;
                            }
                            playing = otherMediaPlayingRaw();
                            DiagLog.log("media", "가운데 영상 재생 확인 step="
                                    + step + " playing=" + playing);
                            if (playing) break;
                            if (step == 3) {
                                // 8.9: 피드 후보 좌표 재클릭 금지.
                                // 지금 플레이어 표면 중앙만 다시 누른다.
                                int[] surf = svc.youtubePauseSurface();
                                boolean retap = svc.tap(surf[1], surf[2]);
                                DiagLog.log("media",
                                        "가운데 영상 플레이어 재클릭 ok=" + retap
                                                + " x=" + surf[1]
                                                + " y=" + surf[2]);
                            } else {
                                MediaControl.send(this, MediaControl.PLAY);
                                DiagLog.log("media",
                                        "가운데 영상 재생 키 추가 전송 step="
                                                + step);
                            }
                        }
                        if (!playing && failReason == null) {
                            Thread.sleep(900);
                            playing = otherMediaPlayingRaw()
                                    && youtubeForeground();
                            DiagLog.log("media", "가운데 영상 최종 재생 확인 playing="
                                    + playing + " fg=" + currentPackageName());
                        }
                        if (playing && failReason == null) ok = true;
                        else if (failReason == null) {
                            failReason = t("center_video_fail_play");
                        }
                    } else if (failReason == null) {
                        Thread.sleep(700);
                        ok = youtubeForeground();
                        if (!ok) failReason = t("center_video_fail_open");
                    }
                }
            } catch (InterruptedException e) {
                failReason = t("center_video_fail_tap");
            } catch (Exception e) {
                DiagLog.log("media", "가운데 영상 예외: " + e.getMessage());
                failReason = t("center_video_fail_tap");
            }
            running.set(false);
            final boolean finalOk = ok;
            if (ok && play) noteExplicitPlay("centerVideo");
            if (ok) recordAppCommand(goal);
            String msg = ok ? t(play ? "center_video_played"
                    : "center_video_opened")
                    : (failReason != null ? failReason
                            : t("center_video_fail_tap"));
            ui.post(() -> {
                setStatus(msg);
                if (!ttsEnabled()) {
                    setEq(finalOk ? EqualizerView.IDLE : EqualizerView.ERROR);
                }
            });
            appendLog((ok ? "✅ " : "❌ ") + msg);
            addBubble(msg, false);
            finishListenMedia("centerVideoDone");
            speak(msg);
            silentFails = 0;
            if (voiceMode.get() && !listeningHalted()) {
                restartListening(ttsEnabled() ? 800 : 120);
            }
        }).start();
        return true;
    }



    /** 7.9: 공백/문장부호 제거 + 소문자 */
    private String compactGoal(String goal) {
        return goal == null ? "" : goal.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}]+", "");
    }

    /**
     * 7.9: 제어 동사가 들어간 문장인지. 이런 문장은 절대 검색어로
     * 취급하지 않는다. 7.8 로그에서 "유튜브 닫아줘", "앱 닫아",
     * "앞에 보이는 화면 재생"이 검색창에 그대로 입력됐다.
     */
    private boolean isControlCommand(String goal) {
        if (goal == null || isQuotedMention(goal)) return false;
        String c = compactGoal(goal);
        if (c.isEmpty() || c.length() > 80) return false;
        return containsAnyLower(c,
                "닫아", "닫어", "닫아줘", "닫아주세요", "종료해", "종료해줘",
                "앱종료", "유튜브종료", "끝내줘", "나가줘", "나가기",
                "뒤로가", "뒤로가기", "뒤로", "홈으로", "홈화면", "홈에가",
                "재생", "일시정지", "멈춰", "정지해", "스크롤", "내려줘",
                "올려줘", "아래로내려", "위로올려", "위로올려줘",
                "조금만내려", "조금만올려", "살짝내려", "살짝올려",
                "열어줘", "열어주세요",
                "켜줘", "꺼줘", "눌러줘", "스킵", "건너뛰", "다음곡",
                "다음영상", "이전곡", "이전영상", "검색해줘", "검색해",
                "찾아줘", "보여줘", "틀어줘",
                "close", "exit", "goback", "gohome", "homescreen",
                "play", "pause", "scroll", "open", "skip", "next", "previous",
                "閉じて", "終了して", "戻って", "再生", "一時停止", "ホーム",
                "关闭", "退出", "返回", "播放", "暂停", "主页");
    }

    /** 7.9: 앱/유튜브 닫기 지시인지 (KaiVoice 자체 종료와 구분) */
    private boolean isCloseAppGoal(String goal) {
        if (goal == null || isQuotedMention(goal)) return false;
        String c = compactGoal(goal);
        if (c.isEmpty() || c.length() > 60) return false;
        // "검색이 아니고 유튜브 닫아" 같은 정정 문장도 닫기로 본다.
        boolean closeVerb = containsAnyLower(c,
                "닫아줘", "닫아주세요", "닫아라", "닫어줘", "닫어주세요",
                "종료해줘", "종료해주세요", "종료해라", "끝내줘", "나가줘",
                "close", "exit", "閉じて", "終了して", "关闭", "退出");
        boolean closeEnd = c.endsWith("닫아") || c.endsWith("닫어")
                || c.endsWith("종료") || c.endsWith("나가");
        if (!closeVerb && !closeEnd) return false;
        // 짧은 단독 지시("닫아", "앱 닫아")이거나 대상이 분명할 때만.
        return c.length() <= 24
                || containsAnyLower(c, "유튜브", "youtube", "앱", "화면",
                        "창", "검색창", "app", "アプリ", "应用");
    }

    /** 7.9: 뒤로 가기 지시인지 */
    private boolean isBackGoal(String goal) {
        if (goal == null || isQuotedMention(goal)) return false;
        String c = compactGoal(goal);
        return c.equals("뒤로") || c.equals("뒤로가") || c.equals("뒤로가기")
                || c.equals("뒤로가줘") || c.equals("뒤로가주세요")
                || c.equals("이전화면") || c.equals("이전화면으로")
                || c.equals("이전화면으로가") || c.equals("back")
                || c.equals("goback") || c.equals("戻って") || c.equals("返回");
    }

    /**
     * 7.9: 닫기/뒤로 가기는 에이전트·검색으로 보내지 않고 로컬로
     * 딱 한 번만 실행한다. 뒤로 가기를 에이전트에 맡기면 같은
     * 동작을 여러 번 반복했다 (7.8 로그).
     */
    private boolean handleCloseOrBackGoal(String goal) {
        boolean close = isCloseAppGoal(goal);
        boolean back = !close && isBackGoal(goal);
        if (!close && !back) return false;
        PilotAccessibilityService svc = PilotAccessibilityService.instance;
        currentGoal = goal;
        showHeardBubbleOnce(goal);
        saveHistory(goal);
        silentFails = 0;
        voiceGatePassed.set(false);
        mediaSuppressAutoResume = true;
        if (close) {
            // 8.2: 쇼츠에서는 키가 안 먹으므로, 상태 확인 후 한 번
            // 멈추고(중앙 탭/키) 확인이 끝난 뒤 홈으로 나간다. 먼저
            // 홈으로 나가면 중앙 탭이 홈 화면에 떨어질 수 있다.
            clearYouTubePausedHold("closeAppGoal");
            requestPauseOnce("closeAppGoal", true, (paused, already) -> {
                boolean ok = svc != null && svc.pressHome();
                String msg = ok ? "앱을 닫고 홈으로 나갔어요."
                        : "앱을 닫지 못했어요. 화면 조작(접근성)을 확인해 주세요.";
                DiagLog.log("control", "앱 닫기 로컬 실행 ok=" + ok
                        + " paused=" + paused + " goal=" + goal);
                appendLog((ok ? "✅ " : "❌ ") + msg);
                setStatus(msg);
                addBubble(msg, false);
                finishListenMedia("closeAppGoal");
                speak(msg);
                if (voiceMode.get() && !listeningHalted()) {
                    restartListening(200);
                }
            });
            return true;
        }
        String msg;
        boolean ok;
        {
            ok = svc != null && svc.pressBack();
            msg = ok ? "뒤로 갔어요."
                    : "뒤로 가지 못했어요. 화면 조작(접근성)을 확인해 주세요.";
            DiagLog.log("control", "뒤로 가기 로컬 1회 ok=" + ok + " goal=" + goal);
        }
        appendLog((ok ? "✅ " : "❌ ") + msg);
        setStatus(msg);
        addBubble(msg, false);
        finishListenMedia(close ? "closeAppGoal" : "backGoal");
        speak(msg);
        if (voiceMode.get() && !listeningHalted()) restartListening(200);
        return true;
    }

    /**
     * 7.7: 검색어 지시는 검색으로 처리한다. 유튜브 화면에서 동사 없는
     * 명사구("로또 1등 후기")를 말하면 그 검색어로 유튜브 검색을 열고,
     * "○○ 검색해줘"도 마찬가지다. 예전에는 에이전트로 가서 엉뚱하게
     * 동작하거나 삭제 확인을 반복했다 (7.6 로그).
     */
    private boolean handleSearchGoal(String goal) {
        if (goal == null) return false;
        // 7.9: 제어 동사가 있으면 검색 금지. 명시 검색 지시라도
        // 검색어 자체에 제어 동사가 섞이면 제어 명령으로 본다.
        if (isControlCommand(goal)
                && !compactGoal(goal).contains("검색해")
                && !compactGoal(goal).contains("찾아줘")) return false;
        String g = goal.trim();
        String query = null;
        String[] suffixes = {"검색해줘", "검색해 주세요", "검색해",
                "찾아줘", "찾아 주세요"};
        for (String suf : suffixes) {
            if (g.endsWith(suf) && g.length() > suf.length()) {
                query = g.substring(0, g.length() - suf.length()).trim()
                        .replaceFirst("^유튜브에서\\s*", "").trim();
                break;
            }
        }
        if (query == null && youtubeForeground() && !isExplicitVoiceCommand(g)
                && !g.contains("?") && g.length() >= 2 && g.length() <= 40
                && MediaControl.parse(g) == MediaControl.NONE
                && !MediaControl.isPausePriority(g)
                && scrollDirection(g) == 0 && !isCenterVideoGoal(g)) {
            query = g.replaceAll("[.。]+$", "").trim();
        }
        if (query == null || query.isEmpty()) return false;
        if (isControlCommand(query)) return false;   // 7.9
        currentGoal = goal;
        showHeardBubbleOnce(goal);
        saveHistory(goal);
        DiagLog.log("search", "유튜브 검색 query=" + query);
        try {
            Intent i = new Intent(Intent.ACTION_VIEW,
                    android.net.Uri.parse("https://www.youtube.com/results?search_query="
                            + android.net.Uri.encode(query)));
            i.setPackage("com.google.android.youtube");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            DiagLog.log("search", "검색 열기 실패: " + e.getMessage());
            return false;
        }
        startYouTubePausedHold("searchGoal", 60000, false);
        recordAppCommand(goal);
        String msg = "🔍 '" + query + "' 검색했어요.";
        appendLog(msg);
        setStatus(msg);
        addBubble(msg, false);
        speak(msg);
        silentFails = 0;
        restartListening(250);
        return true;
    }

    private void dispatchCommand(String text) {
        commandStartPackage = currentPackageName();
        // 8.3: 쿨다운 중에는 로컬 명령만. 중복 검사는 진입점에서
        // 이미 했으므로 여기서 다시 검사하지 않는다.
        if (GeminiClient.cooldownActive()) {
            if (handleCooldownLocalCommand(text, true)) return;
            blockQuotaCommand(text);
            return;
        }
        // 7.9: 제어 명령 우선. 검색은 맨 뒤.
        if (handleCloseOrBackGoal(text)) return;
        if (handleSkipGoal(text)) return;
        if (handleCenterVideoGoal(text)) return;
        if (handleSearchGoal(text)) return;
        boolean ready = !prefs.getString("api_key", "").trim().isEmpty()
                && PilotAccessibilityService.instance != null;
        if (guardConfirm() && ready && !running.get()) {
            confirmCommandThenRun(text);
        } else if (MediaControl.isPausePriority(text)) {
            handleMediaCommand(text, MediaControl.PAUSE);
        } else {
            int mediaCmd = MediaControl.parse(text);
            if (mediaCmd != MediaControl.NONE) handleMediaCommand(text, mediaCmd);
            else runCommand(text, true, false);
        }
    }

    /** 인식 후보를 Gemini로 교정한 뒤 실행. 실패하면 가장 좋은 후보 그대로 실행 */
    private void correctThenRun(String apiKey, ArrayList<String> texts,
                                float[] scores, String fallback) {
        correcting.set(true);
        setEq(EqualizerView.THINKING);
        setStatus(t("asr_correcting"));
        String history = prefs.getString("history", "")
                + "\n" + frequentCommandsLine();
        commandStartPackage = currentPackageName();
        new Thread(() -> {
            String corrected = fallback;
            boolean correctionEmpty = false;
            boolean quotaError = false;
            try {
                boolean strict = Lang.isExplicit(langTag());
                String detectedName = strict || detectedLangTag == null
                        || detectedLangTag.isEmpty()
                        ? null : Lang.englishNameFor(detectedLangTag);
                String out = GeminiClient.correctCommand(apiKey, texts, scores,
                        history, Lang.englishNameFor(langTag()), detectedName, strict,
                        ownVoiceOnly(), enrolledPitch());
                if (out == null || out.trim().isEmpty()) {
                    correctionEmpty = true;
                } else {
                    corrected = out.trim();
                }
            } catch (Exception e) {
                quotaError = GeminiClient.isQuotaError(e);
                // 교정 실패 시에도 증거와 명확한 지시를 통과한 원문만 실행한다.
                // 단, 한도 초과면 원문이 로컬 명령일 때만 실행한다 (8.3).
                if (!quotaError) {
                    appendLog("✏️ 후보 교정 실패, 명확히 들은 명령만 실행해요.");
                }
            }
            correcting.set(false);
            if (!voiceMode.get() || listeningHalted()) {
                finishListenMedia("correctHalted");
                addBubble(t("popup_off"), false);
                return;
            }
            if (quotaError) {
                // 8.3: 교정에서 한도를 만나면 재시도하지 않는다.
                // 원문이 간단한 로컬 명령이면 그것만 실행하고,
                // 아니면 남은 시간을 알리고 멈춘다.
                ui.post(() -> {
                    showQuotaBubble(true);
                    if (!handleCooldownLocalCommand(fallback, true)) {
                        blockQuotaCommand(fallback);
                    }
                });
                return;
            }
            if (correctionEmpty) {
                commandGuard.remove(fallback);
                ui.post(() -> blockHeardCommand(fallback,
                        String.format(Locale.getDefault(),
                                t("heard_not_executed"), fallback),
                        "correctionNoSpeech"));
                return;
            }
            final String goal = corrected;
            if (!goal.equals(fallback)) {
                appendLog(String.format(Locale.getDefault(), t("asr_corrected"), goal));
            }
            ui.post(() -> {
                if (!isExplicitVoiceCommand(goal) && isQuotedMention(goal)) {
                    blockHeardCommand(goal,
                            String.format(Locale.getDefault(),
                                    t("unclear_command"), goal),
                            "correctedQuoted");
                    return;
                }
                if (!isExplicitVoiceCommand(goal)) {
                    // 6.9: 교정 결과가 애매해도 거부하지 않고 실행 시도
                    DiagLog.log("voice", "교정 후 애매하지만 실행 시도: " + goal);
                    appendLog("🗣 이렇게 들었어요, 실행해볼게요: " + goal);
                }
                showHeardBubbleOnce(goal);
                // 8.3: 교정 결과가 원문과 다른 명령이면 중복 검사를
                // 한 번 더 한다. 원문은 진입점에서 이미 검사했다.
                if (!CommandGuard.canonical(goal)
                        .equals(CommandGuard.canonical(fallback))
                        && isDuplicateCommand(goal)) {
                    return;
                }
                if (MediaControl.isPausePriority(goal)) {
                    handleMediaCommand(goal, MediaControl.PAUSE);
                    return;
                }
                // 7.9: 교정 결과도 제어 명령 먼저 (검색 오인 방지)
                if (handleCloseOrBackGoal(goal)) return;
                // 7.4: 교정 결과가 화면/영상 재생·스킵이면 로컬 처리 먼저
                if (handleSkipGoal(goal)) return;
                if (handleCenterVideoGoal(goal)) return;
                int mediaCmd = MediaControl.parse(goal);
                if (mediaCmd != MediaControl.NONE) {
                    handleMediaCommand(goal, mediaCmd);
                } else if (Lang.isStopWord(goal)) {
                    stopVoiceMode();
                } else {
                    dispatchCommand(goal);
                }
            });
        }).start();
    }

    /** 실행 전 확인: 들은 명령을 말풍선으로 보여주고 예/아니오를 듣는다 */
    private void confirmCommandThenRun(String goal) {
        String question = String.format(t("heard_confirm"), goal);
        showHeardBubbleOnce(goal);
        addBubble(question, false);
        setStatus("❓ " + question);
        speak(question);
        confirmAnswer = null;
        confirmListenAttempts = 0;
        confirmEmptyCount = 0;
        CountDownLatch latch = new CountDownLatch(1);
        confirmLatch = latch;
        ui.post(() -> confirmDialog = new AlertDialog.Builder(this)
                .setTitle(t("confirm_title"))
                .setMessage(question)
                .setPositiveButton(t("yes"), (d, w) -> answerConfirm(true))
                .setNegativeButton(t("no"), (d, w) -> answerConfirm(false))
                .setOnCancelListener(d -> answerConfirm(false))
                .show());
        ui.postDelayed(() -> {
            if (confirmLatch == latch && !ttsSpeaking.get() && !listening.get()) listenOnce();
        }, ttsEnabled() ? 3000 : 600);
        new Thread(() -> {
            boolean answered = false;
            try { answered = latch.await(15, TimeUnit.SECONDS); }
            catch (InterruptedException ignored) { }
            // 새 확인이 시작됐으면 그쪽 상태를 건드리지 않는다 (5.4)
            if (confirmLatch == latch) confirmLatch = null;
            stopListeningOnly();
            ui.post(() -> { if (confirmDialog != null) confirmDialog.dismiss(); });
            if (answered && Boolean.TRUE.equals(confirmAnswer)) {
                ui.post(() -> runCommand(goal, true, false));
            } else {
                commandGuard.clear();
                finishListenMedia("confirmNo");
                addBubble(t("no"), false);
                restartListening(150);
            }
        }).start();
    }

    private void restartListeningForConfirm() {
        // 확인 듣기도 무한 반복하지 않는다: 최대 6번까지만 다시 듣는다 (5.4).
        // 그 뒤에는 다이얼로그 버튼/시간 초과로 정리된다.
        if (++confirmListenAttempts > 6) {
            DiagLog.log("confirm", "확인 듣기 시도 초과, 버튼 대기");
            return;
        }
        ui.postDelayed(() -> {
            if (confirmLatch != null && !listening.get()) listenOnce();
        }, 1500);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == 1 && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED
                && pendingExplicitStart) {
            // 시작 버튼을 눌러서 권한을 받은 경우에만 바로 시작 (5.1)
            startVoiceMode();
        } else if (code == 1) {
            pendingExplicitStart = false;
            setVoiceModeOnPref(false);
            setListeningHalted(true);
            setEq(EqualizerView.OFF);
            setStatus(t("voice_fail_perm"));
            addBubble(t("voice_fail_perm"), false);
        }
    }

    // ---------- 에이전트 실행 ----------

    private void runCommand(String goal) {
        // 글자로 직접 입력한 명령은 사용자의 명시적 지시다.
        if (GeminiClient.cooldownActive()) {
            if (handleCooldownLocalCommand(goal, false)) return;
            blockQuotaCommand(goal);
            return;
        }
        if (isDuplicateCommand(goal)) return;
        showHeardBubbleOnce(goal);
        if (handleCloseOrBackGoal(goal)) return;
        if (handleSearchGoal(goal)) return;
        if (MediaControl.isPausePriority(goal)) {
            handleMediaCommand(goal, MediaControl.PAUSE);
            return;
        }
        if (handleSkipGoal(goal)) return;
        if (handleCenterVideoGoal(goal)) return;
        int mediaCmd = MediaControl.parse(goal);
        if (mediaCmd != MediaControl.NONE) { handleMediaCommand(goal, mediaCmd); return; }
        runCommand(goal, true, true);
    }

    /** 유튜브 PiP/음악 플레이어 로컬 제어 (Gemini 없이 바로 실행) */
    private void handleMediaCommand(String goal, int cmd) {
        if (commandStartPackage.isEmpty()) commandStartPackage = currentPackageName();
        recordAppCommand(goal);
        currentGoal = goal;
        showHeardBubbleOnce(goal);
        saveHistory(goal);
        // 6.8: 재생/다음/이전 지시에서만 유튜브 일시정지 유지를 푼다.
        if (cmd == MediaControl.PLAY || cmd == MediaControl.NEXT
                || cmd == MediaControl.PREV) {
            clearYouTubePausedHold("mediaCommand" + cmd);
        }
        if (cmd == MediaControl.PAUSE) {
            // 8.2: 명시 일시정지도 상태 확인 후 한 번만, 결과 확인 뒤 알림.
            mediaSuppressAutoResume = true;
            if (youtubeForeground() || isYouTubeGoal(goal)) {
                startYouTubePausedHold("mediaPause", 120000, false);
            }
            finishListenMedia("mediaCommandSent");
            DiagLog.log("media", "로컬 미디어 실행 cmd=" + cmd
                    + " goal=" + goal);
            requestPauseOnce("mediaCommand", true, (paused, already) -> {
                String msg = paused ? "일시정지했어요."
                        : "일시정지를 시도했지만 아직 재생 중이에요. "
                          + "다시 말씀해 주세요.";
                appendLog((paused ? "🎵 " : "❌ ") + msg);
                setStatus(msg);
                addBubble(msg, false);
                speak(msg);
            });
            silentFails = 0;
            restartListening(250);
            return;
        }
        String msg;
        boolean youtubePlay = cmd == MediaControl.PLAY
                && (goal.contains("유튜브")
                    || goal.toLowerCase(Locale.ROOT).contains("youtube"));
        switch (cmd) {
            case MediaControl.PLAY:
                mediaSuppressAutoResume = mediaPausedForListen.get();
                if (youtubePlay) {
                    openApp("YouTube");
                    ui.postDelayed(() -> {
                        // 7.1: 그 사이 일시정지 유지가 걸렸으면 재생하지 않는다.
                        if (!youtubeHoldActive() && !youtubePausedHold.get()) {
                            MediaControl.send(this, MediaControl.PLAY);
                            noteExplicitPlay("mediaCommandYouTube");
                        }
                        finishListenMedia("mediaPlaySent");
                    }, 2500);
                    msg = "유튜브를 열고 재생할게요.";
                } else {
                    MediaControl.send(this, cmd);
                    noteExplicitPlay("mediaCommand");
                    msg = "재생할게요.";
                }
                break;
            case MediaControl.NEXT:
                mediaSuppressAutoResume = mediaPausedForListen.get();
                MediaControl.send(this, cmd); msg = "다음 곡/영상으로 넘겼어요."; break;
            case MediaControl.PREV:
                mediaSuppressAutoResume = mediaPausedForListen.get();
                MediaControl.send(this, cmd); msg = "이전 곡/영상으로 돌아갔어요."; break;
            case MediaControl.PIP:
                if (PilotAccessibilityService.instance != null) {
                    PilotAccessibilityService.instance.pressHome();
                    msg = "홈으로 나가서 작은 화면(PiP)으로 전환을 시도했어요. "
                        + "PiP는 유튜브 앱 설정에서 허용돼 있어야 해요.";
                } else msg = "작은 화면 전환은 화면 조작 기능(접근성)을 켜야 해요.";
                break;
            default: msg = t("done"); break;
        }
        if (!youtubePlay) {
            finishListenMedia("mediaCommandSent");
        }
        DiagLog.log("media", "로컬 미디어 실행 cmd=" + cmd + " goal=" + goal);
        appendLog("🎵 " + msg);
        setStatus(msg);
        addBubble(msg, false);
        speak(msg);
        silentFails = 0;
        restartListening(250);
    }

    /** GitHub Releases 업데이트 확인. manual=false면 저장소 미입력/최신일 때 조용히 */
    private void checkForUpdate(boolean manual) {
        String repo = prefs.getString("github_repo", "reachman08/kai-voice").trim();
        if (repo.isEmpty()) {
            if (manual) {
                String msg = "먼저 GitHub 저장소(owner/repo)를 입력해 주세요.";
                if (updateStatusView != null) updateStatusView.setText(msg);
                toast(msg);
            }
            return;
        }
        if (manual && updateStatusView != null) updateStatusView.setText("업데이트 확인 중…");
        Updater.check(this, repo, (msg, version, apkUrl) -> ui.post(() -> {
            if (updateStatusView != null) updateStatusView.setText(msg);
            if (apkUrl != null) {
                addBubble("🔄 " + msg, false);
                new AlertDialog.Builder(this)
                        .setTitle("🔄 새 버전이 있어요")
                        .setMessage(msg + "\n지금 다운로드해서 설치할까요?")
                        .setPositiveButton("업데이트", (d, w) ->
                                Updater.downloadAndInstall(this, apkUrl, version,
                                        (m2, v2, u2) -> ui.post(() -> {
                                            if (updateStatusView != null) updateStatusView.setText(m2);
                                            addBubble(m2, false);
                                            toast(m2);
                                        })))
                        .setNegativeButton(t("no"), null)
                        .show();
            } else if (manual) {
                toast(msg);
            }
        }));
    }

    // ---------- 스크롤: 지시한 횟수만큼 (6.1 한 번, 8.1 횟수) ----------

    /** 목표에 스크롤 지시가 들어 있는지: 1=아래로, -1=위로, 0=없음 */
    private int scrollDirection(String goal) {
        // 9.0: 위로 올려 변형과 조금만/살짝 판정은 ScrollIntent에서
        // 한곳으로 모아 전사 교정 뒤 로컬 실행까지 같은 기준을 쓴다.
        return ScrollIntent.direction(goal);
    }

    /**
     * 순수 스크롤 명령인지 ("아래로 내려줘", "유튜브에서 아래로 내려줘").
     * 열기/검색/재생 등 다른 동작이 섞이면 에이전트 루프로 보낸다.
     */
    private boolean isPureScrollGoal(String goal) {
        if (scrollDirection(goal) == 0) return false;
        String g = goal.toLowerCase(Locale.ROOT);
        String[] other = {"열어", "열고", "검색", "찾아", "눌러", "재생", "틀어",
                "켜줘", "꺼줘", "닫아", "보여줘", "사진", "파일", "업로드",
                "볼륨", "음량", "밝기", "open", "search", "play",
                "click", "tap", "開いて", "検索", "再生", "打开", "搜索", "播放"};
        for (String w : other) if (g.contains(w)) return false;
        return g.length() <= 40;
    }

    /** 8.1: 스크롤 완료 말풍선. 실제로 실행한 횟수를 그대로 표시한다. */
    private String scrollDoneMessage(boolean forward, int doneCount) {
        return scrollDoneMessage(forward, doneCount, false);
    }

    /** 9.0: 조금만/살짝이면 이동량도 완료 말풍선에 그대로 표시한다. */
    private String scrollDoneMessage(boolean forward, int doneCount,
                                     boolean small) {
        if (doneCount <= 1) {
            if (small) {
                return t(forward ? "scroll_down_small_done"
                        : "scroll_up_small_done");
            }
            return t(forward ? "scroll_down_done" : "scroll_up_done");
        }
        String key = small
                ? (forward ? "scroll_down_small_done_n"
                        : "scroll_up_small_done_n")
                : (forward ? "scroll_down_done_n" : "scroll_up_done_n");
        return String.format(Locale.getDefault(), t(key), doneCount);
    }

    private boolean isScrollAction(String type, JSONObject a) {
        if ("scroll_down".equals(type) || "scroll_up".equals(type)) return true;
        if ("swipe".equals(type)) {
            String d = a.optString("direction", "");
            return "up".equals(d) || "down".equals(d);
        }
        if ("swipe_xy".equals(type)) {
            int dx = Math.abs(a.optInt("x2") - a.optInt("x1"));
            int dy = Math.abs(a.optInt("y2") - a.optInt("y1"));
            return dy > dx && dy > 100;
        }
        return false;
    }


    // ---------- 6.6 비전: 사진/화면 보고 답하기 + 감성 필터 ----------
    // Joyride/Skydive식 실시간 화면 공유는 무료 Gemini 구조로 못 하지만,
    // 찍은 순간·고른 사진·현재 화면 캡처를 Gemini 비전으로 분석해 최대한 가깝게 간다.

    private boolean containsAny(String text, String[] words) {
        for (String w : words) if (text.contains(w)) return true;
        return false;
    }

    private boolean handleVisionGoal(String goal, boolean bubbleShown) {
        if (goal == null) return false;
        String g = goal.toLowerCase(Locale.ROOT);
        // 6.7: 사진/카메라/인스타그램 단어 언급만으로는 비전 기능을 열지 않는다.
        boolean videoEdit = containsAny(g, new String[] {
                "영상 편집해", "동영상 편집해", "영상 잘라줘", "동영상 잘라줘",
                "영상 합쳐줘", "edit this video", "trim this video",
                "動画を編集して", "编辑这个视频"});
        boolean edit = containsAny(g, new String[] {
                "감성적으로 해줘", "감성적으로 편집", "감성적으로 바꿔줘",
                "포토샵해줘", "필터 입혀줘", "필터 적용해줘",
                "인스타그램에 올리고 싶", "인스타에 올리고 싶",
                "인스타그램에 올려줘", "인스타에 올려줘",
                "edit this photo", "apply a filter", "post this photo",
                "フィルターをかけて", "インスタに投稿して", "修一下这张照片"});
        boolean screen = containsAny(g, new String[] {
                "화면 보고 답", "화면 보고 알려", "이 화면 어때",
                "지금 화면 어때", "화면이 뭐야", "look at the screen",
                "画面を見て", "この画面を見て", "看看屏幕"});
        boolean camera = containsAny(g, new String[] {
                "카메라로 찍어", "사진 찍어줘", "이 가게 맛집이야",
                "가게 맛집이야", "맛집이야", "take a photo",
                "is this restaurant good", "写真を撮って",
                "このお店は美味しい", "这家餐厅好吃吗"});
        boolean photo = containsAny(g, new String[] {
                "이 사진 어때", "사진 어때", "사진 보고 답", "사진 보고 알려",
                "사진 분석해", "사진 설명해", "how is this photo",
                "look at this photo", "この写真どう", "写真を見て",
                "这张照片怎么样", "看看这张照片"});
        if (!videoEdit && !edit && !screen && !camera && !photo) return false;
        boolean openAppOnly = containsAny(g, new String[] {
                "열어줘", "열어 줘", "열어라", "open", "開いて", "打开"})
                && !containsAny(g, new String[] {
                "어때", "보고", "맛집", "감성", "편집", "필터", "올리", "찍어"});
        if (openAppOnly) return false;

        showHeardBubbleOnce(goal);
        saveHistory(goal);
        stopListeningOnly();
        if (!videoEdit) {
            // 사진/카메라/화면으로 이동하므로 이전 영상은 자동 재개하지 않는다.
            mediaSuppressAutoResume = mediaPausedForListen.get();
        }
        finishListenMedia("visionGoal");
        DiagLog.log("vision", "비전 명령 videoEdit=" + videoEdit + " edit=" + edit
                + " screen=" + screen + " camera=" + camera + " photo=" + photo
                + ": " + goal);

        if (videoEdit) {
            String msg = t("vision_video_note");
            setStatus(msg);
            addBubble(msg, false);
            speak(msg);
            restartListening(200);
            return true;
        }
        if (edit) {
            chooseVisionSource(goal, true);
            return true;
        }
        if (screen && !photo && !camera) {
            startVisionScreen(goal);
            return true;
        }
        if (camera && !photo) {
            startVisionCamera(goal, false);
            return true;
        }
        // "이 사진 어때"처럼 사진이 이미 있는 말투면 고르게 하고,
        // 가게/맛집 맥락이 섞이면 카메라와 사진 중 고르게 한다.
        if (camera) chooseVisionSource(goal, false);
        else startVisionPick(goal, false);
        return true;
    }

    private void bringToFrontThen(Runnable action) {
        if (foreground.get()) {
            ui.post(action);
            return;
        }
        try {
            Intent intent = new Intent(this, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(intent);
        } catch (Exception ignored) { }
        ui.postDelayed(action, 600);
    }

    private void chooseVisionSource(String question, boolean edit) {
        visionDialogOpen.set(true);   // 7.0: 대화상자 뒤에서 재청취하지 않게
        bringToFrontThen(() -> {
            if (isFinishing()) { visionDialogOpen.set(false); return; }
            new AlertDialog.Builder(this)
                    .setTitle(t("vision_choose"))
                    .setItems(new CharSequence[] {
                            t("vision_choose_pick"), t("vision_choose_camera")},
                            (dialog, which) -> {
                                visionDialogOpen.set(false);
                                if (which == 0) startVisionPick(question, edit);
                                else startVisionCamera(question, edit);
                            })
                    .setNegativeButton(t("vision_close"), (d, w) -> {
                        visionDialogOpen.set(false);
                        addBubble(t("vision_cancelled"), false);
                        restartListening(150);
                    })
                    .setOnCancelListener(d -> {
                        visionDialogOpen.set(false);
                        addBubble(t("vision_cancelled"), false);
                        restartListening(150);
                    })
                    .show();
        });
    }

    private void startVisionPick(String question, boolean edit) {
        if (!visionBusy.compareAndSet(false, true)) {
            addBubble(t("already_running"), false);
            restartListening(250);   // 7.0: 비전 작업이 끝나면 다시 듣는다
            return;
        }
        pendingVisionQuestion = question == null ? "" : question;
        pendingVisionEdit = edit;
        stopListeningOnly();
        bringToFrontThen(() -> {
            try {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("image/*");
                startActivityForResult(intent, REQ_VISION_PICK);
            } catch (Exception e) {
                visionFailed("사진 고르기 화면을 열지 못했어요.");
            }
        });
    }

    private void startVisionCamera(String question, boolean edit) {
        if (!visionBusy.compareAndSet(false, true)) {
            addBubble(t("already_running"), false);
            restartListening(250);   // 7.0: 비전 작업이 끝나면 다시 듣는다
            return;
        }
        pendingVisionQuestion = question == null ? "" : question;
        pendingVisionEdit = edit;
        stopListeningOnly();
        bringToFrontThen(() -> {
            try {
                File dir = new File(getCacheDir(), "vision");
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new Exception("촬영 폴더를 만들지 못했어요.");
                }
                String name = "capture_" + System.currentTimeMillis() + ".jpg";
                pendingCameraFile = new File(dir, name);
                Uri uri = Uri.parse("content://com.kaivoice.app.apkprovider/vision/" + name);
                Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
                intent.putExtra(MediaStore.EXTRA_OUTPUT, uri);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                intent.setClipData(ClipData.newRawUri("KaiVoice photo", uri));
                if (intent.resolveActivity(getPackageManager()) == null) {
                    visionFailed("카메라 앱을 찾지 못했어요. 사진 고르기를 써주세요.");
                    return;
                }
                startActivityForResult(intent, REQ_VISION_CAMERA);
            } catch (Exception e) {
                visionFailed(e.getMessage() == null
                        ? "카메라를 열지 못했어요." : e.getMessage());
            }
        });
    }

    private void startVisionScreen(String question) {
        pendingVisionQuestion = question == null ? "" : question;
        pendingVisionEdit = false;
        stopListeningOnly();
        PilotAccessibilityService svc = PilotAccessibilityService.instance;
        if (svc == null) {
            String msg = accessibilityEnabledInSettings()
                    ? t("a11y_not_bound") : t("need_a11y");
            setEq(EqualizerView.WARN);
            setStatus(msg);
            addBubble(msg, false);
            restartListening(200);
            return;
        }
        if (!visionBusy.compareAndSet(false, true)) {
            addBubble(t("already_running"), false);
            restartListening(250);   // 7.0: 비전 작업이 끝나면 다시 듣는다
            return;
        }
        setEq(EqualizerView.THINKING);
        setStatus(t("vision_looking"));
        // 말풍선/팝업이 캡처에 덜 섞이게 잠깐 기다렸다 찍는다.
        ui.postDelayed(() -> svc.captureScreenshot((bitmap, error) -> {
            if (bitmap == null) {
                visionBusy.set(false);
                visionFailed(error == null ? "화면 캡처에 실패했어요." : error);
                return;
            }
            analyzeVisionBitmap(bitmap, pendingVisionQuestion);
        }), 350);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_VISION_PICK && requestCode != REQ_VISION_CAMERA) return;
        if (resultCode != RESULT_OK) {
            visionBusy.set(false);
            addBubble(t("vision_cancelled"), false);
            setStatus(t("vision_cancelled"));
            restartListening(150);
            return;
        }
        final boolean edit = pendingVisionEdit;
        final String question = pendingVisionQuestion;
        final Uri uri = data == null ? null : data.getData();
        final File cameraFile = pendingCameraFile;
        setEq(EqualizerView.THINKING);
        setStatus(edit ? t("vision_editing") : t("vision_looking"));
        new Thread(() -> {
            try {
                Bitmap bitmap;
                if (requestCode == REQ_VISION_CAMERA) {
                    if (cameraFile == null || !cameraFile.exists()
                            || cameraFile.length() == 0) {
                        throw new Exception("촬영한 사진을 찾지 못했어요.");
                    }
                    bitmap = VisionHelper.decodeFile(cameraFile, edit ? 2048 : 1600);
                } else {
                    if (uri == null) throw new Exception("고른 사진을 찾지 못했어요.");
                    bitmap = VisionHelper.decodeUri(this, uri, edit ? 2048 : 1600);
                }
                if (edit) editVisionBitmap(bitmap);
                else analyzeVisionBitmap(bitmap, question);
            } catch (Exception e) {
                visionBusy.set(false);
                visionFailed(e.getMessage() == null
                        ? "사진을 읽지 못했어요." : e.getMessage());
            }
        }).start();
    }

    private void analyzeVisionBitmap(Bitmap bitmap, String question) {
        String apiKey = prefs.getString("api_key", "").trim();
        if (apiKey.isEmpty()) {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
            visionBusy.set(false);
            setEq(EqualizerView.WARN);
            setStatus(t("need_key"));
            addBubble(t("need_key"), false);
            restartListening(200);
            return;
        }
        setEq(EqualizerView.THINKING);
        setStatus(t("vision_looking"));
        new Thread(() -> {
            String answer;
            boolean ok = true;
            try {
                Bitmap scaled = VisionHelper.scaleDown(bitmap, 1600);
                byte[] jpeg = VisionHelper.toJpeg(scaled, 85);
                DiagLog.log("vision", "분석 시작 bytes=" + jpeg.length
                        + " size=" + scaled.getWidth() + "x" + scaled.getHeight()
                        + " question=" + question);
                answer = GeminiClient.analyzeImage(apiKey, jpeg, question,
                        Lang.englishNameFor(langTag()));
                if (answer == null || answer.trim().isEmpty()) {
                    answer = "사진을 보고도 답을 만들지 못했어요. 다시 찍어주세요.";
                    ok = false;
                }
                if (scaled != bitmap && !scaled.isRecycled()) scaled.recycle();
            } catch (Exception e) {
                ok = false;
                if (GeminiClient.isQuotaError(e)) {
                    syncCooldownPref();
                    answer = quotaBubbleMessage();
                    lastQuotaBubbleAt = System.currentTimeMillis();
                } else {
                    answer = e.getMessage() == null
                            ? "사진 분석에 실패했어요. 인터넷과 API 키를 확인해 주세요."
                            : e.getMessage();
                }
                DiagLog.log("vision", "분석 실패: " + answer);
            } finally {
                if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
            }
            visionBusy.set(false);
            final String finalAnswer = answer;
            final boolean finalOk = ok;
            ui.post(() -> {
                setStatus(finalAnswer);
                setEq(finalOk ? EqualizerView.IDLE : EqualizerView.ERROR);
            });
            appendLog((finalOk ? "👀 " : "❌ ") + finalAnswer);
            addBubble(finalAnswer, false);
            speak(finalAnswer);
            restartListening(200);
        }).start();
    }

    private void editVisionBitmap(Bitmap bitmap) {
        setEq(EqualizerView.THINKING);
        setStatus(t("vision_editing"));
        new Thread(() -> {
            Bitmap edited = null;
            try {
                edited = VisionHelper.applyWarmFilter(bitmap);
                String name = "KaiVoice_" + new SimpleDateFormat(
                        "yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".jpg";
                Uri savedUri = VisionHelper.saveToGallery(this, edited, name);
                File shareFile = VisionHelper.writeShareFile(this, edited, name);
                Uri shareUri = Uri.parse(
                        "content://com.kaivoice.app.apkprovider/vision/" + name);
                DiagLog.log("vision", "감성 필터 저장 완료 saved=" + savedUri
                        + " share=" + shareFile.getAbsolutePath());
                visionBusy.set(false);
                final Bitmap preview = edited;
                edited = null; // 미리보기 다이얼로그가 소유
                bringToFrontThen(() -> showEditedPhotoDialog(preview, shareUri));
            } catch (Exception e) {
                visionBusy.set(false);
                String msg = e.getMessage() == null
                        ? "감성 필터 편집에 실패했어요." : e.getMessage();
                DiagLog.log("vision", "편집 실패: " + msg);
                visionFailed(msg);
            } finally {
                if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
                if (edited != null && !edited.isRecycled()) edited.recycle();
            }
        }).start();
    }

    private void showEditedPhotoDialog(Bitmap preview, Uri shareUri) {
        if (isFinishing()) {
            if (!preview.isRecycled()) preview.recycle();
            restartListening(150);
            return;
        }
        ImageView image = new ImageView(this);
        image.setImageBitmap(preview);
        image.setAdjustViewBounds(true);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = dp(12);
        image.setPadding(pad, pad, pad, 0);
        final boolean[] shareChosen = {false};
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(t("vision_edit"))
                .setMessage(t("vision_saved"))
                .setView(image)
                .setPositiveButton(t("vision_share"), (d, w) -> {
                    shareChosen[0] = true;
                    shareEditedPhoto(shareUri);
                })
                .setNegativeButton(t("vision_close"), null)
                .setOnDismissListener(d -> {
                    if (!preview.isRecycled()) preview.recycle();
                    if (!shareChosen[0]) restartListening(150);
                })
                .create();
        dialog.show();
        setStatus(t("vision_saved"));
        addBubble(t("vision_saved"), false);
        setEq(EqualizerView.IDLE);
    }

    private void shareEditedPhoto(Uri shareUri) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("image/jpeg");
            send.putExtra(Intent.EXTRA_STREAM, shareUri);
            send.putExtra(Intent.EXTRA_TEXT, "KaiVoice 감성 필터");
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            send.setClipData(ClipData.newRawUri("KaiVoice photo", shareUri));
            // 자동 게시하지 않는다. 사용자가 공유 시트에서 인스타그램 등을
            // 직접 고르고 최종 확인까지 해야 올라간다.
            startActivity(Intent.createChooser(send, t("vision_share")));
        } catch (Exception e) {
            visionFailed("공유 화면을 열지 못했어요. 갤러리 Pictures/KaiVoice에서 올려주세요.");
        }
    }

    private void visionFailed(String msg) {
        visionBusy.set(false);
        ui.post(() -> {
            setStatus(msg);
            setEq(EqualizerView.ERROR);
        });
        appendLog("❌ " + msg);
        addBubble(msg, false);
        restartListening(200);
    }

    /**
     * 순수 스크롤 명령은 에이전트 루프 없이 로컬 제스처로 실행한다 (6.1).
     * 8.1: "아래로 두번/두 칸 내려", "세번 올려"처럼 횟수를 말하면
     * 간격을 두고 그 횟수만큼 실행한다. 횟수가 없으면 한 번이다.
     * 지시 전에 미리 내리거나 지시보다 더 내리는 일은 없다.
     */
    private void handleScrollCommand(String goal, boolean bubbleShown) {
        PilotAccessibilityService svc = PilotAccessibilityService.instance;
        if (svc == null) {
            finishListenMedia("scrollNoA11y");
            setEq(EqualizerView.WARN);
            setStatus(t("need_a11y"));
            addBubble(t("need_a11y"), false);
            restartListening(200);   // 7.0: 실패해도 다음 지시는 듣는다
            return;
        }
        if (!running.compareAndSet(false, true)) {
            finishListenMedia("scrollAlreadyRunning");
            addBubble(t("already_running"), false);
            restartListening(250);   // 7.0: 실행이 끝나면 다시 듣는다
            return;
        }
        boolean forward = scrollDirection(goal) > 0;
        boolean small = ScrollIntent.isSmall(goal);
        float fraction = ScrollIntent.fraction(goal);
        int count = ScrollCount.parse(goal);
        int requested = ScrollCount.parseRequested(goal);
        stopRequested.set(false);
        stopListeningOnly();
        saveHistory(goal);
        showHeardBubbleOnce(goal);
        setEq(EqualizerView.THINKING);
        setStatus(t("running"));
        appendLog("↕ " + goal);
        DiagLog.log("scroll", "순수 스크롤 명령 forward=" + forward
                + " small=" + small + " fraction=" + fraction
                + " count=" + count + " requested=" + requested + ": " + goal);
        new Thread(() -> {
            int doneCount = 0;
            int failStreak = 0;
            for (int i = 1; i <= count; i++) {
                if (stopRequested.get()) {
                    DiagLog.log("scroll", "스크롤 중단 요청 done=" + doneCount
                            + "/" + count);
                    break;
                }
                if (svc.scrollOnce(forward, fraction)) {
                    doneCount++;
                    failStreak = 0;
                } else {
                    failStreak++;
                    DiagLog.log("scroll", "스크롤 실패 " + i + "/" + count
                            + " done=" + doneCount);
                    if (failStreak >= 2) break;   // 계속 실패하면 멈춘다
                }
                DiagLog.log("scroll", "스크롤 실행 " + i + "/" + count
                        + " forward=" + forward + " done=" + doneCount);
                if (i < count) {
                    // 8.7: 제스처(350ms) 뒤 짧은 간격만 둔다.
                    // 간격이 아예 없으면 한 번의 큰 스크롤처럼 합쳐질 수
                    // 있어 250ms는 남겨 횟수 정확성을 유지한다.
                    try {
                        Thread.sleep(250);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            boolean ok = doneCount > 0;
            if (ok) recordAppCommand(goal);
            running.set(false);
            String msg = ok ? scrollDoneMessage(forward, doneCount, small)
                    : "❌ " + t("not_heard");
            ui.post(() -> {
                setStatus(msg);
                if (!ttsEnabled()) setEq(ok ? EqualizerView.IDLE : EqualizerView.ERROR);
            });
            appendLog((ok ? "✅ " : "❌ ") + msg);
            addBubble(msg, false);
            // 6.8: 유튜브에서 스크롤한 뒤 새 영상이 자동재생되면 멈춘다.
            // 재생 지시가 없었으므로 일시정지 상태를 유지한다.
            if (ok && youtubeForeground() && !hasPlayInstruction(goal)) {
                mediaSuppressAutoResume = true;
                startYouTubePausedHold("scrollInYouTube", 60000, false);
            }
            finishListenMedia("scrollDone");   // 스크롤 후 한 번만 재개
            speak(msg);
            silentFails = 0;
            // 7.0: 스크롤을 다시 말하면 또 한 번 내려야 하므로,
            // 실행 뒤 듣기 세션을 반드시 다시 시작한다 (중복 차단 예외 유지).
            if (voiceMode.get() && !listeningHalted()) {
                restartListening(ttsEnabled() ? 800 : 120);
            }
        }).start();
    }

    /** 6.9: 유튜브 홈 화면 이동 지시인지 */
    private boolean isYouTubeHomeGoal(String goal) {
        if (goal == null) return false;
        String x = goal.trim().toLowerCase(Locale.ROOT);
        String compact = x.replaceAll("[\\s\\p{Punct}]+", "");
        boolean home = compact.contains("홈화면") || compact.contains("홈으로")
                || compact.contains("홈에가") || compact.contains("메인화면")
                || x.contains("home screen") || x.contains("go home");
        if (!home) return false;
        return isYouTubeGoal(goal) || youtubeForeground();
    }

    /** 6.9: 유튜브 홈 탭을 직접 눌러 이동. 실패하면 false로 에이전트에 넘긴다. */
    private boolean handleYouTubeHomeGoal(String goal) {
        if (!isYouTubeHomeGoal(goal)) return false;
        PilotAccessibilityService svc = PilotAccessibilityService.instance;
        if (svc == null) return false;
        saveHistory(goal);
        mediaSuppressAutoResume = true;
        startYouTubePausedHold("youTubeHomeGoal", 120000, false);
        Runnable clickHome = () -> {
            boolean ok = svc.clickByText("홈", "Home", "ホーム", "主页");
            DiagLog.log("media", "유튜브 홈 탭 클릭 ok=" + ok + " goal=" + goal);
            if (!ok && youtubeForeground()) {
                // 7.6: 홈 탭 글자를 못 찾으면 하단 왼쪽(홈 탭 위치)
                // 좌표를 직접 누른다. 유튜브가 앞에 있을 때만 한다.
                android.util.DisplayMetrics dm =
                        getResources().getDisplayMetrics();
                int hx = (int) (dm.widthPixels * 0.10f);
                int hy = (int) (dm.heightPixels * 0.955f);
                ok = svc.tap(hx, hy);
                DiagLog.log("media", "유튜브 홈 탭 좌표 클릭 ok=" + ok
                        + " x=" + hx + " y=" + hy + " goal=" + goal);
            }
            if (ok) {
                // 8.2: 홈으로 온 뒤에도 상태 확인 후 한 번만 멈춘다.
                requestPauseOnce("youTubeHomeGoal", false, null);
                String msg = "유튜브 홈 화면으로 갔어요. 영상은 일시정지 상태예요.";
                appendLog("🏠 " + msg);
                setStatus(msg);
                addBubble(msg, false);
                finishListenMedia("youTubeHomeGoal");
                if (voiceMode.get() && !listeningHalted()) restartListening(200);
            } else {
                // 홈 탭을 못 찾으면 에이전트 루프로 넘긴다 (재귀 방지:
                // goal에 표식을 붙이지 않고 직접 루프 진입 함수를 쓴다)
                appendLog("🏠 홈 탭을 못 찾아 에이전트로 넘겨요: " + goal);
                suppressYouTubeHomeOnce = true;
                runCommand(goal, true, false);
            }
        };
        if (youtubeForeground()) {
            // 7.8: 커서 이동 애니메이션을 기다리며 클릭하므로 배경 스레드에서.
            new Thread(clickHome).start();
        } else {
            openApp("유튜브");
            ui.postDelayed(() -> new Thread(clickHome).start(), 2500);
        }
        return true;
    }

    private void runCommand(String goal, boolean bubbleShown,
                            boolean explicitInput) {
        currentGoal = goal;
        // 7.9: 닫기/뒤로 가기는 어떤 경로로 와도 로컬 1회만.
        if (handleCloseOrBackGoal(goal)) return;
        // 6.8: 유튜브를 여는 지시면 재생 지시가 없는 한 일시정지 상태로
        // 둔다. 이미 열려 있어 자동재생 중이어도 눌러서 멈춘다.
        if (isYouTubeOpenWithoutPlay(goal)) {
            startYouTubePausedHold("openYouTubeGoal", 120000, true);
        } else if (hasPlayInstruction(goal)) {
            // 7.4: "화면 재생해 줘"처럼 유튜브 단어가 없어도 명시 재생
            // 지시면 실행 전에 일시정지 유지를 반드시 푼다.
            clearYouTubePausedHold("explicitPlayGoal");
        }
        if (handleSkipGoal(goal)) return;
        // 6.9: "유튜브 홈 화면으로 가"는 에이전트 루프 없이 홈 탭을
        // 직접 눌러 확실히 이동하고, 영상은 일시정지 상태로 둔다.
        if (suppressYouTubeHomeOnce) {
            suppressYouTubeHomeOnce = false;
        } else if (handleYouTubeHomeGoal(goal)) return;
        // 7.2: 확인/글자 경로로 와도 가운데 영상은 로컬로 연다.
        if (handleCenterVideoGoal(goal)) return;
        // 8.3: 모든 모델 쿨다운 중에는 비전/에이전트 API를 부르지 않는다.
        // 스크롤·검색 같은 로컬 동작만 아래에서 처리한다.
        if (GeminiClient.cooldownActive()) {
            if (isPureScrollGoal(goal)) {
                handleScrollCommand(goal, bubbleShown);
                return;
            }
            if (handleSearchGoal(goal)) return;
            blockQuotaCommand(goal);
            return;
        }
        // 6.6: 사진/화면 비전과 감성 편집은 접근성 루프보다 먼저 처리한다.
        // 사진 분석은 접근성이 없어도 되고, 화면 캡처만 접근성이 필요하다.
        if (handleVisionGoal(goal, bubbleShown)) return;
        // 6.1/8.1: 순수 스크롤은 API 키 없이도 지시 횟수만큼 바로 실행
        if (isPureScrollGoal(goal)) { handleScrollCommand(goal, bubbleShown); return; }
        // 7.9: 검색은 제어 명령을 모두 거친 뒤에만 (명시 검색/순수 명사구).
        if (handleSearchGoal(goal)) return;
        String apiKey = prefs.getString("api_key", "").trim();
        if (apiKey.isEmpty()) {
            setEq(EqualizerView.WARN);
            commandGuard.clear();   // 준비 후 같은 명령을 다시 말하면 실행되게 (5.3)
            setStatus(t("need_key"));
            addBubble(t("need_key") + "\n" + t("popup_off"), false);
            stopVoiceMode();   // 준비 안 됐으면 혼자 계속 말하지 않고 멈춤 (빨간 팝업)
            return;
        }
        if (PilotAccessibilityService.instance == null) {
            setEq(EqualizerView.WARN);
            commandGuard.clear();
            boolean enabled = accessibilityEnabledInSettings();
            DiagLog.log("run", "접근성 인스턴스 없음 enabledInSettings=" + enabled);
            String msg = enabled ? t("a11y_not_bound") : t("need_a11y");
            setStatus(msg);
            addBubble(msg + "\n" + t("popup_off"), false);
            refreshA11yStatus();
            stopVoiceMode();
            return;
        }
        if (!running.compareAndSet(false, true)) {
            finishListenMedia("runAlreadyRunning");
            appendLog("⏭ " + t("already_running") + ": " + goal);
            setStatus(t("already_running"));
            addBubble(t("already_running"), false);
            restartListening(250);   // 7.0: 실행이 끝나면 다시 듣는다
            return;
        }
        stopRequested.set(false);
        stopListeningOnly();
        saveHistory(goal);
        setEq(EqualizerView.THINKING);
        ui.post(() -> {
            logView.setText("");
            stopButton.setVisibility(View.VISIBLE);
        });
        appendLog("🎯 " + goal);
        showHeardBubbleOnce(goal);
        setStatus(t("thinking"));

        new Thread(() -> {
            String result;
            try {
                result = agentLoop(apiKey, goal, explicitInput);
            } catch (Exception e) {
                // 8.3: 한도 초과면 재시도 없이 남은 시간을 보여주고,
                // 다음 듣기는 기기 내 인식 로컬 명령만 받는다.
                if (GeminiClient.isQuotaError(e)) {
                    syncCooldownPref();
                    result = quotaBubbleMessage();
                    lastQuotaBubbleAt = System.currentTimeMillis();
                } else {
                    result = e.getMessage() != null ? e.getMessage()
                            : t("not_heard");
                }
                appendLog("❌ " + result);
            }
            syncCooldownPref();   // 8.3 모델별 쿨다운 저장
            final String finalResult = result;
            running.set(false);
            ui.post(() -> {
                stopButton.setVisibility(View.GONE);
                setStatus(finalResult);
                // 5.5 라이트: 실패면 빨강, 성공이면 초록(대기)으로
                if (!ttsEnabled()) setEq(finalResult.startsWith("❌")
                        ? EqualizerView.ERROR : EqualizerView.IDLE);
            });
            addBubble(finalResult, false);
            finishListenMedia("agentDone");   // 명령 처리 후 한 번만 정리
            speak(finalResult);
            // 명령이 끝나면 다시 자동으로 듣기. TTS가 말하는 동안은 에코 방지로 기다리고,
            // TTS 종료 콜백이 재청취를 시작한다. 콜백이 없을 때를 위한 예비 타이머도 둔다.
            silentFails = 0;
            if (pendingExplicitStart && !voiceMode.get()) {
                ui.post(this::startVoiceModeExplicit);
            } else if (voiceMode.get() && !listeningHalted()) {
                // 7.0: 어떤 명령이든 끝나면 듣기 세션을 반드시 다시 시작한다.
                restartListening(ttsEnabled() ? 800 : 120);
            }
        }).start();
    }

    private String agentLoop(String apiKey, String goal,
                             boolean explicitInput) throws Exception {
        StringBuilder history = new StringBuilder();
        String langName = Lang.englishNameFor(langTag());
        // 5.1 반복 방지: 같은 동작을 화면 변화 없이 되풀이하거나, wait/실패가
        // 이어지면 길게 끌지 않고 이유를 말풍선으로 보여주며 멈춘다.
        String lastSignature = "";
        int lastScreenHash = 0;
        int repeatCount = 0;
        int waitCount = 0;
        int failCount = 0;
        int invalidCount = 0;
        String lastReason = "";
        // 6.1/8.1: 스크롤은 사용자가 명시적으로 지시한 경우에만,
        // 지시한 횟수만큼만(횟수 없으면 한 번). 앱 열기 등 다른
        // 목표에서 자동으로 내리지 않는다.
        boolean scrollAllowed = scrollDirection(goal) != 0;
        int scrollLimit = scrollAllowed ? ScrollCount.parse(goal) : 0;
        int scrollCount = 0;
        int executedOkCount = 0;      // 7.3: 동작 없이 done 방지
        int emptyDoneCount = 0;
        int blockedScrollCount = 0;
        int blockedActionCount = 0;
        int backHomeCount = 0;   // 7.9: 뒤로/홈 반복 방지
        for (int step = 1; step <= MAX_STEPS; step++) {
            if (stopRequested.get()) {
                appendLog("⏹ " + t("stopped"));
                return t("stopped");
            }
            PilotAccessibilityService svc = PilotAccessibilityService.instance;
            if (svc == null) return t("need_a11y");
            setStatus(t("thinking") + " (" + step + ")");
            String screen = AppClassifier.promptLine(
                    svc.currentPackage(),
                    AppClassifier.classify(svc.currentPackage(),
                            svc.screenClueText()))
                    + "\n" + frequentCommandsLine()
                    + "\n" + svc.dumpScreen();
            // 8.6: Groq 키가 있으면 화면 판단을 Gemini/Groq 번갈아
            // 나눠 쓰고, 한쪽 실패 시 다른 쪽으로 전환한다.
            JSONObject action = GeminiClient.nextActionShared(
                    apiKey, groqApiKey(), goal, history.toString(),
                    screen, langName);
            String type = action.optString("action", "wait");
            String reason = action.optString("reason", "");
            appendLog("[" + step + "] " + type + (reason.isEmpty() ? "" : " - " + reason));
            // 6.1/8.1 스크롤 가드: 지시 없는 스크롤/지시 횟수를 넘는
            // 스크롤은 실행하지 않는다
            if (isScrollAction(type, action)
                    && (!scrollAllowed || scrollCount >= scrollLimit)
                    && !action.optBoolean("_invalid", false)) {
                blockedScrollCount++;
                DiagLog.log("scroll", "스크롤 차단 allowed=" + scrollAllowed
                        + " count=" + scrollCount + " limit=" + scrollLimit
                        + " type=" + type);
                appendLog("↕ 스크롤은 지시한 횟수만큼만 해요. 건너뜁니다.");
                if (blockedScrollCount >= 2) {
                    return scrollCount >= 1
                            ? scrollDoneMessage(scrollDirection(goal) > 0,
                                    scrollCount, ScrollIntent.isSmall(goal))
                            : t("done");
                }
                history.append(step).append(":").append(type)
                        .append(" (차단됨: 스크롤은 사용자가 지시한 횟수만큼만. ")
                        .append("스크롤하지 말고 목표를 마치거나 done 해); ");
                lastReason = reason;
                Thread.sleep(300);
                continue;
            }
            // 6.7 큰 동작 게이트: 목표에 없는 앱 열기/미디어/시스템 이동은
            // AI가 제안해도 실행하지 않는다. 글자로 직접 입력한 명령은
            // 사용자의 명시적 지시로 본다.
            boolean largeAction = "open_app".equals(type)
                    || "open_settings".equals(type)
                    || "media_play".equals(type) || "media_pause".equals(type)
                    || "media_next".equals(type) || "media_prev".equals(type)
                    || "home".equals(type) || "recents".equals(type)
                    || "notifications".equals(type)
                    || "quick_settings".equals(type) || "lock".equals(type);
            String actionApp = action.optString("app", "").toLowerCase(Locale.ROOT);
            boolean namedAppInGoal = !actionApp.isEmpty()
                    && (goal.toLowerCase(Locale.ROOT).contains(actionApp)
                        || (actionApp.contains("youtube")
                            && goal.contains("유튜브"))
                        || (actionApp.contains("kakao")
                            && goal.contains("카카오"))
                        || (actionApp.contains("instagram")
                            && (goal.contains("인스타그램") || goal.contains("인스타")))
                        || (actionApp.contains("line")
                            && goal.contains("라인"))
                        || (actionApp.contains("chrome")
                            && goal.contains("크롬"))
                        || (actionApp.contains("camera")
                            && goal.contains("카메라"))
                        || (actionApp.contains("gallery")
                            && (goal.contains("갤러리") || goal.contains("사진"))));
            boolean largeActionAllowed = (explicitInput
                        && !type.startsWith("media_"))
                    || ("open_app".equals(type)
                        && (hasOpenInstruction(goal) || namedAppInGoal))
                    || ("open_settings".equals(type)
                        && (hasOpenInstruction(goal)
                            || containsAnyLower(goal, "와이파이", "블루투스",
                                    "밝기", "볼륨", "배터리", "설정",
                                    "wifi", "bluetooth", "brightness",
                                    "volume", "battery", "settings")))
                    || (type.startsWith("media_") && hasMediaInstruction(goal, type))
                    || hasSystemNavigationInstruction(goal, type);
            if (largeAction && !largeActionAllowed
                    && !action.optBoolean("_invalid", false)) {
                blockedActionCount++;
                DiagLog.log("agent", "큰 동작 차단 type=" + type
                        + " goal=" + goal);
                appendLog("🚫 목표에 없는 큰 동작이라 실행하지 않았어요: " + type);
                if (blockedActionCount >= 2) {
                    return "❌ 목표에 없는 앱 열기나 재생/정지는 하지 않았어요. "
                            + "원하시면 앱 이름과 함께 열어달라고 말씀해 주세요.";
                }
                history.append(step).append(":").append(type)
                        .append(" (차단됨: 사용자가 명시적으로 지시하지 않은 큰 동작. ")
                        .append("다른 앱을 열거나 미디어를 건드리지 말고 현재 화면에서 ")
                        .append("목표를 마치거나 done/fail 해); ");
                lastReason = reason;
                Thread.sleep(300);
                continue;
            }
            // 7.1: AI가 지어낸 이유(reason)는 말풍선으로 띄우지 않는다.
            // 말풍선에는 실제 들은 명령만 그대로 표시한다(실행 전 표시됨).
            // reason은 진단/실행 로그에만 남긴다.
            lastReason = reason;
            if (action.optBoolean("_invalid", false)) {
                invalidCount++;
                if (invalidCount >= 2) {
                    DiagLog.log("agent", "AI 답 이해 실패로 중단 goal=" + goal);
                    return "❌ AI 답을 이해하지 못해서 실행을 멈췄어요. "
                            + "조금 뒤 다시 말씀해 주세요.";
                }
                history.append(step).append(":invalid (JSON 동작 하나로만 "
                        + "다시 답해); ");
                Thread.sleep(600);
                continue;
            }
            String signature = type + "|" + action.optInt("index", -1)
                    + "|" + action.optInt("x", -1) + "|" + action.optInt("y", -1)
                    + "|" + action.optString("text", "")
                    + "|" + action.optString("app", "")
                    + "|" + action.optString("screen", "")
                    + "|" + action.optString("direction", "");
            int screenHash = screen.hashCode();
            if (signature.equals(lastSignature) && screenHash == lastScreenHash
                    && !"done".equals(type) && !"fail".equals(type)) {
                repeatCount++;
                if (repeatCount >= 2) {
                    return "❌ 같은 동작을 해도 화면이 바뀌지 않아서 멈췄어요. "
                            + "실행이 안 되는 것 같아요. 화면을 확인하고 다시 말씀해 주세요.";
                }
            } else {
                repeatCount = 0;
            }
            lastSignature = signature;
            lastScreenHash = screenHash;
            if ("wait".equals(type)) {
                waitCount++;
                if (waitCount > 2) {
                    return "❌ 기다려도 진행이 안 돼서 멈췄어요. 다시 말씀해 주세요.";
                }
            } else {
                waitCount = 0;
            }
            history.append(step).append(":").append(type).append(" ").append(reason);

            if ("done".equals(type)) {
                // 7.3: 아무 동작도 안 했는데 완료라고 하면 완료 말풍선을
                // 띄우지 않는다. 한 번 다시 묻고, 또 그러면 실패로 알린다.
                if (executedOkCount == 0) {
                    emptyDoneCount++;
                    DiagLog.log("agent", "동작 없는 done 차단 count="
                            + emptyDoneCount + " goal=" + goal);
                    if (emptyDoneCount >= 2) {
                        return "❌ 실제로 동작하지 못해서 완료하지 않았어요. "
                                + "앱 화면을 열어 둔 채 다시 말씀해 주세요.";
                    }
                    history.append(" (차단됨: 아직 아무 동작도 하지 않았어. "
                            + "목표를 실제로 실행하거나 fail 해); ");
                    Thread.sleep(300);
                    continue;
                }
                // 7.3: 재생 지시인데 실제로 재생 중이 아니면 click 후
                // done 환각으로 완료 말풍선을 띄우지 않는다.
                if (hasPlayInstruction(goal) && !otherMediaPlayingRaw()) {
                    emptyDoneCount++;
                    DiagLog.log("agent", "재생 안 됐는데 done 차단 count="
                            + emptyDoneCount + " goal=" + goal);
                    if (emptyDoneCount >= 2) {
                        return "❌ 영상을 눌렀지만 재생이 시작되지 않았어요. "
                                + "다시 말씀해 주세요.";
                    }
                    history.append(" (차단됨: 아직 재생이 시작되지 않았어. "
                            + "영상을 눌러 재생하거나 fail 해); ");
                    Thread.sleep(300);
                    continue;
                }
                appendLog("✅ " + t("done"));
                recordAppCommand(goal);
                return t("done");
            }
            if ("fail".equals(type)) {
                appendLog("❌ " + reason);
                return t("not_heard");
            }
            // 8.8: 쇼핑/일반 앱에서 영상 재생 지시로 상품·항목을
            // 클릭하거나 재생 키를 보내지 않는다.
            if (isVideoPlayGoal(goal)
                    && AppClassifier.namedVideoApp(goal) == null
                    && !AppClassifier.isVideo(currentAppClass())
                    && ("click".equals(type) || "click_xy".equals(type)
                        || "long_click".equals(type)
                        || "media_play".equals(type))) {
                DiagLog.log("agent", "일반/쇼핑 앱 영상 재생 클릭 차단 type="
                        + type + " pkg=" + currentPackageName()
                        + " goal=" + goal);
                return "지금은 " + AppClassifier.label(currentAppClass())
                        + "이라 영상 재생으로 항목을 누르지 않았어요. "
                        + "유튜브 영상을 재생하려면 그렇게 말씀해 주세요.";
            }
            // 8.8: 클릭 대상 검증. 없는 번호/안 보이는 요소는 누르지
            // 않고 에이전트에게 다시 고르게 한다.
            if (("click".equals(type) || "long_click".equals(type))
                    && !svc.isValidIndex(action.optInt("index", -1))) {
                DiagLog.log("agent", "클릭 대상 검증 실패 type=" + type
                        + " index=" + action.optInt("index", -1));
                history.append(" (차단됨: 그 번호 요소가 화면에 없어. "
                        + "목록에서 목표 대상과 글자가 맞는 번호를 다시 골라); ");
                Thread.sleep(200);
                continue;
            }
            if ("click".equals(type) || "long_click".equals(type)) {
                String clickLabel =
                        svc.nodeLabel(action.optInt("index", -1));
                DiagLog.log("agent", "클릭 대상 확인 label=\""
                        + clickLabel + "\" goal=" + goal);
                // 8.9 추가 지시: 커서는 광고를 클릭하지 않는다.
                // 유튜브에서 광고/쇼핑 단서 요소를 고르면 차단하고
                // 영상 요소를 다시 고르게 한다 (광고를 명시한 경우 제외).
                if (youtubeForeground()
                        && CenterVideoGuard.isAdOrShopping(clickLabel)
                        && !containsAnyLower(goal, "광고", "sponsored")) {
                    DiagLog.log("agent", "광고 클릭 차단 label=\""
                            + CenterVideoGuard.summarize(clickLabel, 120)
                            + "\" goal=" + goal);
                    history.append(" (차단됨: 그 요소는 광고/쇼핑 링크야. "
                            + "광고가 아닌 영상 요소 번호를 다시 골라); ");
                    Thread.sleep(200);
                    continue;
                }
            }
            // 8.9: 영상 재생 지시에서 좌표 클릭은 대상이 광고인지
            // 확인할 수 없어 차단한다. 번호 요소/가운데 영상 경로만.
            if (isVideoPlayGoal(goal) && youtubeForeground()
                    && ("click_xy".equals(type)
                        || "long_click_xy".equals(type))) {
                DiagLog.log("agent", "영상 재생 좌표 클릭 차단 type=" + type
                        + " goal=" + goal);
                history.append(" (차단됨: 좌표 클릭은 광고일 수 있어. "
                        + "영상 요소 번호로 클릭하거나 media_play 해); ");
                Thread.sleep(200);
                continue;
            }
            // 8.5: 명시 받아쓰기/검색/전송 지시가 아니면 에이전트의
            // 입력·전송 동작 금지. 오인식이 검색창 입력으로 번진 사례 방지.
            if (SafetyGuard.blocksTextAction(goal, type, action.toString())) {
                DiagLog.log("agent", "입력/전송 차단 type=" + type
                        + " goal=" + goal);
                return "❌ 입력하라는 지시로 들리지 않아서 입력하지 않았어요. "
                        + "검색이나 입력을 원하시면 그렇게 말씀해 주세요.";
            }
            // 7.7: 같은 목표에서는 위험 동작 확인을 한 번만 묻는다.
            if (isRisky(action) && guardRisky()
                    && !goal.equals(riskyConfirmedGoal)) {
                if (!confirmRiskyByVoice(reason)) {
                    appendLog("⏹ " + t("no"));
                    return t("no");
                }
            }
            // 7.9: 뒤로 가기/홈은 한 목표에서 한 번만. 에이전트가
            // 화면이 바뀔 때마다 같은 동작을 반복하던 문제 방지.
            if (("back".equals(type) || "home".equals(type))
                    && backHomeCount >= 1
                    && !containsAnyLower(goal, "두번", "두 번", "2번",
                            "twice", "二回", "两次")) {
                DiagLog.log("agent", "뒤로/홈 반복 차단 type=" + type
                        + " goal=" + goal);
                return t("done");
            }
            setStatus(t("running") + " (" + step + ")");
            if (isScrollAction(type, action)) scrollCount++;
            if ("back".equals(type) || "home".equals(type)) backHomeCount++;
            boolean ok = execute(svc, type, action);
            if (ok) executedOkCount++;
            if (ok && largeAction) {
                // 다른 앱/미디어/시스템 화면으로 이동하면 이전 영상은
                // 명령이 끝난 뒤 자동 재개하지 않는다.
                mediaSuppressAutoResume = mediaPausedForListen.get();
            }
            history.append(ok ? " (성공); " : " (실패: 화면에서 찾지 못했거나 눌리지 않음); ");
            if (!ok) {
                failCount++;
                appendLog("❌ 동작 실패: " + type);
                if (failCount >= 2) {
                    return "❌ 화면에서 눌러야 할 곳을 찾지 못해서 실행을 멈췄어요. "
                            + "앱 화면을 열어 둔 채 다시 말씀해 주세요.";
                }
            } else {
                failCount = 0;
            }
            // 8.8: 연속 동작이 끊기지 않게 짧게만 쉰다. 화면 전환이
            // 큰 동작만 조금 더 기다린다.
            Thread.sleep(largeAction ? 700 : 300);
        }
        return "❌ 여러 번 시도했지만 끝내지 못해서 멈췄어요. 다시 말씀해 주세요.";
    }

    private boolean isRisky(JSONObject action) {
        String blob = action.toString().toLowerCase(Locale.ROOT);
        for (String w : RISKY) if (blob.contains(w)) return true;
        return false;
    }

    /** 위험 동작 확인: 음성으로 묻고 예/아니오를 듣는다. 다이얼로그 버튼도 보조로 표시. */
    private boolean confirmRiskyByVoice(String reason) throws InterruptedException {
        confirmAnswer = null;
        confirmListenAttempts = 0;
        confirmEmptyCount = 0;
        CountDownLatch latch = new CountDownLatch(1);
        confirmLatch = latch;
        String question = t("confirm_msg") + (reason.isEmpty() ? "" : " " + reason);
        setStatus("⚠️ " + question);
        addBubble(question, false);
        speak(question);
        ui.post(() -> confirmDialog = new AlertDialog.Builder(this)
                .setTitle(t("confirm_title"))
                .setMessage(question)
                .setPositiveButton(t("yes"), (d, w) -> answerConfirm(true))
                .setNegativeButton(t("no"), (d, w) -> answerConfirm(false))
                .setOnCancelListener(d -> answerConfirm(false))
                .show());
        ui.postDelayed(() -> { if (confirmLatch == latch && !ttsSpeaking.get() && !listening.get()) listenOnce(); }, ttsEnabled() ? 4000 : 600);
        boolean answered = latch.await(45, TimeUnit.SECONDS);
        if (confirmLatch == latch) confirmLatch = null;
        stopListeningOnly();
        ui.post(() -> { if (confirmDialog != null) confirmDialog.dismiss(); });
        DiagLog.log("confirm", "위험 동작 확인 answered=" + answered
                + " yes=" + Boolean.TRUE.equals(confirmAnswer));
        boolean yes = answered && Boolean.TRUE.equals(confirmAnswer);
        if (yes) riskyConfirmedGoal = currentGoal;
        return yes;
    }

    private void answerConfirm(boolean yes) {
        confirmAnswer = yes;
        ui.post(() -> { if (confirmDialog != null) confirmDialog.dismiss(); });
        CountDownLatch latch = confirmLatch;
        if (latch != null) {
            confirmLatch = null;
            latch.countDown();
        }
    }

    /** 동작 실행. 성공 여부를 돌려줘서 실패가 숨겨지지 않게 한다 (5.1) */
    private boolean execute(PilotAccessibilityService svc, String type, JSONObject a) throws Exception {
        switch (type) {
            case "click": {
                if (hasPlayInstruction(currentGoal)) {
                    clearYouTubePausedHold("explicitPlayClick");
                }
                boolean okClick = svc.clickIndex(a.optInt("index", -1));
                // 6.8: 재생 지시 없이 유튜브 안에서 눌러 영상이 시작되면 멈춘다.
                if (okClick && youtubeForeground()
                        && !hasPlayInstruction(currentGoal)) {
                    startYouTubePausedHold("clickInYouTube", 60000, false);
                }
                return okClick;
            }
            case "click_xy": {
                if (hasPlayInstruction(currentGoal)) {
                    clearYouTubePausedHold("explicitPlayTap");
                }
                boolean okTap = svc.tap(a.optInt("x"), a.optInt("y"));
                if (okTap && youtubeForeground()
                        && !hasPlayInstruction(currentGoal)) {
                    startYouTubePausedHold("tapInYouTube", 60000, false);
                }
                return okTap;
            }
            case "long_click": return svc.longClickIndex(a.optInt("index", -1));
            case "long_click_xy": return svc.longTap(a.optInt("x"), a.optInt("y"));
            case "type": return svc.typeText(a.optString("text", ""));
            case "set_text": return svc.setText(a.optString("text", ""));
            case "clear_text": return svc.clearText();
            case "scroll_down":
                return svc.scrollIndex(a.optInt("index", -1), true,
                        ScrollIntent.fraction(currentGoal));
            case "scroll_up":
                return svc.scrollIndex(a.optInt("index", -1), false,
                        ScrollIntent.fraction(currentGoal));
            case "swipe":
                return svc.swipeDirection(a.optString("direction", "up"),
                        ScrollIntent.fraction(currentGoal));
            case "swipe_xy": {
                int dx = Math.abs(a.optInt("x2") - a.optInt("x1"));
                int dy = Math.abs(a.optInt("y2") - a.optInt("y1"));
                // 9.0: 조금만/살짝 지시면 에이전트 좌표 스와이프로
                // 크게 움직이지 않게 로컬 작은 스크롤로 바꾼다.
                if (ScrollIntent.isSmall(currentGoal) && dy > dx) {
                    boolean forward = a.optInt("y2") < a.optInt("y1");
                    if ((forward && ScrollIntent.direction(currentGoal) < 0)
                            || (!forward
                                && ScrollIntent.direction(currentGoal) > 0)) {
                        DiagLog.log("scroll",
                                "작은 스크롤 방향 불일치 차단 goal="
                                        + currentGoal);
                        return false;
                    }
                    return svc.scrollOnce(forward,
                            ScrollIntent.SMALL_FRACTION);
                }
                return svc.swipeCoords(a.optInt("x1"), a.optInt("y1"),
                        a.optInt("x2"), a.optInt("y2"), 350);
            }
            case "back": return svc.pressBack();
            case "home": return svc.pressHome();
            case "recents": return svc.pressRecents();
            case "notifications": return svc.openNotifications();
            case "quick_settings": return svc.openQuickSettings();
            case "lock": return svc.lockScreen();
            case "open_app": return openApp(a.optString("app", ""));
            case "open_settings": return openSettings(a.optString("screen", "main"));
            case "media_play":
                // 7.4: 명시 재생 지시가 있으면 hold가 재생을 막으면 안 된다.
                // 실행 전에 유지를 풀고 재생한다. 지시가 없을 때만 차단.
                if (!hasPlayInstruction(currentGoal)) {
                    DiagLog.log("media", "media_play 차단 goal=" + currentGoal
                            + " hold=" + youtubePausedHold.get());
                    return false;
                }
                clearYouTubePausedHold("agentMediaPlay");
                MediaControl.send(this, MediaControl.PLAY);
                noteExplicitPlay("agentMediaPlay");
                return true;
            case "media_pause":
                mediaSuppressAutoResume = true;
                if (youtubeForeground() || isYouTubeGoal(currentGoal)) {
                    startYouTubePausedHold("agentMediaPause", 120000, false);
                }
                // 8.2: 상태 확인 후 한 번만 (쇼츠 중앙 탭/일반 키).
                requestPauseOnce("agentMediaPause", true, null);
                return true;
            case "media_next":
                if (!hasMediaInstruction(currentGoal, "media_next")) {
                    DiagLog.log("media", "media_next 차단 goal=" + currentGoal);
                    return false;
                }
                clearYouTubePausedHold("agentMediaNext");
                MediaControl.send(this, MediaControl.NEXT); return true;
            case "media_prev":
                if (!hasMediaInstruction(currentGoal, "media_prev")) {
                    DiagLog.log("media", "media_prev 차단 goal=" + currentGoal);
                    return false;
                }
                clearYouTubePausedHold("agentMediaPrev");
                MediaControl.send(this, MediaControl.PREV); return true;
            case "wait": Thread.sleep(Math.min(a.optInt("seconds", 2), 10) * 1000L); return true;
            default:
                appendLog("❌ 알 수 없는 동작이라 실행하지 않았어요: " + type);
                return false;
        }
    }

    /** 시스템 설정 딥링크 (볼륨/밝기/와이파이 등 세세한 설정 바로 열기) */
    private boolean openSettings(String screen) {
        String action;
        switch (screen) {
            case "wifi": action = Settings.ACTION_WIFI_SETTINGS; break;
            case "bluetooth": action = Settings.ACTION_BLUETOOTH_SETTINGS; break;
            case "sound": action = Settings.ACTION_SOUND_SETTINGS; break;
            case "display": action = Settings.ACTION_DISPLAY_SETTINGS; break;
            case "battery": action = Settings.ACTION_BATTERY_SAVER_SETTINGS; break;
            case "apps": action = Settings.ACTION_APPLICATION_SETTINGS; break;
            case "language": action = Settings.ACTION_LOCALE_SETTINGS; break;
            case "date": action = Settings.ACTION_DATE_SETTINGS; break;
            case "location": action = Settings.ACTION_LOCATION_SOURCE_SETTINGS; break;
            case "security": action = Settings.ACTION_SECURITY_SETTINGS; break;
            case "accessibility": action = Settings.ACTION_ACCESSIBILITY_SETTINGS; break;
            case "network": action = Settings.ACTION_WIRELESS_SETTINGS; break;
            case "notification": action = Settings.ACTION_APP_NOTIFICATION_SETTINGS; break;
            default: action = Settings.ACTION_SETTINGS; break;
        }
        try {
            Intent i = new Intent(action);
            if (Settings.ACTION_APP_NOTIFICATION_SETTINGS.equals(action)) {
                i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return true;
            } catch (Exception ignored) {
                return false;
            }
        }
    }

    private boolean openApp(String name) {
        if (name.isEmpty()) return false;
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = getPackageManager().queryIntentActivities(main, 0);
        String lower = name.toLowerCase(Locale.ROOT);
        for (ResolveInfo info : apps) {
            String label = info.loadLabel(getPackageManager()).toString();
            if (label.equalsIgnoreCase(name) || label.toLowerCase(Locale.ROOT).contains(lower)
                    || info.activityInfo.packageName.toLowerCase(Locale.ROOT).contains(lower)) {
                Intent launch = getPackageManager()
                        .getLaunchIntentForPackage(info.activityInfo.packageName);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(launch);
                    // 6.8: 유튜브를 열면 재생 지시가 없는 한 어떤 영상이든
                    // 일시정지 상태로 둔다. 자동재생이 시작되면 눌러 멈춘다.
                    boolean youtube = "com.google.android.youtube"
                            .equals(info.activityInfo.packageName)
                            || lower.contains("youtube") || name.contains("유튜브");
                    if (youtube && !hasPlayInstruction(currentGoal)) {
                        startYouTubePausedHold("openAppYouTube", 120000, true);
                    }
                    return true;
                }
            }
        }
        appendLog("❌ 앱을 찾지 못했어요: " + name);
        return false;
    }

    /**
     * 대화 말풍선 추가 (7.5).
     * 아래쪽/앱 안 말풍선 없이 상단 다이나믹 아일랜드에만 표시한다.
     */
    private void addBubble(String text, boolean mine) {
        if (text == null || text.isEmpty()) return;
        BubbleService.show(this, text, mine);
    }

    // ---------- 도우미 ----------

    private void setStatus(String text) { ui.post(() -> statusView.setText(text)); }

    private void appendLog(String line) {
        DiagLog.log("log", line);
        ui.post(() -> {
            if (logView == null) return;
            String cur = logView.getText().toString();
            logView.setText(cur.isEmpty() || cur.equals("—") ? line : cur + "\n" + line);
        });
    }

    private void saveHistory(String goal) {
        String time = new SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(new Date());
        String old = prefs.getString("history", "");
        String entry = "• " + time + "  " + goal;
        String merged = old.isEmpty() || old.equals("—") ? entry : entry + "\n" + old;
        String[] lines = merged.split("\n");
        if (lines.length > 10) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) sb.append(lines[i]).append(i < 9 ? "\n" : "");
            merged = sb.toString();
        }
        prefs.edit().putString("history", merged).apply();
        final String show = merged;
        ui.post(() -> { if (historyView != null) historyView.setText(show); });
    }

    private void toast(String msg) {
        // 7.5: 아래쪽 토스트 말풍선 대신 상단 다이나믹 아일랜드로 보여준다.
        // 오버레이 권한이 없을 때만 앱 안에서 토스트로 폴백한다.
        if (BubbleService.canShow(this)) {
            BubbleService.show(this, msg, false);
        } else {
            ui.post(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
        }
    }
}
