package io.github.bilienhancer.hook

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.ClipboardManager
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.bilienhancer.core.AiSummary
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AiSummaryDialogTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val sought = ArrayList<Long>()
    private var playing = true
    private val dialog = AiSummaryDialog(activity, "标题") { sought.add(it) && playing }
    private val summary = AiSummary("讲架构。", listOf(AiSummary.Point(12, "背景", true), AiSummary.Point(75, "方案", false)))

    private val window: AlertDialog get() = ShadowAlertDialog.getLatestAlertDialog()
    private val copy get() = window.getButton(AlertDialog.BUTTON_POSITIVE)

    private fun texts(view: View = window.window!!.decorView): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun tap(text: String) = texts().single { text in it.text }.performClick()

    @Test
    fun aTapOnALineSeeksThereAndSaysWhetherItWorked() {
        dialog.show()
        dialog.fill(Result.success(summary))
        tap("方案")
        assertEquals("已跳到 01:15", ShadowToast.getTextOfLatestToast())
        playing = false
        tap("背景")
        assertTrue("跳不过去" in ShadowToast.getTextOfLatestToast())
        assertEquals(listOf(75_000L, 12_000L), sought)
    }

    @Test
    fun copyWaitsForTheSummaryAndLeavesTheWindowOpen() {
        dialog.show()
        assertFalse(copy.isEnabled)
        dialog.fill(Result.success(summary))
        copy.performClick()
        assertEquals(summary.plainText(), activity.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text)
        assertTrue(window.isShowing)
    }

    @Test
    fun aFailureShowsItsReasonAndNothingToCopy() {
        dialog.show()
        dialog.fill(Result.failure(IOException("还没有总结")))
        assertEquals(1, texts().count { it.text.toString() == "还没有总结" })
        assertFalse(copy.isEnabled)
    }

    @Test
    fun aReplyAfterTheWindowClosedIsDropped() {
        dialog.show()
        window.dismiss()
        dialog.fill(Result.success(summary))
        assertFalse(texts().any { "讲架构" in it.text })
    }
}
