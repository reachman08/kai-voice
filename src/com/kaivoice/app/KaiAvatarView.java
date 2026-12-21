package com.kaivoice.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * KaiVoice 아이콘 아바타 (4.6).
 * 앱 아이콘과 같은 디자인: 네이비->인디고->블루 그라데이션 동그라미 안에
 * 흰 이퀄라이저 막대. 말풍선 옆에 만화처럼 붙는다.
 * animate=true면 대답하는 동안 막대가 부드럽게 오르락내리락한다.
 */
public class KaiAvatarView extends View {

    private static final float[] SHAPE = {0.45f, 0.75f, 1.0f, 0.75f, 0.45f};

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private boolean animate = false;
    private boolean animating = false;

    public KaiAvatarView(Context ctx) {
        super(ctx);
    }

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
        float r = Math.min(w, h) / 2f;
        float cx = w / 2f;
        float cy = h / 2f;

        // 그라데이션 동그라미
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0, 0, w, h,
                new int[]{Color.parseColor("#0A0F2E"),
                        Color.parseColor("#312E81"),
                        Color.parseColor("#2563EB")},
                null, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, r, paint);
        paint.setShader(null);

        // 은은한 링
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, r * 0.035f));
        paint.setColor(Color.argb(90, 255, 255, 255));
        canvas.drawCircle(cx, cy, r * 0.86f, paint);
        paint.setStyle(Paint.Style.FILL);

        // 흰 이퀄라이저 막대 5개
        float t = SystemClock.uptimeMillis() / 1000f;
        float areaW = r * 1.15f;
        float areaH = r * 1.05f;
        float slot = areaW / SHAPE.length;
        float barW = slot * 0.52f;
        paint.setColor(Color.WHITE);
        for (int i = 0; i < SHAPE.length; i++) {
            float ratio = SHAPE[i];
            if (animate) {
                float wave = 0.5f + 0.5f * (float) Math.sin(t * 6.5f - i * 0.9f);
                ratio = 0.30f + 0.70f * SHAPE[i] * (0.35f + 0.65f * wave);
            }
            float barH = Math.max(barW, ratio * areaH);
            float barCx = cx - areaW / 2f + slot * i + slot / 2f;
            rect.set(barCx - barW / 2f, cy - barH / 2f,
                    barCx + barW / 2f, cy + barH / 2f);
            canvas.drawRoundRect(rect, barW / 2f, barW / 2f, paint);
        }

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
