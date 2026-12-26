package io.github.bilienhancer.hook

import android.app.Activity
import android.app.Application
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.createBitmap
import androidx.core.view.allViews
import androidx.core.view.ancestors
import io.github.bilienhancer.core.MineBlock
import io.github.bilienhancer.core.MineEditorController
import io.github.bilienhancer.core.MineSnapshot
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MineEditorDialogTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val page = MineSnapshot(listOf(MineBlock.SCAN), true, false, emptyList(), capturedAt = 1L)
    private val requests = ArrayList<(Bitmap?) -> Unit>()
    private val saves = ArrayList<Set<String>>()
    private var closes = 0
    private val source = object : MineEditorSource {
        override fun snapshot() = page
        override fun stored(onReady: (MineSnapshot?) -> Unit) = onReady(page)
        override fun icon(key: String, onReady: (Bitmap?) -> Unit) {
            requests += onReady
        }
    }
    private val session = MineEditorSession(MineEditorController(page, emptySet()), source, { saves += it.after }, { closes++ })
    private lateinit var dialog: Dialog
    private val views get() = dialog.window!!.decorView.allViews
    private fun text(label: String) = views.filterIsInstance<TextView>().single { it.text == label }
    private fun banner() = text("成为大会员").ancestors.filterIsInstance<View>().first { it.isClickable }
    private fun frames(count: Int) = repeat(count) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }

    @Before
    fun open() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        MineEditorDialog.show(activity, session)
        dialog = ShadowDialog.getLatestDialog()
        frames(22)
        assertEquals(0, closes)
    }

    @After
    fun dismiss() {
        dialog.dismiss()
        frames(19)
    }

    @Test
    fun reversingAnEditDuringItsFadeRestoresTheBannerAndSavesBothTaps() {
        banner().performClick()
        assertEquals(listOf(setOf(MineBlock.VIP_BANNER.token)), saves)
        assertEquals(0f, text("已隐藏").alpha)
        frames(4)
        val tagOpacity = text("已隐藏").alpha
        assertTrue(tagOpacity > 0f && tagOpacity < 1f)
        banner().performClick()
        assertEquals(listOf(setOf(MineBlock.VIP_BANNER.token), emptySet()), saves)
        frames(19)
        assertTrue(views.filterIsInstance<TextView>().none { it.text == "已隐藏" })
        assertTrue(text("成为大会员").ancestors.filterIsInstance<View>().all { it.alpha == 1f })
        assertFalse(text("全部恢复").isEnabled)
    }

    @Test
    fun pendingIconReachesTheCurrentCanvasAfterEditAndPreview() {
        banner().performClick()
        frames(19)
        assertEquals(1f, text("已隐藏").alpha)
        assertTrue(text("成为大会员").ancestors.filterIsInstance<View>().any { it.alpha == 0.3f })
        text("预览").performClick()
        assertTrue(views.filterIsInstance<TextView>().none { it.text == "成为大会员" })
        text("编辑").performClick()
        val bitmap = createBitmap(12, 12)
        requests.single()(bitmap)
        frames(19)
        assertSame(bitmap, (views.filterIsInstance<ImageView>().single().drawable as BitmapDrawable).bitmap)
        assertEquals(1f, text("已隐藏").alpha)
    }

    @Test
    fun doneClosesOnceAtOnceAndTheSheetLeavesInItsOwnWindowWithoutTakingTaps() {
        val sheet = dialog.findViewById<ViewGroup>(android.R.id.content)!!.getChildAt(0)
        assertEquals(0f, sheet.translationY)
        text("完成").performClick()
        assertEquals(1, closes)
        dialog.cancel()
        frames(5)
        assertSame(dialog.window!!.decorView, sheet.rootView)
        assertTrue(sheet.translationY > 0f && sheet.translationY < sheet.height)
        assertTrue(dialog.window!!.attributes.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        frames(14)
        assertFalse(dialog.isShowing)
        assertEquals(1, closes)
    }

    @Test
    @Suppress("DEPRECATION")
    fun backWhileFinishingClosesOnce() {
        activity.finish()
        dialog.onBackPressed()
        frames(19)
        assertFalse(dialog.isShowing)
        assertEquals(1, closes)
    }

    @Test
    fun touchOutsideClosesOnce() {
        val event = MotionEvent.obtain(0, 0, MotionEvent.ACTION_OUTSIDE, -200f, -200f, 0)
        dialog.dispatchTouchEvent(event)
        event.recycle()
        frames(19)
        assertFalse(dialog.isShowing)
        assertEquals(1, closes)
    }
}
