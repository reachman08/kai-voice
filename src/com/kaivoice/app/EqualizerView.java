package com.kaivoice.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/**
 * 세그먼트 이퀄라이저 (5.0).
 *
 * 사용자가 고른 디자인: 작은 블록이 쌓인 막대들이 기준선에서 위로 솟고,
 * 아래쪽 파랑 -> 위쪽 보라 그라데이션, 기준선 아래에 은은한 반사.
 * - OFF(꺼짐, 5.3): 빨간 막대가 낮게 멈춰 있음 (팝업을 눌러 끈 상태)
 * - IDLE(켜짐·대기): 초록 막대가 낮고 잔잔함, 애니메이션 없음
 * - LISTENING(듣는 중): 초록 막대가 실제 목소리 크기(onRmsChanged)에 반응
 * - SPEAKING(대답 중): 부드러운 파도
 * - THINKING(실행 중): 차례로 튀는 펄스
 */
public class EqualizerView extends View {

    public static final int IDLE = 0;
    public static final int LISTENING = 1;
    public static final int SPEAKING = 2;
    public static final int THINKING = 3;
    public static final int OFF = 4;   // 5.3: 꺼짐 (빨간색)
    public static final int ERROR = 5; // 5.5: 에러 (빨간색, 라이트)
    public static final int WARN = 6;  // 5.5: 이상/알릴 것 (주황색)

    private static final int BARS = 15;
    // 막대별 최대 높이 비율 — 참고 이미지처럼 들쭉날쭉한 스펙트럼 모양
    private static final float[] SHAPE = {
            0.28f, 0.48f, 0.72f, 1.00f, 0.58f, 0.40f, 0.84f, 0.62f,
            0.36f, 0.78f, 0.95f, 0.52f, 0.68f, 0.44f, 0.30f};
    private static final float[] PHASE = {
            0.0f, 1.1f, 2.3f, 3.4f, 4.6f, 5.7f, 0.8f, 1.9f,
            3.1f, 4.2f, 5.3f, 0.5f, 1.6f, 2.8f, 3.9f};
    // 아래(파랑) -> 위(보라) 색 단계
    private static final int[] RAMP = {
            Color.parseColor("#1D4ED8"), Color.parseColor("#2563EB"),
            Color.parseColor("#3B82F6"), Color.parseColor("#60A5FA"),
            Color.parseColor("#93C5FD"), Color.parseColor("#A5B4FC"),
            Color.parseColor("#818CF8"), Color.parseColor("#A855F7"),
            Color.parseColor("#C026D3")};
    // 5.3: 켜짐(듣는 중/대기)은 초록, 꺼짐은 빨강으로 한눈에 구분
    private static final int[] GREEN_RAMP = {
            Color.parseColor("#065F46"), Color.parseColor("#059669"),
            Color.parseColor("#10B981"), Color.parseColor("#34D399"),
            Color.parseColor("#6EE7B7"), Color.parseColor("#A7F3D0")};
    private static final int[] ORANGE_RAMP = {
            Color.parseColor("#7C2D12"), Color.parseColor("#C2410C"),
            Color.parseColor("#EA580C"), Color.parseColor("#F97316"),
            Color.parseColor("#FB923C"), Color.parseColor("#FDBA74")};
    private static final int[] BLUE_RAMP = {
            Color.parseColor("#1E3A8A"), Color.parseColor("#1D4ED8"),
            Color.parseColor("#2563EB"), Color.parseColor("#3B82F6"),
            Color.parseColor("#60A5FA"), Color.parseColor("#93C5FD")};
    private static final int[] RED_RAMP = {
            Color.parseColor("#7F1D1D"), Color.parseColor("#B91C1C"),
            Color.parseColor("#DC2626"), Color.parseColor("#EF4444"),
            Color.parseColor("#F87171"), Color.parseColor("#FCA5A5")};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float[] heights = new float[BARS];
    private volatile int state = IDLE;
    private volatile float level = 0f;
    private boolean animating = false;

    public EqualizerView(Context ctx) {
        super(ctx);
        for (int i = 0; i < BARS; i++) heights[i] = idleHeight(i);
    }

    /** 5.0부터 막대 색은 파랑->보라 그라데이션 고정. 호환용으로만 남긴다. */
    public void setBarColors(int[] colors) { invalidate(); }

    public void setState(int newState) {
        state = newState;
        if (newState == IDLE || newState == OFF || newState == ERROR || newState == WARN) level = 0f;
        ensureAnimation();
        invalidate();
    }

    public int getState() { return state; }

