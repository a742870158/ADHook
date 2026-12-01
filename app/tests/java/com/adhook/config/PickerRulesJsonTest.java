package com.adhook.config;

import com.adhook.config.model.CustomRule;
import com.adhook.config.model.RuleAnchors;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pure contract tests for {@link ConfigProvider#pickerRulesJson(List, int, int)}: the in-host panel
 * projection must expose only picker rules, stay bounded in count and JSON size, keep the payload a
 * complete/compact JSON array and tolerate broken individual rules.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class PickerRulesJsonTest {
    private static final int JSON_BUDGET = 32 * 1024;

    private static CustomRule picker(String id, String name) {
        CustomRule rule = new CustomRule(name, CustomRule.TYPE_RES_ID,
                "com.picker.host:id/banner", CustomRule.ACTION_COLLAPSE, CustomRule.PARENT_DEPTH_SELF);
        rule.setId(id);
        rule.setSource(CustomRule.SOURCE_PICKER);
        rule.setRuleNamespace("");
        return rule;
    }

    private static CustomRule remote(String id, String name) {
        CustomRule rule = picker(id, name);
        rule.setSource(CustomRule.SOURCE_REMOTE);
        rule.setRuleNamespace("adhook:v2:72656d6f7465:a1b2");
        rule.setSubscriptionId("subscription-1");
        rule.setSubscriptionPackage("com.picker.host");
        rule.setExternalRuleId("upstream-1");
        return rule;
    }

    @Test public void projectionKeepsOnlyPickerRulesInOrder() throws Exception {
        List<CustomRule> rules = new ArrayList<>();
        rules.add(picker("picker-a", "A"));
        rules.add(remote("remote-b", "B"));
        CustomRule namespaced = picker("namespaced-c", "C");
        namespaced.setRuleNamespace("adhook:v2:72656d6f7465:c3d4");
        rules.add(namespaced);
        CustomRule disabled = picker("picker-d", "D");
        disabled.setEnabled(false);
        RuleAnchors.setParentResId(disabled, "com.picker.host:id/ad_container");
        rules.add(disabled);

        String json = ConfigProvider.pickerRulesJson(rules, ConfigProvider.MAX_PICKER_RULES, JSON_BUDGET);
        JSONArray array = new JSONArray(json);
        assertEquals(2, array.length());
        assertEquals("picker-a", array.getJSONObject(0).getString("id"));
        assertEquals("picker-d", array.getJSONObject(1).getString("id"));
        assertEquals(CustomRule.SOURCE_PICKER, array.getJSONObject(0).getString("source"));
        assertFalse(array.getJSONObject(1).getBoolean("enabled"));
        // The structural anchor round-trips through the projection; namespace identity never leaks.
        assertEquals("com.picker.host:id/ad_container",
                array.getJSONObject(1).getString("parentResId"));
        assertFalse(array.getJSONObject(0).has("ruleNamespace"));
        assertFalse(array.getJSONObject(0).has("subscriptionId"));
        // Compact JSON, not a pretty-printed document.
        assertFalse(json.contains("\n"));
        assertFalse(json.contains(": "));
    }

    @Test public void projectionSkipsEntriesThatCannotBeIdentifiedOrSerialized() throws Exception {
        List<CustomRule> rules = new ArrayList<>();
        rules.add(null);
        rules.add(picker(null, "no id"));
        CustomRule invalidId = picker("bad", "bad id");
        invalidId.setId("bad\u0000id");
        rules.add(invalidId);
        CustomRule poisoned = new CustomRule("poisoned", CustomRule.TYPE_TEXT, "广告",
                CustomRule.ACTION_COLLAPSE) {
            @Override public JSONObject toJson() {
                throw new IllegalStateException("poisoned rule payload");
            }
        };
        poisoned.setId("poisoned-rule");
        poisoned.setSource(CustomRule.SOURCE_PICKER);
        poisoned.setRuleNamespace("");
        rules.add(poisoned);
        rules.add(picker("good-rule", "Good"));

        String json = ConfigProvider.pickerRulesJson(rules, ConfigProvider.MAX_PICKER_RULES, JSON_BUDGET);
        JSONArray array = new JSONArray(json);
        assertEquals(1, array.length());
        assertEquals("good-rule", array.getJSONObject(0).getString("id"));
    }

    @Test public void projectionCapsRuleCountAtContractLimit() throws Exception {
        assertEquals(64, ConfigProvider.MAX_PICKER_RULES);
        List<CustomRule> rules = new ArrayList<>();
        for (int index = 0; index < 90; index++) rules.add(picker("rule-" + index, "Rule " + index));
        String json = ConfigProvider.pickerRulesJson(rules, ConfigProvider.MAX_PICKER_RULES, 64 * 1024);
        assertEquals(ConfigProvider.MAX_PICKER_RULES, new JSONArray(json).length());
    }

    @Test public void projectionTruncatesWithinJsonBudgetWithoutCorruptingJson() throws Exception {
        List<CustomRule> rules = new ArrayList<>();
        for (int index = 0; index < 12; index++) {
            CustomRule rule = picker("long-" + index, "Long rule " + index);
            rule.setTargetValue("target-" + "x".repeat(900));
            rules.add(rule);
        }
        String json = ConfigProvider.pickerRulesJson(rules, ConfigProvider.MAX_PICKER_RULES, 4096);
        assertTrue(json.length() <= 4096);
        JSONArray array = new JSONArray(json);
        assertTrue(array.length() >= 1);
        assertTrue(array.length() < rules.size());

        assertEquals("[]", ConfigProvider.pickerRulesJson(rules, ConfigProvider.MAX_PICKER_RULES, 2));
        assertEquals("[]", ConfigProvider.pickerRulesJson(rules, ConfigProvider.MAX_PICKER_RULES, 10));
        assertEquals("[]", ConfigProvider.pickerRulesJson(null, ConfigProvider.MAX_PICKER_RULES, JSON_BUDGET));
        assertEquals("[]", ConfigProvider.pickerRulesJson(rules, 0, JSON_BUDGET));
    }

    @Test public void projectionNeverExposesSubscriptionIdentityFields() throws Exception {
        List<CustomRule> rules = new ArrayList<>();
        rules.add(remote("remote-only", "Remote"));
        String json = ConfigProvider.pickerRulesJson(rules, ConfigProvider.MAX_PICKER_RULES, JSON_BUDGET);
        assertEquals("[]", json);
    }
}
