package io.github.bilienhancer.hook

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import io.github.bilienhancer.core.Bvid
import io.github.bilienhancer.core.HttpReply
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.RawSegment
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.SponsorApi
import io.github.bilienhancer.core.VideoPage
import io.github.bilienhancer.core.Write
import io.github.bilienhancer.net.SponsorHttp
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SponsorDialogsTest {
    private val validUserId = "a".repeat(36)
    private val page = VideoPage(170001L, 123456L)
    private val snapshot = PlaybackSnapshot(page, Bvid.of(page.aid), positionMs = 15_000L, durationMs = 120_000L)
    private lateinit var originalExecutor: Executor
    private lateinit var originalApi: SponsorApi

    @Before
    fun setUp() {
        originalExecutor = SponsorDialogs.bgExecutor
        originalApi = SponsorHttp.api
        SponsorDialogs.bgExecutor = Executor { it.run() }
        SponsorHttp.api = fakeApi { _, _ -> HttpReply(200, "") }
    }

    @After
    fun tearDown() {
        SponsorHttp.api = originalApi
        SponsorDialogs.bgExecutor = originalExecutor
    }

    private fun fakeApi(handler: (method: String, url: String) -> HttpReply): SponsorApi = SponsorApi(
        servers = listOf("https://fake.test"),
        primaryHint = "https://fake.test",
        transport = { method, url, _, _, _ ->
            if (url.endsWith("/api/capabilities")) {
                HttpReply(200, """{"role":"primary","readOnly":false}""")
            } else {
                handler(method, url)
            }
        },
    )

    private fun store(id: String = validUserId, log: RecordingLogger = RecordingLogger()): SponsorUserIdStore {
        val writer = ConfigWriter(log, { PutResult(true) }, Executor { it.run() }, Executor { it.run() })
        return SponsorUserIdStore(writer, log, remoteConnected = { true }, readRemote = { id })
    }

    private fun showListAndWait(
        activity: Activity,
        segments: List<RawSegment>,
        log: RecordingLogger = RecordingLogger(),
    ): AlertDialog {
        SponsorDialogs.showSegmentList(
            activity = activity,
            snapshot = snapshot,
            skippedMs = 0L,
            livePositionFor = { snapshot.positionMs },
            userIdStore = store(log = log),
            onSubmitted = {},
            log = log,
            seekTo = { _, _ -> true },
            fetchSegments = { Result.success(segments) },
        )
        shadowOf(Looper.getMainLooper()).idle()
        return ShadowAlertDialog.getLatestAlertDialog()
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

    @Test
    fun undoAndVoteToastsTellTheTruthAboutTheirResult() {
        val urls = ArrayList<String>()
        SponsorHttp.api = fakeApi { _, url ->
            urls += url
            HttpReply(200, "")
        }
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val dialog = showListAndWait(
            activity,
            listOf(RawSegment(10.0, 20.0, page.cid.toString(), "uuid-1", "sponsor", "skip", 120.0, 0, 5)),
        )
        val buttons = buttonsOf(dialog.window!!.decorView)

        buttons.first { it.text.toString() == "撤销投票" }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("已提交撤销", ShadowToast.getTextOfLatestToast())
        assertTrue(urls.last().contains("type=20"))

        buttons.first { it.text.toString() == "👍" }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val upvoteToast = ShadowToast.getTextOfLatestToast()
        assertFalse(upvoteToast, upvoteToast.contains("投票成功"))
        assertTrue(upvoteToast, upvoteToast.contains("已提交") && upvoteToast.contains("不计票"))
        assertTrue(urls.last().contains("type=1"))

        buttons.first { it.text.toString() == "👎" }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val downvoteToast = ShadowToast.getTextOfLatestToast()
        assertFalse(downvoteToast, downvoteToast.contains("投票成功"))
        assertTrue(downvoteToast, downvoteToast.contains("已提交") && downvoteToast.contains("不计票"))
        assertTrue(urls.last().contains("type=0"))

        dialog.dismiss()
    }

    /** The server answers 200 to these from an ordinary account, and changes nothing. */
    @Test
    fun onALockedSegmentOnlyAnUpvotePassesForOneThatMayCount() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val dialog = showListAndWait(
            activity,
            listOf(RawSegment(10.0, 20.0, page.cid.toString(), "uuid-1", "sponsor", "skip", 120.0, 1, 5)),
        )
        val toasts = listOf("👍", "👎", "撤销投票").associateWith { label ->
            buttonsOf(dialog.window!!.decorView).first { it.text.toString() == label }.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            ShadowToast.getTextOfLatestToast()
        }

        assertEquals(setOf("👎", "撤销投票"), toasts.filterValues { "已锁定" in it }.keys)
    }

    @Test
    fun segmentListDistinguishesSkippedMuteFromIgnoredMute() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val dialog = showListAndWait(
            activity,
            listOf(
                RawSegment(10.0, 15.0, page.cid.toString(), "u-jump", "jumpscare", "mute", 120.0, 0, 2),
                RawSegment(20.0, 30.0, page.cid.toString(), "u-spon", "sponsor", "mute", 120.0, 0, 1),
            ),
        )
        val texts = textsOf(dialog.window!!.decorView)
        assertTrue(texts.any { it == "惊吓片段 · 静音（按跳过处理）" })
        assertTrue(texts.any { it == "恰饭 · 静音（不支持，已忽略）" })
        dialog.dismiss()
    }

    @Test
    fun copyOldIdKeepsConfirmationOpenWithoutChangingIdOrLosingNewId() {
        val oldId = "a".repeat(36)
        val typedNewId = "b".repeat(36)
        SponsorHttp.api = fakeApi { _, _ ->
            HttpReply(200, """{"userName":"alice","segmentCount":1,"viewCount":2,"minutesSaved":1.0,"vip":false,"warnings":0,"warningReason":"","banned":false}""")
        }
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val log = RecordingLogger()
        val writes = ArrayList<Write>()
        val writer = ConfigWriter(log, { writes += it; PutResult(true) }, Executor { it.run() }, Executor { it.run() })
        val userIdStore = SponsorUserIdStore(writer, log, remoteConnected = { true }, readRemote = { oldId })

        SponsorDialogs.showAccount(activity, userIdStore, log)
        shadowOf(Looper.getMainLooper()).idle()
        val accountDialog = ShadowAlertDialog.getLatestAlertDialog()
        shadowOf(accountDialog).clickOnItem(3) // 更换私人 ID
        shadowOf(Looper.getMainLooper()).idle()

        val changeDialog = ShadowAlertDialog.getLatestAlertDialog()
        val input = allViews(changeDialog.window!!.decorView).filterIsInstance<EditText>().single()
        input.setText(typedNewId)
        changeDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val confirmDialog = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(confirmDialog.isShowing)
        confirmDialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick() // 复制旧 ID
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue("dialog must stay open after copying old id", confirmDialog.isShowing)
        assertEquals(oldId, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        assertTrue("private id must not change on copy", writes.isEmpty())
        assertEquals(oldId, userIdStore.resolve(activity))

        confirmDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick() // 确认更换
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(confirmDialog.isShowing)
        assertEquals(typedNewId, (writes.single() as Write.Text).text)
        assertEquals(typedNewId, userIdStore.resolve(activity))
    }

    @Test
    fun voteAndSubmitLogsNeverContainUuidBvidOrCid() {
        val secretUuid = "seg-uuid-0123456789abcdef"
        val log = RecordingLogger()
        SponsorHttp.api = fakeApi { _, url ->
            when {
                url.contains("voteOnSponsorTime") -> HttpReply(400, "rejected $secretUuid")
                url.contains("skipSegments") -> HttpReply(400, "rejected ${snapshot.bvid} cid=${page.cid}")
                else -> HttpReply(200, "")
            }
        }
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val listDialog = showListAndWait(
            activity,
            listOf(RawSegment(10.0, 20.0, page.cid.toString(), secretUuid, "sponsor", "skip", 120.0, 0, 5)),
            log = log,
        )
        buttonsOf(listDialog.window!!.decorView).first { it.text.toString() == "👍" }.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        // Open submit dialog and submit a valid segment.
        listDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val submitDialog = ShadowAlertDialog.getLatestAlertDialog()
        val inputs = allViews(submitDialog.window!!.decorView).filterIsInstance<EditText>()
        inputs[0].setText("30")
        inputs[1].setText("45")
        submitDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        submitDialog.dismiss()

        val allLogged = log.infos + log.warns + log.errors
        assertTrue(allLogged.any { it.contains("vote") })
        assertTrue(allLogged.any { it.contains("submit") })
        for (entry in allLogged) {
            assertFalse("log leaked uuid: $entry", entry.contains(secretUuid))
            assertFalse("log leaked bvid: $entry", entry.contains(snapshot.bvid))
            assertFalse("log leaked cid: $entry", entry.contains(page.cid.toString()))
        }
    }
}
