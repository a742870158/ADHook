package com.adhook.util

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.TemporaryFolder
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class UpdateCheckerFlowTest {
    @get:Rule val temporary = TemporaryFolder()
    private class QueuedDispatcher : CoroutineDispatcher() {
        val queue = LinkedBlockingQueue<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { queue.add(block) }
        fun next(): Runnable = queue.poll(5, TimeUnit.SECONDS) ?: error("caller dispatch missing")
        /**
         * 逐个执行 caller 派发的任务，直到 [condition] 成立或用完 [timeoutMs]。
         *
         * 不能写成 `withTimeout { while (...) { queue.poll(...) } }`：循环体内是阻塞取任务，
         * 协程不让出时 withTimeout 的取消永远送不进来，条件若一直不成立就是死循环。
         * 这里用显式截止时间保证一定有界返回。
         */
        fun pumpUntil(timeoutMs: Long, condition: () -> Boolean): Boolean {
            val deadline = System.nanoTime() + timeoutMs * 1_000_000
            while (System.nanoTime() < deadline) {
                if (condition()) return true
                val block = queue.poll(20, TimeUnit.MILLISECONDS) ?: continue
                block.run()
            }
            return condition()
        }
    }
    @Test fun onlyVerifiedMetadataAndReceiptOverloadsRemainInTheCompiledApi() {
        // Kotlin Result is an inline class: public JVM names carry a compiler-generated '-' suffix.
        val downloads = UpdateChecker::class.java.declaredMethods.filter { it.name.substringBefore('-') == "downloadApk" }
        val installs = UpdateChecker::class.java.declaredMethods.filter { it.name.substringBefore('-') == "installApk" }
        assertEquals(1, downloads.size); assertEquals(1, installs.size)
        assertTrue(ReleaseInfo::class.java in downloads.single().parameterTypes)
        assertFalse(String::class.java in downloads.single().parameterTypes)
        assertTrue(DownloadedUpdate::class.java in installs.single().parameterTypes)
        assertFalse(File::class.java in installs.single().parameterTypes)
    }
    /**
     * 取消必须丢弃已产出的产物，且绝不把结果交给调用者。
     *
     * 用 latch 精确卡在“operation 已开始、结果尚未产出”的时刻取消，随后放行 operation。
     * 结果产出后 request 的二次 check 会看到取消状态，产物必须经 discard 清理，
     * 调用者不能拿到 Result。整条路径不依赖 Dispatchers.IO 的调度快慢。
     *
     * 为什么不再断言“续体已恢复、尚未交付”那一刻：`suspendCancellableCoroutine` 在 resume
     * 抢在调用方挂起之前完成时会走 tryResume 内联返回，根本不派发任务到 caller dispatcher；
     * 该窗口是否存在取决于线程调度（本地与 CI 表现不同，旧版据此断言正是历史 flaky 的来源）。
     * 要稳定覆盖它必须给生产代码注入 dispatcher，属于超出本次范围的生产改动。
     */
    @Test(timeout = 60_000) fun cancellationBeforeCallerReceivesResultDiscardsProducedReceipt() = runBlocking {
        val file = temporary.newFile(); Files.write(file.toPath(), byteArrayOf(1))
        val dispatcher = QueuedDispatcher(); val consumed = AtomicBoolean(); val discarded = CompletableDeferred<Unit>()
        val operationStarted = CountDownLatch(1); val releaseOperation = CountDownLatch(1)
        // 被测协程放在独立 scope：不让 runBlocking 等待它，避免“取消恢复任务留在队列里
        // 没人执行”时把整个用例拖到 JUnit 超时（CI 上已复现过）。
        val scope = CoroutineScope(dispatcher)
        val job = scope.launch {
            UpdateChecker.request(20_000, discard = { value: File -> value.delete(); discarded.complete(Unit) }) {
                operationStarted.countDown()
                releaseOperation.await(5, TimeUnit.SECONDS)
                file
            }.getOrThrow()
            consumed.set(true)
        }
        // 第 1 个 Runnable 启动 caller 协程；operation 由 Dispatchers.IO 独立执行。
        dispatcher.next().run()
        assertTrue("operation must start", operationStarted.await(5, TimeUnit.SECONDS))
        // 结果产出之前取消，再放行：产出后的二次 check 必须发现取消并丢弃产物。
        job.cancel()
        releaseOperation.countDown()
        assertTrue("discard callback must run", dispatcher.pumpUntil(5_000) { discarded.isCompleted })
        // 顺带把取消恢复任务泵完，保证不在队列里留下半执行状态（有界，不影响结论）。
        dispatcher.pumpUntil(5_000) { job.isCompleted }
        scope.cancel()
        assertFalse(consumed.get()); assertFalse(file.exists()); assertTrue(job.isCancelled)
    }
    @Test fun tamperedOwnedFileFailsBeforeAnyInstallerOrPermissionIntentCanBeOpened() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val bytes = byteArrayOf(0x50, 0x4b, 3, 4, 1, 2, 3, 4)
        val hash = UpdateApkVerifier.hex(MessageDigest.getInstance("SHA-256").digest(bytes))
        val release = ReleaseInfo("v1.0.2", "1.0.2", "", "", "${UpdateDownloadPolicy.REPO}/releases/download/v1.0.2/ADHook.apk",
            bytes.size.toLong(), "ADHook.apk", "${UpdateDownloadPolicy.REPO}/releases/tag/v1.0.2", hash)
        val file = File(UpdateDownloadPolicy.directory(app.cacheDir), "adhook-update-fixture.apk")
        val receipt = DownloadedUpdate(file, release, hash)
        Files.write(file.toPath(), bytes.copyOf().apply { this[4] = 9 })
        try { assertTrue(UpdateChecker.installApk(app, receipt).isFailure) }
        finally { file.delete() }
    }
}
