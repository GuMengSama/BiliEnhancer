package io.github.bilienhancer.app

import android.app.Application
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import io.github.bilienhancer.core.Apk
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowPackageInstaller

/** The real installer against a local server and Robolectric's install sessions. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SessionInstallerTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val sessions get() = app.packageManager.packageInstaller.mySessions
    private val statuses get() = shadowOf(app).broadcastIntents.filter { it.action.orEmpty().contains("INSTALL_STATUS") }

    private val threads = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val lastByteSeen = CountDownLatch(1)
    private val scope = CoroutineScope(Job() + Dispatchers.Default)
    @Volatile private var step: InstallStep? = null

    @Before
    fun serve() {
        server.executor = threads
        server.createContext("/") {
            it.sendResponseHeaders(200, 0)
            it.responseBody.write("hello".toByteArray())
            it.responseBody.flush()
            // The answer has no length, so the reader waits for its end.
            lastByteSeen.await()
            it.close()
        }
        server.start()
    }

    @After
    fun stop() {
        lastByteSeen.countDown()
        scope.cancel()
        server.stop(0)
        threads.shutdownNow()
    }

    private fun install() = scope.async {
        try {
            SessionInstaller(app).install(Apk("http://127.0.0.1:${server.address.port}/", 5, null)).collect { step = it }
            "ended"
        } catch (e: IOException) {
            e.message
        }
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!condition()) {
            check(System.nanoTime() < end) { "timed out: $what" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private fun answer(status: Int, extras: Intent.() -> Unit = {}) {
        val id = sessions.single().sessionId
        app.sendBroadcast(Intent("${app.packageName}.INSTALL_STATUS.$id").setPackage(app.packageName).putExtra(PackageInstaller.EXTRA_STATUS, status).apply(extras))
    }

    @Test
    fun cancellingAtTheLastByteCommitsNothing() {
        val install = install()
        waitFor("all bytes") { step == InstallStep.Downloading(100) }
        install.cancel()
        lastByteSeen.countDown()
        waitFor("the end") { install.isCompleted }
        assertEquals(emptyList<Intent>(), statuses)
        assertTrue(sessions.isEmpty())
    }

    @Test
    @Config(shadows = [SilentSession::class])
    fun cancellingWhileTheSystemAsksDropsTheSession() {
        lastByteSeen.countDown()
        val install = install()
        waitFor("the download") { step == InstallStep.Downloading(100) }
        answer(PackageInstaller.STATUS_PENDING_USER_ACTION) { putExtra(Intent.EXTRA_INTENT, Intent("ask")) }
        waitFor("the question") { (step as? InstallStep.Confirm)?.ask?.action == "ask" }
        install.cancel()
        waitFor("the end") { install.isCompleted }
        assertTrue(sessions.isEmpty())
    }

    @Test
    @Config(shadows = [SilentSession::class])
    fun decliningIsNoFailureButAFailedVerificationIs() {
        lastByteSeen.countDown()
        for ((reason, end) in listOf(null to "ended", 1 to "系统无法联网验证开发者", 2 to "系统未通过开发者验证", 0 to "系统未能完成开发者验证")) {
            step = null
            val install = install()
            waitFor("the download") { step == InstallStep.Downloading(100) }
            answer(PackageInstaller.STATUS_FAILURE_ABORTED) { reason?.let { putExtra("android.content.pm.extra.DEVELOPER_VERIFICATION_FAILURE_REASON", it) } }
            waitFor("the end") { install.isCompleted }
            @Suppress("OPT_IN_USAGE")
            assertEquals(end, install.getCompleted())
        }
    }

    @Test
    @Config(shadows = [RestrictedInstaller::class])
    fun aPersonWhoMayNotInstallIsToldSo() {
        val install = install()
        waitFor("the end") { install.isCompleted }
        @Suppress("OPT_IN_USAGE")
        assertEquals("系统拒绝了安装请求", install.getCompleted())
    }

    @Implements(PackageInstaller::class)
    class RestrictedInstaller : ShadowPackageInstaller() {
        @Implementation
        override fun createSession(params: PackageInstaller.SessionParams): Int = throw SecurityException("User restriction prevents installing")
    }

    /** Leaves the answer to the test. Robolectric's own sends one without a status as soon as a session is committed. */
    @Implements(PackageInstaller.Session::class)
    class SilentSession : ShadowPackageInstaller.ShadowSession() {
        @Implementation
        override fun commit(statusReceiver: IntentSender) = Unit
    }
}
