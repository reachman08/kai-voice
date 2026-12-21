package com.kaivoice.app;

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
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 다른 앱 위에 뜨는 작은 동그라미 팝업 + 말풍선 (4.2, 디자인 4.6).
 *
 * - 동그라미: 영상 속 작은 원형 버튼처럼 다른 앱 위에 항상 떠 있다.
 *   탭하면 KaiVoice가 열리며 듣기 시작, 드래그로 이동, 길게 누르면 숨김.
 *   안에는 이퀄라이저 막대가 있어, 음성 지시 중에는 목소리 크기에 반응해
 *   오르락내리락하고, 대기 중에는 잔잔하게 멈춰 있다 (4.6).
 * - ✕ 종료 버튼 (4.5): 동그라미 오른쪽 위에 붙어 있고, 누르면 듣기를 멈추고
 *   팝업이 사라진다. 드래그하면 동그라미와 함께 이동한다.
 * - 말풍선: KaiVoice의 대답을 음성이 아니라 만화 말풍선으로 보여준다 (4.6).
 *   AI 대답은 왼쪽에 KaiVoice 아이콘이 붙고 꼬리가 아이콘을 가리키며,
 *   대답하는 동안 아이콘 막대가 움직인다. 내 지시는 파란색에 오른쪽 꼬리.
 *
 * SYSTEM_ALERT_WINDOW(다른 앱 위에 표시) 권한이 없으면 아무것도 하지 않는다
 * (앱 내 말풍선으로 폴백). 권한 안내는 MainActivity 설정 카드에서 한다.
 */
public class BubbleService extends Service {

    private static final String ACTION_BUBBLE = "bubble";
    private static final String ACTION_SHOW_CIRCLE = "show_circle";
    private static final String ACTION_HIDE_CIRCLE = "hide_circle";

    private WindowManager wm;
    private LinearLayout bubble;   // 아이콘 + 꼬리 말풍선 (4.6)
    private FrameLayout circleBox;   // 동그라미 + ✕ 버튼을 함께 담는 상자
    private FrameLayout circle;
    private EqualizerView circleEq;  // 동그라미 안 이퀄라이저 (4.6)
    private static volatile BubbleService instance;
    private static volatile int eqState = EqualizerView.IDLE;
    private static volatile float eqLevel = 0f;
    private WindowManager.LayoutParams circleLp;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable hideBubbleRunnable = this::hideBubbleOnly;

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

    /** 작은 동그라미 팝업 표시 (다른 앱 위에 항상) */
    public static void showCircle(Context ctx) {
        if (!canShow(ctx)) return;
        Intent i = new Intent(ctx, BubbleService.class);
        i.setAction(ACTION_SHOW_CIRCLE);
        try { ctx.startService(i); } catch (Exception ignored) { }
    }

    /** 동그라미 숨김 (앱 화면에 들어왔거나 설정에서 껐을 때) */
    public static void hideCircle(Context ctx) {
        Intent i = new Intent(ctx, BubbleService.class);
        i.setAction(ACTION_HIDE_CIRCLE);
        try { ctx.startService(i); } catch (Exception ignored) { }
    }

