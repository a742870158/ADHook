package com.adhook.config;

import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.ProviderInfo;
import android.content.pm.Signature;
import android.os.Bundle;
import android.os.Process;

import com.adhook.config.model.AppConfig;
import com.adhook.config.model.CustomRule;

import org.json.JSONArray;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowBinder;

import java.io.File;
import java.lang.reflect.Field;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Authorized Provider interaction for the in-host picker rule panel: real Binder-caller
 * authorization (a host owns only its own package, the module UID is the global writer),
 * picker-only visibility, strict SET validation and unchanged delete semantics. Also covers the
 * ConfigManager enable/delete semantics the panel relies on.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class PickerRulesProviderApiTest {
    private static final String HOST = "com.picker.host";
    private static final String OTHER = "com.picker.other";
    private static final int HOST_UID = 22301;
    private static final String PICKER_ID = "picker-1";
    private static final String REMOTE_ID = "remote-1";
    private static final String NAMESPACED_ID = "namespaced-1";

    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private Context context;
    private ConfigManager manager;
    private ConfigProvider provider;

    @Before public void setUp() throws Exception {
        resetManager();
        Application app = RuntimeEnvironment.getApplication();
        File files = temporary.newFolder("files");
        context = new ContextWrapper(app) {
            @Override public Context getApplicationContext() { return this; }
            @Override public File getFilesDir() { return files; }
            @Override public File getDataDir() { return temporary.getRoot(); }
            @Override public Context createDeviceProtectedStorageContext() { return this; }
        };
        PackageInfo host = new PackageInfo();
        host.packageName = HOST;
        host.applicationInfo = new ApplicationInfo();
        host.applicationInfo.packageName = HOST;
        host.applicationInfo.uid = HOST_UID;
        host.signatures = new Signature[]{new Signature(new byte[]{4, 3, 2, 1})};
        Shadows.shadowOf(context.getPackageManager()).installPackage(host);
        Shadows.shadowOf(context.getPackageManager()).setPackagesForUid(HOST_UID, HOST);
        ShadowBinder.setCallingUid(HOST_UID);

        manager = ConfigManager.getInstance(context);
        provider = new ConfigProvider();
        ProviderInfo info = new ProviderInfo();
        info.authority = ConfigProvider.AUTHORITY;
        info.exported = true;
        provider.attachInfo(context, info);
    }

    @After public void tearDown() throws Exception {
        ShadowBinder.setCallingUid(Process.myUid());
        if (manager != null) {
            ExecutorService executor = (ExecutorService) accessibleField(ConfigManager.class, "ioExecutor").get(manager);
            executor.shutdown();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
        resetManager();
    }

    private static void resetManager() throws Exception {
        accessibleField(ConfigManager.class, "sInstance").set(null, null);
    }

    private static Field accessibleField(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static CustomRule picker(String id, String name) {
        CustomRule rule = new CustomRule(name, CustomRule.TYPE_RES_ID,
                "com.picker.host:id/banner", CustomRule.ACTION_COLLAPSE, CustomRule.PARENT_DEPTH_SELF);
        rule.setId(id);
        rule.setSource(CustomRule.SOURCE_PICKER);
        rule.setRuleNamespace("");
        return rule;
    }

    private void seedRules() {
        AppConfig config = manager.getAppConfig(HOST);
        config.addCustomRule(picker(PICKER_ID, "Picker one"));
        CustomRule remote = picker(REMOTE_ID, "Remote one");
        remote.setSource(CustomRule.SOURCE_REMOTE);
        remote.setRuleNamespace("adhook:v2:72656d6f7465:a1b2");
        remote.setSubscriptionId("subscription-1");
        remote.setSubscriptionPackage(HOST);
        config.addCustomRule(remote);
        CustomRule namespaced = picker(NAMESPACED_ID, "Namespaced picker");
        namespaced.setRuleNamespace("adhook:v2:72656d6f7465:c3d4");
        config.addCustomRule(namespaced);
    }

    private Bundle call(String method, String pkg, Bundle extras) {
        return provider.call(method, pkg, extras);
    }

    private static Bundle toggle(String ruleId, boolean enabled) {
        Bundle extras = new Bundle();
        extras.putString("ruleId", ruleId);
        extras.putBoolean("enabled", enabled);
        return extras;
    }

    private static CustomRule findRule(AppConfig config, String ruleId) {
        for (CustomRule rule : config.getCustomRules()) {
            if (rule != null && ruleId.equals(rule.getId())) return rule;
        }
        return null;
    }

    private static JSONArray panelJson(Bundle response) throws Exception {
        assertNotNull(response);
        String json = response.getString("json");
        assertNotNull(json);
        return new JSONArray(json);
    }

    @Test public void panelListsOnlyOwnPickerRulesWithoutSubscriptionIdentities() throws Exception {
        seedRules();
        ShadowBinder.setCallingUid(HOST_UID);
        JSONArray rules = panelJson(call(ConfigProvider.METHOD_GET_PICKER_RULES, HOST, null));
        assertEquals(1, rules.length());
        assertEquals(PICKER_ID, rules.getJSONObject(0).getString("id"));
        assertEquals(CustomRule.SOURCE_PICKER, rules.getJSONObject(0).getString("source"));
        assertFalse(rules.getJSONObject(0).has("ruleNamespace"));
        assertFalse(rules.getJSONObject(0).has("subscriptionId"));
        // A host cannot list another package's panel.
        assertTrue(call(ConfigProvider.METHOD_GET_PICKER_RULES, OTHER, null).isEmpty());
    }

    @Test public void emptyPanelIsAValidArrayAndReadDoesNotCreateConfigEntry() throws Exception {
        ShadowBinder.setCallingUid(HOST_UID);
        JSONArray rules = panelJson(call(ConfigProvider.METHOD_GET_PICKER_RULES, HOST, null));
        assertEquals(0, rules.length());
        assertTrue(manager.snapshotAppConfigs().isEmpty());
        assertNull(manager.findAppConfig(HOST));
    }

    @Test public void unknownCallerUidIsRejectedForPanelReadsAndWrites() {
        seedRules();
        ShadowBinder.setCallingUid(HOST_UID + 500);
        assertTrue(call(ConfigProvider.METHOD_GET_PICKER_RULES, HOST, null).isEmpty());
        assertTrue(call(ConfigProvider.METHOD_SET_CUSTOM_RULE_ENABLED, HOST, toggle(PICKER_ID, false)).isEmpty());
    }

    @Test public void hostCanToggleOnlyItsOwnPickerRules() throws Exception {
        seedRules();
        ShadowBinder.setCallingUid(HOST_UID);
        // A subscription rule's identity/state is not writable through the panel API.
        assertTrue(call(ConfigProvider.METHOD_SET_CUSTOM_RULE_ENABLED, HOST, toggle(REMOTE_ID, false)).isEmpty());
        assertTrue(call(ConfigProvider.METHOD_SET_CUSTOM_RULE_ENABLED, HOST, toggle(NAMESPACED_ID, false)).isEmpty());
        assertTrue(findRule(manager.getAppConfigSnapshot(HOST), REMOTE_ID).isEnabled());
        assertTrue(findRule(manager.getAppConfigSnapshot(HOST), NAMESPACED_ID).isEnabled());
        // Foreign packages and unknown rules are rejected as well.
        assertTrue(call(ConfigProvider.METHOD_SET_CUSTOM_RULE_ENABLED, OTHER, toggle(PICKER_ID, false)).isEmpty());
        assertTrue(call(ConfigProvider.METHOD_SET_CUSTOM_RULE_ENABLED, HOST, toggle("missing-rule", false)).isEmpty());
        // The host's own picker rule is toggleable.
        assertTrue(call(ConfigProvider.METHOD_SET_CUSTOM_RULE_ENABLED, HOST, toggle(PICKER_ID, false))
                .getBoolean("success"));
        assertFalse(findRule(manager.getAppConfigSnapshot(HOST), PICKER_ID).isEnabled());
        JSONArray rules = panelJson(call(ConfigProvider.METHOD_GET_PICKER_RULES, HOST, null));
        assertFalse(rules.getJSONObject(0).getBoolean("enabled"));
    }

    @Test public void moduleSelfCanToggleManagedRulesButHostCannot() {
        seedRules();
        ShadowBinder.setCallingUid(Process.myUid());
        assertTrue(call(ConfigProvider.METHOD_SET_CUSTOM_RULE_ENABLED, HOST, toggle(REMOTE_ID, false))
                .getBoolean("success"));
        assertFalse(findRule(manager.getAppConfigSnapshot(HOST), REMOTE_ID).isEnabled());
    }

    @Test public void enabledToggleRequiresStrictRuleIdAndBooleanPayload() {
        seedRules();
        ShadowBinder.setCallingUid(HOST_UID);
        assertTrue(call(ConfigProvider.METHOD_SET_CUSTOM_RULE_ENABLED, HOST, null).isEmpty());

        Bundle noRuleId = new Bundle();
        noRuleId.putBoolean("enabled", false);
        assertTrue(call(ConfigProvider.METHOD_SET_CUSTOM_RULE_ENABLED, HOST, noRuleId).isEmpty());

        Bundle wrongType = toggle(PICKER_ID, true);
        wrongType.putString("enabled", "true");
        assertTrue(call(ConfigProvider.METHOD_SET_CUSTOM_RULE_ENABLED, HOST, wrongType).isEmpty());

        Bundle nullBoolean = new Bundle();
        nullBoolean.putString("ruleId", PICKER_ID);
        nullBoolean.putString("enabled", null);
        assertTrue(call(ConfigProvider.METHOD_SET_CUSTOM_RULE_ENABLED, HOST, nullBoolean).isEmpty());

        Bundle missingBoolean = new Bundle();
        missingBoolean.putString("ruleId", PICKER_ID);
        assertTrue(call(ConfigProvider.METHOD_SET_CUSTOM_RULE_ENABLED, HOST, missingBoolean).isEmpty());

        assertTrue(findRule(manager.getAppConfigSnapshot(HOST), PICKER_ID).isEnabled());
    }

    @Test public void deleteThroughExistingMethodRemovesOnlyTheRequestedPickerRule() {
        seedRules();
        ShadowBinder.setCallingUid(HOST_UID);
        Bundle delete = new Bundle();
        delete.putString("ruleId", PICKER_ID);
        assertTrue(call(ConfigProvider.METHOD_DELETE_CUSTOM_RULE, HOST, delete).getBoolean("success"));
        AppConfig after = manager.getAppConfigSnapshot(HOST);
        assertNull(findRule(after, PICKER_ID));
        assertNotNull(findRule(after, REMOTE_ID));
        assertNotNull(findRule(after, NAMESPACED_ID));
        Bundle missing = new Bundle();
        missing.putString("ruleId", PICKER_ID);
        assertFalse(call(ConfigProvider.METHOD_DELETE_CUSTOM_RULE, HOST, missing).getBoolean("success"));
        assertTrue(call(ConfigProvider.METHOD_DELETE_CUSTOM_RULE, OTHER, delete).isEmpty());
    }

    @Test public void managerEnableAndDeleteSemanticsForPickerRules() {
        seedRules();
        assertTrue(manager.setRuleEnabled(HOST, PICKER_ID, false));
        assertFalse(findRule(manager.getAppConfigSnapshot(HOST), PICKER_ID).isEnabled());
        assertTrue(manager.setRuleEnabled(HOST, PICKER_ID, true));
        assertTrue(findRule(manager.getAppConfigSnapshot(HOST), PICKER_ID).isEnabled());
        assertFalse(manager.setRuleEnabled(HOST, "missing-rule", false));
        assertFalse(manager.setRuleEnabled(HOST, "bad\u0000id", false));
        assertTrue(manager.removeCustomRule(HOST, PICKER_ID));
        assertNull(findRule(manager.getAppConfigSnapshot(HOST), PICKER_ID));
        assertFalse(manager.removeCustomRule(HOST, PICKER_ID));
    }
}
