package com.adhook.inspector;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.Gravity;
import android.widget.TextView;

/**
 * 拾取悬浮球：只负责绘制准星/关闭态与点击回调。
 * 窗口参数、拖拽与吸附由 {@link VisualInspector} 统一管理，避免 View 反向持有状态。
 */
final class InspectorFab extends TextView {

    static final int SIZE_DP = 46;

    private final Paint bgPaint;
    private final Paint borderPaint;
    private final Paint reticlePaint;
    private final Paint pointPaint;
    private final Paint closePaint;
    private boolean inspectMode;
    private Runnable onTap;

    InspectorFab(Context context) {
        super(context);
        setWidth(InspectorUi.dp(context, SIZE_DP));
        setHeight(InspectorUi.dp(context, SIZE_DP));
        setGravity(Gravity.CENTER);
        setClickable(true);
        setFocusable(false);
        setElevation(InspectorUi.dp(context, 8));

        bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setStyle(Paint.Style.FILL);
        bgPaint.setColor(Color.parseColor("#E6181F2A"));

        borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(InspectorUi.dp(context, 1.2f));
        borderPaint.setColor(Color.parseColor("#4DFFFFFF"));

        reticlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        reticlePaint.setStyle(Paint.Style.STROKE);
        reticlePaint.setStrokeWidth(InspectorUi.dp(context, 1.8f));
        reticlePaint.setColor(Color.parseColor("#00E5FF"));

        pointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        pointPaint.setStyle(Paint.Style.FILL);
        pointPaint.setColor(Color.parseColor("#00E5FF"));

        closePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        closePaint.setStyle(Paint.Style.STROKE);
        closePaint.setStrokeCap(Paint.Cap.ROUND);
        closePaint.setStrokeWidth(InspectorUi.dp(context, 2.2f));
        closePaint.setColor(Color.WHITE);
    }

    void setOnTap(Runnable listener) {
        onTap = listener;
    }

    void setInspectMode(boolean enabled) {
        if (inspectMode == enabled) return;
        inspectMode = enabled;
        bgPaint.setColor(Color.parseColor(enabled ? "#E6D32F2F" : "#E6181F2A"));
        invalidate();
    }

    boolean isInspectMode() {
        return inspectMode;
    }

    @Override
    public boolean performClick() {
        super.performClick();
        Runnable listener = onTap;
        if (listener != null) listener.run();
        return true;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int size = InspectorUi.dp(getContext(), SIZE_DP);
        setMeasuredDimension(size, size);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float r = (getWidth() - InspectorUi.dp(getContext(), 2.4f)) / 2f;

        canvas.drawCircle(cx, cy, r, bgPaint);
        canvas.drawCircle(cx, cy, r, borderPaint);

        if (inspectMode) {
            float halfCross = InspectorUi.dp(getContext(), 6.5f);
            canvas.drawLine(cx - halfCross, cy - halfCross, cx + halfCross, cy + halfCross, closePaint);
            canvas.drawLine(cx + halfCross, cy - halfCross, cx - halfCross, cy + halfCross, closePaint);
        } else {
            float reticleR = InspectorUi.dp(getContext(), 8.5f);
            canvas.drawCircle(cx, cy, reticleR, reticlePaint);
            float tickStart = reticleR - InspectorUi.dp(getContext(), 1.5f);
            float tickEnd = reticleR + InspectorUi.dp(getContext(), 4f);
            canvas.drawLine(cx, cy - tickStart, cx, cy - tickEnd, reticlePaint);
            canvas.drawLine(cx, cy + tickStart, cx, cy + tickEnd, reticlePaint);
            canvas.drawLine(cx - tickStart, cy, cx - tickEnd, cy, reticlePaint);
            canvas.drawLine(cx + tickStart, cy, cx + tickEnd, cy, reticlePaint);
            canvas.drawCircle(cx, cy, InspectorUi.dp(getContext(), 2f), pointPaint);
        }
    }
}
