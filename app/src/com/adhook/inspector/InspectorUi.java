package com.adhook.inspector;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;

/**
 * 拾取器共享的尺寸与配色工具，无状态、不持有 Context/View。
 * 仅服务宿主内拾取界面，颜色与既有深色面板保持一致。
 */
final class InspectorUi {

    /** 标记拾取器自己注入的窗口/View 子树，命中测试与弹窗跟踪必须跳过它们。 */
    static final Object OWN_TAG = new Object();

    static final String PANEL_BG = "#E6212121";
    static final String PANEL_BORDER = "#66FFFFFF";
    static final String CARD_BG = "#181F2A";
    static final String CARD_BORDER = "#374151";
    static final String INPUT_BG = "#263238";
    static final String INPUT_BORDER = "#455A64";
    static final String PREVIEW_BG = "#111827";
    static final String PREVIEW_BORDER = "#1F2937";
    static final String TEXT_MUTED = "#9CA3AF";
    static final String TEXT_HINT = "#6B7280";
    static final String ACCENT = "#15803D";
    static final String ACTION = "#0284C7";
    static final String DANGER = "#B91C1C";
    static final String WARNING = "#FDE047";
    static final String DANGER_TEXT = "#FCA5A5";
    static final String MINI_BG = "#1F2937";
    static final String MINI_BORDER = "#374151";

    private InspectorUi() {
    }

    static int dp(Context context, float value) {
        if (context == null) return (int) value;
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics());
    }

    static int color(String hex) {
        return Color.parseColor(hex);
    }

    static GradientDrawable rounded(Context context, String fillHex, float radiusDp, String strokeHex) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color(fillHex));
        drawable.setCornerRadius(dp(context, radiusDp));
        if (strokeHex != null) {
            drawable.setStroke(Math.max(1, dp(context, 1f)), color(strokeHex));
        }
        return drawable;
    }

    static GradientDrawable panelBackground(Context context) {
        return rounded(context, PANEL_BG, 10f, PANEL_BORDER);
    }

    static GradientDrawable cardBackground(Context context) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color(CARD_BG));
        drawable.setCornerRadius(dp(context, 16f));
        drawable.setStroke(Math.max(1, dp(context, 1.2f)), color(CARD_BORDER));
        return drawable;
    }

    static GradientDrawable inputBackground(Context context) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color(INPUT_BG));
        drawable.setCornerRadius(dp(context, 8f));
        drawable.setStroke(Math.max(1, dp(context, 1f)), color(INPUT_BORDER));
        return drawable;
    }
}
