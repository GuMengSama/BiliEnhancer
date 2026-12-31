package io.github.bilienhancer.hook

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.Application
import android.app.Instrumentation
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.RecordingLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class HostRestartTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val log = RecordingLogger()
    private val killed = ArrayList<Int>()
    private val launcher = ComponentName(Contract.HOST_PACKAGE, "${Contract.HOST_PACKAGE}.MainActivityV2")
    private val ownStart = 10_000L
    private val restart = HostRestart(log, { app }, { ownStart }, killed::add)

    private fun installHost() = shadowOf(app.packageManager).run {
        addActivityIfNotPresent(launcher)
        addIntentFilterForActivity(launcher, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
    }

    private fun runProcesses(vararg pidToUid: Pair<Int, Int>) =
        shadowOf(app.getSystemService(ActivityManager::class.java)).setProcesses(
            pidToUid.map { (pid, uid) -> RunningAppProcessInfo("p$pid", pid, null).also { it.uid = uid } },
        )

    @Test
    fun aRestartOpensTheFirstPageAndEndsOnlyItsOwnProcessesItselfLast() {
        installHost()
        val own = Process.myPid()
        runProcesses(own to Process.myUid(), own + 1 to Process.myUid(), own + 2 to Process.myUid() + 1)
        restart.restart()
        assertEquals(launcher, shadowOf(app).nextStartedActivity.component)
        assertEquals(listOf(own + 1, own), killed)
    }

    @Test
    fun nothingEndsWhenTheFirstPageCannotOpen() {
        assertThrows(IllegalStateException::class.java) { restart.restart() }
        assertEquals(emptyList<Int>(), killed)
    }

    private fun request(at: Long) = Intent(Intent.ACTION_MAIN).putExtra(Contract.EXTRA_RESTART_REQUEST, at)

    /** What the host does when its first page starts with [intent], or when it brings the page back with its [saved] state. */
    private fun open(intent: Intent, saved: Bundle? = null, page: ComponentName = launcher, answer: (Long) -> Unit = restart::answer) {
        val xposed = FakeXposed()
        restart.watch(xposed, answer)
        val activity = Robolectric.buildActivity(Activity::class.java, intent.setComponent(page)).get()
        xposed.call(xposed.hooks.single().target, Instrumentation(), activity, saved)
    }

    @Test
    fun theStartAndTheKillsAreOneTaskOfTheMainThreadOnBothWays() {
        installHost()
        val own = Process.myPid()
        runProcesses(own to Process.myUid(), own + 1 to Process.myUid())
        val main = ArrayList<Runnable>()
        val writer = ConfigWriter(log, { PutResult(true) }, { it.run() }, { main.add(it) })
        val ways = listOf(
            { writer.afterWrites(task = restart::restart) },
            { open(request(at = ownStart + 1)) { request -> writer.afterWrites { restart.answer(request) } } },
        )
        for (ask in ways) {
            ask()
            assertNull(shadowOf(app).nextStartedActivity)
            assertEquals(emptyList<Int>(), killed)
            main.single().run()
            assertEquals(launcher, shadowOf(app).nextStartedActivity.component)
            assertEquals(listOf(own + 1, own), killed)
            assertEquals("nothing is left for later", 1, main.size)
            main.clear()
            killed.clear()
        }
    }

    @Test
    fun aRequestRestartsAProcessThatStartedBeforeIt() {
        installHost()
        val own = Process.myPid()
        runProcesses(own to Process.myUid(), own + 1 to Process.myUid())
        open(request(at = ownStart + 1))
        val again = shadowOf(app).nextStartedActivity
        assertEquals(launcher, again.component)
        assertFalse("the new process must not restart again", again.hasExtra(Contract.EXTRA_RESTART_REQUEST))
        assertEquals(listOf(own + 1, own), killed)
    }

    @Test
    fun aProcessThatStartedForTheRequestStaysAndEndsOnlyTheOldOnes() {
        installHost()
        val own = Process.myPid()
        runProcesses(own to Process.myUid(), own + 1 to Process.myUid(), own + 3 to Process.myUid())
        restart.noteOthers()
        runProcesses(own to Process.myUid(), own + 1 to Process.myUid(), own + 2 to Process.myUid())
        open(request(at = ownStart - 100))
        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals(listOf(own + 1), killed)
    }

    @Test
    fun anAnswerBeforeTheOldProcessesAreKnownEndsThoseThereAndNoLaterOnes() {
        installHost()
        val own = Process.myPid()
        runProcesses(own to Process.myUid(), own + 1 to Process.myUid())
        open(request(at = ownStart - 100))
        assertEquals(listOf(own + 1), killed)
        runProcesses(own to Process.myUid(), own + 2 to Process.myUid())
        restart.noteOthers()
        open(request(at = ownStart - 100))
        assertEquals(listOf(own + 1), killed)
    }

    @Test
    fun aPidIsForgottenOnceItWasUsed() {
        installHost()
        val own = Process.myPid()
        runProcesses(own to Process.myUid(), own + 1 to Process.myUid())
        restart.noteOthers()
        repeat(2) { open(request(at = ownStart - 100)) }
        assertEquals("the second time the pid is another process", listOf(own + 1), killed)
    }

    @Test
    fun aRequestThatComesBackWithThePageIsNotAnsweredAgain() {
        installHost()
        val own = Process.myPid()
        runProcesses(own to Process.myUid(), own + 1 to Process.myUid())
        restart.noteOthers()
        for (at in listOf(ownStart - 100, ownStart + 1)) {
            open(request(at), saved = Bundle())
            open(request(at).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
        }
        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals(emptyList<Int>(), killed)
    }

    @Test
    fun onlyTheLauncherActivityMayCarryARequestAndNoOtherIsRead() {
        installHost()
        val other = ComponentName(Contract.HOST_PACKAGE, "${Contract.HOST_PACKAGE}.OtherActivity")
        shadowOf(app.packageManager).addActivityIfNotPresent(other)
        var read = false
        val intent = object : Intent(request(at = ownStart + 1)) {
            override fun getLongExtra(name: String?, defaultValue: Long) = super.getLongExtra(name, defaultValue).also { read = true }
        }
        open(intent, page = other)
        assertFalse("reading the extras of another page can break them", read)
        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals(emptyList<Int>(), killed)
    }

    @Test
    fun aStartWithoutARequestChangesNothing() {
        installHost()
        open(Intent(Intent.ACTION_MAIN))
        open(request(at = ownStart + 1).setAction(Intent.ACTION_VIEW))
        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals(emptyList<Int>(), killed)
    }
}
