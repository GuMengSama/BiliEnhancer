package io.github.bilienhancer.hook

import android.app.Activity
import android.app.Application
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.core.view.allViews
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SponsorManualPromptTest {
    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val prompt = SponsorManualPrompt()
    private val done = ArrayList<String>()

    private fun show(action: String) =
        prompt.show(activity, title = "恰饭", subtitle = "", actionLabel = action, accentColor = 0, durationMs = 5_000) { done += action }

    private fun find(text: String): View? = activity.window.decorView.allViews.firstOrNull { it is TextView && it.text.toString() == text }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test
    fun aSecondTapOnTheButtonOnItsWayOutDoesNothing() {
        show("跳过")
        pass(1_000)
        val button = find("跳过")!!
        button.performClick()
        assertFalse(prompt.isShowing)
        button.performClick()
        assertEquals(listOf("跳过"), done)
        pass(1_000)
        assertEquals(null, find("跳过"))
    }

    @Test
    fun theButtonOnItsWayOutLeavesTheNextOneAlone() {
        show("跳过")
        pass(1_000)
        val oldClose = find("×")!!
        show("撤销")
        oldClose.performClick()
        pass(1_000)
        assertTrue(prompt.isShowing)
        assertEquals(null, find("跳过"))
        find("撤销")!!.performClick()
        assertEquals(listOf("撤销"), done)
    }

    @Test
    fun itLeavesWhenItsTimeIsUpEvenIfTappedLate() {
        show("撤销")
        pass(4_900)
        val button = find("撤销")!!
        assertTrue(prompt.isShowing)
        pass(110)
        assertFalse(prompt.isShowing)
        button.performClick()
        pass(1_000)
        assertEquals(emptyList<String>(), done)
        assertEquals(null, find("撤销"))
    }

    @Test
    fun aVideoThatIsGoneTakesItAwayAtOnce() {
        show("跳过")
        pass(1_000)
        prompt.remove()
        assertFalse(prompt.isShowing)
        assertEquals(null, find("跳过"))
    }

    @Test
    fun aVideoThatIsGoneTakesTheOneOnItsWayOutAsWell() {
        show("跳过")
        pass(1_000)
        show("撤销")
        prompt.dismiss()
        prompt.remove()
        assertEquals(null, find("跳过"))
        assertEquals(null, find("撤销"))
    }
}
