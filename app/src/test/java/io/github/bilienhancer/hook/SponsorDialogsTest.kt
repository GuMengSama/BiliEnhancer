package io.github.bilienhancer.hook

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import io.github.bilienhancer.core.Bvid
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.RawSegment
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.VideoPage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SponsorDialogsTest {
    private val validUserId = "a".repeat(36)
    private val page = VideoPage(170001L, 123456L)
    private val snapshot = PlaybackSnapshot(page, Bvid.of(page.aid), positionMs = 15_000L, durationMs = 120_000L)

    private fun store(id: String = validUserId, log: RecordingLogger = RecordingLogger()): SponsorUserIdStore {
        val writer = ConfigWriter(log, { PutResult(true) }, Executor { it.run() }, Executor { it.run() })
        return SponsorUserIdStore(writer, log, remoteConnected = { true }, readRemote = { id })
    }

    private fun showListAndWait(
        activity: Activity,
        segments: List<RawSegment>,
        log: RecordingLogger = RecordingLogger(),
    ): AlertDialog {
        val fetched = CountDownLatch(1)
        SponsorDialogs.showSegmentList(
            activity = activity,
            snapshot = snapshot,
            skippedMs = 0L,
            livePositionFor = { snapshot.positionMs },
            userIdStore = store(log = log),
            onSubmitted = {},
            log = log,
            seekTo = { _, _ -> true },
            fetchSegments = {
                fetched.countDown()
                Result.success(segments)
            },
        )
        assertTrue(fetched.await(5, TimeUnit.SECONDS))
        // Wait for the background thread to post render() onto the main looper.
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (textsOf(dialog.window!!.decorView).none { it.contains("正在获取片段") }) break
            Thread.sleep(10)
        }
        return dialog
    }

    private fun allViews(root: View): List<View> = buildList {
        add(root)
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) addAll(allViews(root.getChildAt(i)))
        }
    }

    private fun textsOf(root: View): List<String> =
        allViews(root).filterIsInstance<TextView>().map { it.text.toString() }

    private fun buttonsOf(root: View): List<Button> =
        allViews(root).filterIsInstance<Button>()

    @Test
    fun fullAndPoiSegmentsDoNotOfferCategoryChangeWhileSkipSegmentsDo() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val fullDialog = showListAndWait(
            activity,
            listOf(RawSegment(0.0, 0.0, page.cid.toString(), "uuid-full", "sponsor", "full", 120.0, 0, 3)),
        )
        assertFalse(buttonsOf(fullDialog.window!!.decorView).any { it.text.toString() == "改分类" })
        fullDialog.dismiss()

        val poiDialog = showListAndWait(
            activity,
            listOf(RawSegment(30.0, 30.0, page.cid.toString(), "uuid-poi", "poi_highlight", "poi", 120.0, 0, 2)),
        )
        assertFalse(buttonsOf(poiDialog.window!!.decorView).any { it.text.toString() == "改分类" })
        poiDialog.dismiss()

        val skipDialog = showListAndWait(
            activity,
            listOf(RawSegment(10.0, 20.0, page.cid.toString(), "uuid-skip", "sponsor", "skip", 120.0, 0, 5)),
        )
        assertEquals(1, buttonsOf(skipDialog.window!!.decorView).count { it.text.toString() == "改分类" })
        skipDialog.dismiss()
    }
}
