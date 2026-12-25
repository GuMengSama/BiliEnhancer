package io.github.bilienhancer.app

import android.app.Application
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.bilienhancer.core.AppEntry
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Location
import io.github.bilienhancer.core.Locations
import io.github.bilienhancer.core.LocationsCodec
import io.github.bilienhancer.core.MineTargets
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.foundAt
import org.junit.After
import org.junit.Assert.assertEquals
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
class SettingsActivityTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val framework = FakeFramework()

    @Before
    fun connect() = framework.connect()

    @After
    fun disconnect() = framework.disconnect()

    private fun open(entry: AppEntry) =
        ActivityScenario.launch<SettingsActivity>(Intent(app, SettingsActivity::class.java).putExtra(Contract.EXTRA_ENTRY, entry.name))

    private fun openCategory(title: String) {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(title))
        compose.onNodeWithText(title).performClick()
        compose.waitForIdle()
    }

    /** Writes answer from another thread, so what they post to the main thread has to be run too. */
    private fun waitFor(what: String, condition: () -> Boolean) = compose.waitUntil(what, WAIT_MS) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun shows(switch: String, state: SemanticsMatcher) =
        compose.onAllNodes(state and hasAnyAncestor(hasText(switch))).fetchSemanticsNodes().size == 1

    @Test
    fun aRefusedSwitchGoesBackAndSaysSoAndAnAcceptedOneReachesBilibili() {
        open(AppEntry.SETTINGS).use {
            openCategory("启动与更新")
            val switch = Features.byKey(Features.SPLASH_AD)!!.title
            framework.refuses = true
            compose.onNodeWithText(switch).performClick()
            waitFor("the refusal is told") { ShadowToast.shownToastCount() > 0 }
            assertEquals("保存失败：框架拒绝写入", ShadowToast.getTextOfLatestToast())
            assertTrue("the switch is off again", shows(switch, isOff()))

            framework.refuses = false
            compose.onNodeWithText(switch).performClick()
            waitFor("the switch is stored") { framework.stored[Features.SPLASH_AD] == true }
            waitFor("the switch is on") { shows(switch, isOn()) }
        }
    }

    @Test
    fun aTapMadeWhileTheFrameworkStillTakesTheLastOneBuildsOnIt() {
        open(AppEntry.SETTINGS).use {
            openCategory("启动与更新")
            val switch = compose.onNodeWithText(Features.byKey(Features.SPLASH_AD)!!.title)
            synchronized(framework.stored) {
                switch.performClick()
                switch.performClick()
            }
            waitFor("both taps are stored") { framework.stored[Features.SPLASH_AD] == false }
        }
        open(AppEntry.MINE_EDITOR).use {
            synchronized(framework.stored) {
                compose.onNodeWithText("我的课程").performClick()
                compose.onNodeWithText("个性装扮").performClick()
            }
            waitFor("both tiles are stored") { MineTargets.parse(framework.stored[Features.MINE_PURIFY_HIDDEN] as? String).size == 2 }
        }
    }

    @Test
    fun bilibiliIsToldWhenTheFrameworkRefusesAndTheOldValueStays() {
        val prefs = ConfigChannel.prefs()!!
        assertEquals(PutResult(true), put(Features.all, "hide_bottom_tabs", "home") { prefs })
        framework.refuses = true
        assertEquals(PutResult(false, "框架拒绝写入"), put(Features.all, "hide_bottom_tabs", "publish") { prefs })
        assertEquals("home", prefs.getString("hide_bottom_tabs", null))
        assertEquals("home", framework.stored["hide_bottom_tabs"])
    }

    @Test
    fun rescanningForgetsWhatABrokenScanLeftAndOpeningThePageDoesNot() {
        val answers = mapOf(
            "found" to foundAt("La;->b()V"),
            "none" to Location.Missed("0 matches"),
            "crashed" to Location.Missed("scan crashed"),
            "failed" to Location.Missed("scan failed: UnsatisfiedLinkError: dexkit"),
            "query" to Location.Missed("query failed: IllegalStateException: x"),
        )
        framework.disconnect()
        val scanned = FakeFramework(Contract.KEY_LOCATIONS to LocationsCodec.encode(Locations("host.apk", "module.apk", answers)))
        scanned.connect()
        fun stored() = LocationsCodec.decode(scanned.stored[Contract.KEY_LOCATIONS] as String)!!.points.keys
        open(AppEntry.STATUS).use {
            waitFor("the page asks for a report") { Contract.KEY_REPORT_REQUEST in scanned.stored }
            assertEquals(answers.keys, stored())
            val automatic = scanned.stored[Contract.KEY_REPORT_REQUEST]
            compose.onNodeWithText("重新扫描").performClick()
            waitFor("the button asks again") { scanned.stored[Contract.KEY_REPORT_REQUEST] != automatic }
            assertEquals(setOf("found", "none"), stored())
        }
        scanned.disconnect()
    }

    private companion object {
        const val WAIT_MS = 20_000L
    }
}
