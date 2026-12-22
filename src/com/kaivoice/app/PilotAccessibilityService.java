package com.kaivoice.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 화면을 세세하게 읽고 터치/제스처/입력/시스템 동작을 대신 실행하는 서비스 */
public class PilotAccessibilityService extends AccessibilityService {

    public static volatile PilotAccessibilityService instance;
    private final List<AccessibilityNodeInfo> lastNodes = new ArrayList<>();
    private static final int MAX_NODES = 150;

    // 7.8: 오버레이 커서. 고정 좌표를 바로 누르지 않고, 커서가 현재
    // 위치에서 목표(영상 카드 중심 등)까지 움직인 뒤 클릭한다.
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private CursorView cursorView;
    private WindowManager.LayoutParams cursorLp;
    private android.animation.ValueAnimator cursorAnimator;
    private volatile float cursorX = -1f;   // 화살표 끝(tip) 좌표
    private volatile float cursorY = -1f;
    // 8.2: 우리가 보낸 탭/클릭이 "사용자 손터치"로 오인돼 유튜브
    // 일시정지 유지를 풀지 않게, 자체 제스처 직후 이벤트를 무시한다.
    private volatile long ownGestureUntil = 0;
    private final Runnable hideCursorRunnable = () -> {
        if (cursorView != null) {
            cursorView.animate().alpha(0f).setDuration(250)
                    .withEndAction(() -> {
                        if (cursorView != null) cursorView.setVisibility(View.GONE);
                    }).start();
        }
    };

    @Override protected void onServiceConnected() {
        instance = this;
        DiagLog.init(this);
        DiagLog.log("a11y", "접근성 서비스 연결됨");
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        // 6.8: 사용자가 손으로 유튜브를 누르면 일시정지 유지를 푼다.
        // 에이전트 실행 중 클릭은 MainActivity 쪽에서 걸러진다.
        try {
            if (event != null
                    && event.getEventType() == AccessibilityEvent.TYPE_VIEW_CLICKED
                    && "com.google.android.youtube".equals(
                            String.valueOf(event.getPackageName()))
                    && System.currentTimeMillis() > ownGestureUntil
                    && MainActivity.instance != null) {
                MainActivity.instance.onYouTubeManualTouch();
            }
        } catch (Exception ignored) { }
    }
    @Override public void onInterrupt() { }
    @Override public boolean onUnbind(android.content.Intent intent) {
        DiagLog.log("a11y", "접근성 서비스 해제됨");
        mainHandler.post(this::removeCursor);
        instance = null;
        return super.onUnbind(intent);
    }

    // ---------- 7.8 오버레이 커서 ----------

    private float cursorDensity() {
        return getResources().getDisplayMetrics().density;
    }

    /** 커서 창을 만들고 현재 위치(팝업 위치 또는 마지막 위치)에 띄운다. 메인 스레드 전용. */
    private boolean ensureCursor() {
        try {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            if (cursorX < 0) {
                // 처음에는 팝업(작은 직사각형) 위치에서 출발한다.
                android.content.SharedPreferences prefs =
                        getSharedPreferences("kaivoice", MODE_PRIVATE);
                int px = prefs.getInt("circle_x", dm.widthPixels - (int) (88 * cursorDensity()));
                int py = prefs.getInt("circle_y", dm.heightPixels / 3);
                cursorX = px + 36 * cursorDensity();
                cursorY = py + 29 * cursorDensity();
            }
            if (cursorView == null) {
                cursorView = new CursorView(this);
                int size = (int) (CursorView.SIZE_DP * cursorDensity());
                cursorLp = new WindowManager.LayoutParams(
                        size, size,
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                        PixelFormat.TRANSLUCENT);
                cursorLp.gravity = Gravity.TOP | Gravity.START;
                if (Build.VERSION.SDK_INT >= 28) {
                    cursorLp.layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                }
                placeCursor(cursorX, cursorY);
                WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
                wm.addView(cursorView, cursorLp);
            }
            mainHandler.removeCallbacks(hideCursorRunnable);
            cursorView.animate().cancel();
            cursorView.setAlpha(1f);
            cursorView.setVisibility(View.VISIBLE);
            return true;
        } catch (Exception e) {
            DiagLog.log("cursor", "커서 표시 실패: " + e.getMessage());
            return false;
        }
    }

    private void placeCursor(float tipX, float tipY) {
        cursorX = tipX;
        cursorY = tipY;
        if (cursorView == null || cursorLp == null) return;
        float tip = CursorView.TIP_DP * cursorDensity();
        cursorLp.x = Math.round(tipX - tip);
        cursorLp.y = Math.round(tipY - tip);
        try {
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            wm.updateViewLayout(cursorView, cursorLp);
        } catch (Exception ignored) { }
    }

    private void removeCursor() {
        mainHandler.removeCallbacks(hideCursorRunnable);
        if (cursorAnimator != null) cursorAnimator.cancel();
        try {
            if (cursorView != null) {
                WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
                wm.removeView(cursorView);
            }
        } catch (Exception ignored) { }
        cursorView = null;
        cursorLp = null;
        cursorAnimator = null;
    }

    private void scheduleCursorHide() {
        mainHandler.removeCallbacks(hideCursorRunnable);
        mainHandler.postDelayed(hideCursorRunnable, 900);
    }

