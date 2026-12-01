package com.adhook.inspector;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.adhook.config.model.CustomRule;

/**
 * 深色规则保存弹窗：匹配特征 / 折叠范围 / 生效页面 / 结构约束 / 名称，
 * 并支持「保存并继续」与「保存并查看」。
 *
 * 使用系统 Dialog（而非嵌进全屏遮罩），以便在 Activity、Dialog、PopupWindow 之上都能正常显示，
 * 键盘与返回键也由窗口系统处理。
 */
final class InspectorSaveDialog {

    interface Listener {
        void onSave(InspectorRuleDraft draft, boolean openDetailAfterSave, boolean closeTargetWindow);

        void onCancel();
    }

    private final Activity activity;
    private final InspectorRuleDraft draft;
    private final boolean targetWindowClosable;
    private final String targetWindowLabel;
    private final Listener listener;
    private final Dialog dialog;

    private TextView btnModeText;
    private TextView btnModeResId;
    private TextView btnModeClass;
    private TextView btnScopeItem;
    private TextView btnScopeSelf;
    private TextView btnActivityCurrent;
    private TextView btnActivityAll;
    private TextView btnAnchorOff;
    private TextView btnAnchorOn;
    private TextView tvTargetPreview;
    private TextView tvDangerWarning;
    private TextView tvAnchorHint;
    private CheckBox cbCloseTarget;
    private EditText inputName;
    private Button btnSaveContinue;
    private Button btnSaveView;
    private boolean nameEdited;
    private boolean sealed;

    private InspectorSaveDialog(Activity activity, InspectorRuleDraft draft, boolean targetWindowClosable,
                                String targetWindowLabel, Listener listener) {
        this.activity = activity;
        this.draft = draft;
        this.targetWindowClosable = targetWindowClosable;
        this.targetWindowLabel = targetWindowLabel != null ? targetWindowLabel : "";
        this.listener = listener;
        this.dialog = new Dialog(activity);
    }

    static InspectorSaveDialog show(Activity activity, InspectorRuleDraft draft, boolean targetWindowClosable,
                                    String targetWindowLabel, Listener listener) {
        InspectorSaveDialog panel = new InspectorSaveDialog(activity, draft, targetWindowClosable,
                targetWindowLabel, listener);
        panel.display();
        return panel;
    }

