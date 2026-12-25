package io.github.bilienhancer.hook

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import io.github.bilienhancer.core.matcherOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ListEditorTest {
    @Test
    fun savingAnInvalidRegexKeepsTheDialogOpenWithTheSameRefusalMessageAndValidInputSaves() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val saved = ArrayList<List<String>>()
        ListEditor(activity, listOf("广告")) { matcherOf(it.trim()) == null }.show("屏蔽关键词", "提示") { saved += it }

        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(dialog.isShowing)
        val root = dialog.window!!.decorView
        val field = descendants(root).filterIsInstance<EditText>().single()
        val refusal = descendants(root).filterIsInstance<TextView>().single { it.text.toString() == "正则表达式无效，未添加" }
        val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)

        field.setText("/(/")
        save.performClick()
        assertTrue("invalid regex keeps the dialog open", dialog.isShowing)
        assertEquals(View.VISIBLE, refusal.visibility)
        assertTrue("invalid regex is not saved", saved.isEmpty())

        field.setText("/ok/")
        assertEquals(View.GONE, refusal.visibility)
        save.performClick()
        assertFalse(dialog.isShowing)
        assertEquals(listOf(listOf("广告", "/ok/")), saved)
    }

    private fun descendants(root: View): List<View> {
        val out = ArrayList<View>()
        fun walk(view: View) {
            out += view
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) walk(view.getChildAt(i))
            }
        }
        walk(root)
        return out
    }
}
