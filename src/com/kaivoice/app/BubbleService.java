package com.kaivoice.app;

import android.animation.ValueAnimator;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 다른 앱 위에 뜨는 작은 팝업 + 말풍선 (4.2, 디자인 5.0, 5.1 아이보리·얇은 말풍선).
 *
 * - 팝업: 살짝 직사각형(가로가 조금 더 긴 둥근 사각형) 유리 질감으로
 *   다른 앱 위에 항상 떠 있다. 뒤가 블러처럼 비치는 반투명 배경에
 *   블록 세그먼트 이퀄라이저(파랑->보라, 반사 포함)가 선명하게 보인다 (5.0).
 *   탭하면 듣기 켜기/끄기 토글 (5.3): 켜지면 이퀄라이저가 초록색으로
 *   목소리에 반응하고, 끄면 빨개지며 멈춘다. ✕ 버튼은 없앴다.
 *   드래그로 이동, 길게 누르면 KaiVoice 앱 열기.
 * - 말풍선: KaiVoice의 대답을 음성이 아니라 말풍선으로 보여준다.
 *   기본은 다이나믹 아일랜드 스타일 (4.7): 화면 상단 중앙, 전면 카메라
 *   (펀치홀) 아래에서 검은 알약(pill)이 부드럽게 커지며 아이콘+이퀄라이저+
 *   텍스트를 보여주고, 끝나면 다시 작게 줄어들며 사라진다.
 *   텍스트가 길면 알약이 아래로 늘어난다.
 *   설정에서 끄면 기존 만화 말풍선 (4.6: 아이콘+꼬리, 내 지시는 파란색)으로 돌아간다.
 *
 * SYSTEM_ALERT_WINDOW(다른 앱 위에 표시) 권한이 없으면 아무것도 하지 않는다
 * (앱 내 말풍선으로 폴백). 권한 안내는 MainActivity 설정 카드에서 한다.
 */
public class BubbleService extends Service {

    private static final String ACTION_BUBBLE = "bubble";
    private static final String ACTION_SHOW_CIRCLE = "show_circle";
    private static final String ACTION_HIDE_CIRCLE = "hide_circle";

    private WindowManager wm;
    private LinearLayout bubble;   // 아이콘 + 꼬리 말풍선 (4.6, 기존 방식)
    private LinearLayout island;   // 다이나믹 아일랜드 알약 (4.7)
    private TextView islandText;
    private EqualizerView islandEq;
    private KaiAvatarView islandAvatar;
    private WindowManager.LayoutParams islandLp;
    private ValueAnimator islandAnimator;
    private FrameLayout circleBox;   // 팝업 상자
    private FrameLayout circle;
    private EqualizerView circleEq;  // 팝업 안 이퀄라이저 (5.0)
    private View statusLight;        // 5.5: 직사각형 오른쪽 위 상태 라이트
    private static volatile int lightColor = Color.parseColor("#22C55E");
    private static volatile long lastEqUiAt = 0;
    private static volatile int lastEqUiState = -1;
    private static volatile float lastEqUiLevel = -1f;
    private static volatile BubbleService instance;
    private static volatile int eqState = EqualizerView.IDLE;
    private static volatile float eqLevel = 0f;
    private WindowManager.LayoutParams circleLp;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable hideBubbleRunnable = this::hideBubbleOnly;

    // 다이나믹 아일랜드 크기 (4.7, 5.0에서 얇게): 작게 시작해 내용만큼 커진다
    private static final int ISLAND_SMALL_W = 96;    // dp, 카메라 아래 작은 알약 (5.1 더 얇게)
    private static final int ISLAND_SMALL_H = 24;    // dp, 얇고 세련되게
    // 5.6: 상태바(카메라 영역) 아래 여백. 6dp -> 2dp로 줄여 전면 카메라 바로 아래에 붙인다.
    // 상태바와 겹치지 않는 최소 여백이라 카메라를 가리지 않는다.
    private static final int ISLAND_TOP_GAP_DP = 2;