    private void display() {
        try {
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
                window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                WindowManager.LayoutParams lp = window.getAttributes();
                lp.dimAmount = 0.55f;
                window.setAttributes(lp);
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
            dialog.setCanceledOnTouchOutside(true);
            dialog.setContentView(buildContent());
            if (dialog.getWindow() != null) {
                dialog.getWindow().getDecorView().setTag(InspectorUi.OWN_TAG);
            }
            dialog.setOnDismissListener(ignored -> {
                if (!sealed) {
                    sealed = true;
                    listener.onCancel();
                }
            });
            dialog.show();
            Window shown = dialog.getWindow();
            if (shown != null) {
                shown.setLayout(
                        (int) (activity.getResources().getDisplayMetrics().widthPixels * 0.94f),
                        ViewGroup.LayoutParams.WRAP_CONTENT);
            }
        } catch (Throwable failure) {
            com.adhook.core.AdHookLog.w("[VisualInspector] save dialog failed: " + failure.getMessage());
            sealed = true;
            listener.onCancel();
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
        card.setOnClickListener(v -> {
        });
        scroll.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(activity);
        title.setText("保存自定义屏蔽规则");
        title.setTextSize(16);
        title.setTextColor(Color.WHITE);
        title.setTypeface(null, Typeface.BOLD);
        card.addView(title);

        addSectionLabel(card, "选择匹配特征模式：");
        LinearLayout modeRow = new LinearLayout(activity);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeRow.setGravity(Gravity.CENTER_VERTICAL);
        btnModeText = createSegmentButton("文本匹配" + (draft.hasText() ? " (推荐)" : ""), 1.1f);
        btnModeResId = createSegmentButton("资源 ID", 0.9f);
        btnModeClass = createSegmentButton("控件类名", 0.9f);
        btnModeText.setEnabled(draft.hasText());
        btnModeResId.setEnabled(draft.hasResEntry());
        btnModeText.setOnClickListener(v -> {
            draft.setType(CustomRule.TYPE_TEXT);
            refreshState(true);
        });
        btnModeResId.setOnClickListener(v -> {
            draft.setType(CustomRule.TYPE_RES_ID);
            refreshState(true);
        });
        btnModeClass.setOnClickListener(v -> {
            draft.setType(CustomRule.TYPE_CLASS_NAME);
            refreshState(true);
        });
        modeRow.addView(btnModeText);
        modeRow.addView(btnModeResId);
        modeRow.addView(btnModeClass);
        card.addView(modeRow);

        if (draft.showScopeOptions()) {
            addSectionLabel(card, "折叠目标生效范围：");
            LinearLayout scopeRow = new LinearLayout(activity);
            scopeRow.setOrientation(LinearLayout.HORIZONTAL);
            scopeRow.setGravity(Gravity.CENTER_VERTICAL);
            String itemTitle = draft.depthToSelected() > 0
                    ? ("折叠选中的整行卡片" + (draft.depthToSelected() > 1 ? " (回溯" + draft.depthToSelected() + "层)" : ""))
                    : "折叠整行条目";
            btnScopeItem = createSegmentButton(itemTitle + " (推荐)", 1.3f);
            btnScopeSelf = createSegmentButton("仅隐藏局部控件", 0.9f);
            btnScopeItem.setOnClickListener(v -> {
                draft.setDepth(draft.depthToSelected() > 0 ? draft.depthToSelected() : InspectorRuleDraft.DEPTH_AUTO_ITEM);
                refreshState(true);
            });
            btnScopeSelf.setOnClickListener(v -> {
                draft.setDepth(InspectorRuleDraft.DEPTH_SELF);
                refreshState(true);
            });
            scopeRow.addView(btnScopeItem);
            scopeRow.addView(btnScopeSelf);
            card.addView(scopeRow);

            TextView scopeHint = new TextView(activity);
            scopeHint.setTextSize(11);
            scopeHint.setTextColor(InspectorUi.color(InspectorUi.WARNING));
            scopeHint.setPadding(0, InspectorUi.dp(activity, 6), 0, 0);
            scopeHint.setText("提示：仅隐藏文字会残留图标与箭头，建议选【折叠整行卡片】彻底消除。");
            card.addView(scopeHint);
        }

        addSectionLabel(card, "生效页面：");
        LinearLayout pageRow = new LinearLayout(activity);
        pageRow.setOrientation(LinearLayout.HORIZONTAL);
        pageRow.setGravity(Gravity.CENTER_VERTICAL);
        String activityLabel = shortActivityName(draft.activityClass());
        btnActivityCurrent = createSegmentButton(activityLabel.isEmpty() ? "仅当前页面 (推荐)" : "仅本页 " + activityLabel, 1.2f);
        btnActivityAll = createSegmentButton("全部页面", 0.9f);
        btnActivityCurrent.setEnabled(!draft.activityClass().isEmpty());
        btnActivityCurrent.setOnClickListener(v -> {
            draft.setActivityFilterEnabled(true);
            refreshState(false);
        });
        btnActivityAll.setOnClickListener(v -> {
            draft.setActivityFilterEnabled(false);
            refreshState(false);
        });
        pageRow.addView(btnActivityCurrent);
        pageRow.addView(btnActivityAll);
        card.addView(pageRow);

        addSectionLabel(card, "结构约束（可选）：");
        LinearLayout anchorRow = new LinearLayout(activity);
        anchorRow.setOrientation(LinearLayout.HORIZONTAL);
        anchorRow.setGravity(Gravity.CENTER_VERTICAL);
        String anchorLabel = shortResEntry(draft.suggestedParentResId());
        btnAnchorOff = createSegmentButton("不限定容器", 1.0f);
        btnAnchorOn = createSegmentButton(anchorLabel.isEmpty() ? "仅限父容器" : "仅限容器 " + anchorLabel, 1.2f);
        btnAnchorOn.setEnabled(draft.hasParentResId());
        btnAnchorOff.setOnClickListener(v -> {
            draft.setParentResIdEnabled(false);
            refreshState(false);
        });
        btnAnchorOn.setOnClickListener(v -> {
            draft.setParentResIdEnabled(true);
            refreshState(false);
        });
        anchorRow.addView(btnAnchorOff);
        anchorRow.addView(btnAnchorOn);
        card.addView(anchorRow);

        tvAnchorHint = new TextView(activity);
        tvAnchorHint.setTextSize(11);
        tvAnchorHint.setTextColor(InspectorUi.color(InspectorUi.TEXT_MUTED));
        tvAnchorHint.setPadding(0, InspectorUi.dp(activity, 4), 0, 0);
        card.addView(tvAnchorHint);

        tvTargetPreview = new TextView(activity);
        tvTargetPreview.setTextSize(12);
        tvTargetPreview.setTextColor(InspectorUi.color("#67E8F9"));
        tvTargetPreview.setMaxLines(2);
        tvTargetPreview.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tvTargetPreview.setPadding(InspectorUi.dp(activity, 10), InspectorUi.dp(activity, 8),
                InspectorUi.dp(activity, 10), InspectorUi.dp(activity, 8));
        tvTargetPreview.setBackground(InspectorUi.rounded(activity, InspectorUi.PREVIEW_BG, 6f, InspectorUi.PREVIEW_BORDER));
        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        previewLp.topMargin = InspectorUi.dp(activity, 10);
        previewLp.bottomMargin = InspectorUi.dp(activity, 6);
        card.addView(tvTargetPreview, previewLp);

        tvDangerWarning = new TextView(activity);
        tvDangerWarning.setTextSize(11);
        tvDangerWarning.setTextColor(InspectorUi.color(InspectorUi.DANGER_TEXT));
        tvDangerWarning.setPadding(InspectorUi.dp(activity, 10), InspectorUi.dp(activity, 8),
                InspectorUi.dp(activity, 10), InspectorUi.dp(activity, 8));
        tvDangerWarning.setBackground(InspectorUi.rounded(activity, "#33B91C1C", 6f, "#DC2626"));
        tvDangerWarning.setVisibility(View.GONE);
        card.addView(tvDangerWarning);

        addSectionLabel(card, "规则名称：");
        inputName = new EditText(activity);
        inputName.setHint("输入规则名称");
        inputName.setSingleLine(true);
        inputName.setTextSize(14);
        inputName.setTextColor(Color.WHITE);
        inputName.setHintTextColor(InspectorUi.color(InspectorUi.TEXT_HINT));
        inputName.setPadding(InspectorUi.dp(activity, 12), InspectorUi.dp(activity, 10),
                InspectorUi.dp(activity, 12), InspectorUi.dp(activity, 10));
        inputName.setBackground(InspectorUi.inputBackground(activity));
        inputName.setText(draft.name());
        inputName.addTextChangedListener((TextWatcher) new SimpleTextWatcher() {
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (inputName.hasFocus()) nameEdited = true;
            }
        });
        card.addView(inputName);

        if (targetWindowClosable) {
            cbCloseTarget = new CheckBox(activity);
            cbCloseTarget.setText("保存后关闭该" + targetWindowLabel);
            cbCloseTarget.setTextSize(12);
            cbCloseTarget.setTextColor(InspectorUi.color(InspectorUi.TEXT_MUTED));
            cbCloseTarget.setChecked(true);
            LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            closeLp.topMargin = InspectorUi.dp(activity, 8);
            card.addView(cbCloseTarget, closeLp);
        }

        LinearLayout btnRow = new LinearLayout(activity);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        btnRow.setPadding(0, InspectorUi.dp(activity, 16), 0, 0);

        TextView btnCancel = new TextView(activity);
        btnCancel.setText("取消");
        btnCancel.setTextSize(13);
        btnCancel.setTextColor(InspectorUi.color(InspectorUi.TEXT_MUTED));
        btnCancel.setPadding(InspectorUi.dp(activity, 12), InspectorUi.dp(activity, 9),
                InspectorUi.dp(activity, 12), InspectorUi.dp(activity, 9));
        btnCancel.setOnClickListener(v -> {
            sealed = true;
            listener.onCancel();
            dismiss();
        });

        btnSaveContinue = new Button(activity);
        btnSaveContinue.setText("保存并继续");
        btnSaveContinue.setTextSize(12);
        btnSaveContinue.setTextColor(Color.WHITE);
        btnSaveContinue.setAllCaps(false);
        btnSaveContinue.setPadding(InspectorUi.dp(activity, 12), InspectorUi.dp(activity, 8),
                InspectorUi.dp(activity, 12), InspectorUi.dp(activity, 8));
        btnSaveContinue.setBackground(InspectorUi.rounded(activity, InspectorUi.ACTION, 8f, null));
        LinearLayout.LayoutParams continueLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        continueLp.rightMargin = InspectorUi.dp(activity, 8);
        btnSaveContinue.setLayoutParams(continueLp);
        btnSaveContinue.setOnClickListener(v -> submit(false));

        btnSaveView = new Button(activity);
        btnSaveView.setText("保存并查看");
        btnSaveView.setTextSize(12);
        btnSaveView.setTextColor(Color.WHITE);
        btnSaveView.setAllCaps(false);
        btnSaveView.setPadding(InspectorUi.dp(activity, 12), InspectorUi.dp(activity, 8),
                InspectorUi.dp(activity, 12), InspectorUi.dp(activity, 8));
        btnSaveView.setBackground(InspectorUi.rounded(activity, InspectorUi.ACCENT, 8f, null));
        btnSaveView.setOnClickListener(v -> submit(true));

        btnRow.addView(btnCancel);
        btnRow.addView(btnSaveContinue);
        btnRow.addView(btnSaveView);
        card.addView(btnRow);

        refreshState(false);
        return scroll;
    }

