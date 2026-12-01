package com.adhook.inspector;

import android.app.Activity;
import android.graphics.Rect;
import android.view.View;
import android.view.WindowManager;

/**
 * 全屏绘制层：只负责高亮红框，窗口不可触摸、不可获焦。
 *
 * 拾取触摸改由 Activity.dispatchTouchEvent hook 处理，因此本层不再拦截任何手势，
 * 宿主页面在拾取模式下仍可滚动、翻页。
 */
final class InspectorDrawLayer extends View {

    private final Activity activity;
    private final PaintHolder paints = new PaintHolder();
    private final Rect highlight = new Rect();
    private boolean attached;
    private boolean highlightVisible;

    InspectorDrawLayer(Activity activity) {
        super(activity);
        this.activity = activity;
        setWillNotDraw(false);
        paints.init(activity);
    }

    boolean isAttached() {
        return attached;
    }

    /** 添加到当前 Activity 的窗口；失败返回 false（拾取仍可继续，只是没有红框）。 */
    boolean attach() {
        if (attached || activity == null || activity.isFinishing()) return attached;
        try {
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    android.graphics.PixelFormat.TRANSLUCENT);
            lp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
            activity.getWindowManager().addView(this, lp);
            attached = true;
            return true;
        } catch (Throwable failure) {
            com.adhook.core.AdHookLog.w("[VisualInspector] draw layer attach failed: " + failure.getMessage());
            return false;
        }
    }

    void detach() {
        if (!attached) return;
        attached = false;
        highlightVisible = false;
        highlight.setEmpty();
        try {
            activity.getWindowManager().removeView(this);
        } catch (Throwable ignored) {
        }
        try {
            if (getParent() instanceof android.view.ViewGroup group) group.removeView(this);
        } catch (Throwable ignored) {
        }
    }

    void setHighlight(View target) {
        if (target == null) {
            clearHighlight();
            return;
        }
        try {
            int[] targetLocation = new int[2];
            target.getLocationOnScreen(targetLocation);
            int[] layerLocation = new int[2];
            getLocationOnScreen(layerLocation);
            int left = targetLocation[0] - layerLocation[0];
            int top = targetLocation[1] - layerLocation[1];
            highlight.set(left, top, left + target.getWidth(), top + target.getHeight());
            highlightVisible = true;
            invalidate();
        } catch (Throwable failure) {
            clearHighlight();
        }
    }

    void clearHighlight() {
        if (!highlightVisible && highlight.isEmpty()) return;
        highlightVisible = false;
        highlight.setEmpty();
        invalidate();
    }

    @Override
    protected void onDraw(android.graphics.Canvas canvas) {
        super.onDraw(canvas);
        if (!highlightVisible || highlight.isEmpty()) return;
        canvas.drawRect(highlight, paints.fill);
        canvas.drawRect(highlight, paints.stroke);
    }

    /** 绘制资源集中在一处，避免每帧分配 Paint。 */
    private static final class PaintHolder {
        final android.graphics.Paint fill = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final android.graphics.Paint stroke = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        void init(Activity activity) {
            fill.setColor(android.graphics.Color.parseColor("#33FF0000"));
            fill.setStyle(android.graphics.Paint.Style.FILL);
            stroke.setColor(android.graphics.Color.RED);
            stroke.setStyle(android.graphics.Paint.Style.STROKE);
            stroke.setStrokeWidth(InspectorUi.dp(activity, 2.5f));
        }
    }
}
