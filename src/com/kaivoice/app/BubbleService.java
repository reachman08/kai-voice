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
import android.view.WindowManager;
import android.widget.TextView;

/**
 * 다른 앱을 조작하는 동안 화면 위에 떠 있는 말풍선.
 * SYSTEM_ALERT_WINDOW(다른 앱 위에 표시) 권한이 없으면 아무것도 하지 않는다(앱 내 말풍선으로 폴백).
 */
public class BubbleService extends Service {

    private WindowManager wm;
    private TextView bubble;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable hideRunnable = this::hideBubble;

    public static boolean canShow(Context ctx) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx);
    }

    /** 말풍선 표시 요청. mine=true면 내 지시(파란색, 오른쪽), false면 AI 대답(흰색, 왼쪽) */
    public static void show(Context ctx, String text, boolean mine) {
        if (!canShow(ctx) || text == null || text.isEmpty()) return;
        Intent i = new Intent(ctx, BubbleService.class);
        i.putExtra("text", text);
        i.putExtra("mine", mine);
        try { ctx.startService(i); } catch (Exception ignored) { }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String text = intent.getStringExtra("text");
            boolean mine = intent.getBooleanExtra("mine", false);
            if (text != null) showBubble(text, mine);
        }
        return START_NOT_STICKY;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private void showBubble(String text, boolean mine) {
        ui.post(() -> {
            try {
                if (wm == null) wm = (WindowManager) getSystemService(WINDOW_SERVICE);
                if (bubble == null) {
                    bubble = new TextView(this);
                    bubble.setTextSize(16);
                    bubble.setPadding(dp(16), dp(12), dp(16), dp(12));
                    bubble.setMaxWidth(dp(300));
                    bubble.setOnClickListener(v -> {
                        Intent open = new Intent(this, MainActivity.class);
                        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(open);
                        hideBubble();
                    });
                    WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                            WindowManager.LayoutParams.WRAP_CONTENT,
                            WindowManager.LayoutParams.WRAP_CONTENT,
                            Build.VERSION.SDK_INT >= 26
                                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                                    : WindowManager.LayoutParams.TYPE_PHONE,
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                            PixelFormat.TRANSLUCENT);
                    lp.gravity = Gravity.TOP | (mine ? Gravity.END : Gravity.START);
                    lp.x = dp(16);
                    lp.y = dp(90);
                    wm.addView(bubble, lp);
                }
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(mine ? Color.parseColor("#2563EB") : Color.WHITE);
                bg.setCornerRadius(dp(18));
                if (!mine) bg.setStroke(dp(1), Color.parseColor("#D1D5DB"));
                bubble.setBackground(bg);
                bubble.setTextColor(mine ? Color.WHITE : Color.parseColor("#111827"));
                bubble.setText((mine ? "🗣 " : "🤖 ") + text);
                WindowManager.LayoutParams lp =
                        (WindowManager.LayoutParams) bubble.getLayoutParams();
                lp.gravity = Gravity.TOP | (mine ? Gravity.END : Gravity.START);
                wm.updateViewLayout(bubble, lp);
                ui.removeCallbacks(hideRunnable);
                ui.postDelayed(hideRunnable, 7000);
            } catch (Exception ignored) { }
        });
    }

    private void hideBubble() {
        ui.post(() -> {
            try {
                if (bubble != null && wm != null) wm.removeView(bubble);
            } catch (Exception ignored) { }
            bubble = null;
            stopSelf();
        });
    }

    @Override
    public void onDestroy() {
        try {
            if (bubble != null && wm != null) wm.removeView(bubble);
        } catch (Exception ignored) { }
        bubble = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
