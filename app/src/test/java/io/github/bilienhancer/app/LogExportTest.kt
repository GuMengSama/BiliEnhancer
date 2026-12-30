package io.github.bilienhancer.app

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.net.toUri
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.bilienhancer.core.AppEntry
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.ExitReason
import io.github.bilienhancer.core.RunExit
import io.github.bilienhancer.core.Samples
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h914dp-port")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LogExportTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val framework = FakeFramework()
    private val file = "content://files/log.txt".toUri()
    private val written = ByteArrayOutputStream()

    @Before
    fun connect() {
        framework.connect()
        restartReportStore()
        shadowOf(app.contentResolver).registerOutputStream(file, written)
    }

    @After
    fun disconnect() = framework.disconnect()

    private fun open(test: (ActivityScenario<SettingsActivity>) -> Unit) =
        ActivityScenario.launch<SettingsActivity>(Intent(app, SettingsActivity::class.java).putExtra(Contract.EXTRA_ENTRY, AppEntry.STATUS.name)).use(test)

    private fun waitFor(what: String, condition: () -> Boolean) = compose.waitUntil(what, 20_000L) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun later(ms: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
        compose.waitForIdle()
    }

    /** Taps the button, which opens the system's picker and nothing else, and hands over how that is answered. */
    private fun tap(page: ActivityScenario<SettingsActivity>): (Int, Intent?) -> Unit {
        compose.onNodeWithText("导出日志").performClick()
        compose.waitForIdle()
        lateinit var picker: Intent
        page.onActivity { picker = shadowOf(it).nextStartedActivityForResult.intent }
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.action)
        assertEquals("text/plain", picker.type)
        assertTrue(Regex("bilienhancer-log-\\d{8}-\\d{6}\\.txt").matches(picker.getStringExtra(Intent.EXTRA_TITLE)!!))
        return { code, data -> page.onActivity { shadowOf(it).receiveResult(picker, code, data) } }
    }

    private fun pick(answer: (Int, Intent?) -> Unit) = answer(Activity.RESULT_OK, Intent().setData(file))

    private fun told(): String {
        waitFor("it says how it went") { ShadowToast.shownToastCount() > 0 }
        return ShadowToast.getTextOfLatestToast()
    }

    private fun log() = written.toByteArray().decodeToString()

    @Test
    fun withoutAnyReportItIsALogAllTheSame() = open { page ->
        pick(tap(page))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("it still waits for an answer", 0, ShadowToast.shownToastCount())
        later(5_000)
        assertEquals("已导出日志", told())
        assertTrue(log(), log().startsWith("BiliEnhancer diagnostics") && "request=NO_ANSWER" in log() && "snapshot=NONE" in log())
        assertFalse("the request is taken back", Contract.KEY_SNAPSHOT_REQUEST in framework.stored)
    }

    @Test
    fun withoutAFrameworkItIsALogAllTheSame() {
        framework.disconnect()
        open { page ->
            pick(tap(page))
            assertEquals("已导出日志", told())
            assertTrue(log(), "request=OFFLINE" in log())
        }
    }

    @Test
    fun aRequestTheFrameworkRefusesIsNotWaitedFor() = open { page ->
        waitFor("the page asks") { Contract.KEY_REPORT_REQUEST in framework.stored }
        framework.refuses = true
        pick(tap(page))
        assertEquals("已导出日志", told())
        assertTrue(log(), "request=NOT_SENT" in log())
    }

    @Test
    fun onlyTheAnswerToItsOwnRequestIsCalledOneAndTheOldFaultIsStillThere() {
        ReportStore.putPast(app, Samples.ruleThrew().copy(started = 1, exit = RunExit.Known(ExitReason.CRASH, System.currentTimeMillis())))
        ReportStore.put(app, Samples.normal("RUNBBB").copy(answers = "someone else's"))
        open { page ->
            val answer = tap(page)
            waitFor("it asks for what is there now, not for a scan") { Contract.KEY_SNAPSHOT_REQUEST in framework.stored }
            val nonce = framework.stored[Contract.KEY_SNAPSHOT_REQUEST] as String
            pick(answer)
            ReportStore.put(app, Samples.normal("RUNBBB", seq = 2).copy(answers = "still someone else's"))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("it waits on", 0, ShadowToast.shownToastCount())
            ReportStore.put(app, Samples.normal("RUNBBB", seq = 3).copy(answers = nonce))
            assertEquals("已导出日志", told())
            assertTrue(log(), "request=ANSWERED" in log() && "state=OK" in log() && "previous=CRASH" in log() && "ClassCastException" in log())
        }
    }

    @Test
    fun restartingWhilePickingDoesNotMarkAnotherRunAsTheAnswer() {
        open { page ->
            val answer = tap(page)
            waitFor("a snapshot was requested") { Contract.KEY_SNAPSHOT_REQUEST in framework.stored }
            val nonce = framework.stored[Contract.KEY_SNAPSHOT_REQUEST] as String
            ReportStore.put(app, Samples.normal().copy(answers = nonce))
            waitFor("the answer arrived") { Contract.KEY_SNAPSHOT_REQUEST !in framework.stored }
            ReportStore.put(app, Samples.normal("RUNBBB").copy(started = Samples.STARTED + 90_000, host = "9.26.0 (9260000)"))
            pick(answer)
            assertEquals("已导出日志", told())
            assertTrue(log(), "request=REPLACED" in log() && "host=9.26.0 (9260000)" in log() && "request=ANSWERED" !in log())
        }
    }

    @Test
    fun recreatingAfterPickingWhileWaitingStillWritesTheDocument() = open { page ->
        pick(tap(page))
        page.recreate()
        later(5_000)
        assertEquals("已导出日志", told())
        assertTrue(log(), "request=NO_ANSWER" in log())
    }

    @Test
    fun cancellingSaysNothingAndTheNextTapStartsAnew() = open { page ->
        tap(page)(Activity.RESULT_CANCELED, null)
        later(5_000)
        assertEquals(0, ShadowToast.shownToastCount())
        assertEquals("", log())
        pick(tap(page))
        later(5_000)
        assertEquals("已导出日志", told())
    }

    @Test
    fun aFileThatCannotBeWrittenIsToldAndTheButtonWorksAgain() = open { page ->
        shadowOf(app.contentResolver).registerOutputStream(file, object : OutputStream() {
            override fun write(b: Int) = throw IOException("no space left")
        })
        pick(tap(page))
        later(5_000)
        assertEquals("导出失败：no space left", told())
        shadowOf(app.contentResolver).registerOutputStream(file, written)
        pick(tap(page))
        later(5_000)
        waitFor("the second one is written") { ShadowToast.getTextOfLatestToast() == "已导出日志" }
    }

    @Test
    fun aPlaceThatWasPickedAfterTheActivityWasMadeAgainIsWrittenTo() = open { page ->
        compose.onNodeWithText("导出日志").performClick()
        compose.waitForIdle()
        var requestCode = 0
        page.onActivity { requestCode = shadowOf(it).nextStartedActivityForResult.requestCode }
        page.recreate()
        compose.waitForIdle()
        page.onActivity { assertTrue(it.activityResultRegistry.dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(file))) }
        later(5_000)
        assertEquals("已导出日志", told())
        assertTrue(log().startsWith("BiliEnhancer diagnostics"))
    }
}