    private void submit(boolean openDetailAfterSave) {
        draft.setName(inputName.getText().toString().trim());
        if (!draft.valid()) {
            if (tvDangerWarning.getVisibility() != View.VISIBLE) {
                tvDangerWarning.setText("规则内容无效，请调整匹配值或名称。");
                tvDangerWarning.setVisibility(View.VISIBLE);
            }
            return;
        }
        boolean closeTarget = cbCloseTarget != null && cbCloseTarget.isChecked();
        sealed = true;
        dismiss();
        listener.onSave(draft, openDetailAfterSave, closeTarget);
    }

    private void refreshState(boolean applyDefaultName) {
        if (btnModeText != null) {
            updateSegmentHighlight(btnModeText, CustomRule.TYPE_TEXT.equals(draft.type()));
            updateSegmentHighlight(btnModeResId, CustomRule.TYPE_RES_ID.equals(draft.type()));
            updateSegmentHighlight(btnModeClass, CustomRule.TYPE_CLASS_NAME.equals(draft.type()));
        }
        if (btnScopeItem != null) {
            updateSegmentHighlight(btnScopeItem, draft.depth() == InspectorRuleDraft.DEPTH_AUTO_ITEM || draft.depth() > 0);
            updateSegmentHighlight(btnScopeSelf, draft.depth() == InspectorRuleDraft.DEPTH_SELF);
        }
        if (btnActivityCurrent != null) {
            updateSegmentHighlight(btnActivityCurrent, draft.isActivityFilterEnabled());
            updateSegmentHighlight(btnActivityAll, !draft.isActivityFilterEnabled());
        }
        if (btnAnchorOff != null) {
            updateSegmentHighlight(btnAnchorOff, !draft.isParentResIdEnabled());
            updateSegmentHighlight(btnAnchorOn, draft.isParentResIdEnabled());
        }
        if (tvAnchorHint != null) {
            String suggested = shortResEntry(draft.suggestedParentResId());
            if (suggested.isEmpty()) {
                tvAnchorHint.setText("当前节点没有可用的父容器资源 ID，已隐藏该约束。");
            } else if (!draft.isParentResIdEnabled()) {
                tvAnchorHint.setText("开启后仅折叠容器内的匹配项，可减少同文案误伤。");
            } else {
                tvAnchorHint.setText("仅命中父容器「" + suggested + "」内的元素。");
            }
        }

        switch (draft.type()) {
            case CustomRule.TYPE_TEXT -> tvTargetPreview.setText("匹配文案: \"" + draft.targetValue() + "\"");
            case CustomRule.TYPE_RES_ID -> tvTargetPreview.setText("匹配 ID: @" + draft.targetValue());
            default -> tvTargetPreview.setText("匹配类名: " + draft.targetValue());
        }

        boolean dangerous = draft.isDangerousClassName();
        if (dangerous) {
            tvDangerWarning.setVisibility(View.VISIBLE);
            tvDangerWarning.setText("通用容器类名，按类名折叠将误杀同类条目，已禁止保存。");
        } else {
            tvDangerWarning.setVisibility(View.GONE);
        }
        boolean valid = draft.valid();
        btnSaveContinue.setEnabled(valid);
        btnSaveView.setEnabled(valid);
        int disabledColor = InspectorUi.color("#4B5563");
        btnSaveContinue.setBackground(InspectorUi.rounded(activity, valid ? InspectorUi.ACTION : "#4B5563", 8f, null));
        btnSaveView.setBackground(InspectorUi.rounded(activity, valid ? InspectorUi.ACCENT : "#4B5563", 8f, null));
        btnSaveContinue.setTextColor(valid ? Color.WHITE : disabledColor);
        btnSaveView.setTextColor(valid ? Color.WHITE : disabledColor);

        if (applyDefaultName && !nameEdited) {
            inputName.setText(draft.defaultName());
        }
    }

