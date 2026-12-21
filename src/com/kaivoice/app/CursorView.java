package com.kaivoice.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/**
 * 7.8: 화면 위를 움직이는 커서 (마우스 화살표 + 클릭 파동).
 * 화살표 끝(tip)이 실제 클릭 좌표에 닿도록 그린다.
 * tip 오프셋은 PilotAccessibilityService가 창 위치 계산에 쓴다.
 */
public class CursorView extends View {
    /** 화살표 끝이 뷰 왼쪽 위에서 떨어진 거리(dp) */
    static final float TIP_DP = 10f;
    private final float density;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float pulse = -1f;   // -1: 없음, 0..1: 클릭 파동 진행

    public CursorView(Context ctx) {
        super(ctx);
        density = getResources().getDisplayMetrics().density;
        setLayerType(LAYER_TYPE_SOFTWARE, null);   // 그림자용
        fill.setColor(Color.WHITE);
        fill.setStyle(Paint.Style.FILL);
        fill.setShadowLayer(dp(3), dp(1), dp(2), Color.argb(140, 0, 0, 0));
        stroke.setColor(Color.parseColor("#1D4ED8"));
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(dp(1.6f));
        stroke.setStrokeJoin(Paint.Join.ROUND);
        ring.setStyle(Paint.Style.STROKE);
        ring.setColor(Color.parseColor("#3B82F6"));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    private float dp(float v) { return v * density; }

    void setPulse(float p) {
        pulse = p;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float tip = dp(TIP_DP);
        // 클릭 파동: tip 중심에서 퍼지는 원
        if (pulse >= 0f && pulse <= 1f) {
            ring.setStrokeWidth(dp(2.5f) * (1f - pulse * 0.6f));
            ring.setAlpha((int) (220 * (1f - pulse)));
            canvas.drawCircle(tip, tip, dp(6) + dp(20) * pulse, ring);
        }
        // 마우스 화살표: tip에서 시작해 오른쪽 아래로
        Path arrow = new Path();
        arrow.moveTo(tip, tip);
        arrow.lineTo(tip, tip + dp(26));
        arrow.lineTo(tip + dp(7), tip + dp(20));
        arrow.lineTo(tip + dp(11), tip + dp(29));
        arrow.lineTo(tip + dp(15), tip + dp(27));
        arrow.lineTo(tip + dp(11), tip + dp(18));
        arrow.lineTo(tip + dp(19), tip + dp(18));
        arrow.close();
        canvas.drawPath(arrow, fill);
        canvas.drawPath(arrow, stroke);
    }
}