    /** 목소리 크기 0~1 (듣는 중에만 의미 있음) */
    public void setLevel(float v) {
        level = Math.max(0f, Math.min(1f, v));
        if (state == LISTENING) ensureAnimation();
    }

    private float idleHeight(int i) { return 0.14f + 0.20f * SHAPE[i]; }

    private void ensureAnimation() {
        if (!animating && state != IDLE && state != OFF && state != ERROR && state != WARN) {
            animating = true;
            postInvalidateOnAnimation();
        }
    }

    private int rampColor(float frac) {
        int[] ramp = (state == OFF || state == ERROR) ? RED_RAMP
                : state == WARN ? ORANGE_RAMP
                : state == THINKING ? BLUE_RAMP
                : (state == LISTENING || state == IDLE) ? GREEN_RAMP : RAMP;
        int idx = Math.round(Math.max(0f, Math.min(1f, frac)) * (ramp.length - 1));
        return ramp[idx];
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float t = SystemClock.uptimeMillis() / 1000f;
        boolean moving = false;

        // 기준선: 위 74%가 막대, 아래 26%가 반사
        float baseline = h * 0.74f;
        float maxBarH = baseline - h * 0.04f;
        float reflectH = h - baseline;

        // 세그먼트 크기: 뷰 높이에 맞춰 블록이 쌓인 느낌 유지
        float segH = Math.max(2f, h * 0.045f);
        float segGap = Math.max(1f, segH * 0.38f);
        float step = segH + segGap;

        float slot = w / BARS;
        float barW = Math.min(slot * 0.58f, segH * 1.5f);

        for (int i = 0; i < BARS; i++) {
            float target;
            switch (state) {
                case LISTENING: {
                    float ripple = 0.08f + 0.08f * (float) Math.sin(t * 9f + PHASE[i]);
                    target = 0.12f + SHAPE[i] * (level * 0.84f + ripple * (0.3f + level));
                    break;
                }
                case SPEAKING: {
                    float wave = 0.5f + 0.5f * (float) Math.sin(t * 6.5f - i * 0.55f);
                    target = 0.16f + SHAPE[i] * (0.28f + 0.58f * wave);
                    break;
                }
                case THINKING: {
                    float pulse = (float) Math.max(0, Math.sin(t * 4.2f - i * 0.5f));
                    target = 0.14f + SHAPE[i] * 0.66f * pulse * pulse;
                    break;
                }
                case OFF:
                case ERROR:
                case WARN:
                    target = 0.10f + 0.08f * SHAPE[i];   // 꺼짐/에러/경고: 낮게 멈춤
                    break;
                default:
                    target = idleHeight(i);
            }
            target = Math.max(0.08f, Math.min(1f, target));
            float diff = target - heights[i];
            heights[i] += diff * 0.35f;
            if (Math.abs(diff) > 0.004f) moving = true;

            float cx = slot * i + slot / 2f;
            float barH = heights[i] * maxBarH;
            int segs = Math.max(1, Math.round(barH / step));
            int baseAlpha = state == IDLE ? 200 : (state == OFF || state == ERROR || state == WARN) ? 235 : 255;

            // 막대: 기준선에서 위로 블록 쌓기
            for (int s = 0; s < segs; s++) {
                float segTop = baseline - (s + 1) * step + segGap;
                float frac = (s * step) / Math.max(1f, maxBarH);
                paint.setColor(rampColor(frac));
                paint.setAlpha(baseAlpha);
                rect.set(cx - barW / 2f, segTop, cx + barW / 2f, segTop + segH);
                canvas.drawRoundRect(rect, segH * 0.28f, segH * 0.28f, paint);
            }
            // 반사: 기준선 아래로 거울처럼, 아래로 갈수록 옅어짐
            int rSegs = Math.min(segs, Math.max(1, Math.round(reflectH / step)));
            for (int s = 0; s < rSegs; s++) {
                float segTop = baseline + s * step + segGap * 0.6f;
                if (segTop + segH > h) break;
                float fade = 1f - (float) s / Math.max(1, rSegs);
                paint.setColor(rampColor((s * step) / Math.max(1f, maxBarH)));
                paint.setAlpha(Math.round(baseAlpha * 0.34f * fade));
                rect.set(cx - barW / 2f, segTop, cx + barW / 2f, segTop + segH);
                canvas.drawRoundRect(rect, segH * 0.28f, segH * 0.28f, paint);
            }
        }

        if ((state != IDLE && state != OFF && state != ERROR && state != WARN) || moving) {
            animating = true;
            postInvalidateOnAnimation();
        } else {
            animating = false;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        animating = false;
        super.onDetachedFromWindow();
    }
}