    /**
     * 커서를 현재 위치에서 목표 좌표까지 부드럽게 이동시킨다.
     * 배경 스레드에서는 도착할 때까지 기다리고 0을 반환한다.
     * 메인 스레드에서는 애니메이션만 시작하고 이동 시간(ms)을 반환하므로,
     * 호출 쪽이 그만큼 늦춰 클릭해야 한다.
     */
    private long moveCursorTo(int targetX, int targetY) {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        final int tx = Math.max(0, Math.min(dm.widthPixels - 1, targetX));
        final int ty = Math.max(0, Math.min(dm.heightPixels - 1, targetY));
        final boolean onMain = Looper.myLooper() == Looper.getMainLooper();
        final java.util.concurrent.CountDownLatch latch =
                new java.util.concurrent.CountDownLatch(1);
        final long[] duration = {0};
        mainHandler.post(() -> {
            try {
                if (!ensureCursor()) { latch.countDown(); return; }
                final float sx = cursorX, sy = cursorY;
                double dist = Math.hypot(tx - sx, ty - sy);
                long ms = CursorMath.durationMs(dist, cursorDensity());
                duration[0] = ms;
                DiagLog.log("cursor", "커서 이동 (" + Math.round(sx) + "," + Math.round(sy)
                        + ") -> (" + tx + "," + ty + ") " + ms + "ms");
                if (cursorAnimator != null) cursorAnimator.cancel();
                final float[] ctrl = CursorMath.controlPoint(sx, sy, tx, ty);
                cursorAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f);
                cursorAnimator.setDuration(ms);
                cursorAnimator.addUpdateListener(anim -> {
                    float t = CursorMath.ease((Float) anim.getAnimatedValue());
                    float[] pt = CursorMath.bezier(sx, sy, ctrl[0], ctrl[1], tx, ty, t);
                    placeCursor(pt[0], pt[1]);
                });
                cursorAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(android.animation.Animator a) {
                        placeCursor(tx, ty);
                        scheduleCursorHide();
                        latch.countDown();
                    }
                    @Override public void onAnimationCancel(android.animation.Animator a) {
                        latch.countDown();
                    }
                });
                cursorAnimator.start();
            } catch (Exception e) {
                DiagLog.log("cursor", "커서 이동 실패: " + e.getMessage());
                latch.countDown();
            }
        });
        if (onMain) {
            // 애니메이션 길이는 거리로 미리 계산해 호출 쪽에 알려준다.
            float sx = cursorX < 0 ? tx : cursorX;
            float sy = cursorY < 0 ? ty : cursorY;
            return CursorMath.durationMs(Math.hypot(tx - sx, ty - sy), cursorDensity());
        }
        try {
            latch.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return 0;
    }

    /** 클릭 파동 표시 (비동기). */
    private void pulseCursor() {
        mainHandler.post(() -> {
            if (!ensureCursor()) return;
            android.animation.ValueAnimator pulse =
                    android.animation.ValueAnimator.ofFloat(0f, 1f);
            pulse.setDuration(220);
            pulse.addUpdateListener(anim -> {
                if (cursorView != null) {
                    cursorView.setPulse((Float) anim.getAnimatedValue());
                }
            });
            pulse.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) {
                    if (cursorView != null) cursorView.setPulse(-1f);
                    scheduleCursorHide();
                }
            });
            pulse.start();
        });
    }

    /** 스와이프/스크롤 동안 커서가 경로를 따라간다 (비동기). */
    private void followCursorAlong(int x1, int y1, int x2, int y2, long ms) {
        mainHandler.post(() -> {
            if (!ensureCursor()) return;
            placeCursor(x1, y1);
            if (cursorAnimator != null) cursorAnimator.cancel();
            cursorAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f);
            cursorAnimator.setDuration(Math.max(120, ms));
            cursorAnimator.addUpdateListener(anim -> {
                float t = (Float) anim.getAnimatedValue();
                placeCursor(x1 + (x2 - x1) * t, y1 + (y2 - y1) * t);
            });
            cursorAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) {
                    placeCursor(x2, y2);
                    scheduleCursorHide();
                }
            });
            cursorAnimator.start();
        });
    }

    /**
     * 현재 화면을 상세 목록으로 반환.
     * 형식: [번호] "글자" 종류 상태 bounds=[l,t,r,b] center=(x,y)
     * 종류: 버튼/입력칸/스위치/체크박스/스크롤영역/글자/이미지 등
     * 상태: 켜짐/꺼짐, 선택됨, 비활성, 긴클릭가능, 포커스
     */
    public synchronized String dumpScreen() {
        lastNodes.clear();
        StringBuilder sb = new StringBuilder();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        sb.append("화면크기: ").append(dm.widthPixels).append("x").append(dm.heightPixels).append("\n");
        if (root == null) return sb + "(화면을 읽을 수 없습니다)";
        sb.append("현재 앱: ").append(root.getPackageName()).append("\n");
        collect(root, sb, 0);
        if (lastNodes.isEmpty()) sb.append("(읽을 수 있는 요소가 없습니다. 좌표 탭을 쓰세요)\n");
        return sb.toString();
    }

    private void collect(AccessibilityNodeInfo node, StringBuilder sb, int depth) {
        if (node == null || lastNodes.size() >= MAX_NODES || depth > 40) return;
        CharSequence text = node.getText();
        CharSequence desc = node.getContentDescription();
        CharSequence hint = Build.VERSION.SDK_INT >= 26 ? node.getHintText() : null;
        String label = text != null && text.length() > 0 ? text.toString()
                : (desc != null ? desc.toString() : "");
        Rect b = new Rect();
        node.getBoundsInScreen(b);
        boolean visible = node.isVisibleToUser() && b.width() > 0 && b.height() > 0;
        boolean interesting = label.length() > 0 || node.isClickable() || node.isLongClickable()
                || node.isEditable() || node.isScrollable() || node.isCheckable();
        if (visible && interesting) {
            int idx = lastNodes.size();
            lastNodes.add(AccessibilityNodeInfo.obtain(node));
            sb.append("[").append(idx).append("] ");
            if (label.length() > 0) sb.append('"').append(truncate(label)).append("\" ");
            sb.append(kindOf(node));
            if (node.isCheckable()) sb.append(node.isChecked() ? " 상태:켜짐" : " 상태:꺼짐");
            if (node.isSelected()) sb.append(" 선택됨");
            if (!node.isEnabled()) sb.append(" 비활성");
            if (node.isFocused()) sb.append(" 포커스");
            if (node.isLongClickable()) sb.append(" 긴클릭가능");
            if (node.isScrollable()) sb.append(" 스크롤가능");
            if (node.isEditable() && hint != null && hint.length() > 0)
                sb.append(" 힌트:\"").append(truncate(hint.toString())).append('"');
            String vid = node.getViewIdResourceName();
            if (vid != null && vid.contains("/")) sb.append(" id:").append(vid.substring(vid.indexOf('/') + 1));
            sb.append(" bounds=[").append(b.left).append(',').append(b.top).append(',')
              .append(b.right).append(',').append(b.bottom).append(']');
            sb.append(" center=(").append(b.centerX()).append(',').append(b.centerY()).append(")\n");
        }
        for (int i = 0; i < node.getChildCount(); i++) collect(node.getChild(i), sb, depth + 1);
    }

    private String truncate(String s) {
        s = s.replace("\n", " ");
        return s.length() > 80 ? s.substring(0, 80) + "…" : s;
    }

    private String kindOf(AccessibilityNodeInfo n) {
        String cls = n.getClassName() != null ? n.getClassName().toString() : "";
        if (n.isEditable()) return "입력칸";
        if (cls.contains("Switch") || cls.contains("Toggle")) return "스위치";
        if (cls.contains("CheckBox")) return "체크박스";
        if (cls.contains("RadioButton")) return "라디오버튼";
        if (cls.contains("SeekBar")) return "슬라이더";
        if (n.isScrollable()) return "스크롤영역";
        if (cls.contains("Button")) return "버튼";
        if (cls.contains("Image")) return "이미지";
        if (n.isClickable()) return "누를수있음";
        return "글자";
    }

    private AccessibilityNodeInfo nodeAt(int idx) {
        return (idx >= 0 && idx < lastNodes.size()) ? lastNodes.get(idx) : null;
    }

    public synchronized boolean clickIndex(int idx) {
        AccessibilityNodeInfo node = nodeAt(idx);
        if (node == null) return false;
        Rect b = new Rect(); node.getBoundsInScreen(b);
        // 8.8: 클릭 대상 검증 기록. 커서는 이 요소 중심으로 빠르게 간다.
        DiagLog.log("a11y", "클릭 대상 idx=" + idx + " label=\""
                + truncate(nodeLabel(idx)) + "\" center=("
                + b.centerX() + "," + b.centerY() + ")");
        // 7.8: 커서가 요소 중심으로 움직인 뒤 클릭한다.
        long wait = (b.width() > 0 && b.height() > 0)
                ? moveCursorTo(b.centerX(), b.centerY()) : 0;
        if (wait > 0) {   // 메인 스레드: 도착 후 클릭 예약
            mainHandler.postDelayed(() -> doClickIndex(idx), wait);
            return true;
        }
        return doClickIndex(idx);
    }

    private boolean doClickIndex(int idx) {
        AccessibilityNodeInfo node = nodeAt(idx);
        if (node == null) return false;
        if (!node.refresh()) {
            DiagLog.log("a11y", "오래된 요소라 클릭 취소 idx=" + idx);
            return false;
        }
        pulseCursor();
        AccessibilityNodeInfo cur = node;
        while (cur != null) {
            if (cur.isClickable() && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            cur = cur.getParent();
        }
        Rect b = new Rect(); node.getBoundsInScreen(b);
        return gesture(b.centerX(), b.centerY(), b.centerX(), b.centerY(), 80);
    }

    public synchronized boolean longClickIndex(int idx) {
        AccessibilityNodeInfo node = nodeAt(idx);
        if (node == null) return false;
        Rect b = new Rect(); node.getBoundsInScreen(b);
        long wait = (b.width() > 0 && b.height() > 0)
                ? moveCursorTo(b.centerX(), b.centerY()) : 0;
        if (wait > 0) {
            mainHandler.postDelayed(() -> doLongClickIndex(idx), wait);
            return true;
        }
        return doLongClickIndex(idx);
    }

    private boolean doLongClickIndex(int idx) {
        AccessibilityNodeInfo node = nodeAt(idx);
        if (node == null) return false;
        pulseCursor();
        AccessibilityNodeInfo cur = node;
        while (cur != null) {
            if (cur.isLongClickable() && cur.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) return true;
            cur = cur.getParent();
        }
        Rect b = new Rect(); node.getBoundsInScreen(b);
        return gesture(b.centerX(), b.centerY(), b.centerX(), b.centerY(), 700);
    }

    /**
     * 한 번만 스크롤 (6.1): 화면 높이의 약 45%만 천천히 끌어
     * 다음 영상/내용이 화면 중앙쯤 오게 한다. ACTION_SCROLL_FORWARD는
     * 이동량이 앱마다 달라 한 번에 너무 많이 내려가므로 쓰지 않는다.
     * 8.7: 빠른 드래그(350ms). 거리(45%)는 그대로라 횟수 정확성 유지.
     */
    public boolean scrollOnce(boolean forward) {
        return scrollOnce(forward, ScrollIntent.NORMAL_FRACTION);
    }

    /**
     * 9.0: 이동 비율을 지정해 한 번 스크롤한다.
     * 일반은 화면 높이 45%, "조금만/살짝"은 15%다.
     */
    public boolean scrollOnce(boolean forward, float fraction) {
        float f = Math.max(0.05f, Math.min(0.60f, fraction));
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int cx = dm.widthPixels / 2;
        int dist = (int) (dm.heightPixels * f);
        int cy = dm.heightPixels / 2;
        int y1 = forward ? cy + dist / 2 : cy - dist / 2;
        int y2 = forward ? cy - dist / 2 : cy + dist / 2;
        DiagLog.log("scroll", "scrollOnce forward=" + forward
                + " fraction=" + f + " dist=" + dist
                + " (" + y1 + "->" + y2 + ")");
        return swipeCoords(cx, y1, cx, y2, 350);
    }

    /** 특정 요소(스크롤 영역) 안에서 한 번만 스크롤 (6.1) */
    public synchronized boolean scrollIndex(int idx, boolean forward) {
        return scrollIndex(idx, forward, ScrollIntent.NORMAL_FRACTION);
    }

    /** 9.0: 영역 안에서도 일반 45% / 조금만 15% 비율을 지킨다. */
    public synchronized boolean scrollIndex(int idx, boolean forward,
                                            float fraction) {
        float f = Math.max(0.05f, Math.min(0.60f, fraction));
        AccessibilityNodeInfo node = nodeAt(idx);
        if (node == null) return scrollOnce(forward, f);
        Rect b = new Rect(); node.getBoundsInScreen(b);
        if (b.width() <= 0 || b.height() <= 0) return scrollOnce(forward, f);
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        // 일반은 화면 높이 45%와 영역 높이 60% 중 작은 쪽,
        // 조금만은 화면 높이 15%와 영역 높이 30% 중 작은 쪽만큼 이동
        float areaFraction = f <= ScrollIntent.SMALL_FRACTION + 0.001f
                ? 0.30f : 0.60f;
        int dist = Math.min((int) (dm.heightPixels * f),
                (int) (b.height() * areaFraction));
        int cy = b.centerY();
        int y1 = forward ? cy + dist / 2 : cy - dist / 2;
        int y2 = forward ? cy - dist / 2 : cy + dist / 2;
        y1 = Math.max(b.top + 10, Math.min(b.bottom - 10, y1));
        y2 = Math.max(b.top + 10, Math.min(b.bottom - 10, y2));
        DiagLog.log("scroll", "scrollIndex idx=" + idx + " forward=" + forward
                + " fraction=" + f + " dist=" + dist
                + " (" + y1 + "->" + y2 + ")");
        return swipeCoords(b.centerX(), y1, b.centerX(), y2, 350);
    }

    /** 7.8: 커서가 목표까지 움직인 뒤 클릭하고 파동을 보여준다. */
    public boolean tap(int x, int y) {
        ownGestureUntil = System.currentTimeMillis() + 2500;
        long wait = moveCursorTo(x, y);
        if (wait > 0) {   // 메인 스레드: 도착 후 클릭 예약
            mainHandler.postDelayed(() -> {
                pulseCursor();
                gesture(x, y, x, y, 80);
            }, wait);
            return true;
        }
        pulseCursor();
        boolean ok = gesture(x, y, x, y, 80);
        sleepQuiet(60);   // 8.7: 파동은 보이되 대기는 최소로
        return ok;
    }

    public boolean longTap(int x, int y) {
        ownGestureUntil = System.currentTimeMillis() + 3000;
        long wait = moveCursorTo(x, y);
        if (wait > 0) {
            mainHandler.postDelayed(() -> {
                pulseCursor();
                gesture(x, y, x, y, 700);
            }, wait);
            return true;
        }
        pulseCursor();
        return gesture(x, y, x, y, 700);
    }

    private void sleepQuiet(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public boolean swipe(boolean down) {
        // 6.1: 세로 스와이프도 한 번에 화면 높이 45%만 (scrollOnce와 동일)
        return scrollOnce(down);
    }

    /** 9.0: 조금만/살짝 지시면 세로 스와이프도 15%만 이동한다. */
    public boolean swipe(boolean down, float fraction) {
        return scrollOnce(down, fraction);
    }

    /** 방향 스와이프: up/down/left/right (화면 비율 0~1 시작점 옵션) */
    public boolean swipeDirection(String dir) {
        return swipeDirection(dir, ScrollIntent.NORMAL_FRACTION);
    }

    public boolean swipeDirection(String dir, float fraction) {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int w = dm.widthPixels, h = dm.heightPixels;
        if ("left".equals(dir))  return swipeCoords((int)(w*0.85), h/2, (int)(w*0.15), h/2, 300);
        if ("right".equals(dir)) return swipeCoords((int)(w*0.15), h/2, (int)(w*0.85), h/2, 300);
        if ("up".equals(dir))    return swipe(true, fraction);
        return swipe(false, fraction);
    }

    public boolean swipeCoords(int x1, int y1, int x2, int y2, long ms) {
        // 7.8: 커서가 시작점으로 이동한 뒤 스와이프 경로를 따라간다.
        moveCursorTo(x1, y1);
        followCursorAlong(x1, y1, x2, y2, ms);
        return gesture(x1, y1, x2, y2, ms);
    }

    private boolean gesture(int x1, int y1, int x2, int y2, long ms) {
        Path path = new Path();
        path.moveTo(x1, y1);
        if (x1 != x2 || y1 != y2) path.lineTo(x2, y2);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, ms)).build();
        // 제스처가 실제로 끝날 때까지 기다린다 (5.4). 예전에는 접수 여부만
        // 보고 다음 단계로 넘어가, 화면이 바뀌기 전에 다음 동작을 했다.
        final java.util.concurrent.CountDownLatch latch =
                new java.util.concurrent.CountDownLatch(1);
        final boolean[] completed = {false};
        boolean accepted = dispatchGesture(g, new GestureResultCallback() {
            @Override public void onCompleted(GestureDescription d) {
                completed[0] = true;
                latch.countDown();
            }
            @Override public void onCancelled(GestureDescription d) {
                latch.countDown();
            }
        }, new android.os.Handler(android.os.Looper.getMainLooper()));
        if (!accepted) return false;
        try {
            latch.await(ms + 1500, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return completed[0];
    }

    /** 입력칸에 글자 넣기 (기존 글자 교체) */
    public synchronized boolean setText(String text) { return writeText(text, false); }
    /** 입력칸에 글자 이어 붙이기 */
    public synchronized boolean typeText(String text) { return writeText(text, true); }
    public synchronized boolean clearText() { return writeText("", false); }

    private boolean writeText(String text, boolean append) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo target = findEditable(root);
        if (target == null) return false;
        Rect tb = new Rect(); target.getBoundsInScreen(tb);
        if (tb.width() > 0 && tb.height() > 0) {
            moveCursorTo(tb.centerX(), tb.centerY());
            pulseCursor();
        }
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        String value = text;
        if (append && target.getText() != null) value = target.getText().toString() + text;
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
    }

    private AccessibilityNodeInfo findEditable(AccessibilityNodeInfo node) {
        if (node == null) return null;
        if (node.isEditable() && node.isFocused()) return node;
        AccessibilityNodeInfo fallback = node.isEditable() ? node : null;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo found = findEditable(node.getChild(i));
            if (found != null) {
                if (found.isFocused()) return found;
                if (fallback == null) fallback = found;
            }
        }
        return fallback;
    }


    public interface ScreenshotCallback {
        void onResult(Bitmap bitmap, String error);
    }

    /** 6.6: 현재 화면을 캡처해 비전 분석에 넘긴다 (Android 11+). */
    public void captureScreenshot(ScreenshotCallback callback) {
        if (Build.VERSION.SDK_INT < 30) {
            callback.onResult(null, "화면 캡처는 안드로이드 11 이상에서 돼요.");
            return;
        }
        try {
            takeScreenshot(android.view.Display.DEFAULT_DISPLAY,
                    getMainExecutor(), new TakeScreenshotCallback() {
                        @Override public void onSuccess(ScreenshotResult result) {
                            android.hardware.HardwareBuffer buffer = null;
                            try {
                                buffer = result.getHardwareBuffer();
                                Bitmap hardware = Bitmap.wrapHardwareBuffer(
                                        buffer, result.getColorSpace());
                                if (hardware == null) {
                                    callback.onResult(null, "화면을 읽지 못했어요.");
                                    return;
                                }
                                Bitmap copy = hardware.copy(Bitmap.Config.ARGB_8888, false);
                                hardware.recycle();
                                callback.onResult(copy, copy == null
                                        ? "화면을 읽지 못했어요." : null);
                            } catch (Exception e) {
                                callback.onResult(null, "화면 캡처에 실패했어요.");
                            } finally {
                                if (buffer != null) buffer.close();
                            }
                        }

                        @Override public void onFailure(int errorCode) {
                            DiagLog.log("vision", "화면 캡처 실패 code=" + errorCode);
                            callback.onResult(null,
                                    "화면 캡처가 막혔어요. 사진 골라서 물어보기를 써주세요.");
                        }
                    });
        } catch (Exception e) {
            callback.onResult(null, "화면 캡처에 실패했어요.");
        }
    }

    /** 6.8: 지금 화면에 떠 있는 앱 패키지 (유튜브 일시정지 유지 판정용) */
    public String currentPackage() {
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null || root.getPackageName() == null) return "";
            return root.getPackageName().toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** 8.8: 화면 글자/설명/리소스 이름 모음 (앱 분류 단서용, 짧게 자름) */
    public String screenClueText() {
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return "";
            StringBuilder sb = new StringBuilder();
            collectClues(root, sb, 0);
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private void collectClues(AccessibilityNodeInfo node, StringBuilder sb,
                              int depth) {
        if (node == null || depth > 25 || sb.length() > 4000) return;
        CharSequence t = node.getText();
        if (t != null && t.length() > 0) sb.append(t).append(' ');
        CharSequence d = node.getContentDescription();
        if (d != null && d.length() > 0) sb.append(d).append(' ');
        String vid = node.getViewIdResourceName();
        if (vid != null) sb.append(vid).append(' ');
        for (int i = 0; i < node.getChildCount(); i++) {
            collectClues(node.getChild(i), sb, depth + 1);
        }
    }

    /** 8.8: 클릭 대상 검증용 요소 글자. 없으면 빈 문자열. */
    public synchronized String nodeLabel(int idx) {
        AccessibilityNodeInfo node = nodeAt(idx);
        if (node == null) return "";
        CharSequence t = node.getText();
        if (t != null && t.length() > 0) return t.toString();
        CharSequence d = node.getContentDescription();
        return d != null ? d.toString() : "";
    }

    public synchronized boolean isValidIndex(int idx) {
        AccessibilityNodeInfo node = nodeAt(idx);
        if (node == null) return false;
        Rect b = new Rect();
        node.getBoundsInScreen(b);
        return b.width() > 0 && b.height() > 0 && node.isVisibleToUser();
    }

    /**
     * 6.9: 글자/설명이 정확히 맞는 요소를 찾아 누른다.
     * 유튜브 하단 "홈" 탭처럼 위치가 아래쪽인 후보를 우선한다.
     */
    public synchronized boolean clickByText(String... labels) {
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return false;
            List<AccessibilityNodeInfo> found = new ArrayList<>();
            collectByText(root, labels, found, 0);
            AccessibilityNodeInfo best = null;
            int bestTop = -1;
            Rect r = new Rect();
            for (AccessibilityNodeInfo n : found) {
                n.getBoundsInScreen(r);
                if (r.top > bestTop) { bestTop = r.top; best = n; }
            }
            if (best == null) return false;
            best.getBoundsInScreen(r);
            // 7.8: 커서가 홈 탭 등 목표 중심으로 움직인 뒤 클릭한다.
            long wait = (r.width() > 0 && r.height() > 0)
                    ? moveCursorTo(r.centerX(), r.centerY()) : 0;
            final AccessibilityNodeInfo targetNode = best;
            final int cx = r.centerX(), cy = r.centerY();
            if (wait > 0) {
                mainHandler.postDelayed(
                        () -> doClickNode(targetNode, cx, cy), wait);
                return true;
            }
            return doClickNode(targetNode, cx, cy);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 7.4: 글자/설명에 단어가 들어간 요소를 찾아 누른다 (스킵 버튼용).
     * "광고 건너뛰기", "Skip ad"처럼 긴 문구도 잡고, 아래쪽 후보를 우선한다.
     */
    public synchronized boolean clickByTextContains(String... labels) {
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return false;
            List<AccessibilityNodeInfo> found = new ArrayList<>();
            collectByTextContains(root, labels, found, 0);
            AccessibilityNodeInfo best = null;
            int bestTop = -1;
            Rect r = new Rect();
            for (AccessibilityNodeInfo n : found) {
                n.getBoundsInScreen(r);
                if (r.width() <= 0 || r.height() <= 0) continue;
                if (r.top > bestTop) { bestTop = r.top; best = n; }
            }
            if (best == null) return false;
            best.getBoundsInScreen(r);
            // 7.8: 커서가 스킵 버튼 중심으로 움직인 뒤 클릭한다.
            long wait = (r.width() > 0 && r.height() > 0)
                    ? moveCursorTo(r.centerX(), r.centerY()) : 0;
            final AccessibilityNodeInfo targetNode = best;
            final int cx = r.centerX(), cy = r.centerY();
            if (wait > 0) {
                mainHandler.postDelayed(
                        () -> doClickNode(targetNode, cx, cy), wait);
                return true;
            }
            return doClickNode(targetNode, cx, cy);
        } catch (Exception e) {
            return false;
        }
    }

    /** 커서 도착 후 실제 클릭 (부모 클릭 가능 요소까지 올라가 본다). */
    private boolean doClickNode(AccessibilityNodeInfo node, int cx, int cy) {
        ownGestureUntil = System.currentTimeMillis() + 2500;
        pulseCursor();
        AccessibilityNodeInfo cur = node;
        for (int i = 0; i < 5 && cur != null; i++) {
            if (cur.isClickable()
                    && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true;
            }
            cur = cur.getParent();
        }
        return gesture(cx, cy, cx, cy, 80);
    }

    private void collectByTextContains(AccessibilityNodeInfo node,
                                       String[] labels,
                                       List<AccessibilityNodeInfo> out,
                                       int depth) {
        if (node == null || depth > 40 || out.size() > 30) return;
        CharSequence t = node.getText();
        CharSequence d = node.getContentDescription();
        String text = t == null ? "" : t.toString().trim();
        String desc = d == null ? "" : d.toString().trim();
        for (String label : labels) {
            if ((!text.isEmpty() && text.toLowerCase(java.util.Locale.ROOT)
                        .contains(label.toLowerCase(java.util.Locale.ROOT)))
                    || (!desc.isEmpty() && desc.toLowerCase(java.util.Locale.ROOT)
                        .contains(label.toLowerCase(java.util.Locale.ROOT)))) {
                out.add(node);
                break;
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectByTextContains(node.getChild(i), labels, out, depth + 1);
        }
    }

    private void collectByText(AccessibilityNodeInfo node, String[] labels,
                               List<AccessibilityNodeInfo> out, int depth) {
        if (node == null || depth > 40 || out.size() > 30) return;
        CharSequence t = node.getText();
        CharSequence d = node.getContentDescription();
        for (String label : labels) {
            if ((t != null && label.equals(t.toString().trim()))
                    || (d != null && label.equals(d.toString().trim()))) {
                out.add(node);
                break;
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectByText(node.getChild(i), labels, out, depth + 1);
        }
    }


    /** 8.9: 가운데 영상 후보 (좌표 + 라벨 + 안전 여부) */
    private static final class CenterCand {
        final Rect rect; final String label; final boolean safeNext;
        CenterCand(Rect r, String label) {
            this.rect = r; this.label = label;
            this.safeNext = CenterVideoGuard.isSafeNext(label);
        }
    }

    /**
     * 7.7: 화면 중앙에 가장 가까운 큰 클릭 가능 요소(영상 카드/썸네일)
     * 후보 중심 좌표를 가까운 순서로 반환한다. 고정 좌표(45%)는
     * 레이아웃마다 썸네일이 아래에 있어 빗나갔다 (7.6 로그).
     * 8.9: 광고/Sponsored/쇼핑 링크 단서가 있는 후보는 제외하고,
     * 후보 라벨을 로그에 남긴다. 반환 배열의 [4]=1이면 재생 실패
     * 뒤 다음 후보로 눌러도 되는 안전 후보(영상 단서 뚜렷)다.
     */
    public synchronized List<int[]> centerVideoCandidates() {
        return centerVideoCandidates(CenterVideoGuard.POS_ANY);
    }

    /**
     * 8.9: 위치 지정 후보. 위쪽 지시면 화면 위 절반 후보만 위에서부터,
     * 아래쪽 지시면 아래 절반 후보만 아래에서부터, 중앙 지시면 화면
     * 중간 1/3 구간 후보만 중앙에 가까운 순서로 반환한다. 지시한
     * 위치에 안전한 영상이 없으면 다른 위치를 누르지 않게 빈 목록이다.
     */
    public synchronized List<int[]> centerVideoCandidates(int position) {
        List<int[]> out = new ArrayList<>();
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return out;
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            int w = dm.widthPixels, h = dm.heightPixels;
            List<CenterCand> cands = new ArrayList<>();
            collectLargeClickable(root, cands, 0, w, h);
            final int cx = w / 2, cy = h / 2;
            // 8.9: 위/아래 지시면 그 절반 후보만 남긴다.
            cands.removeIf(c -> !CenterVideoGuard.inPosition(
                    c.rect.centerY(), h, position));
            Collections.sort(cands, (a, b) -> {
                if (position == CenterVideoGuard.POS_TOP) {
                    return Integer.compare(a.rect.centerY(),
                            b.rect.centerY());
                }
                if (position == CenterVideoGuard.POS_BOTTOM) {
                    return Integer.compare(b.rect.centerY(),
                            a.rect.centerY());
                }
                // 안전 후보를 먼저, 그다음 중앙에 가까운 순서
                if (a.safeNext != b.safeNext) return a.safeNext ? -1 : 1;
                double da = Math.hypot(a.rect.centerX() - cx,
                        (a.rect.centerY() - cy) * 1.4);
                double db = Math.hypot(b.rect.centerX() - cx,
                        (b.rect.centerY() - cy) * 1.4);
                return Double.compare(da, db);
            });
            for (CenterCand c : cands) {
                boolean dup = false;
                for (int[] o : out) {
                    if (Math.abs(o[0] - c.rect.centerX()) < w * 0.2
                            && Math.abs(o[1] - c.rect.centerY()) < h * 0.12) {
                        dup = true; break;
                    }
                }
                if (!dup) {
                    out.add(new int[]{c.rect.centerX(), c.rect.centerY(),
                            c.rect.width(), c.rect.height(),
                            c.safeNext ? 1 : 0});
                    DiagLog.log("a11y", "가운데 영상 후보 idx="
                            + (out.size() - 1) + " x=" + c.rect.centerX()
                            + " y=" + c.rect.centerY()
                            + " safe=" + c.safeNext + " label=\""
                            + CenterVideoGuard.summarize(c.label, 120)
                            + "\"");
                }
                if (out.size() >= 5) break;
            }
            DiagLog.log("a11y", "가운데 영상 후보 " + out.size() + "개 위치="
                            + CenterVideoGuard.positionLabel(position));
        } catch (Exception e) {
            DiagLog.log("a11y", "가운데 영상 후보 실패: " + e.getMessage());
        }
        return out;
    }

    private void collectLargeClickable(AccessibilityNodeInfo node,
                                       List<CenterCand> out, int depth,
                                       int w, int h) {
        if (node == null || depth > 40 || out.size() > 60) return;
        Rect b = new Rect();
        node.getBoundsInScreen(b);
        // 영상 카드/썸네일: 넓고(화면 55% 이상) 높이가 충분하며
        // 상단 칩/하단 내비게이션이 아닌 영역
        boolean large = b.width() >= w * 0.55
                && b.height() >= h * 0.08 && b.height() <= h * 0.5
                && b.centerY() > h * 0.12 && b.centerY() < h * 0.88;
        if (large && node.isVisibleToUser()) {
            boolean clickable = node.isClickable();
            if (!clickable) {
                AccessibilityNodeInfo cur = node.getParent();
                for (int i = 0; i < 4 && cur != null; i++) {
                    if (cur.isClickable()) { clickable = true; break; }
                    cur = cur.getParent();
                }
            }
            if (clickable) {
                String label = candidateLabel(node, h);
                if (CenterVideoGuard.isAdOrShopping(label)) {
                    // 8.9: 광고/쇼핑 카드는 후보에서 제외 (AliExpress행 방지)
                    DiagLog.log("a11y", "가운데 영상 후보 제외(광고/쇼핑) x="
                            + b.centerX() + " y=" + b.centerY()
                            + " label=\""
                            + CenterVideoGuard.summarize(label, 120) + "\"");
                } else if (!CenterVideoGuard.isSafeNext(label)) {
                    // 8.9 추가 지시: 커서는 광고를 클릭하지 않고
                    // 영상만 찾아 클릭한다. 영상 단서(조회수/길이 등)가
                    // 뚜렷하지 않은 후보는 첫 후보로도 누르지 않는다.
                    DiagLog.log("a11y", "가운데 영상 후보 제외(영상 단서 없음) x="
                            + b.centerX() + " y=" + b.centerY()
                            + " label=\""
                            + CenterVideoGuard.summarize(label, 120) + "\"");
                } else {
                    out.add(new CenterCand(new Rect(b), label));
                }
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectLargeClickable(node.getChild(i), out, depth + 1, w, h);
        }
    }

    /**
     * 8.9: 후보 라벨 모으기. 노드 하위 글자/설명/리소스 이름과,
     * 카드 컨테이너로 보이는 부모(너무 크지 않은)의 직계 자식 단서를
     * 함께 본다. 광고 표식은 썸네일 옆 형제 요소에 있는 경우가 많다.
     */
    private String candidateLabel(AccessibilityNodeInfo node, int h) {
        StringBuilder sb = new StringBuilder();
        collectLabelText(node, sb, 0);
        AccessibilityNodeInfo cur = node.getParent();
        for (int i = 0; i < 2 && cur != null; i++) {
            Rect pb = new Rect();
            cur.getBoundsInScreen(pb);
            if (pb.height() > 0 && pb.height() <= h * 0.6) {
                appendNodeText(cur, sb);
                for (int j = 0; j < cur.getChildCount(); j++) {
                    AccessibilityNodeInfo child = cur.getChild(j);
                    if (child == null) continue;
                    appendNodeText(child, sb);
                    for (int k = 0; k < child.getChildCount(); k++) {
                        appendNodeText(child.getChild(k), sb);
                    }
                }
            }
            cur = cur.getParent();
        }
        return sb.toString();
    }

    private void appendNodeText(AccessibilityNodeInfo node,
                                StringBuilder sb) {
        if (node == null || sb.length() > 600) return;
        CharSequence t = node.getText();
        if (t != null && t.length() > 0) sb.append(t).append(' ');
        CharSequence d = node.getContentDescription();
        if (d != null && d.length() > 0) sb.append(d).append(' ');
        String vid = node.getViewIdResourceName();
        if (vid != null) sb.append(vid).append(' ');
    }

    private void collectLabelText(AccessibilityNodeInfo node,
                                  StringBuilder sb, int depth) {
        if (node == null || depth > 6 || sb.length() > 600) return;
        appendNodeText(node, sb);
        for (int i = 0; i < node.getChildCount(); i++) {
            collectLabelText(node.getChild(i), sb, depth + 1);
        }
    }

    /**
     * 8.2: 지금 유튜브 화면이 쇼츠/전체화면인지, 중앙 탭 좌표는 어디인지.
     * 반환: {종류(PauseSurface), 탭X, 탭Y, 오른쪽버튼종류수,
     *        표면너비%, 표면높이%}
     * 쇼츠/전체화면은 미디어 일시정지 키가 먹지 않아 중앙 탭이 필요하고,
     * 일반 화면은 기존 미디어 키를 쓴다.
     */
    public synchronized int[] youtubePauseSurface() {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int w = dm.widthPixels, h = dm.heightPixels;
        int[] fallback = {PauseSurface.REGULAR, w / 2, (int) (h * 0.45f),
                0, 0, 0};
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return fallback;
            boolean youtube = "com.google.android.youtube".equals(
                    String.valueOf(root.getPackageName()));
            if (!youtube) return fallback;
            // 특징 수집: 가장 큰 영상 표면, 오른쪽 세로 버튼, 쇼츠 표식
            final Rect[] surface = {null};
            final int[] railMask = {0};
            final boolean[] shortsLabel = {false};
            final boolean[] shortsResource = {false};
            collectPauseFeatures(root, 0, w, h, surface, railMask,
                    shortsLabel, shortsResource);
            float surfW = surface[0] == null ? 0f
                    : surface[0].width() / (float) w;
            float surfH = surface[0] == null ? 0f
                    : surface[0].height() / (float) h;
            int rail = Integer.bitCount(railMask[0]);
            int kind = PauseSurface.classify(true, w, h, surfW, surfH,
                    rail, shortsLabel[0], shortsResource[0]);
            int cx = surface[0] == null ? w / 2 : surface[0].centerX();
            int cy = surface[0] == null ? (int) (h * 0.45f)
                    : surface[0].centerY();
            cx = PauseSurface.clampCenterX(cx, w);
            cy = PauseSurface.clampCenterY(cy, h);
            DiagLog.log("media", "일시정지 화면 판정 kind="
                    + PauseSurface.kindName(kind) + " rail=" + rail
                    + " surf=" + Math.round(surfW * 100) + "x"
                    + Math.round(surfH * 100) + "% shortsLabel="
                    + shortsLabel[0] + " shortsRes=" + shortsResource[0]
                    + " tap=(" + cx + "," + cy + ")");
            return new int[]{kind, cx, cy, rail,
                    Math.round(surfW * 100), Math.round(surfH * 100)};
        } catch (Exception e) {
            DiagLog.log("media", "일시정지 화면 판정 실패: " + e.getMessage());
            return fallback;
        }
    }

    private void collectPauseFeatures(AccessibilityNodeInfo node, int depth,
                                      int w, int h, Rect[] surface,
                                      int[] railMask, boolean[] shortsLabel,
                                      boolean[] shortsResource) {
        if (node == null || depth > 40) return;
        Rect b = new Rect();
        node.getBoundsInScreen(b);
        CharSequence cls = node.getClassName();
        String className = cls == null ? "" : cls.toString();
        String viewId = node.getViewIdResourceName() == null ? ""
                : node.getViewIdResourceName().toLowerCase(java.util.Locale.ROOT);
        String label = "";
        if (node.getText() != null) label += node.getText().toString();
        if (node.getContentDescription() != null) {
            label += " " + node.getContentDescription().toString();
        }
        String lower = label.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("shorts") || label.contains("쇼츠")) {
            shortsLabel[0] = true;
        }
        if (viewId.contains("shorts") || viewId.contains("reel")) {
            shortsResource[0] = true;
        }
        // 영상 표면 후보: SurfaceView/TextureView 등, 또는 플레이어 리소스.
        // 루트 컨테이너(FrameLayout 등)는 항상 전체 화면이라 제외한다.
        boolean surfaceLike = className.contains("SurfaceView")
                || className.contains("TextureView")
                || className.contains("VideoView")
                || className.contains("PlayerView")
                || viewId.contains("player_surface")
                || viewId.contains("video_surface")
                || viewId.contains("surface_view");
        if (surfaceLike && b.width() > 0 && b.height() > 0
                && (surface[0] == null
                    || (long) b.width() * b.height()
                        > (long) surface[0].width() * surface[0].height())) {
            surface[0] = new Rect(b);
        }
        // 쇼츠 오른쪽 세로 버튼 묶음 (좋아요/싫어요/댓글/공유)
        if (b.centerX() > w * 0.78f && b.centerY() > h * 0.30f
                && b.centerY() < h * 0.93f) {
            if (label.contains("싫어요") || lower.contains("dislike")) {
                railMask[0] |= 2;
            } else if (label.contains("좋아요") || lower.contains("like")) {
                railMask[0] |= 1;
            }
            if (label.contains("댓글") || lower.contains("comment")) {
                railMask[0] |= 4;
            }
            if (label.contains("공유") || lower.contains("share")) {
                railMask[0] |= 8;
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectPauseFeatures(node.getChild(i), depth + 1, w, h,
                    surface, railMask, shortsLabel, shortsResource);
        }
    }

    public boolean pressBack() { return performGlobalAction(GLOBAL_ACTION_BACK); }
    public boolean pressHome() { return performGlobalAction(GLOBAL_ACTION_HOME); }
    public boolean pressRecents() { return performGlobalAction(GLOBAL_ACTION_RECENTS); }
    public boolean openNotifications() { return performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS); }
    public boolean openQuickSettings() { return performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS); }
    public boolean lockScreen() {
        return Build.VERSION.SDK_INT >= 28 && performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
    }
}
