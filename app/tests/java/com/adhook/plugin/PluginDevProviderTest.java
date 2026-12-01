package com.adhook.plugin;

import android.content.Context;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.Process;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.security.KeyPair;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * End-to-end security and staging tests for {@link PluginDevProvider}.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class PluginDevProviderTest {

    private static final String ID = "com.example.adbplugin";
    private static final String TARGET = "com.example.host";
    private static final int APP_UID = 10234;

    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private Context context;
    private File pluginsDirectory;
    private TestablePluginDevProvider provider;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        pluginsDirectory = new File(context.getFilesDir(), "plugins");
        PluginFiles.deleteRecursively(pluginsDirectory);
        PluginFiles.deleteRecursively(new File(context.getCacheDir(), "adb-plugin-staging"));
        PluginStore.resetForTests();
        PluginTrustStore.resetForTests();
        PluginDeveloperSettings.setDeveloperMode(context, false);

        provider = new TestablePluginDevProvider();
        ProviderInfo info = new ProviderInfo();
        info.authority = PluginDevProvider.AUTHORITY;
        info.exported = true;
        provider.attachInfo(context, info);
    }

    @Test
    public void regularAppAndSelfUidAreRejectedBeforeTouchingState() throws Exception {
        PluginDeveloperSettings.setDeveloperMode(context, true);
        assertTrue(PluginDeveloperSettings.setAdbInstallEnabled(context, true));

        for (int disallowedUid : new int[]{APP_UID, Process.myUid(), -1}) {
            provider.uid = disallowedUid;
            Bundle status = provider.call(PluginDevProvider.METHOD_STATUS, null, null);
            assertTrue("Non-shell UID must receive empty bundle", status.isEmpty());

            try {
                provider.openFile(stagingUri("slot1"), "w");
                fail("Expected SecurityException for UID " + disallowedUid);
            } catch (SecurityException expected) {
                // Expected.
            }
        }
    }

    @Test
    public void developerModeAndAdbSubSwitchGateAllOperationsAndLinkCleanly() throws Exception {
        provider.uid = Process.SHELL_UID;

        // Default: both off.
        assertFalse(PluginDeveloperSettings.isDeveloperMode(context));
        assertFalse(PluginDeveloperSettings.isAdbInstallEnabled(context));
        assertFalse(PluginDeveloperSettings.setAdbInstallEnabled(context, true));

        // Developer mode on, ADB sub-switch still off -> staging & update rejected.
        assertTrue(PluginDeveloperSettings.setDeveloperMode(context, true));
        assertFalse(PluginDeveloperSettings.isAdbInstallEnabled(context));
        try {
            provider.openFile(stagingUri(null), "w");
            fail("Expected SecurityException when adbInstallEnabled is false");
        } catch (SecurityException expected) {
            // Expected.
        }
        Bundle disabledCall = provider.call(PluginDevProvider.METHOD_UPDATE_PLUGIN, null, noWaitExtras());
        assertFalse(disabledCall.getBoolean("ok", true));
        assertEquals(InstallError.ADB_INSTALL_DISABLED.name(), disabledCall.getString("code"));

        // Enable ADB sub-switch, then turn off developer mode -> sub-switch resets to false.
        assertTrue(PluginDeveloperSettings.setAdbInstallEnabled(context, true));
        assertTrue(PluginDeveloperSettings.isAdbInstallEnabled(context));
        assertTrue(PluginDeveloperSettings.setDeveloperMode(context, false));
        assertFalse(PluginDeveloperSettings.isDeveloperMode(context));
        assertFalse(PluginDeveloperSettings.isAdbInstallEnabled(context));

        // Re-enabling developer mode must NOT silently re-enable ADB push-install.
        assertTrue(PluginDeveloperSettings.setDeveloperMode(context, true));
        assertFalse(PluginDeveloperSettings.isAdbInstallEnabled(context));
    }

    @Test
    public void shellCallerRejectsFirstInstallAndDifferentKeyThenUpdatesSameSignature() throws Exception {
        PluginDeveloperSettings.setDeveloperMode(context, true);
        assertTrue(PluginDeveloperSettings.setAdbInstallEnabled(context, true));
        provider.uid = Process.SHELL_UID;

        KeyPair publisherKey = PluginTestFixtures.keyPair();
        PluginTestFixtures.Built v1 = PluginTestFixtures.build(ID, 1, TARGET, publisherKey, true);

        // 1. First install via ADB is rejected (NOT_INSTALLED) and cleans up staged file.
        stageBytes(null, v1.zipBytes);
        Bundle notInstalled = provider.call(PluginDevProvider.METHOD_UPDATE_PLUGIN, null, noWaitExtras());
        assertFalse(notInstalled.getBoolean("ok", true));
        assertEquals(InstallError.NOT_INSTALLED.name(), notInstalled.getString("code"));
        assertNull(PluginStore.get(context).find(ID));
        assertStagingDirectoryEmpty();

        // 2. User manually installs v1 and trusts the publisher.
        File manualZip = v1.write(folder.newFolder("manual"), "v1.zip");
        PluginInstaller installer = new PluginInstaller(context, 1000);
        PluginPreflight manualPreflight = installer.preflight(null, manualZip, false);
        assertEquals(InstallError.OK, installer.install(manualPreflight, manualZip, false, true, "local"));

        // 3. Different key via ADB is blocked (PUBLISHER_CHANGED).
        KeyPair attackerKey = PluginTestFixtures.keyPair();
        PluginTestFixtures.Built forgedV2 = PluginTestFixtures.build(ID, 2, TARGET, attackerKey, true);
        stageBytes("forged", forgedV2.zipBytes);
        Bundle keyMismatch = provider.call(PluginDevProvider.METHOD_UPDATE_PLUGIN, "forged", noWaitExtras());
        assertFalse(keyMismatch.getBoolean("ok", true));
        assertEquals(InstallError.PUBLISHER_CHANGED.name(), keyMismatch.getString("code"));
        assertEquals(1, PluginStore.get(context).find(ID).getVersionCode());
        assertStagingDirectoryEmpty();

        // 4. Same-versionCode (1) hotfix signed by the same publisher succeeds over ADB!
        JSONObject hotfixManifest = PluginTestFixtures.manifestJson(ID, 1, TARGET, publisherKey);
        byte[] hotfixDex = PluginTestFixtures.sampleDex("adb-hotfix-v1");
        PluginTestFixtures.Built hotfixV1 = PluginTestFixtures.build(
                hotfixManifest, hotfixDex, PluginTestFixtures.sampleAssets("hotfix"), publisherKey, true);
        stageBytes(null, hotfixV1.zipBytes);
        Bundle hotfixResult = provider.call(PluginDevProvider.METHOD_UPDATE_PLUGIN, null, noWaitExtras());
        assertTrue(hotfixResult.getString("message"), hotfixResult.getBoolean("ok"));
        assertEquals(InstallError.OK.name(), hotfixResult.getString("code"));
        assertEquals(ID, hotfixResult.getString("id"));
        assertEquals(1, hotfixResult.getInt("versionCode"));
        assertEquals(TARGET, hotfixResult.getString("targets"));
        assertStagingDirectoryEmpty();

        InstalledPlugin updatedSameVer = PluginStore.get(context).find(ID);
        assertNotNull(updatedSameVer);
        assertEquals("adb", updatedSameVer.getSourceId());
        assertArrayEquals(hotfixDex, Files.readAllBytes(
                new File(new File(pluginsDirectory, ID), "1/" + PluginZip.DEX_ENTRY).toPath()));

        // 5. Root UID (0) also updates to versionCode 2 with same signature.
        provider.uid = Process.ROOT_UID;
        PluginTestFixtures.Built v2 = PluginTestFixtures.build(ID, 2, TARGET, publisherKey, true);
        stageBytes("root-slot", v2.zipBytes);
        Bundle v2Result = provider.call(PluginDevProvider.METHOD_UPDATE_PLUGIN, "root-slot", noWaitExtras());
        assertTrue(v2Result.getBoolean("ok"));
        assertEquals(2, v2Result.getInt("versionCode"));
        assertEquals(2, PluginStore.get(context).find(ID).getVersionCode());
        assertStagingDirectoryEmpty();
    }

    private void stageBytes(String token, byte[] bytes) throws Exception {
        // Robolectric 4.14.1 emulates ParcelFileDescriptor.createPipe() with a shared temp
        // file instead of a real pipe: the drain thread can observe EOF before this writer
        // runs, which leaves the staged zip empty or truncated. Re-stage until the full
        // package is visible; a real device pipe is blocking and cannot lose data this way.
        String effectiveToken = token != null ? token : "default";
        File stagingDir = new File(context.getCacheDir(), "adb-plugin-staging");
        for (int attempt = 0; attempt < 5; attempt++) {
            try (ParcelFileDescriptor pfd = provider.openFile(stagingUri(token), "w");
                 FileOutputStream output = new FileOutputStream(pfd.getFileDescriptor())) {
                output.write(bytes);
                output.flush();
            }
            if (awaitStagedFile(stagingDir, effectiveToken, bytes.length)) return;
        }
        throw new AssertionError("暂存插件包未完整写入: " + bytes.length + " 字节");
    }

    private static boolean awaitStagedFile(File stagingDir, String token, long expectedLength)
            throws InterruptedException {
        String prefix = "adb-" + token + "-";
        long deadline = System.currentTimeMillis() + 2_000L;
        while (System.currentTimeMillis() < deadline) {
            File[] files = stagingDir.listFiles(
                    (dir, name) -> name.startsWith(prefix) && name.endsWith(".zip"));
            if (files != null) {
                for (File file : files) {
                    if (file.length() == expectedLength) return true;
                }
            }
            Thread.sleep(20L);
        }
        return false;
    }

    private static Uri stagingUri(String token) {
        Uri.Builder builder = PluginDevProvider.CONTENT_URI.buildUpon()
                .appendPath(PluginDevProvider.PATH_STAGING);
        if (token != null) builder.appendPath(token);
        return builder.build();
    }

    private static Bundle noWaitExtras() {
        Bundle extras = new Bundle();
        extras.putInt(PluginDevProvider.EXTRA_WAIT_PUBLISH_MS, 0);
        return extras;
    }

    private void assertStagingDirectoryEmpty() {
        File stagingDir = new File(context.getCacheDir(), "adb-plugin-staging");
        File[] remaining = stagingDir.listFiles();
        assertTrue("Staging files must be deleted after updatePlugin",
                remaining == null || remaining.length == 0);
    }

    private static final class TestablePluginDevProvider extends PluginDevProvider {
        int uid = Process.SHELL_UID;

        @Override
        int callingUid() {
            return uid;
        }

        @Override
        int baseVersionCode() {
            return 1000;
        }
    }
}