    private void addSectionLabel(LinearLayout parent, String text) {
        TextView label = new TextView(activity);
        label.setText(text);
        label.setTextSize(12);
        label.setTextColor(InspectorUi.color(InspectorUi.TEXT_MUTED));
        label.setPadding(0, InspectorUi.dp(activity, 10), 0, InspectorUi.dp(activity, 4));
        parent.addView(label);
    }

    private TextView createSegmentButton(String text, float weight) {
        TextView button = new TextView(activity);
        button.setText(text);
        button.setTextSize(11);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setEllipsize(android.text.TextUtils.TruncateAt.END);
        button.setPadding(InspectorUi.dp(activity, 4), InspectorUi.dp(activity, 8),
                InspectorUi.dp(activity, 4), InspectorUi.dp(activity, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        lp.rightMargin = InspectorUi.dp(activity, 4);
        button.setLayoutParams(lp);
        return button;
    }

    private void updateSegmentHighlight(TextView button, boolean selected) {
        if (button == null) return;
        GradientDrawable drawable = new GradientDrawable();
        if (selected) {
            drawable.setColor(InspectorUi.color(InspectorUi.ACCENT));
            drawable.setCornerRadius(InspectorUi.dp(activity, 6));
            button.setTextColor(Color.WHITE);
            button.setTypeface(null, Typeface.BOLD);
        } else {
            drawable.setColor(InspectorUi.color(InspectorUi.MINI_BG));
            drawable.setCornerRadius(InspectorUi.dp(activity, 6));
            drawable.setStroke(Math.max(1, InspectorUi.dp(activity, 1)), InspectorUi.color(InspectorUi.MINI_BORDER));
            button.setTextColor(button.isEnabled()
                    ? InspectorUi.color(InspectorUi.TEXT_MUTED) : InspectorUi.color("#4B5563"));
            button.setTypeface(null, Typeface.NORMAL);
        }
        button.setBackground(drawable);
    }

    private static String shortActivityName(String className) {
        if (className == null || className.isEmpty()) return "";
        int dot = className.lastIndexOf('.');
        return dot >= 0 && dot < className.length() - 1 ? className.substring(dot + 1) : className;
    }

    private static String shortResEntry(String value) {
        if (value == null || value.isEmpty()) return "";
        String entry = value;
        int slash = entry.lastIndexOf('/');
        if (slash >= 0 && slash < entry.length() - 1) entry = entry.substring(slash + 1);
        int colon = entry.indexOf(':');
        if (colon >= 0 && colon < entry.length() - 1) entry = entry.substring(colon + 1);
        return entry;
    }

    /** 只关心 onTextChanged 的 TextWatcher 空实现，避免匿名类样板。 */
    private abstract static class SimpleTextWatcher implements TextWatcher {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void afterTextChanged(android.text.Editable s) {
        }
    }
}
