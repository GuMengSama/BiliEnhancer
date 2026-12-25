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
import io.github.bilienhancer.core.PutResult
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

    private fun settings() = ActivityScenario.launch<SettingsActivity>(
        Intent(app, SettingsActivity::class.java).putExtra(Contract.EXTRA_ENTRY, AppEntry.SETTINGS.name),
    )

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
        settings().use {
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
    fun bilibiliIsToldWhenTheFrameworkRefusesAndTheOldValueStays() {
        val prefs = ConfigChannel.prefs()!!
        assertEquals(PutResult(true), put(Features.all, "hide_bottom_tabs", "home") { prefs })
        framework.refuses = true
        assertEquals(PutResult(false, "框架拒绝写入"), put(Features.all, "hide_bottom_tabs", "publish") { prefs })
        assertEquals("home", prefs.getString("hide_bottom_tabs", null))
        assertEquals("home", framework.stored["hide_bottom_tabs"])
    }

    private companion object {
        const val WAIT_MS = 5_000L
    }
}
