package com.adhook.inspector;

import android.app.Application;
import android.content.pm.ProviderInfo;
import android.os.Bundle;

import com.adhook.config.ConfigClient;
import com.adhook.config.ConfigProvider;
import com.adhook.config.model.CustomRule;
import com.adhook.config.model.RuleAnchors;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;

import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pure contract tests for the panel client that sits outside the plugin ABI closure
 * ({@link InspectorRulePanelClient}): tolerant bounded parsing plus the no-worker-thread
 * guarantee — on the Robolectric main thread every facade call must fail closed without a
 * single Provider call.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class InspectorRulePanelClientTest {
    private static final String HOST = "com.picker.host";
    private final AtomicInteger providerCalls = new AtomicInteger();
    private Object previousClientContext;

    private static final class CountingProvider extends ConfigProvider {
        private final AtomicInteger calls;

        CountingProvider(AtomicInteger calls) { this.calls = calls; }

        @Override public Bundle call(String method, String arg, Bundle extras) {
            calls.incrementAndGet();
            return super.call(method, arg, extras);
        }
    }

    @Before public void setUp() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        ConfigProvider provider = new CountingProvider(providerCalls);
        ProviderInfo info = new ProviderInfo();
        info.authority = ConfigProvider.AUTHORITY;
        info.exported = true;
        provider.attachInfo(app, info);
        ShadowContentResolver.registerProviderInternal(ConfigProvider.AUTHORITY, provider);
        Field clientContext = ConfigClient.class.getDeclaredField("sContext");
        clientContext.setAccessible(true);
        previousClientContext = clientContext.get(null);
        clientContext.set(null, app);
    }

    @After public void tearDown() throws Exception {
        Field clientContext = ConfigClient.class.getDeclaredField("sContext");
        clientContext.setAccessible(true);
        clientContext.set(null, previousClientContext);
    }

    private static CustomRule picker(String id, String name) {
        CustomRule rule = new CustomRule(name, CustomRule.TYPE_RES_ID,
                "com.picker.host:id/banner", CustomRule.ACTION_COLLAPSE, CustomRule.PARENT_DEPTH_SELF);
        rule.setId(id);
        rule.setSource(CustomRule.SOURCE_PICKER);
        rule.setRuleNamespace("");
        return rule;
    }

    @Test public void parseKeepsLegalPickerEntriesInOrder() throws Exception {
        JSONArray array = new JSONArray();
        array.put(picker("rule-a", "A").toJson());
        CustomRule disabled = picker("rule-b", "B");
        disabled.setEnabled(false);
        RuleAnchors.setParentResId(disabled, "com.picker.host:id/ad_container");
        array.put(disabled.toJson());

        List<CustomRule> parsed = InspectorRulePanelClient.parsePickerRules(
                array.toString(), InspectorRulePanelClient.MAX_RULES);
        assertEquals(2, parsed.size());
        assertEquals("rule-a", parsed.get(0).getId());
        assertTrue(parsed.get(0).isEnabled());
        assertEquals("rule-b", parsed.get(1).getId());
        assertFalse(parsed.get(1).isEnabled());
        assertEquals("com.picker.host:id/ad_container", RuleAnchors.getParentResId(parsed.get(1)));
    }

    @Test public void parseSkipsMalformedEntriesAndKeepsTheRest() throws Exception {
        JSONArray array = new JSONArray();
        array.put("not-an-object");
        array.put(new JSONObject().put("id", "no-action-object").put("action", "click"));
        array.put(new JSONObject().put("id", "bad-source").put("source", "bogus"));
        JSONObject missingId = picker("x", "Missing id").toJson();
        missingId.remove("id");
        array.put(missingId);
        JSONObject nonStringId = picker("x", "Non string id").toJson();
        nonStringId.put("id", 1234);
        array.put(nonStringId);
        array.put(picker("good", "Good").toJson());

        List<CustomRule> parsed = InspectorRulePanelClient.parsePickerRules(
                array.toString(), InspectorRulePanelClient.MAX_RULES);
        assertEquals(1, parsed.size());
        assertEquals("good", parsed.get(0).getId());
    }

    @Test public void parseFiltersNonPickerRules() throws Exception {
        JSONArray array = new JSONArray();
        CustomRule remote = picker("remote", "Remote");
        remote.setSource(CustomRule.SOURCE_REMOTE);
        remote.setRuleNamespace("adhook:v2:72656d6f7465:a1b2");
        remote.setSubscriptionId("subscription-1");
        array.put(remote.toJson());
        CustomRule namespaced = picker("namespaced", "Namespaced");
        namespaced.setRuleNamespace("adhook:v2:72656d6f7465:c3d4");
        array.put(namespaced.toJson());
        array.put(picker("local", "Local").toJson());

        List<CustomRule> parsed = InspectorRulePanelClient.parsePickerRules(
                array.toString(), InspectorRulePanelClient.MAX_RULES);
        assertEquals(1, parsed.size());
        assertEquals("local", parsed.get(0).getId());
    }

    @Test public void parseKeepsLegacyRulesWithoutSourceOrNamespace() throws Exception {
        JSONObject legacy = new JSONObject()
                .put("id", "legacy-1")
                .put("name", "旧规则")
                .put("type", CustomRule.TYPE_TEXT)
                .put("targetValue", "跳过广告")
                .put("action", CustomRule.ACTION_COLLAPSE);
        List<CustomRule> parsed = InspectorRulePanelClient.parsePickerRules(
                new JSONArray().put(legacy).toString(), InspectorRulePanelClient.MAX_RULES);
        assertEquals(1, parsed.size());
        assertEquals("legacy-1", parsed.get(0).getId());
        assertEquals(CustomRule.SOURCE_PICKER, parsed.get(0).getSource());
        assertEquals("", parsed.get(0).getRuleNamespace());
        assertTrue(parsed.get(0).isEnabled());
    }

    @Test public void parseTruncatesToRuleLimit() throws Exception {
        JSONArray array = new JSONArray();
        for (int index = 0; index < 10; index++) array.put(picker("cap-" + index, "Cap " + index).toJson());
        assertEquals(3, InspectorRulePanelClient.parsePickerRules(array.toString(), 3).size());
        assertEquals(10, InspectorRulePanelClient.parsePickerRules(
                array.toString(), InspectorRulePanelClient.MAX_RULES).size());
    }

    @Test public void parseReturnsEmptyOnNullBlankOrMalformedPayloads() {
        assertTrue(InspectorRulePanelClient.parsePickerRules(null, 64).isEmpty());
        assertTrue(InspectorRulePanelClient.parsePickerRules("", 64).isEmpty());
        assertTrue(InspectorRulePanelClient.parsePickerRules("not json", 64).isEmpty());
        assertTrue(InspectorRulePanelClient.parsePickerRules("{\"id\":\"object-not-array\"}", 64).isEmpty());
        assertTrue(InspectorRulePanelClient.parsePickerRules("[]", 64).isEmpty());
        assertTrue(InspectorRulePanelClient.parsePickerRules("[{}]", 64).isEmpty());
        assertTrue(InspectorRulePanelClient.parsePickerRules("[null,1,\"x\"]", 64).isEmpty());
        assertTrue(InspectorRulePanelClient.parsePickerRules("[{}]", 0).isEmpty());
        assertEquals(64, InspectorRulePanelClient.MAX_RULES);
    }

    @Test public void mainThreadFacadeNeverCallsProviderAndFailsClosed() {
        // Robolectric runs this test on the main looper, so every facade call must fail fast.
        assertTrue(InspectorRulePanelClient.listPickerRules(HOST).isEmpty());
        assertFalse(InspectorRulePanelClient.setCustomRuleEnabled(HOST, "rule-a", false));
        assertFalse(InspectorRulePanelClient.deleteCustomRule(HOST, "rule-a"));
        assertEquals(0, providerCalls.get());
    }
}
