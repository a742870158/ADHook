package com.adhook.inspector;

/**
 * 拾取器浮层的点按判定器（纯 Java，不 import 任何 Android 类型，便于 JVM 单测）。
 *
 * <p>宿主在收到 ACTION_DOWN / ACTION_MOVE / ACTION_UP / ACTION_CANCEL 时按序调用：
 * 单指按下后，位移超过 slop 或时长超出上限即不再是点按候选；抬起时给出最终结果。
 * 多指、窗口失焦等由宿主直接调用 {@link #cancel()} 取消。</p>
 */
final class InspectorTapGesture {

    /** 默认允许的最长点按时长（毫秒）。 */
    static final long DEFAULT_MAX_TAP_MS = 700L;

    private boolean tracking;
    private boolean candidate;
    private long downTimeMs;
    private float downRawX;
    private float downRawY;
    private float slopPx;
    private long maxTapDurationMs;

    /**
     * 开始跟踪一次可能的点按。已处于跟踪状态时以本次按下为准重新开始。
     *
     * @param eventTimeMs     按下事件时间
     * @param downTimeMs      手势起始时间（用于计算时长）
     * @param rawX            按下点屏幕坐标 X
     * @param rawY            按下点屏幕坐标 Y
     * @param pointerId       按下手指 id；单指生命周期由宿主裁剪，本类只跟踪一次按下
     * @param slopPx          允许的最大位移（含等号），负值按 0 处理
     * @param maxTapDurationMs 允许的最长时长（含等号），负值表示不允许点按
     */
    void down(long eventTimeMs, long downTimeMs, float rawX, float rawY,
              int pointerId, float slopPx, long maxTapDurationMs) {
        this.tracking = true;
        this.candidate = true;
        this.downTimeMs = downTimeMs;
        this.downRawX = rawX;
        this.downRawY = rawY;
        this.slopPx = Math.max(0f, slopPx);
        this.maxTapDurationMs = maxTapDurationMs;
    }

    /**
     * 跟踪移动事件。
     *
     * @return false 表示本次手势已不再是点按候选；此后直到 up/cancel 前都返回 false
     */
    boolean move(long eventTimeMs, float rawX, float rawY) {
        if (!tracking || !candidate) {
            return false;
        }
        if (!withinSlop(rawX, rawY) || !withinDuration(eventTimeMs)) {
            candidate = false;
            return false;
        }
        return true;
    }

    /**
     * 结束本次手势。未按下（或已取消）时返回 isTap=false。
     * 返回的坐标始终是本次抬起事件的屏幕坐标。
     */
    Result up(long eventTimeMs, float rawX, float rawY) {
        if (!tracking) {
            return new Result(false, rawX, rawY);
        }
        boolean isTap = candidate && withinSlop(rawX, rawY) && withinDuration(eventTimeMs);
        reset();
        return new Result(isTap, rawX, rawY);
    }

    /** 取消当前手势并清空状态（多指、窗口失焦、事件被拦截等）。 */
    void cancel() {
        reset();
    }

    /** 是否仍处于一次按下到抬起/取消之间的跟踪状态。 */
    boolean isTracking() {
        return tracking;
    }

    private boolean withinSlop(float rawX, float rawY) {
        // 位移按 max(|dx|, |dy|) 判定，与现有拾取器悬浮球的防抖口径一致。
        return Math.max(Math.abs(rawX - downRawX), Math.abs(rawY - downRawY)) <= slopPx;
    }

    private boolean withinDuration(long eventTimeMs) {
        long durationMs = eventTimeMs - downTimeMs;
        return durationMs >= 0L && durationMs <= maxTapDurationMs;
    }

    private void reset() {
        tracking = false;
        candidate = false;
        downTimeMs = 0L;
        downRawX = 0f;
        downRawY = 0f;
        slopPx = 0f;
        maxTapDurationMs = 0L;
    }

    /** 点按判定结果：isTap 表示是否为有效点按，x/y 为抬起点屏幕坐标。 */
    static final class Result {
        final boolean isTap;
        final float x;
        final float y;

        Result(boolean isTap, float x, float y) {
            this.isTap = isTap;
            this.x = x;
            this.y = y;
        }
    }
}
