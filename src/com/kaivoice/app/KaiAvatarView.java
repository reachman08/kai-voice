package com.kaivoice.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * KaiVoice 아이콘 아바타 (5.0, 5.1 아이보리 블러).
 * 살짝 직사각형(가로가 조금 더 긴 둥근 사각형) 아이보리 유리 질감 안에
 * 블록 세그먼트 이퀄라이저(파랑->보라)와 은은한 반사.
 * 말풍선 옆에 만화처럼 붙고, animate=true면 막대가 움직인다.
 */
public class KaiAvatarView extends View {

    private static final float[] SHAPE = {
            0.35f, 0.62f, 0.95f, 0.55f, 0.80f, 0.48f, 0.70f, 0.40f, 0.58f};
    private static final int[] RAMP = {
            Color.parseColor("#1D4ED8"), Color.parseColor("#3B82F6"),
            Color.parseColor("#93C5FD"), Color.parseColor("#818CF8"),
            Color.parseColor("#A855F7"), Color.parseColor("#C026D3")};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private boolean animate = false;
    private boolean animating = false;

    public KaiAvatarView(Context ctx) { super(ctx); }

    public void setAnimate(boolean animate) {
        this.animate = animate;
        if (animate && !animating) {
            animating = true;
            postInvalidateOnAnimation();
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        // 살짝 직사각형: 가로 전체, 세로는 84%
        float boxH = h * 0.84f;
        float top = (h - boxH) / 2f;
        float radius = boxH * 0.30f;
        rect.set(0.5f, top, w - 0.5f, top + boxH);

        // 아이보리 블러 배경 (5.1): 따뜻한 아이보리 반투명 그라데이션
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0, top, w, top + boxH,
                new int[]{Color.argb(232, 255, 255, 240),
                        Color.argb(218, 250, 243, 224),
                        Color.argb(228, 245, 238, 220)},
                null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(rect, radius, radius, paint);

        // 블러 글로우: 파랑/보라 빛 번짐 (진짜 블러 대신 방사 그라데이션)
        canvas.save();
        android.graphics.Path clip = new android.graphics.Path();
        clip.addRoundRect(rect, radius, radius, android.graphics.Path.Direction.CW);
        canvas.clipPath(clip);
        paint.setShader(new RadialGradient(w * 0.22f, top + boxH * 0.25f, w * 0.55f,
                Color.argb(56, 147, 197, 253), Color.TRANSPARENT,
                Shader.TileMode.CLAMP));
        canvas.drawRect(rect, paint);
        paint.setShader(new RadialGradient(w * 0.85f, top + boxH * 0.8f, w * 0.55f,
                Color.argb(48, 196, 181, 253), Color.TRANSPARENT,
                Shader.TileMode.CLAMP));
        canvas.drawRect(rect, paint);
        // 위쪽 유리 하이라이트
        paint.setShader(new LinearGradient(0, top, 0, top + boxH * 0.55f,
                Color.argb(90, 255, 255, 255), Color.TRANSPARENT,
                Shader.TileMode.CLAMP));
        canvas.drawRect(rect, paint);
        paint.setShader(null);
        canvas.restore();

        // 유리 테두리
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, w * 0.022f));
        paint.setColor(Color.argb(120, 180, 165, 140));
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setStyle(Paint.Style.FILL);

        // 세그먼트 이퀄라이저 + 반사
        float t = SystemClock.uptimeMillis() / 1000f;
        float areaW = w * 0.78f;
        float baseline = top + boxH * 0.72f;
        float maxBarH = boxH * 0.52f;
        float segH = Math.max(1.6f, boxH * 0.055f);
        float step = segH * 1.38f;
        float slot = areaW / SHAPE.length;
        float barW = Math.min(slot * 0.58f, segH * 1.5f);
        for (int i = 0; i < SHAPE.length; i++) {
            float ratio = SHAPE[i];
            if (animate) {
                float wave = 0.5f + 0.5f * (float) Math.sin(t * 6.5f - i * 0.7f);
                ratio = 0.25f + 0.75f * SHAPE[i] * (0.35f + 0.65f * wave);
            }
            float cx = (w - areaW) / 2f + slot * i + slot / 2f;
            int segs = Math.max(1, Math.round(ratio * maxBarH / step));
            for (int s = 0; s < segs; s++) {
                float segTop = baseline - (s + 1) * step + segH * 0.38f;
                int idx = Math.round(Math.min(1f, s * step / maxBarH) * (RAMP.length - 1));
                paint.setColor(RAMP[idx]);
                paint.setAlpha(255);
                rect.set(cx - barW / 2f, segTop, cx + barW / 2f, segTop + segH);
                canvas.drawRoundRect(rect, segH * 0.28f, segH * 0.28f, paint);
            }
            int rSegs = Math.min(segs, 3);
            for (int s = 0; s < rSegs; s++) {
                float segTop = baseline + s * step + segH * 0.3f;
                paint.setColor(RAMP[Math.min(RAMP.length - 1, s)]);
                paint.setAlpha(Math.round(80f * (1f - s / 3f)));
                rect.set(cx - barW / 2f, segTop, cx + barW / 2f, segTop + segH);
                canvas.drawRoundRect(rect, segH * 0.28f, segH * 0.28f, paint);
            }
        }
        paint.setAlpha(255);

        if (animate) {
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
