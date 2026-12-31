package io.github.bilienhancer.hook

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.Application
import android.app.Instrumentation
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.os.Looper
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import io.github.bilienhancer.core.Contract
import io.github.libxposed.api.XposedModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowProcess

/**
 * Starts the whole module as in Bilibili, to see that its parts are wired up. A start fills the objects the rules share, and its threads
 * go on after the test. Robolectric loads the classes once for each SDK, so one that hardly any other test uses keeps that away from them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class HostRuntimeTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val xposed = FakeXposed()
    private val launcher = ComponentName(Contract.HOST_PACKAGE, "${Contract.HOST_PACKAGE}.MainActivityV2")
    private val ownStart = 10_000L
    private val old = Process.myPid() + 1

    @Before
    fun start() {
        shadowOf(app.packageManager).run {
            addActivityIfNotPresent(launcher)
            addIntentFilterForActivity(launcher, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        }
        shadowOf(app.getSystemService(ActivityManager::class.java)).setProcesses(
            listOf(Process.myPid(), old).map { pid -> RunningAppProcessInfo("p$pid", pid, null).also { it.uid = Process.myUid() } },
        )
        ShadowProcess.setStartElapsedRealtime(ownStart)
        ShadowProcess.clearKilledProcesses()
        val module = object : XposedModule() {}.apply { attachFramework(xposed) {} }
        HostRuntime(module, Contract.HOST_PACKAGE, "base.apk", null, javaClass.classLoader!!).start()
    }

    /** Opens Bilibili's first page with a request [at] a time, and waits until the old process is gone. */
    private fun request(at: Long) {
        val intent = Intent(Intent.ACTION_MAIN).setComponent(launcher).putExtra(Contract.EXTRA_RESTART_REQUEST, at)
        val page = Robolectric.buildActivity(Activity::class.java, intent).get()
        for (hook in xposed.hooks.filter { it.target.name == "callActivityOnCreate" }) {
            FakeXposed().also { it.hooks += hook }.call(hook.target, Instrumentation(), page, null)
        }
        assertFalse("the settings are written first, and that is told on this thread", ShadowProcess.wasKilled(old))
        val end = System.nanoTime() + 10_000_000_000
        while (!ShadowProcess.wasKilled(old) && System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue("the old process is still there", ShadowProcess.wasKilled(old))
    }

    @Test
    fun aRequestRestartsBilibili() {
        request(at = ownStart + 1)
        assertEquals(launcher, shadowOf(app).nextStartedActivity.component)
        assertTrue(ShadowProcess.wasKilled(Process.myPid()))
    }

    @Test
    fun aRequestThatStartedBilibiliEndsTheProcessesFromBefore() {
        request(at = ownStart - 1)
        assertNull(shadowOf(app).nextStartedActivity)
        assertFalse(ShadowProcess.wasKilled(Process.myPid()))
    }
}
