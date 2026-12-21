package com.kaivoice.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/**
 * 이퀄라이저 막대 애니메이션 (4.6).
 *
 * 다섯 개의 둥근 막대가 상태에 따라 움직인다.
 * - IDLE(대기): 낮고 잔잔한 막대, 애니메이션 없음 (조용히 대기)
 * - LISTENING(듣는 중): 실제 목소리 크기(onRmsChanged)에 반응해 오르락내리락
 * - SPEAKING(대답 중): 부드러운 파도처럼 움직임
 * - THINKING(실행 중): 막대가 차례로 통통 튀는 펄스
 *
 * 팝업 동그라미 안(흰 막대)과 메인 화면(그라데이션 막대)에서 함께 쓴다.
 */
public class EqualizerView extends View {

    public static final int IDLE = 0;
    public static final int LISTENING = 1;
    public static final int SPEAKING = 2;
    public static final int THINKING = 3;

    private static final int BARS = 5;
    // 막대별 최대 높이 비율 (가운데가 가장 큼) — 아이콘과 같은 음파 모양
    private static final float[] SHAPE = {0.45f, 0.75f, 1.0f, 0.75f, 0.45f};
    // 막대별 반응 속도 차이 (자연스러운 움직임용)
    private static final float[] PHASE = {0.0f, 1.3f, 2.6f, 3.9f, 5.2f};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float[] heights = new float[BARS];   // 현재 높이 비율 0~1
    private int[] colors;                              // 막대별 색 (null이면 흰색)
    private volatile int state = IDLE;
    private volatile float level = 0f;                 // 목소리 크기 0~1
    private boolean animating = false;

    public EqualizerView(Context ctx) {
        super(ctx);
        for (int i = 0; i < BARS; i++) heights[i] = idleHeight(i);
    }

    /** 막대 색을 그라데이션으로 (메인 화면용). null이면 흰색 (팝업용) */
    public void setBarColors(int[] colors) {
        this.colors = colors;
        invalidate();
    }

    public void setState(int newState) {
        state = newState;
        if (newState == IDLE) level = 0f;
        ensureAnimation();
        invalidate();
    }

    public int getState() { return state; }

    /** 목소리 크기 0~1 (듣는 중에만 의미 있음) */
    public void setLevel(float v) {
        level = Math.max(0f, Math.min(1f, v));
        if (state == LISTENING) ensureAnimation();
    }

    private float idleHeight(int i) { return 0.16f + 0.14f * SHAPE[i]; }

    private void ensureAnimation() {
        if (!animating && state != IDLE) {
            animating = true;
            postInvalidateOnAnimation();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        long now = SystemClock.uptimeMillis();
        float t = now / 1000f;
        boolean moving = false;

        for (int i = 0; i < BARS; i++) {
            float target;
            switch (state) {
                case LISTENING: {
                    // 실제 음량 + 막대마다 다른 잔물결
                    float ripple = 0.10f + 0.10f * (float) Math.sin(t * 9f + PHASE[i]);
                    target = 0.14f + SHAPE[i] * (level * 0.82f + ripple * (0.3f + level));
                    break;
                }
                case SPEAKING: {
                    // 대답 중: 부드러운 파도
                    float wave = 0.5f + 0.5f * (float) Math.sin(t * 6.5f - i * 0.9f);
                    target = 0.18f + SHAPE[i] * (0.25f + 0.55f * wave);
                    break;
                }
                case THINKING: {
                    // 실행 중: 차례로 튀는 펄스
                    float pulse = (float) Math.max(0,
                            Math.sin(t * 4.2f - i * 0.85f));
                    target = 0.16f + SHAPE[i] * 0.62f * pulse * pulse;
                    break;
                }
                default:
                    target = idleHeight(i);
            }
            target = Math.max(0.10f, Math.min(1f, target));
            // 부드럽게 따라가기 (급격히 튀지 않게)
            float diff = target - heights[i];
            heights[i] += diff * 0.35f;
            if (Math.abs(diff) > 0.004f) moving = true;

            float slot = w / BARS;
            float barW = slot * 0.52f;
            float cx = slot * i + slot / 2f;
            float barH = Math.max(barW, heights[i] * h);
            float top = (h - barH) / 2f;
            paint.setColor(colors != null ? colors[i % colors.length] : Color.WHITE);
            // 대기 중에는 살짝 투명하게 (잔잔한 느낌)
            paint.setAlpha(state == IDLE ? 170 : 255);
            rect.set(cx - barW / 2f, top, cx + barW / 2f, top + barH);
            canvas.drawRoundRect(rect, barW / 2f, barW / 2f, paint);
        }

        if (state != IDLE || moving) {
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
