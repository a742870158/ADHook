package com.adhook.util

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CompletableDeferred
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
        /**
         * 等 caller 队列里出现任务，但**不执行**它（取到后放回队列）。
         *
         * 用于精确停在“续体已恢复、交付尚未发生”的窗口；若在这里执行任务，
         * 结果就会提前交付给调用者，后面的取消断言失去意义。
         */
        fun awaitPending(timeoutMs: Long): Boolean {
            if (queue.isNotEmpty()) return true
            val pending = queue.poll(timeoutMs, TimeUnit.MILLISECONDS) ?: return false
            queue.add(pending)
            return true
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
    // 该用例涉及真实 IO 线程与 caller dispatcher 的协作；加超时兜底，
    // 让任何意外停滞在 CI 上表现为快速失败，而不是把 job 挂到工作流超时。
    @Test(timeout = 60_000) fun promptCancellationAfterResumeButBeforeCallerDeliveryDiscardsReceipt() = runBlocking {
        val file = temporary.newFile(); Files.write(file.toPath(), byteArrayOf(1))
        val dispatcher = QueuedDispatcher(); val consumed = AtomicBoolean(); val discarded = CompletableDeferred<Unit>()
        val job = launch(dispatcher) {
            UpdateChecker.request(20_000, discard = { value: File -> value.delete(); discarded.complete(Unit) }) { file }.getOrThrow()
            consumed.set(true)
        }
        // 第 1 个 Runnable 启动 caller 协程（进入 suspendCancellableCoroutine）；
        // 真实 IO 由 Dispatchers.IO 独立推进，不等 caller。
        dispatcher.next().run()
        // 等到“续体已恢复、交付任务已入队但尚未执行”——这正是用例名描述的窗口。
        // 此时不能执行该任务，否则结果会提前交付，取消就测不到了。
        assertTrue("resumed delivery must be pending", dispatcher.awaitPending(5_000))
        // 在交付前取消：结果必须经 onCancellation 丢弃，而不是交给调用者。
        job.cancel()
        assertTrue("discard callback must run", dispatcher.pumpUntil(5_000) { discarded.isCompleted })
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
