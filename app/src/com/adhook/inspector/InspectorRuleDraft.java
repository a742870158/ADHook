package com.adhook.inspector;

import com.adhook.config.model.CustomRule;
import com.adhook.config.model.RuleAnchors;

/**
 * 保存规则弹窗的纯状态模型：把「选中节点的特征」转换成可编辑草稿，并负责默认值、
 * 危险类名护栏、结构约束与最终规则生成。
 *
 * 不依赖 Android View，可直接单测；View 侧特征由 {@link VisualInspector} 抽取后传入。
 */
final class InspectorRuleDraft {

    static final int DEPTH_SELF = CustomRule.PARENT_DEPTH_SELF;
    static final int DEPTH_AUTO_ITEM = CustomRule.PARENT_DEPTH_AUTO_ITEM;

    private static final int MAX_NAME_LENGTH = 200;
    private static final int MAX_TARGET_LENGTH = 2000;
    private static final int MAX_ACTIVITY_FILTER_LENGTH = 512;
    private static final int MAX_PARENT_RES_ID_LENGTH = 128;

    private final String fullClassName;
    private final String resEntry;
    private final String text;
    private final boolean insideListItem;
    private final int depthToSelected;
    private final String activityClass;
    private final String suggestedParentResId;

    private String type;
    private String targetValue;
    private String name;
    private int depth;
    private String activityFilter;
    private boolean activityFilterEnabled;
    private String parentResId;
    private boolean parentResIdEnabled;

    private InspectorRuleDraft(String fullClassName, String resEntry, String text, int depthToSelected,
                               boolean insideListItem, String suggestedParentResId, String activityClass) {
        this.fullClassName = fullClassName != null ? fullClassName : "";
        this.resEntry = resEntry != null ? resEntry : "";
        this.text = text != null ? text.trim() : "";
        this.insideListItem = insideListItem;
        this.depthToSelected = Math.max(0, depthToSelected);
        this.activityClass = activityClass != null ? activityClass : "";
        this.suggestedParentResId = suggestedParentResId != null ? suggestedParentResId.trim() : "";

        if (!this.text.isEmpty()) {
            type = CustomRule.TYPE_TEXT;
            targetValue = this.text;
        } else if (!this.resEntry.isEmpty()) {
            type = CustomRule.TYPE_RES_ID;
            targetValue = this.resEntry;
        } else {
            type = CustomRule.TYPE_CLASS_NAME;
            targetValue = this.fullClassName;
        }

        // 拾取点本身就在列表项内或选中了父卡片时，才提供「折叠整行」范围。
        depth = showScopeOptions()
                ? (this.depthToSelected > 0 ? this.depthToSelected : DEPTH_AUTO_ITEM)
                : DEPTH_SELF;

        activityFilter = this.activityClass;
        activityFilterEnabled = !this.activityClass.isEmpty();

        parentResId = this.suggestedParentResId;
        parentResIdEnabled = false; // 结构锚是可选收紧项，默认关闭避免改变既有规则语义

        name = defaultName();
    }

    static InspectorRuleDraft create(String fullClassName, String resEntry, String text, int depthToSelected,
                                     boolean insideListItem, String suggestedParentResId, String activityClass) {
        return new InspectorRuleDraft(fullClassName, resEntry, text, depthToSelected,
                insideListItem, suggestedParentResId, activityClass);
    }

    boolean hasText() {
        return !text.isEmpty();
    }

    boolean hasResEntry() {
        return !resEntry.isEmpty();
    }

    boolean showScopeOptions() {
        return insideListItem || depthToSelected > 0;
    }

    String suggestedParentResId() {
        return suggestedParentResId;
    }

    String activityClass() {
        return activityClass;
    }

    String text() {
        return text;
    }

    String resEntry() {
        return resEntry;
    }

    String fullClassName() {
        return fullClassName;
    }

    int depthToSelected() {
        return depthToSelected;
    }

    String name() {
        return name != null ? name : "";
    }

    String type() {
        return type;
    }

    String targetValue() {
        return targetValue != null ? targetValue : "";
    }

    int depth() {
        return depth;
    }

    String activityFilter() {
        return activityFilter != null ? activityFilter : "";
    }

    boolean isActivityFilterEnabled() {
        return activityFilterEnabled && !activityFilter().isEmpty();
    }

    String parentResId() {
        return parentResId != null ? parentResId : "";
    }

    boolean isParentResIdEnabled() {
        return parentResIdEnabled && !parentResId().isEmpty();
    }

    void setActivityFilterEnabled(boolean enabled) {
        activityFilterEnabled = enabled;
    }

    void setParentResIdEnabled(boolean enabled) {
        parentResIdEnabled = enabled && !parentResId().isEmpty();
    }

