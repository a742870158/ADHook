package com.adhook.inspector;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.adhook.config.model.CustomRule;
import com.adhook.config.model.RuleAnchors;
import com.adhook.core.AdHookLog;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 宿主内拾取规则面板：查看/启停/删除本包 picker 规则，并支持撤销上一步保存。
 *
 * 所有 Provider 读写都在后台线程完成，主线程只负责渲染；失败不乐观显示成功。
 */
final class InspectorRulesPanel {

    interface Listener {
        /** 面板关闭后回到拾取面板。 */
        void onClosed();
    }

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "adhook-inspector-rules");
        thread.setDaemon(true);
        return thread;
    });

    private final Activity activity;
    private final String packageName;
    private final String lastSavedRuleId;
    private final Listener listener;
    private final Dialog dialog;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final LinearLayout listContainer;
    private final TextView tvStatus;
    private boolean loading;

    private InspectorRulesPanel(Activity activity, String packageName, String lastSavedRuleId, Listener listener) {
        this.activity = activity;
        this.packageName = packageName;
        this.lastSavedRuleId = lastSavedRuleId;
        this.listener = listener;
        this.dialog = new Dialog(activity);
        this.listContainer = new LinearLayout(activity);
        this.tvStatus = new TextView(activity);
    }

    static InspectorRulesPanel show(Activity activity, String packageName, String lastSavedRuleId, Listener listener) {
        InspectorRulesPanel panel = new InspectorRulesPanel(activity, packageName, lastSavedRuleId, listener);
        panel.display();
        return panel;
    }

    private void display() {
        try {
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                WindowManager.LayoutParams lp = window.getAttributes();
                lp.dimAmount = 0.55f;
                window.setAttributes(lp);
            }
            dialog.setCanceledOnTouchOutside(true);
            dialog.setContentView(buildContent());
            if (dialog.getWindow() != null) {
                dialog.getWindow().getDecorView().setTag(InspectorUi.OWN_TAG);
            }
            dialog.setOnDismissListener(ignored -> {
                if (listener != null) listener.onClosed();
            });
            dialog.show();
            if (dialog.getWindow() != null) {
                dialog.getWindow().setLayout(
                        (int) (activity.getResources().getDisplayMetrics().widthPixels * 0.94f),
                        ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            reload();
        } catch (Throwable failure) {
            AdHookLog.w("[VisualInspector] rules panel failed: " + failure.getMessage());
            if (listener != null) listener.onClosed();
        }
    }

    void dismiss() {
        try {
            dialog.dismiss();
        } catch (Throwable ignored) {
        }
    }

    boolean isShowing() {
        try {
            return dialog.isShowing();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private View buildContent() {
        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(InspectorUi.cardBackground(activity));
        card.setPadding(InspectorUi.dp(activity, 16), InspectorUi.dp(activity, 16),
                InspectorUi.dp(activity, 16), InspectorUi.dp(activity, 16));
        scroll.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(activity);
        title.setText("拾取规则");
        title.setTextSize(16);
        title.setTextColor(Color.WHITE);
        title.setTypeface(null, Typeface.BOLD);
        card.addView(title);

        TextView subtitle = new TextView(activity);
        subtitle.setText(packageName);
        subtitle.setTextSize(11);
        subtitle.setTextColor(InspectorUi.color(InspectorUi.TEXT_MUTED));
        subtitle.setPadding(0, InspectorUi.dp(activity, 2), 0, InspectorUi.dp(activity, 8));
        card.addView(subtitle);

        tvStatus.setText("加载中…");
        tvStatus.setTextSize(12);
        tvStatus.setTextColor(InspectorUi.color(InspectorUi.TEXT_MUTED));
        card.addView(tvStatus);

        listContainer.setOrientation(LinearLayout.VERTICAL);
        card.addView(listContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        footer.setPadding(0, InspectorUi.dp(activity, 14), 0, 0);

        TextView btnUndo = textButton("撤销上一步", InspectorUi.color(InspectorUi.ACTION));
        btnUndo.setVisibility(lastSavedRuleId != null && !lastSavedRuleId.isEmpty() ? View.VISIBLE : View.GONE);
        btnUndo.setOnClickListener(v -> deleteRule(lastSavedRuleId, true));

        TextView btnClose = textButton("关闭", InspectorUi.color(InspectorUi.TEXT_MUTED));
        btnClose.setOnClickListener(v -> dismiss());

        footer.addView(btnUndo);
        footer.addView(btnClose);
        card.addView(footer);
        return scroll;
    }

    private void reload() {
        if (loading) return;
        loading = true;
        tvStatus.setVisibility(View.VISIBLE);
        tvStatus.setText("加载中…");
        EXECUTOR.execute(() -> {
            List<CustomRule> rules;
            try {
                rules = InspectorRulePanelClient.listPickerRules(packageName);
            } catch (Throwable failure) {
                AdHookLog.w("[VisualInspector] list rules failed: " + failure.getMessage());
                rules = java.util.Collections.emptyList();
            }
            List<CustomRule> loaded = rules;
            mainHandler.post(() -> {
                loading = false;
                renderRules(loaded);
            });
        });
    }

    private void renderRules(List<CustomRule> rules) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        listContainer.removeAllViews();
        if (rules.isEmpty()) {
            tvStatus.setVisibility(View.VISIBLE);
            tvStatus.setText("暂无拾取规则；点选页面元素后「屏蔽并保存」即可创建。");
            return;
        }
        tvStatus.setVisibility(View.VISIBLE);
        tvStatus.setText("共 " + rules.size() + " 条本机拾取规则");
        for (CustomRule rule : rules) {
            listContainer.addView(buildRow(rule));
        }
    }

    private View buildRow(CustomRule rule) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(InspectorUi.rounded(activity, InspectorUi.MINI_BG, 8f, InspectorUi.MINI_BORDER));
        row.setPadding(InspectorUi.dp(activity, 10), InspectorUi.dp(activity, 8),
                InspectorUi.dp(activity, 10), InspectorUi.dp(activity, 8));
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = InspectorUi.dp(activity, 8);
        row.setLayoutParams(rowLp);

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView name = new TextView(activity);
        name.setText(rule.getName() != null ? rule.getName() : "未命名规则");
        name.setTextSize(13);
        name.setTextColor(Color.WHITE);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        header.addView(name, nameLp);

        Switch toggle = new Switch(activity);
        toggle.setChecked(rule.isEnabled());
        toggle.setOnCheckedChangeListener((android.widget.CompoundButton buttonView, boolean isChecked) ->
                setRuleEnabled(rule, isChecked, toggle));
        header.addView(toggle);

        TextView delete = textButton("删除", InspectorUi.color(InspectorUi.DANGER_TEXT));
        delete.setPadding(InspectorUi.dp(activity, 8), InspectorUi.dp(activity, 4),
                InspectorUi.dp(activity, 4), InspectorUi.dp(activity, 4));
        delete.setOnClickListener(v -> confirmDelete(rule));
        header.addView(delete);

        row.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView detail = new TextView(activity);
        detail.setText(describeRule(rule));
        detail.setTextSize(11);
        detail.setTextColor(InspectorUi.color(InspectorUi.TEXT_MUTED));
        detail.setPadding(0, InspectorUi.dp(activity, 4), 0, 0);
        detail.setMaxLines(2);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(detail);
        return row;
    }

    private void setRuleEnabled(CustomRule rule, boolean enabled, Switch toggle) {
        if (rule.isEnabled() == enabled) return;
        toggle.setEnabled(false);
        EXECUTOR.execute(() -> {
            boolean ok = InspectorRulePanelClient.setCustomRuleEnabled(packageName, rule.getId(), enabled);
            mainHandler.post(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                toggle.setEnabled(true);
                if (!ok) {
                    toggle.setChecked(rule.isEnabled());
                    toast("操作失败，请稍后重试");
                    return;
                }
                rule.setEnabled(enabled);
                toast(enabled ? "已启用该规则" : "已停用该规则");
            });
        });
    }

    private void confirmDelete(CustomRule rule) {
        InspectorConfirmDialog.show(activity, "删除规则", "确认删除「" + safeName(rule) + "」？",
                () -> deleteRule(rule.getId(), false));
    }

    private void deleteRule(String ruleId, boolean undo) {
        if (ruleId == null || ruleId.isEmpty()) return;
        EXECUTOR.execute(() -> {
            boolean ok = InspectorRulePanelClient.deleteCustomRule(packageName, ruleId);
            mainHandler.post(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (!ok) {
                    toast("删除失败，请稍后重试");
                    return;
                }
                toast(undo ? "已撤销上一步保存的规则" : "已删除该规则");
                reload();
            });
        });
    }

    private String describeRule(CustomRule rule) {
        StringBuilder builder = new StringBuilder();
        switch (rule.getType() == null ? "" : rule.getType()) {
            case CustomRule.TYPE_TEXT -> builder.append("文本「").append(rule.getTargetValue()).append('」');
            case CustomRule.TYPE_RES_ID -> builder.append("ID @").append(rule.getTargetValue());
            default -> builder.append("类名 ").append(rule.getTargetValue());
        }
        int depth = rule.getParentDepth();
        if (depth == CustomRule.PARENT_DEPTH_AUTO_ITEM) builder.append(" · 整行条目");
        else if (depth > 0) builder.append(" · 回溯 ").append(depth).append(" 层");
        else builder.append(" · 仅自身");
        if (rule.getActivityFilter() != null && !rule.getActivityFilter().isEmpty()) {
            builder.append(" · 仅本页");
        }
        if (RuleAnchors.getParentResId(rule) != null && !RuleAnchors.getParentResId(rule).isEmpty()) {
            builder.append(" · 容器内");
        }
        if (!rule.isEnabled()) builder.append(" · 已停用");
        return builder.toString();
    }

    private TextView textButton(String text, int color) {
        TextView button = new TextView(activity);
        button.setText(text);
        button.setTextSize(12);
        button.setTextColor(color);
        button.setGravity(Gravity.CENTER);
        button.setPadding(InspectorUi.dp(activity, 10), InspectorUi.dp(activity, 6),
                InspectorUi.dp(activity, 10), InspectorUi.dp(activity, 6));
        return button;
    }

    private void toast(String message) {
        try {
            android.widget.Toast.makeText(activity, message, android.widget.Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }

    static String safeName(CustomRule rule) {
        String name = rule.getName();
        return name == null || name.trim().isEmpty() ? "未命名规则" : name;
    }

    /** 删除二次确认；与拾取器其它弹窗一致打 OWN_TAG，避免被自身弹窗跟踪。 */
    static final class InspectorConfirmDialog {
        private InspectorConfirmDialog() {
        }

        static void show(Activity activity, String title, String message, Runnable onConfirm) {
            try {
                Dialog dialog = new Dialog(activity);
                dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
                Window window = dialog.getWindow();
                if (window != null) {
                    window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                }
                LinearLayout card = new LinearLayout(activity);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(InspectorUi.cardBackground(activity));
                card.setPadding(InspectorUi.dp(activity, 16), InspectorUi.dp(activity, 14),
                        InspectorUi.dp(activity, 16), InspectorUi.dp(activity, 14));

                TextView tvTitle = new TextView(activity);
                tvTitle.setText(title);
                tvTitle.setTextSize(15);
                tvTitle.setTextColor(Color.WHITE);
                tvTitle.setTypeface(null, Typeface.BOLD);
                card.addView(tvTitle);

                TextView tvMessage = new TextView(activity);
                tvMessage.setText(message);
                tvMessage.setTextSize(12);
                tvMessage.setTextColor(InspectorUi.color(InspectorUi.TEXT_MUTED));
                tvMessage.setPadding(0, InspectorUi.dp(activity, 8), 0, InspectorUi.dp(activity, 4));
                card.addView(tvMessage);

                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.END);
                row.setPadding(0, InspectorUi.dp(activity, 10), 0, 0);

                TextView cancel = new TextView(activity);
                cancel.setText("取消");
                cancel.setTextSize(12);
                cancel.setTextColor(InspectorUi.color(InspectorUi.TEXT_MUTED));
                cancel.setPadding(InspectorUi.dp(activity, 10), InspectorUi.dp(activity, 6),
                        InspectorUi.dp(activity, 10), InspectorUi.dp(activity, 6));
                cancel.setOnClickListener(v -> dialog.dismiss());

                TextView confirm = new TextView(activity);
                confirm.setText("删除");
                confirm.setTextSize(12);
                confirm.setTextColor(Color.WHITE);
                confirm.setPadding(InspectorUi.dp(activity, 12), InspectorUi.dp(activity, 6),
                        InspectorUi.dp(activity, 12), InspectorUi.dp(activity, 6));
                confirm.setBackground(InspectorUi.rounded(activity, InspectorUi.DANGER, 6f, null));
                confirm.setOnClickListener(v -> {
                    dialog.dismiss();
                    onConfirm.run();
                });
                row.addView(cancel);
                row.addView(confirm);
                card.addView(row);

                dialog.setContentView(card);
                if (dialog.getWindow() != null) {
                    dialog.getWindow().getDecorView().setTag(InspectorUi.OWN_TAG);
                    dialog.getWindow().setLayout(
                            (int) (activity.getResources().getDisplayMetrics().widthPixels * 0.86f),
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                }
                dialog.show();
            } catch (Throwable failure) {
                AdHookLog.w("[VisualInspector] confirm dialog failed: " + failure.getMessage());
            }
        }
    }
}
