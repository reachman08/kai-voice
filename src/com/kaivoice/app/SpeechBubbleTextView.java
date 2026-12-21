package com.kaivoice.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.widget.TextView;

/**
 * 꼬리 달린 만화 말풍선 (4.6, 5.0/5.1에서 더 얇고 세련되게).
 * 둥근 사각형에 작은 삼각형 꼬리가 붙어, 옆의 KaiVoice 아이콘(왼쪽)이나
 * 내 쪽(오른쪽)을 가리킨다. 오버레이 말풍선과 앱 안 채팅에서 함께 쓴다.
 */
public class SpeechBubbleTextView extends TextView {

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF arcRect = new RectF();
    private boolean tailLeft = true;
    private int fillColor = Color.WHITE;
    private int strokeColor = Color.TRANSPARENT;

    public SpeechBubbleTextView(Context ctx) {
        super(ctx);
        setBackground(null);
        strokePaint.setStyle(Paint.Style.STROKE);
    }

    /** tailLeft=true면 꼬리가 왼쪽(아이콘 쪽), false면 오른쪽을 가리킨다 */
    public void setBubbleStyle(boolean tailLeft, int fillColor, int strokeColor) {
        this.tailLeft = tailLeft;
        this.fillColor = fillColor;
        this.strokeColor = strokeColor;
        float d = getResources().getDisplayMetrics().density;
        int tail = (int) (5 * d);
        // 꼬리 쪽에 여백을 더 줘서 글자가 꼬리와 겹치지 않게
        setPadding((int) (9 * d) + (tailLeft ? tail : 0), (int) (5 * d),
                (int) (9 * d) + (tailLeft ? 0 : tail), (int) (5 * d));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float d = getResources().getDisplayMetrics().density;
        float w = getWidth();
        float h = getHeight();
        float tail = 5 * d;          // 꼬리 길이 (5.1: 더 짧고 얇게)
        float r = Math.min(11 * d, h / 2f);
        float tailY = Math.min(13 * d, h / 2f);   // 꼬리 중심 높이 (아이콘 중심쯤)
        float tailHalf = 4 * d;
        float x0 = tailLeft ? tail : 0;
        float x1 = tailLeft ? w : w - tail;

        path.reset();
        path.moveTo(x0 + r, 0);
        path.lineTo(x1 - r, 0);
        arcRect.set(x1 - 2 * r, 0, x1, 2 * r);
        path.arcTo(arcRect, -90, 90);
        if (!tailLeft) {   // 오른쪽 꼬리
            path.lineTo(x1, tailY - tailHalf);
            path.lineTo(w, tailY);
            path.lineTo(x1, tailY + tailHalf);
        }
        path.lineTo(x1, h - r);
        arcRect.set(x1 - 2 * r, h - 2 * r, x1, h);
        path.arcTo(arcRect, 0, 90);
        path.lineTo(x0 + r, h);
        arcRect.set(x0, h - 2 * r, x0 + 2 * r, h);
        path.arcTo(arcRect, 90, 90);
        if (tailLeft) {    // 왼쪽 꼬리 (아이콘을 가리킴)
            path.lineTo(x0, tailY + tailHalf);
            path.lineTo(0, tailY);
            path.lineTo(x0, tailY - tailHalf);
        }
        path.lineTo(x0, r);
        arcRect.set(x0, 0, x0 + 2 * r, 2 * r);
        path.arcTo(arcRect, 180, 90);
        path.close();

        fillPaint.setColor(fillColor);
        canvas.drawPath(path, fillPaint);
        if (strokeColor != Color.TRANSPARENT) {
            strokePaint.setColor(strokeColor);
            strokePaint.setStrokeWidth(Math.max(0.5f, d * 0.4f));  // 헤어라인 테두리 (5.1)
            canvas.drawPath(path, strokePaint);
        }
        super.onDraw(canvas);
    }
}
