package com.adhook.ui

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.Uri
import com.adhook.plugin.PluginArtifactPublisher
import com.adhook.plugin.PluginConstants
import com.adhook.plugin.PluginZip
import com.adhook.ui.components.hasModuleStatusWarning
import com.adhook.ui.data.PluginRepository
import com.adhook.ui.data.PluginViewModel
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PluginViewModelTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun confirmInstallTargetsNewlyInstalledPluginInsteadOfPreviouslyInstalledOne() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        installFakeHostPackage(context, "com.host.alpha")
        installFakeHostPackage(context, "com.host.beta")

        val repository = PluginRepository(context, io = Dispatchers.Unconfined)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val vm = PluginViewModel(repository, scope)
            vm.setDeveloperMode(true)
            vm.dismissMessage()

            val pluginAlphaZip = createUnsignedPluginZip("plugin.alpha", "com.host.alpha")
            vm.previewLocal(Uri.fromFile(pluginAlphaZip), allowUnsigned = true)
            vm.confirmInstall(trust = false)
            assertEquals("com.host.alpha", vm.state.value.messageTargetPackage)
            vm.dismissMessage()
            assertNull(vm.state.value.message)
            assertNull(vm.state.value.messageTargetPackage)

            val pluginBetaZip = createUnsignedPluginZip("plugin.beta", "com.host.beta")
            vm.previewLocal(Uri.fromFile(pluginBetaZip), allowUnsigned = true)
            vm.confirmInstall(trust = false)

            assertNotNull(vm.state.value.message)
            assertTrue(vm.state.value.message!!.startsWith("插件安装成功"))
            assertEquals("com.host.beta", vm.state.value.messageTargetPackage)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun confirmInstallLeavesTargetNullWhenNewlyInstalledPluginTargetIsNotInstalled() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        installFakeHostPackage(context, "com.host.alpha")

        val repository = PluginRepository(context, io = Dispatchers.Unconfined)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val vm = PluginViewModel(repository, scope)
            vm.setDeveloperMode(true)
            vm.dismissMessage()

            val pluginAlphaZip = createUnsignedPluginZip("plugin.alpha", "com.host.alpha")
            vm.previewLocal(Uri.fromFile(pluginAlphaZip), allowUnsigned = true)
            vm.confirmInstall(trust = false)
            assertEquals("com.host.alpha", vm.state.value.messageTargetPackage)
            vm.dismissMessage()

            val pluginGammaZip = createUnsignedPluginZip("plugin.gamma", "com.host.uninstalled")
            vm.previewLocal(Uri.fromFile(pluginGammaZip), allowUnsigned = true)
            vm.confirmInstall(trust = false)

            assertNotNull(vm.state.value.message)
            assertNull(vm.state.value.messageTargetPackage)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun moduleStatusWarningClearsWhenPluginPublicationIsConfirmed() {
        val unavailable = PluginArtifactPublisher.State(1L, 0L, "SERVICE_UNAVAILABLE", 0, false)
        assertTrue(
            hasModuleStatusWarning(
                serviceAvailable = true,
                configPublication = null,
                pluginPublication = unavailable,
                installedPluginCount = 1
            )
        )
        val confirmed = PluginArtifactPublisher.State(1L, 1L, null, 0, true)
        assertFalse(
            hasModuleStatusWarning(
                serviceAvailable = true,
                configPublication = null,
                pluginPublication = confirmed,
                installedPluginCount = 1
            )
        )
    }

    @Test
    fun adbInstallSubSwitchRequiresDeveloperModeAndResetsWhenDeveloperModeTurnsOff() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val repository = PluginRepository(context, io = Dispatchers.Unconfined)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val vm = PluginViewModel(repository, scope)
            vm.setDeveloperMode(false)
            assertFalse(vm.state.value.developerMode)
            assertFalse(vm.state.value.adbInstallEnabled)

            // Cannot turn on ADB push-install while developerMode is off.
            vm.setAdbInstallEnabled(true)
            assertFalse(vm.state.value.adbInstallEnabled)
            assertNotNull(vm.state.value.error)
            vm.dismissError()

            // Enable developerMode, then enable ADB push-install.
            vm.setDeveloperMode(true)
            assertTrue(vm.state.value.developerMode)
            assertFalse(vm.state.value.adbInstallEnabled)
            vm.setAdbInstallEnabled(true)
            assertTrue(vm.state.value.adbInstallEnabled)

            // Turning off developerMode automatically turns off ADB push-install.
            vm.setDeveloperMode(false)
            assertFalse(vm.state.value.developerMode)
            assertFalse(vm.state.value.adbInstallEnabled)

            // Re-enabling developerMode keeps ADB push-install off until explicitly re-enabled.
            vm.setDeveloperMode(true)
            assertTrue(vm.state.value.developerMode)
            assertFalse(vm.state.value.adbInstallEnabled)
        } finally {
            scope.cancel()
        }
    }

    private fun installFakeHostPackage(context: android.content.Context, pkg: String) {
        val appInfo = ApplicationInfo().apply {
            packageName = pkg
            name = pkg
        }
        val pkgInfo = PackageInfo().apply {
            packageName = pkg
            applicationInfo = appInfo
        }
        Shadows.shadowOf(context.packageManager).installPackage(pkgInfo)
    }

    private fun createUnsignedPluginZip(pluginId: String, targetPackage: String): File {
        val dexBytes = "dex:$pluginId".toByteArray(StandardCharsets.UTF_8)
        val manifest = JSONObject().apply {
            put("schema", PluginConstants.SCHEMA_VERSION)
            put("id", pluginId)
            put("name", "Plugin $pluginId")
            put("version", "1.0.0")
            put("versionCode", 1)
            put("abi", PluginConstants.PLUGIN_ABI)
            put("minBaseVersionCode", 0)
            put("authorName", "Tester")
            put("description", "Test plugin")
            put("entry", "com.example.plugin.Entry")
            put("targets", JSONArray().put(JSONObject().apply {
                put("packageName", targetPackage)
                put("label", targetPackage)
            }))
            put("features", JSONArray())
            put("files", JSONObject().apply {
                put(PluginZip.DEX_ENTRY, sha256Hex(dexBytes))
            })
        }
        val zipFile = temp.newFile("$pluginId.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry(PluginZip.MANIFEST_ENTRY))
            zos.write(manifest.toString().toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry(PluginZip.DEX_ENTRY))
            zos.write(dexBytes)
            zos.closeEntry()
        }
        return zipFile
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
