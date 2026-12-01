package com.adhook.inspector;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 拾取控制面板：独立小窗口（可触摸、不可获焦），只承担按钮与信息展示。
 *
 * 面板不再嵌在全屏遮罩里，因此宿主页面可以正常滚动；点按拾取由 Activity 触摸 hook 负责。
 */
final class InspectorPanel extends LinearLayout {

    interface Actions {
        void onSelectParent();

        void onSelectChild();

        void onCycleCandidate();

        void onToggleCollapseTest();

        void onSaveRule();

        void onOpenRules();

        void onExit();
    }

    private final Activity activity;
    private final Actions actions;
    private final WindowManager windowManager;
    private final WindowManager.LayoutParams windowParams;
    private final float density;
    private final TextView tvInfo;
    private final TextView tvCollapse;
    private final TextView tvDragHint;
    private boolean attached;
    private int bottomOffsetDp;
    private float dragStartRawY;
    private int dragStartOffsetDp;
    private boolean dragging;

    InspectorPanel(Activity activity, Actions actions) {
        super(activity);
        this.activity = activity;
        this.actions = actions;
        this.windowManager = activity.getWindowManager();
        this.density = activity.getResources().getDisplayMetrics().density;
        setOrientation(LinearLayout.VERTICAL);
        setBackground(InspectorUi.panelBackground(activity));
        setPadding(InspectorUi.dp(activity, 12), InspectorUi.dp(activity, 8),
                InspectorUi.dp(activity, 12), InspectorUi.dp(activity, 10));
        setElevation(InspectorUi.dp(activity, 12));

        windowParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                android.graphics.PixelFormat.TRANSLUCENT);
        windowParams.gravity = Gravity.BOTTOM | Gravity.START;

        LinearLayout dragHeader = new LinearLayout(activity);
        dragHeader.setOrientation(LinearLayout.VERTICAL);
        dragHeader.setGravity(Gravity.CENTER_HORIZONTAL);
        dragHeader.setPadding(0, 0, 0, InspectorUi.dp(activity, 4));

        View handleLine = new View(activity);
        GradientDrawable handleBg = new GradientDrawable();
        handleBg.setColor(Color.parseColor("#80FFFFFF"));
        handleBg.setCornerRadius(InspectorUi.dp(activity, 2));
        handleLine.setBackground(handleBg);
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(
                InspectorUi.dp(activity, 40), InspectorUi.dp(activity, 4));
        handleLp.bottomMargin = InspectorUi.dp(activity, 6);
        dragHeader.addView(handleLine, handleLp);

