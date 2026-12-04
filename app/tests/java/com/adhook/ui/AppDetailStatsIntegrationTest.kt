package com.adhook.ui

import android.os.Looper
import com.adhook.config.ConfigManager
import com.adhook.config.ConfigProvider
import com.adhook.config.model.CustomRule
import com.adhook.config.subscription.SubscriptionManager
import com.adhook.ui.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppDetailStatsIntegrationTest {
    @Test fun lateStatsReportIsObservedAndLeavingTheScreenUnregistersObserver() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val repository = ConsoleRepository(context)
        val pkg = "com.observe.host"
        val uri = ConfigProvider.CONTENT_URI.buildUpon().appendPath("runtime-stats").appendPath(pkg).build()
        var changes = 0
        val job = launch(Dispatchers.Unconfined) { repository.observeRuntimeStats(pkg).collect { changes++ } }
        yield()
        context.contentResolver.notifyChange(uri, null)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        yield()
        assertEquals(1, changes)
        job.cancelAndJoin()
        context.contentResolver.notifyChange(uri, null)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        yield()
        assertEquals(1, changes)
    }

    @Test fun appDetailViewModelReportsSpecificDiskFailureAndRefreshesMissingRule() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        listOf("adhook_config.json", "adhook_config.json.tmp", "adhook_config.json.bak",
            "subscriptions.json", "subscription_overrides.json", "subscription_meta.json").forEach {
            File(context.filesDir, it).deleteRecursively()
        }
        ConfigManager::class.java.getDeclaredField("sInstance").apply { isAccessible = true }.set(null, null)
        SubscriptionManager::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)

        val pkg = "com.detail.delete.host"
        val cm = ConfigManager.getInstance(context)
        val rule = CustomRule("拾取规则", CustomRule.TYPE_RES_ID, "ad_banner", CustomRule.ACTION_COLLAPSE)
        cm.getAppConfig(pkg)!!.addCustomRule(rule)
        assertTrue(cm.saveSynchronously())

        val repository = ConsoleRepository(context, Dispatchers.Unconfined)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val vm = AppDetailViewModel(repository, scope)
            vm.open(pkg)
            assertEquals(1, vm.state.value.snapshot?.config?.customRules?.size)

            val blocked = File(context.filesDir, "adhook_config.json.tmp")
            assertTrue(blocked.mkdir())
            vm.remove(rule.id)
            val error = vm.state.value.error
            assertNotNull(error)
            assertFalse(error!!.contains("检查输入"))
            assertTrue(error.contains("写入") || error.contains("权限"))
            assertTrue(blocked.delete())
            vm.dismissError()

            // Simulate rule already deleted from the in-host floating panel before UI refresh.
            assertTrue(cm.removeCustomRule(pkg, rule.id))
            vm.remove(rule.id)
            assertNull(vm.state.value.error)
            assertTrue(vm.state.value.notice.orEmpty().contains("已不存在"))
            assertTrue(vm.state.value.snapshot?.config?.customRules.orEmpty().isEmpty())
        } finally {
            scope.cancel()
        }
    }
}
