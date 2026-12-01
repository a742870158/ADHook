package com.adhook.config.security;

import com.adhook.config.model.CustomRule;
import com.adhook.config.model.RuleAnchors;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class RulePayloadPolicyTest {
    private JSONObject raw() throws Exception {
        return new JSONObject().put("id", "local-rule").put("type", "text").put("targetValue", "Skip").put("action", "collapse");
    }

    @Test public void retainsAllExactMatchingConstraints() throws Exception {
        CustomRule rule = RulePayloadPolicy.parse(raw().put("textProperty", "desc").put("textMatchMode", "equals")
            .put("trimText", false).put("exactActivityFilter", true).put("exactResourceId", true)
            .put("activityFilter", "com.host.Splash").put("maxTextLength", 8).toString());
        assertNotNull(rule); assertEquals("desc", rule.getTextProperty()); assertEquals("equals", rule.getTextMatchMode());
        assertFalse(rule.isTrimText()); assertTrue(rule.isExactActivityFilter()); assertTrue(rule.isExactResourceId());
        assertEquals(8, rule.getMaxTextLength());
    }

    @Test public void rejectsRatherThanBroadeningMalformedConstraints() throws Exception {
        assertNull(RulePayloadPolicy.parse(raw().put("maxTextLength", -1).toString()));
        assertNull(RulePayloadPolicy.parse(raw().put("maxTextLength", "4").toString()));
        assertNull(RulePayloadPolicy.parse(raw().put("trimText", "false").toString()));
        assertNull(RulePayloadPolicy.parse(raw().put("textMatchMode", "regex").toString()));
        assertNull(RulePayloadPolicy.parse(raw().put("exactActivityFilter", 1).toString()));
        assertNull(RulePayloadPolicy.parse(raw().put("activityFilter", new JSONObject()).toString()));
    }

    @Test public void parentResIdIsOptionalTypedAndBounded() throws Exception {
        // Older payloads have no field at all: they stay valid and keep "no anchor" semantics.
        CustomRule legacy = RulePayloadPolicy.parse(raw().toString());
        assertNotNull(legacy);
        assertEquals("", RuleAnchors.getParentResId(legacy));

        assertNotNull(RulePayloadPolicy.parse(raw().put("parentResId", "price_container").toString()));
        CustomRule anchored = RulePayloadPolicy.parse(raw().put("parentResId", "com.host:id/price_container").toString());
        assertNotNull(anchored);
        assertEquals("com.host:id/price_container", RuleAnchors.getParentResId(anchored));

        assertNotNull(RulePayloadPolicy.parse(raw().put("parentResId", "a".repeat(128)).toString()));
        assertNull(RulePayloadPolicy.parse(raw().put("parentResId", "a".repeat(129)).toString()));
        assertNull(RulePayloadPolicy.parse(raw().put("parentResId", 7).toString()));
        assertNull(RulePayloadPolicy.parse(raw().put("parentResId", new JSONObject()).toString()));
        assertNull(RulePayloadPolicy.parse(raw().put("parentResId", JSONObject.NULL).toString()));
    }

    @Test public void fullLegacyPayloadWithAnchorStaysInsideRawFieldBudget() throws Exception {
        JSONObject full = raw()
                .put("name", "规则").put("source", CustomRule.SOURCE_PICKER).put("enabled", true)
                .put("parentDepth", 0).put("maxTextLength", 8).put("createTime", 1L)
                .put("activityFilter", "com.host.Splash").put("textProperty", "any")
                .put("textMatchMode", "contains").put("trimText", true)
                .put("exactActivityFilter", false).put("exactResourceId", false)
                .put("ruleNamespace", "ns").put("subscriptionId", "sub")
                .put("subscriptionPackage", "com.ns").put("externalRuleId", "ext")
                .put("parentResId", "price_container");
        assertTrue(full.length() <= 24);
        CustomRule rule = RulePayloadPolicy.parse(full.toString());
        assertNotNull(rule);
        assertEquals("price_container", RuleAnchors.getParentResId(rule));
    }
}