        LinearLayout infoRow = new LinearLayout(activity);
        infoRow.setOrientation(LinearLayout.HORIZONTAL);
        infoRow.setGravity(Gravity.CENTER_VERTICAL);
        tvInfo = new TextView(activity);
        tvInfo.setTextColor(Color.WHITE);
        tvInfo.setTextSize(12);
        tvInfo.setText("点一下屏幕上的广告 View 即可选中");
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        infoRow.addView(tvInfo, infoLp);
        tvDragHint = new TextView(activity);
        tvDragHint.setText("按住可拖动");
        tvDragHint.setTextSize(10);
        tvDragHint.setTextColor(InspectorUi.color(InspectorUi.TEXT_MUTED));
        infoRow.addView(tvDragHint);
        dragHeader.addView(infoRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        dragHeader.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    dragStartRawY = event.getRawY();
                    dragStartOffsetDp = bottomOffsetDp;
                    dragging = true;
                    return true;
                }
                case MotionEvent.ACTION_MOVE -> {
                    if (!dragging) return false;
                    float deltaPx = dragStartRawY - event.getRawY();
                    int deltaDp = Math.round(deltaPx / density);
                    int maxDp = Math.max(0, activity.getResources().getDisplayMetrics().heightPixels / 3
                            / Math.max(1, (int) density));
                    int next = Math.max(0, Math.min(maxDp, dragStartOffsetDp + deltaDp));
                    bottomOffsetDp = next;
                    windowParams.y = Math.round(next * density);
                    try {
                        windowManager.updateViewLayout(this, windowParams);
                    } catch (Throwable ignored) {
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false;
                    return true;
                }
                default -> {
                    return false;
                }
            }
        });
        addView(dragHeader, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout row1 = new LinearLayout(activity);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);
        row1.setPadding(0, InspectorUi.dp(activity, 4), 0, 0);
        TextView btnParent = actionButton("选父级", "#455A64", 1.0f, 34);
        btnParent.setOnClickListener(v -> actions.onSelectParent());
        TextView btnChild = actionButton("选子级", "#37474F", 1.0f, 34);
        btnChild.setOnClickListener(v -> actions.onSelectChild());
        TextView btnNext = actionButton("切换", "#5C6BC0", 1.0f, 34);
        btnNext.setOnClickListener(v -> actions.onCycleCandidate());
        tvCollapse = actionButton("折叠测试", "#E65100", 1.0f, 34);
        tvCollapse.setOnClickListener(v -> actions.onToggleCollapseTest());
        row1.addView(btnParent);
        row1.addView(btnChild);
        row1.addView(btnNext);
        row1.addView(tvCollapse);
        addView(row1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout row2 = new LinearLayout(activity);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        row2.setPadding(0, InspectorUi.dp(activity, 6), 0, 0);
        TextView btnSave = actionButton("屏蔽并保存", InspectorUi.ACCENT, 1.3f, 36);
        btnSave.setOnClickListener(v -> actions.onSaveRule());
        TextView btnRules = actionButton("规则", "#00838F", 0.9f, 36);
        btnRules.setOnClickListener(v -> actions.onOpenRules());
        TextView btnExit = actionButton("退出", "#424242", 0.8f, 36);
        btnExit.setOnClickListener(v -> actions.onExit());
        row2.addView(btnSave);
        row2.addView(btnRules);
        row2.addView(btnExit);
        addView(row2, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets system = insets.getInsets(android.view.WindowInsets.Type.systemBars());
            setPadding(InspectorUi.dp(activity, 12) + system.left,
                    InspectorUi.dp(activity, 8),
                    InspectorUi.dp(activity, 12) + system.right,
                    InspectorUi.dp(activity, 10) + system.bottom);
            return insets;
        });
    }

    boolean attach() {
        if (attached || activity.isFinishing()) return attached;
        try {
            windowParams.y = Math.round(bottomOffsetDp * density);
            windowManager.addView(this, windowParams);
            attached = true;
            requestApplyInsets();
        } catch (Throwable failure) {
            com.adhook.core.AdHookLog.w("[VisualInspector] panel attach failed: " + failure.getMessage());
        }
        return attached;
    }

    void detach() {
        if (!attached) return;
        attached = false;
        try {
            windowManager.removeView(this);
        } catch (Throwable ignored) {
        }
        try {
            if (getParent() instanceof ViewGroup group) group.removeView(this);
        } catch (Throwable ignored) {
        }
    }

    boolean isAttached() {
        return attached;
    }

    void updateInfo(String info) {
        if (tvInfo == null) return;
        tvInfo.setText(info);
    }

    /** 测试/诊断用：当前信息文本。 */
    String infoTextForTest() {
        return tvInfo == null ? "" : tvInfo.getText().toString();
    }

    void setCollapseState(boolean collapsed) {
        if (tvCollapse == null) return;
        tvCollapse.setText(collapsed ? "撤销折叠" : "折叠测试");
    }

    private TextView actionButton(String text, String colorHex, float weight, int heightDp) {
        TextView button = new TextView(activity);
        button.setText(text);
        button.setTextSize(11);
        button.setTextColor(Color.WHITE);
        button.setGravity(Gravity.CENTER);
        button.setTypeface(null, Typeface.NORMAL);
        button.setPadding(InspectorUi.dp(activity, 4), InspectorUi.dp(activity, 4),
                InspectorUi.dp(activity, 4), InspectorUi.dp(activity, 4));
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(Color.parseColor(colorHex));
        drawable.setCornerRadius(InspectorUi.dp(activity, 6));
        button.setBackground(drawable);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, InspectorUi.dp(activity, heightDp), weight);
        lp.rightMargin = InspectorUi.dp(activity, 4);
        button.setLayoutParams(lp);
        return button;
    }
}
