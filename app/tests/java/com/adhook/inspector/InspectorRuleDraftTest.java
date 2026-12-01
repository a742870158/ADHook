package com.adhook.inspector;

import com.adhook.config.model.CustomRule;
import com.adhook.config.model.RuleAnchors;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 拾取器保存弹窗草稿的纯逻辑：默认值、范围、结构约束与危险类名护栏。 */
public class InspectorRuleDraftTest {

    private static InspectorRuleDraft textDraft() {
        return InspectorRuleDraft.create(
                "com.host.ui.CardView",
                "com.host:id/ad_title",
                "限时福利",
                2,
                true,
                "com.host:id/ad_container",
                "com.host.ui.MainActivity");
    }

    @Test public void textSelectionDefaultsToTextAndItemScope() {
        InspectorRuleDraft draft = textDraft();
        assertEquals(CustomRule.TYPE_TEXT, draft.type());
        assertEquals("限时福利", draft.targetValue());
        // 选中父卡片时记录回溯层数，保存范围默认就是该层数。
        assertEquals(2, draft.depth());
        assertTrue(draft.showScopeOptions());
        assertTrue(draft.valid());
    }

    @Test public void noTextFallsBackToResourceIdThenClassName() {
        InspectorRuleDraft withId = InspectorRuleDraft.create(
                "com.host.ui.Banner", "com.host:id/banner", "", 0, false, "", "com.host.ui.MainActivity");
        assertEquals(CustomRule.TYPE_RES_ID, withId.type());
        assertEquals("com.host:id/banner", withId.targetValue());
        assertFalse(withId.showScopeOptions());

        InspectorRuleDraft classOnly = InspectorRuleDraft.create(
                "com.host.ui.Banner", "", "", 0, false, "", "com.host.ui.MainActivity");
        assertEquals(CustomRule.TYPE_CLASS_NAME, classOnly.type());
        assertEquals("com.host.ui.Banner", classOnly.targetValue());
    }

    @Test public void ruleDefaultsToCurrentActivityOnlyAndNoStructuralAnchor() {
        CustomRule rule = textDraft().toRule();
        assertEquals("com.host.ui.MainActivity", rule.getActivityFilter());
        assertEquals("", RuleAnchors.getParentResId(rule));
        assertTrue(rule.isEnabled());
        assertEquals(CustomRule.ACTION_COLLAPSE, rule.getAction());
        assertTrue(rule.getParentDepth() == 2 || rule.getParentDepth() == CustomRule.PARENT_DEPTH_AUTO_ITEM);
    }

    @Test public void togglesApplyStructuralAnchorAndPageScope() {
        InspectorRuleDraft draft = textDraft();
        draft.setParentResIdEnabled(true);
        draft.setActivityFilterEnabled(false);
        CustomRule rule = draft.toRule();
        assertEquals("com.host:id/ad_container", RuleAnchors.getParentResId(rule));
        assertEquals("", rule.getActivityFilter());

        // JSON 往返后结构锚不丢失，旧数据（无该字段）默认空。
        CustomRule parsed = CustomRule.fromJson(rule.toJson());
        assertEquals("com.host:id/ad_container", RuleAnchors.getParentResId(parsed));
        assertEquals("", RuleAnchors.getParentResId(CustomRule.fromJson(new CustomRule().toJson())));
    }

    @Test public void dangerousGenericClassNameIsRejected() {
        InspectorRuleDraft draft = InspectorRuleDraft.create(
                "android.widget.FrameLayout", "", "", 0, false, "", "com.host.ui.MainActivity");
        assertEquals(CustomRule.TYPE_CLASS_NAME, draft.type());
        assertTrue(draft.isDangerousClassName());
        assertFalse(draft.valid());
    }

    @Test public void targetValueEditRestoresDefaultNameUnlessOverridden() {
        InspectorRuleDraft draft = textDraft();
        draft.setTargetValue("广告卡片");
        assertTrue(draft.defaultName().contains("广告卡片"));

        draft.setName("我的规则");
        draft.setTargetValue("另一条");
        assertEquals("我的规则", draft.name());
        assertEquals("另一条", draft.targetValue());
    }

    @Test public void typeSwitchIgnoresUnavailableFeatures() {
        InspectorRuleDraft draft = InspectorRuleDraft.create(
                "com.host.ui.Banner", "com.host:id/banner", "", 0, false, "", "");
        draft.setType(CustomRule.TYPE_TEXT); // 没有文案，应保持资源 ID
        assertEquals(CustomRule.TYPE_RES_ID, draft.type());
        assertEquals("com.host:id/banner", draft.targetValue());

        draft.setType(CustomRule.TYPE_CLASS_NAME);
        assertEquals(CustomRule.TYPE_CLASS_NAME, draft.type());
    }

    @Test public void parentResIdValidation() {
        assertTrue(InspectorRuleDraft.isParentResIdValid(""));
        assertTrue(InspectorRuleDraft.isParentResIdValid("ad_container"));
        assertTrue(InspectorRuleDraft.isParentResIdValid("com.host:id/ad_container"));
        assertFalse(InspectorRuleDraft.isParentResIdValid("has space"));
        assertFalse(InspectorRuleDraft.isParentResIdValid("bad$id"));
        assertFalse(InspectorRuleDraft.isParentResIdValid("a".repeat(129)));
    }

    @Test public void explicitDepthIsBounded() {
        InspectorRuleDraft draft = textDraft();
        draft.setDepth(5);
        assertEquals(5, draft.depth());
        draft.setDepth(500);
        assertEquals(5, draft.depth());
        draft.setDepth(InspectorRuleDraft.DEPTH_SELF);
        assertEquals(InspectorRuleDraft.DEPTH_SELF, draft.depth());
    }

    @Test public void blankNameFallsBackToGeneratedName() {
        InspectorRuleDraft draft = textDraft();
        draft.setName("   ");
        CustomRule rule = draft.toRule();
        assertFalse(rule.getName().trim().isEmpty());
        assertTrue(rule.getName().contains("限时福利"));
    }
}