    void setDepth(int value) {
        if (value == DEPTH_AUTO_ITEM || value == DEPTH_SELF || (value > 0 && value <= 100)) depth = value;
    }

    /** 切换匹配特征；不可用的特征会被忽略，避免出现「无文案却选文本」的无效状态。 */
    void setType(String value) {
        if (CustomRule.TYPE_TEXT.equals(value)) {
            if (text.isEmpty()) return;
            type = CustomRule.TYPE_TEXT;
            targetValue = text;
        } else if (CustomRule.TYPE_RES_ID.equals(value)) {
            if (resEntry.isEmpty()) return;
            type = CustomRule.TYPE_RES_ID;
            targetValue = resEntry;
        } else if (CustomRule.TYPE_CLASS_NAME.equals(value)) {
            type = CustomRule.TYPE_CLASS_NAME;
            targetValue = fullClassName;
        }
        // 名称是否随匹配值刷新由界面决定（用户手动改过名称后不覆盖）。
    }

    void setName(String value) {
        name = value == null ? "" : value.trim();
    }

    /** 通用容器类名按类名折叠会同类误杀，禁止保存（与引擎侧黑名单一致）。 */
    boolean isDangerousClassName() {
        return CustomRule.TYPE_CLASS_NAME.equals(type) && isDangerousGenericClass(targetValue);
    }

    boolean hasParentResId() {
        return !parentResId().isEmpty();
    }

    boolean valid() {
        String target = targetValue().trim();
        String draftName = name();
        if (target.isEmpty() || target.length() > MAX_TARGET_LENGTH) return false;
        if (draftName.length() > MAX_NAME_LENGTH) return false;
        if (activityFilter().length() > MAX_ACTIVITY_FILTER_LENGTH) return false;
        if (parentResId().length() > MAX_PARENT_RES_ID_LENGTH) return false;
        if (!isParentResIdValid(parentResId())) return false;
        return !isDangerousClassName();
    }

    /** 目标值编辑：空值/超长拒绝；名称刷新由界面按「用户是否手改」决定。 */
    void setTargetValue(String value) {
        String target = value == null ? "" : value.trim();
        if (target.isEmpty() || target.length() > MAX_TARGET_LENGTH) return;
        targetValue = target;
    }

    String defaultName() {
        String target = targetValue().trim();
        if (CustomRule.TYPE_TEXT.equals(type)) {
            if (depth == DEPTH_AUTO_ITEM) return "折叠「" + target + "」条目";
            if (depth > 0) return "折叠「" + target + "」整行卡片";
            return "隐藏「" + target + "」";
        }
        if (CustomRule.TYPE_RES_ID.equals(type)) {
            return "屏蔽 @" + shortResEntry(target);
        }
        return "折叠 " + shortClassName(target);
    }

    CustomRule toRule() {
        String ruleName = name();
        if (ruleName.isEmpty()) ruleName = defaultName();
        if (ruleName.isEmpty()) ruleName = "自定义屏蔽规则";
        CustomRule rule = new CustomRule(
                ruleName,
                type,
                targetValue().trim(),
                CustomRule.ACTION_COLLAPSE,
                depth);
        rule.setActivityFilter(isActivityFilterEnabled() ? activityFilter() : "");
        RuleAnchors.setParentResId(rule, isParentResIdEnabled() ? parentResId() : "");
        return rule;
    }

    private static String shortResEntry(String value) {
        String entry = value;
        int slash = entry.lastIndexOf('/');
        if (slash >= 0 && slash < entry.length() - 1) entry = entry.substring(slash + 1);
        int colon = entry.indexOf(':');
        if (colon >= 0 && colon < entry.length() - 1) entry = entry.substring(colon + 1);
        return entry;
    }

    private static String shortClassName(String value) {
        int dot = value.lastIndexOf('.');
        return dot >= 0 && dot < value.length() - 1 ? value.substring(dot + 1) : value;
    }

    static boolean isParentResIdValid(String value) {
        if (value == null || value.isEmpty()) return true;
        if (value.length() > MAX_PARENT_RES_ID_LENGTH) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '.' || c == ':' || c == '/';
            if (!allowed) return false;
        }
        return true;
    }

    static boolean isDangerousGenericClass(String target) {
        if (target == null) return false;
        return target.equals("android.view.View")
                || target.equals("android.view.ViewGroup")
                || target.equals("android.widget.FrameLayout")
                || target.equals("android.widget.LinearLayout")
                || target.equals("android.widget.RelativeLayout")
                || target.equals("androidx.recyclerview.widget.RecyclerView")
                || target.equals("android.widget.ListView")
                || target.equals("android.widget.ScrollView")
                || target.equals("androidx.core.widget.NestedScrollView")
                || target.equals("androidx.constraintlayout.widget.ConstraintLayout");
    }
}
