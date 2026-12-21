package com.kaivoice.app;

/**
 * 7.8: 오버레이 커서 이동 계산 (순수 Java, 단위 테스트 가능).
 * 고정 좌표를 바로 누르는 대신, 커서가 현재 위치에서 목표(영상 등)
 * 중심까지 부드럽게 움직인 뒤 클릭한다.
 */
final class CursorMath {
    private CursorMath() { }

    /** 거리에 비례한 이동 시간(ms). 너무 빠르면 안 보이고, 느리면 답답하다. */
    static long durationMs(double distancePx, float density) {
        double dp = density > 0 ? distancePx / density : distancePx;
        long ms = Math.round(240 + dp * 0.9);
        if (ms < 260) ms = 260;
        if (ms > 700) ms = 700;
        return ms;
    }

    /** ease-in-out: 처음과 끝이 부드럽다. */
    static float ease(float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        return t * t * (3f - 2f * t);
    }

    /**
     * 2차 베지어 곡선 위의 점. 제어점은 시작-목표 직선에서 살짝
     * 벗어나, 사람이 마우스를 움직이는 것처럼 자연스럽게 휜다.
     * 반환: {x, y}
     */
    static float[] bezier(float sx, float sy, float cx, float cy,
                          float ex, float ey, float t) {
        float u = 1f - t;
        float x = u * u * sx + 2f * u * t * cx + t * t * ex;
        float y = u * u * sy + 2f * u * t * cy + t * t * ey;
        return new float[]{x, y};
    }

    /** 제어점: 중점에서 진행 방향의 수직으로 거리 12%만큼 비킨다 (최대 90px). */
    static float[] controlPoint(float sx, float sy, float ex, float ey) {
        float mx = (sx + ex) / 2f;
        float my = (sy + ey) / 2f;
        float dx = ex - sx;
        float dy = ey - sy;
        double dist = Math.hypot(dx, dy);
        if (dist < 1) return new float[]{mx, my};
        double offset = Math.min(dist * 0.12, 90.0);
        // 수직 단위벡터 (-dy, dx)/dist. 항상 같은 쪽으로 휘게 부호 고정.
        float cx = (float) (mx + (-dy / dist) * offset);
        float cy = (float) (my + (dx / dist) * offset);
        return new float[]{cx, cy};
    }
}