    public static boolean canShow(Context ctx) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx);
    }

    /** 말풍선 표시 요청. mine=true면 내 지시(파란색, 오른쪽), false면 AI 대답(흰색, 왼쪽) */
    public static void show(Context ctx, String text, boolean mine) {
        if (!canShow(ctx) || text == null || text.isEmpty()) return;
        Intent i = new Intent(ctx, BubbleService.class);
        i.setAction(ACTION_BUBBLE);
        i.putExtra("text", text);
        i.putExtra("mine", mine);
        try { ctx.startService(i); } catch (Exception ignored) { }
    }

    /** 작은 팝업 표시 (다른 앱 위에 항상) */
    public static void showCircle(Context ctx) {
        if (!canShow(ctx)) return;
        Intent i = new Intent(ctx, BubbleService.class);
        i.setAction(ACTION_SHOW_CIRCLE);
        try { ctx.startService(i); } catch (Exception ignored) { }
    }

    /** 팝업 숨김 (앱 화면에 들어왔거나 설정에서 껐을 때) */
    public static void hideCircle(Context ctx) {
        Intent i = new Intent(ctx, BubbleService.class);
        i.setAction(ACTION_HIDE_CIRCLE);
        try { ctx.startService(i); } catch (Exception ignored) { }
    }

    /**
     * 이퀄라이저 상태/음량 전달 (4.6). MainActivity가 듣기/대답/실행 상태와
     * 실제 목소리 크기(onRmsChanged)를 알려주면 팝업 막대가 움직인다.
     * 서비스가 아직 없어도 마지막 상태를 기억해 팝업이 뜰 때 적용한다.
     */
    /** 상태 라이트 색 (5.5): 듣는 중 초록, 작동 중 파랑, 에러 빨강, 알릴 것 주황 */
    public static int lightColorFor(int state) {
        switch (state) {
            case EqualizerView.THINKING:
            case EqualizerView.SPEAKING:
                return Color.parseColor("#3B82F6");   // 작동 중 파랑
            case EqualizerView.OFF:
            case EqualizerView.ERROR:
                return Color.parseColor("#EF4444");   // 꺼짐/에러 빨강
            case EqualizerView.WARN:
                return Color.parseColor("#F97316");   // 이상/알릴 것 주황
            default:
                return Color.parseColor("#22C55E");   // 듣는 중/대기 초록
        }
    }

    public static void setStatusLight(int state) {
        lightColor = lightColorFor(state);
        BubbleService b = instance;
        if (b != null) b.ui.post(b::applyLight);
    }

    private void applyLight() {
        if (statusLight == null) return;
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(lightColor);
        d.setStroke(Math.max(1, Math.round(dp(1) * 0.8f)),
                Color.argb(220, 255, 255, 255));
        statusLight.setBackground(d);
    }

    public static void updateEqualizer(int state, float level) {
        eqState = state;
        eqLevel = level;
        lightColor = lightColorFor(state);
        // 5.5: onRmsChanged가 초당 수십 번 와도 UI 갱신은 100ms 간격으로 제한.
        // 상태가 바뀔 때만 즉시 반영해 오버레이/화면 흔들림(띡띡)을 줄인다.
        long now = System.currentTimeMillis();
        boolean stateChanged = state != lastEqUiState;
        if (!stateChanged && now - lastEqUiAt < 100
                && Math.abs(level - lastEqUiLevel) < 0.04f) return;
        lastEqUiAt = now;
        lastEqUiState = state;
        lastEqUiLevel = level;
        BubbleService b = instance;
        if (b != null && (b.circleEq != null || b.islandEq != null)) {
            b.ui.post(() -> {
                b.applyLight();
                if (b.circleEq != null) {
                    if (b.circleEq.getState() != state) b.circleEq.setState(state);
                    b.circleEq.setLevel(level);
                }
                if (b.islandEq != null && state != EqualizerView.IDLE && state != EqualizerView.OFF) {
                    if (b.islandEq.getState() != state) b.islandEq.setState(state);
                    b.islandEq.setLevel(level);
                }
            });
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String action = intent.getAction();
            if (ACTION_SHOW_CIRCLE.equals(action)) {
                showCircleView();
            } else if (ACTION_HIDE_CIRCLE.equals(action)) {
                hideCircleView();
                stopIfIdle();
            } else {
                String text = intent.getStringExtra("text");
                boolean mine = intent.getBooleanExtra("mine", false);
                if (text != null) showBubble(text, mine);
            }
        }
        // 동그라미가 떠 있는 동안 서비스가 유지돼야 하므로 sticky
        return START_STICKY;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private WindowManager windowManager() {
        if (wm == null) wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        return wm;
    }

    private WindowManager.LayoutParams overlayParams(int w, int h) {
        return overlayParams(w, h, false);
    }

    /**
     * 오버레이 창 파라미터.
     * fullScreen=true(다이나믹 아일랜드 전용, 5.8): FLAG_LAYOUT_IN_SCREEN |
     * FLAG_LAYOUT_NO_LIMITS 를 켜서 y 좌표가 상태바 아래가 아닌 화면 물리
     * 최상단(카메라 펀치홀 영역 포함) 기준으로 계산되게 한다.
     * 기존에는 이 플래그가 없어 오버레이 좌표 원점이 상태바 아래였는데도
     * y에 상태바 높이를 또 더해, 말풍선이 카메라에서 상태바 높이만큼 더
     * 아래 애매한 위치에 떴다. layoutInDisplayCutoutMode=SHORT_EDGES로
     * 컷아웃 영역까지 레이아웃을 허용한다.
     */
    private WindowManager.LayoutParams overlayParams(int w, int h, boolean fullScreen) {
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
        if (fullScreen) {
            flags |= WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        }
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                w, h,
                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                flags,
                PixelFormat.TRANSLUCENT);
        if (fullScreen && Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return lp;
    }

    // ---------- 작은 팝업 (살짝 직사각형 유리) ----------

    /** 지금 듣기가 켜진 상태인지 (팝업 탭 토글 판단, 5.3) */
    private boolean listeningOn() {
        android.content.SharedPreferences prefs =
                getSharedPreferences("kaivoice", MODE_PRIVATE);
        return prefs.getBoolean("voice_mode_on", false)
                && !prefs.getBoolean("listening_halted", false);
    }

    private String langText(String key) {
        String tag = getSharedPreferences("kaivoice", MODE_PRIVATE)
                .getString("language", "auto");
        return Lang.s(tag, key);
    }

    private void showCircleView() {
        ui.post(() -> {
            try {
                if (circleBox != null) {
                    // 이미 떠 있으면 켜짐/꺼짐 색만 현재 상태에 맞춘다
                    if (circleEq != null) {
                        circleEq.setState(listeningOn()
                                ? (eqState == EqualizerView.OFF
                                        ? EqualizerView.IDLE : eqState)
                                : EqualizerView.OFF);
                    }
                    lightColor = lightColorFor(listeningOn() ? eqState : EqualizerView.OFF);
                    applyLight();
                    if (circleBox != null) circleBox.setVisibility(View.VISIBLE);
                    return;
                }

                // 팝업만 띄운다 (72x58dp, 살짝 직사각형). ✕ 버튼은 5.3에서 없앴다.
                // 배경은 뒤가 비치는 아이보리 반투명 유리 질감 (5.1).
                // 탭 = 듣기 켜기(초록)/끄기(빨강), 드래그 = 이동, 길게 = 앱 열기.
                circleBox = new FrameLayout(this);
                circle = new FrameLayout(this);
                circle.setBackground(glassBackground(dp(18)));
                circle.setElevation(dp(8));
                circle.setClipToOutline(true);
                circle.setContentDescription("KaiVoice");
                circleEq = new EqualizerView(this);
                circleEq.setState(listeningOn()
                        ? (eqState == EqualizerView.OFF
                                ? EqualizerView.IDLE : eqState)
                        : EqualizerView.OFF);
                circleEq.setLevel(eqLevel);
                FrameLayout.LayoutParams eqParams =
                        new FrameLayout.LayoutParams(dp(54), dp(42));
                eqParams.gravity = Gravity.CENTER;
                circle.addView(circleEq, eqParams);
                // 5.5: 상태 라이트 (직사각형 오른쪽 위 작은 동그라미)
                statusLight = new View(this);
                FrameLayout.LayoutParams lightParams =
                        new FrameLayout.LayoutParams(dp(11), dp(11));
                lightParams.gravity = Gravity.TOP | Gravity.END;
                lightParams.setMargins(0, dp(5), dp(5), 0);
                circle.addView(statusLight, lightParams);
                lightColor = lightColorFor(listeningOn() ? eqState : EqualizerView.OFF);
                applyLight();
                FrameLayout.LayoutParams circleParams =
                        new FrameLayout.LayoutParams(dp(72), dp(58));
                circleParams.gravity = Gravity.CENTER;
                circleBox.addView(circle, circleParams);

                circleLp = overlayParams(dp(72), dp(58));
                circleLp.gravity = Gravity.TOP | Gravity.START;
                // 마지막 위치 기억 (없으면 오른쪽 중간쯤)
                android.content.SharedPreferences prefs =
                        getSharedPreferences("kaivoice", MODE_PRIVATE);
                int screenW = getResources().getDisplayMetrics().widthPixels;
                int screenH = getResources().getDisplayMetrics().heightPixels;
                circleLp.x = prefs.getInt("circle_x", screenW - dp(88));
                circleLp.y = prefs.getInt("circle_y", screenH / 3);

                // 드래그/탭/길게 누르기 구분
                circle.setOnTouchListener(new View.OnTouchListener() {
                    private int startX, startY;
                    private float touchX, touchY;
                    private long downAt;
                    private boolean moved;

                    @Override
                    public boolean onTouch(View v, MotionEvent e) {
                        switch (e.getAction()) {
                            case MotionEvent.ACTION_DOWN:
                                startX = circleLp.x;
                                startY = circleLp.y;
                                touchX = e.getRawX();
                                touchY = e.getRawY();
                                downAt = System.currentTimeMillis();
                                moved = false;
                                return true;
                            case MotionEvent.ACTION_MOVE:
                                int dx = (int) (e.getRawX() - touchX);
                                int dy = (int) (e.getRawY() - touchY);
                                if (Math.abs(dx) > dp(8) || Math.abs(dy) > dp(8)) moved = true;
                                if (moved) {
                                    circleLp.x = startX + dx;
                                    circleLp.y = startY + dy;
                                    try { windowManager().updateViewLayout(circleBox, circleLp); }
                                    catch (Exception ignored) { }
                                }
                                return true;
                            case MotionEvent.ACTION_UP:
                                long held = System.currentTimeMillis() - downAt;
                                if (moved) {
                                    // 위치 저장
                                    getSharedPreferences("kaivoice", MODE_PRIVATE).edit()
                                            .putInt("circle_x", circleLp.x)
                                            .putInt("circle_y", circleLp.y)
                                            .apply();
                                } else if (held >= 600) {
                                    // 길게 누르면 앱 열기 (듣기 상태는 그대로)
                                    Intent open = new Intent(BubbleService.this, MainActivity.class);
                                    open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                            | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                                    startActivity(open);
                                } else if (listeningOn()) {
                                    // 5.5: 탭해서 끄기: 이퀄라이저/라이트가 빨개지며 정지하고
                                    // 잠시 뒤 아이콘(팝업)이 사라진다. 다시 시작은 앱을 열면 복원.
                                    getSharedPreferences("kaivoice", MODE_PRIVATE).edit()
                                            .putBoolean("listening_halted", true)
                                            .putBoolean("voice_mode_on", false)
                                            .putBoolean("circle_dismissed", true)
                                            .apply();
                                    eqState = EqualizerView.OFF;
                                    eqLevel = 0f;
                                    lightColor = lightColorFor(EqualizerView.OFF);
                                    if (circleEq != null) circleEq.setState(EqualizerView.OFF);
                                    applyLight();
                                    DiagLog.init(BubbleService.this);
                                    DiagLog.log("popup", "탭으로 듣기 끔 -> 빨강 후 팝업 사라짐");
                                    MainActivity.stopFromPopup();
                                    // 5.8: 같은 메시지를 토스트와 말풍선으로
                                    // 중복 표시하지 않는다. 말풍선만 보여준다.
                                    showBubble(langText("popup_off"), false);
                                    ui.postDelayed(() -> {
                                        hideCircleView();
                                        stopIfIdle();
                                    }, 650);
                                } else {
                                    // 탭해서 켜기: 초록색으로 듣기 시작
                                    getSharedPreferences("kaivoice", MODE_PRIVATE).edit()
                                            .putBoolean("listening_halted", false)
                                            .putBoolean("voice_mode_on", true)
                                            .putBoolean("circle_dismissed", false)
                                            .apply();
                                    eqState = EqualizerView.LISTENING;
                                    lightColor = lightColorFor(EqualizerView.LISTENING);
                                    applyLight();
                                    if (circleEq != null) {
                                        circleEq.setState(EqualizerView.LISTENING);
                                        circleEq.setLevel(0.35f);
                                    }
                                    DiagLog.init(BubbleService.this);
                                    // 앱이 살아 있으면 화면을 끌어오지 않고 바로 듣기 (5.4)
                                    if (!MainActivity.startFromPopup()) {
                                        DiagLog.log("popup", "앱이 없어 화면을 열어 시작");
                                        Intent open = new Intent(BubbleService.this, MainActivity.class);
                                        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                                        open.putExtra("listen", true);
                                        startActivity(open);
                                    } else {
                                        DiagLog.log("popup", "탭으로 듣기 시작 (직접)");
                                        // 5.8: 토스트 대신 말풍선만
                                        showBubble(langText("popup_on"), false);
                                    }
                                }
                                return true;
                            default:
                                return false;
                        }
                    }
                });
                windowManager().addView(circleBox, circleLp);
            } catch (Exception ignored) { }
        });
    }

    private void hideCircleView() {
        ui.post(() -> {
            try {
                if (circleBox != null && wm != null) wm.removeView(circleBox);
            } catch (Exception ignored) { }
            circleBox = null;
            circle = null;
            circleEq = null;
            statusLight = null;
            circleLp = null;
        });
    }

    // ---------- 말풍선 ----------

    /** 다이나믹 아일랜드 방식 사용 여부 (4.7, 기본 켜짐). 끄면 기존 만화 말풍선 */
    private boolean islandStyle() {
        return getSharedPreferences("kaivoice", MODE_PRIVATE)
                .getBoolean("bubble_island", true);
    }

    private void showBubble(String text, boolean mine) {
        if (islandStyle()) {
            showIsland(text, mine);
            return;
        }
        showClassicBubble(text, mine);
    }

    // ---------- 다이나믹 아일랜드 말풍선 (4.7) ----------

    /** 상태바 높이(px). 카메라(펀치홀)가 있는 영역이라 그 아래에 알약을 둔다 */
    private int statusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        int h = id > 0 ? getResources().getDimensionPixelSize(id) : 0;
        return h > 0 ? h : dp(28);
    }

    private GradientDrawable islandBackground(int heightPx) {
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.argb(238, 10, 12, 28),
                        Color.argb(232, 8, 8, 18),
                        Color.argb(238, 18, 16, 44)});
        bg.setShape(GradientDrawable.RECTANGLE);
        // 얇은 알약: 모서리 반경을 높이의 절반으로 (길어져도 최대 20dp)
        bg.setCornerRadius(Math.min(heightPx / 2f, dp(16)));
        // 헤어라인 테두리로 얇고 세련되게 (5.1)
        bg.setStroke(Math.max(1, Math.round(dp(1) * 0.4f)),
                Color.argb(45, 255, 255, 255));
        return bg;
    }

    /** 아이보리 블러 유리 배경 (5.1): 뒤가 비치는 아이보리 반투명 + 은은한 글로우 */
    private android.graphics.drawable.LayerDrawable glassBackground(int radiusPx) {
        GradientDrawable base = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.argb(226, 255, 255, 240),
                        Color.argb(208, 250, 243, 224),
                        Color.argb(220, 245, 238, 220)});
        base.setShape(GradientDrawable.RECTANGLE);
        base.setCornerRadius(radiusPx);
        base.setStroke(Math.max(1, Math.round(dp(1) * 0.6f)),
                Color.argb(120, 180, 165, 140));
        // 위쪽 유리 하이라이트 (빛이 비치는 느낌)
        GradientDrawable sheen = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(96, 255, 255, 255), Color.TRANSPARENT});
        sheen.setShape(GradientDrawable.RECTANGLE);
        sheen.setCornerRadius(radiusPx);
        // 아래쪽 보라 글로우
        GradientDrawable glow = new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{Color.argb(36, 196, 181, 253), Color.TRANSPARENT});
        glow.setShape(GradientDrawable.RECTANGLE);
        glow.setCornerRadius(radiusPx);
        return new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{base, glow, sheen});
    }

    private void showIsland(String text, boolean mine) {
        ui.post(() -> {
            try {
                // 기존 만화 말풍선이 떠 있으면 치운다
                if (bubble != null && wm != null) {
                    try { wm.removeView(bubble); } catch (Exception ignored) { }
                    bubble = null;
                }
                int screenW = getResources().getDisplayMetrics().widthPixels;
                int maxW = Math.min(screenW - dp(24), dp(430));

                boolean fresh = island == null;
                if (fresh) {
                    island = new LinearLayout(this);
                    island.setOrientation(LinearLayout.HORIZONTAL);
                    island.setGravity(Gravity.CENTER_VERTICAL);
                    island.setPadding(dp(8), dp(4), dp(10), dp(4));
                    island.setElevation(dp(8));
                    island.setClipToOutline(true);
                    island.setOnClickListener(v -> {
                        Intent open = new Intent(this, MainActivity.class);
                        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        startActivity(open);
                        hideBubbleOnly();
                    });

                    islandAvatar = new KaiAvatarView(this);
                    islandAvatar.setAnimate(!mine);
                    island.addView(islandAvatar,
                            new LinearLayout.LayoutParams(dp(26), dp(22)));

                    islandEq = new EqualizerView(this);
                    LinearLayout.LayoutParams eqLp =
                            new LinearLayout.LayoutParams(dp(24), dp(16));
                    eqLp.setMargins(dp(5), 0, dp(5), 0);
                    island.addView(islandEq, eqLp);

                    islandText = new TextView(this);
                    islandText.setTextSize(13.5f);
                    islandText.setLineSpacing(0, 1.08f);
                    island.addView(islandText, new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT));

                    // 5.5: 창 크기는 내용 크기로 한 번만 정하고, 애니메이션은
                    // 투명도/확대만 바꾼다. 매 프레임 updateViewLayout으로 크기를
                    // 바꾸면 오버레이가 위아래로 흔들려 보였다.
                    islandLp = overlayParams(dp(ISLAND_SMALL_W), dp(ISLAND_SMALL_H), true);
                    // 상단 중앙: 삼성 S24 전면 카메라(펀치홀) 바로 아래.
                    // 5.8: fullScreen 좌표계라 y는 화면 물리 최상단 기준이다.
                    // 상태바 높이 + 2dp = 카메라(상태바 영역 안) 바로 아래.
                    islandLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                    islandLp.y = statusBarHeight() + dp(ISLAND_TOP_GAP_DP);
                    island.setBackground(islandBackground(dp(ISLAND_SMALL_H)));
                    setIslandContentAlpha(0f);
                    windowManager().addView(island, islandLp);
                }

                islandAvatar.setAnimate(!mine);
                islandEq.setState(eqState != EqualizerView.IDLE && eqState != EqualizerView.OFF ? eqState
                        : (mine ? EqualizerView.THINKING : EqualizerView.SPEAKING));
                islandEq.setLevel(eqLevel);
                islandText.setText(text);
                islandText.setTextColor(mine
                        ? Color.parseColor("#BFDBFE") : Color.WHITE);
                // 아이콘+이퀄라이저+여백을 뺀 만큼만 텍스트 폭 허용 (길면 아래로 늘어남)
                islandText.setMaxWidth(maxW - dp(26 + 24 + 10 + 18));

                // 목표 크기 측정 후 창 크기를 한 번만 맞춘다 (고정 크기 + 가시성/투명도 토글)
                island.measure(
                        View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                int targetW = Math.max(dp(ISLAND_SMALL_W), island.getMeasuredWidth());
                int targetH = Math.max(dp(ISLAND_SMALL_H), island.getMeasuredHeight());
                // 5.6: 이미 떠 있던 알약도 매번 카메라 바로 아래 위치로 맞춘다
                // (회전 등으로 상태바 높이가 바뀌어도 카메라와 가깝게 유지).
                int targetY = statusBarHeight() + dp(ISLAND_TOP_GAP_DP);
                if (islandLp.width != targetW || islandLp.height != targetH
                        || islandLp.y != targetY) {
                    islandLp.width = targetW;
                    islandLp.height = targetH;
                    islandLp.y = targetY;
                    island.setBackground(islandBackground(targetH));
                    try { windowManager().updateViewLayout(island, islandLp); }
                    catch (Exception ignored) { }
                }
                animateIslandTo(targetW, targetH, 1f, fresh ? 320 : 220, false);

                ui.removeCallbacks(hideBubbleRunnable);
                ui.postDelayed(hideBubbleRunnable, 9000);
            } catch (Exception ignored) { }
        });
    }

    private void setIslandContentAlpha(float a) {
        if (island == null) return;
        for (int i = 0; i < island.getChildCount(); i++) {
            island.getChildAt(i).setAlpha(a);
        }
    }

    /** 알약 표시/숨김 (5.5): 창 크기는 고정, 투명도와 살짝 확대만 애니메이션한다.
     *  매 프레임 창 크기를 바꾸던 방식이 위아래 흔들림의 원인이었다. */
    private void animateIslandTo(int targetW, int targetH, float contentAlpha,
                                 long durationMs, boolean hide) {
        if (island == null || islandLp == null) return;
        if (islandAnimator != null) islandAnimator.cancel();
        final float startAlpha = island.getAlpha();
        final float endAlpha = hide ? 0f : 1f;
        island.setVisibility(View.VISIBLE);
        islandAnimator = ValueAnimator.ofFloat(0f, 1f);
        islandAnimator.setDuration(durationMs);
        islandAnimator.setInterpolator(new DecelerateInterpolator());
        islandAnimator.addUpdateListener(anim -> {
            if (island == null) return;
            float f = (Float) anim.getAnimatedValue();
            island.setAlpha(startAlpha + (endAlpha - startAlpha) * f);
            float scale = hide ? 1f - 0.08f * f : 0.92f + 0.08f * f;
            island.setScaleX(scale);
            island.setScaleY(scale);
            setIslandContentAlpha(hide ? 1f - f : f);
        });
        islandAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled = false;
            @Override public void onAnimationCancel(android.animation.Animator a) {
                cancelled = true;
            }
            @Override public void onAnimationEnd(android.animation.Animator a) {
                if (hide && !cancelled) removeIsland();
            }
        });
        islandAnimator.start();
    }

    private void removeIsland() {
        try {
            if (island != null && wm != null) wm.removeView(island);
        } catch (Exception ignored) { }
        island = null;
        islandText = null;
        islandEq = null;
        islandAvatar = null;
        islandLp = null;
        islandAnimator = null;
        stopIfIdle();
    }

    // ---------- 기존 만화 말풍선 (4.6) ----------

    private void showClassicBubble(String text, boolean mine) {
        ui.post(() -> {
            try {
                // 매번 새로 만든다 (아이콘/꼬리 방향이 mine에 따라 달라짐)
                if (bubble != null && wm != null) {
                    try { wm.removeView(bubble); } catch (Exception ignored) { }
                    bubble = null;
                }
                bubble = new LinearLayout(this);
                bubble.setOrientation(LinearLayout.HORIZONTAL);
                bubble.setGravity(Gravity.TOP);
                bubble.setElevation(dp(6));
                bubble.setOnClickListener(v -> {
                    Intent open = new Intent(this, MainActivity.class);
                    open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    startActivity(open);
                    hideBubbleOnly();
                });

                SpeechBubbleTextView b = new SpeechBubbleTextView(this);
                b.setText(text);
                b.setTextSize(14);
                b.setMaxWidth(dp(262));
                b.setTextColor(mine ? Color.WHITE : Color.parseColor("#111827"));
                b.setBubbleStyle(!mine,
                        mine ? Color.parseColor("#1D4ED8") : Color.WHITE,
                        mine ? Color.TRANSPARENT : Color.parseColor("#D1D5DB"));

                if (!mine) {
                    // KaiVoice 아이콘 + 꼬리가 아이콘을 가리키는 말풍선
                    KaiAvatarView avatar = new KaiAvatarView(this);
                    avatar.setAnimate(true);   // 대답하는 동안 막대가 움직임
                    avatar.setElevation(dp(6));
                    LinearLayout.LayoutParams avLp =
                            new LinearLayout.LayoutParams(dp(34), dp(30));
                    avLp.setMargins(0, dp(2), dp(4), 0);
                    bubble.addView(avatar, avLp);
                    bubble.addView(b);
                } else {
                    bubble.addView(b);
                }

                WindowManager.LayoutParams lp = overlayParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT);
                if (circleBox != null && circleLp != null) {
                    // 팝업 근처(위쪽)에 말풍선 표시
                    lp.gravity = Gravity.TOP | Gravity.START;
                    int screenW = getResources().getDisplayMetrics().widthPixels;
                    lp.x = Math.max(dp(8), Math.min(circleLp.x - dp(140), screenW - dp(330)));
                    lp.y = Math.max(dp(40), circleLp.y - dp(120));
                } else {
                    lp.gravity = Gravity.TOP | (mine ? Gravity.END : Gravity.START);
                    lp.x = dp(16);
                    lp.y = dp(90);
                }
                windowManager().addView(bubble, lp);
                ui.removeCallbacks(hideBubbleRunnable);
                ui.postDelayed(hideBubbleRunnable, 9000);
            } catch (Exception ignored) { }
        });
    }

    private void hideBubbleOnly() {
        ui.post(() -> {
            try {
                if (bubble != null && wm != null) wm.removeView(bubble);
            } catch (Exception ignored) { }
            bubble = null;
            if (island != null) {
                // 다이나믹 아일랜드: 작게 줄어든 뒤 사라진다 (4.7)
                animateIslandTo(dp(ISLAND_SMALL_W), dp(ISLAND_SMALL_H), 0f, 320, true);
            }
            stopIfIdle();
        });
    }

    /** 팝업도 말풍선도 없으면 서비스 종료 */
    private void stopIfIdle() {
        ui.postDelayed(() -> {
            if (circleBox == null && bubble == null && island == null) stopSelf();
        }, 300);
    }

    @Override
    public void onDestroy() {
        ui.removeCallbacks(hideBubbleRunnable);
        try {
            if (bubble != null && wm != null) wm.removeView(bubble);
        } catch (Exception ignored) { }
        if (islandAnimator != null) islandAnimator.cancel();
        try {
            if (island != null && wm != null) wm.removeView(island);
        } catch (Exception ignored) { }
        try {
            if (circleBox != null && wm != null) wm.removeView(circleBox);
        } catch (Exception ignored) { }
        bubble = null;
        island = null;
        islandText = null;
        islandEq = null;
        islandAvatar = null;
        islandLp = null;
        islandAnimator = null;
        circleBox = null;
        circle = null;
        circleEq = null;
        statusLight = null;
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