    /**
     * 이퀄라이저 상태/음량 전달 (4.6). MainActivity가 듣기/대답/실행 상태와
     * 실제 목소리 크기(onRmsChanged)를 알려주면 동그라미 막대가 움직인다.
     * 서비스가 아직 없어도 마지막 상태를 기억해 동그라미가 뜰 때 적용한다.
     */
    public static void updateEqualizer(int state, float level) {
        eqState = state;
        eqLevel = level;
        BubbleService b = instance;
        if (b != null && b.circleEq != null) {
            b.ui.post(() -> {
                if (b.circleEq == null) return;
                if (b.circleEq.getState() != state) b.circleEq.setState(state);
                b.circleEq.setLevel(level);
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
        return new WindowManager.LayoutParams(
                w, h,
                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
    }

    // ---------- 작은 동그라미 팝업 ----------

    private void showCircleView() {
        ui.post(() -> {
            try {
                if (circleBox != null) return;   // 이미 떠 있음

                // 동그라미(60dp) + 오른쪽 위 ✕ 버튼(28dp)을 담는 76dp 상자.
                // ✕는 실수로 눌리지 않게 동그라미와 살짝 겹쳐 바깥쪽에 둔다.
                // 동그라미는 네이비->인디고->블루 대각 그라데이션에
                // 흰 이퀄라이저 막대 (4.6, 앱 아이콘과 같은 디자인).
                circleBox = new FrameLayout(this);
                circle = new FrameLayout(this);
                GradientDrawable bg = new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        new int[]{Color.parseColor("#0A0F2E"),
                                Color.parseColor("#312E81"),
                                Color.parseColor("#2563EB")});
                bg.setShape(GradientDrawable.OVAL);
                bg.setStroke(Math.max(1, dp(1)), Color.argb(140, 255, 255, 255));
                circle.setBackground(bg);
                circle.setElevation(dp(8));
                circle.setContentDescription("KaiVoice");
                circleEq = new EqualizerView(this);
                circleEq.setState(eqState);
                circleEq.setLevel(eqLevel);
                FrameLayout.LayoutParams eqParams =
                        new FrameLayout.LayoutParams(dp(34), dp(30));
                eqParams.gravity = Gravity.CENTER;
                circle.addView(circleEq, eqParams);
                FrameLayout.LayoutParams circleParams =
                        new FrameLayout.LayoutParams(dp(60), dp(60));
                circleParams.gravity = Gravity.BOTTOM | Gravity.START;
                circleBox.addView(circle, circleParams);

                TextView closeBtn = new TextView(this);
                closeBtn.setText("✕");
                closeBtn.setTextSize(13);
                closeBtn.setGravity(Gravity.CENTER);
                closeBtn.setTextColor(Color.WHITE);
                GradientDrawable closeBg = new GradientDrawable();
                closeBg.setShape(GradientDrawable.OVAL);
                closeBg.setColor(Color.parseColor("#E11D48"));
                closeBg.setStroke(Math.max(1, dp(1)), Color.WHITE);
                closeBtn.setBackground(closeBg);
                closeBtn.setElevation(dp(8));
                closeBtn.setContentDescription("KaiVoice 종료");
                FrameLayout.LayoutParams closeParams =
                        new FrameLayout.LayoutParams(dp(28), dp(28));
                closeParams.gravity = Gravity.TOP | Gravity.END;
                circleBox.addView(closeBtn, closeParams);
                closeBtn.setOnClickListener(v -> {
                    // 듣기 중지 + 실행 중단 + 팝업 숨김 (소리 없이)
                    getSharedPreferences("kaivoice", MODE_PRIVATE).edit()
                            .putBoolean("circle_dismissed", true).apply();
                    MainActivity.stopFromPopup();
                    hideCircleView();
                    hideBubbleOnly();
                    Toast.makeText(BubbleService.this,
                            "KaiVoice 듣기를 멈췄어요. 다시 쓰려면 KaiVoice 앱을 여세요.",
                            Toast.LENGTH_SHORT).show();
                    stopIfIdle();
                });

                circleLp = overlayParams(dp(76), dp(76));
                circleLp.gravity = Gravity.TOP | Gravity.START;
                // 마지막 위치 기억 (없으면 오른쪽 중간쯤)
                android.content.SharedPreferences prefs =
                        getSharedPreferences("kaivoice", MODE_PRIVATE);
                int screenW = getResources().getDisplayMetrics().widthPixels;
                int screenH = getResources().getDisplayMetrics().heightPixels;
                circleLp.x = prefs.getInt("circle_x", screenW - dp(92));
                circleLp.y = prefs.getInt("circle_y", screenH / 3);

                // 드래그/탭/길게 누르기는 동그라미에서 받는다 (✕와 함께 이동)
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
                                    // 길게 누르면 숨김
                                    Toast.makeText(BubbleService.this,
                                            "동그라미를 숨겼어요. KaiVoice 앱을 열면 다시 나와요.",
                                            Toast.LENGTH_SHORT).show();
                                    hideCircleView();
                                    stopIfIdle();
                                } else {
                                    // 탭: KaiVoice 열기 (열리면 자동으로 듣기 시작)
                                    Intent open = new Intent(BubbleService.this, MainActivity.class);
                                    open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                            | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                                    open.putExtra("listen", true);
                                    startActivity(open);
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
            circleLp = null;
        });
    }

    // ---------- 말풍선 ----------

    private void showBubble(String text, boolean mine) {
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
                b.setTextSize(16);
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
                            new LinearLayout.LayoutParams(dp(42), dp(42));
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
                    // 동그라미 근처(위쪽)에 말풍선 표시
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
            stopIfIdle();
        });
    }

    /** 동그라미도 말풍선도 없으면 서비스 종료 */
    private void stopIfIdle() {
        ui.postDelayed(() -> {
            if (circleBox == null && bubble == null) stopSelf();
        }, 300);
    }

    @Override
    public void onDestroy() {
        ui.removeCallbacks(hideBubbleRunnable);
        try {
            if (bubble != null && wm != null) wm.removeView(bubble);
        } catch (Exception ignored) { }
        try {
            if (circleBox != null && wm != null) wm.removeView(circleBox);
        } catch (Exception ignored) { }
        bubble = null;
        circleBox = null;
        circle = null;
        circleEq = null;
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
