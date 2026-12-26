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
import io.github.bilienhancer.core.PrivateId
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
class SponsorWindowsTest {
    private val validUserId = "a".repeat(36)

    /** Of its own for each test, since the drafts of a page outlive its windows. */
    private val page = VideoPage(170001L, nextCid++)
    private var snapshot = playing(page)
    private lateinit var originalExecutor: Executor
    private lateinit var originalApi: SponsorApi

    @Before
    fun setUp() {
        originalExecutor = Background.executor
        originalApi = SponsorHttp.api
        Background.executor = Executor { it.run() }
        SponsorHttp.api = fakeApi { _, _ -> HttpReply(200, "") }
    }

    @After
    fun tearDown() {
        SponsorHttp.api = originalApi
        Background.executor = originalExecutor
    }

    private fun playing(page: VideoPage) = PlaybackSnapshot(page, Bvid.of(page.aid), positionMs = 15_000L, durationMs = 120_000L)

    /** Holds back what the dialogs do in the background until it is told to go on. */
    private class Held : Executor {
        private val tasks = ArrayDeque<Runnable>()

        override fun execute(task: Runnable) {
            tasks += task
        }

        fun runAll() {
            while (tasks.isNotEmpty()) {
                tasks.removeFirst().run()
                shadowOf(Looper.getMainLooper()).idle()
            }
        }
    }

    private fun newActivity(): Activity = Robolectric.buildActivity(Activity::class.java).setup().get()

    private fun AlertDialog.submit() = tap(getButton(AlertDialog.BUTTON_POSITIVE))

    private fun showAccount(activity: Activity, ids: SponsorUserIdStore = store()): AlertDialog {
        AccountWindow(activity, ids, RecordingLogger()).show()
        shadowOf(Looper.getMainLooper()).idle()
        return ShadowAlertDialog.getLatestAlertDialog()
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

    private var position: Long? = snapshot.positionMs
    private var seekable = true
    private val sought = ArrayList<Long>()
    private var refreshed = 0

    private fun showListAndWait(
        activity: Activity,
        segments: List<RawSegment>,
        log: RecordingLogger = RecordingLogger(),
        id: String = validUserId,
    ): AlertDialog {
        val reviewed = ReviewedPage(
            snapshot,
            position = { position },
            seek = { sought.add(it) && seekable },
            segments = { Result.success(segments) },
            refresh = { refreshed++ },
        )
        SegmentsWindow(activity, reviewed, skippedMs = 0, store(id, log), log).show()
        shadowOf(Looper.getMainLooper()).idle()
        return ShadowAlertDialog.getLatestAlertDialog()
    }

    /** Opens the window to mark segments from the list of [segments], as the only way there. */
    private fun showSubmit(activity: Activity, segments: List<RawSegment> = emptyList(), log: RecordingLogger = RecordingLogger()): AlertDialog {
        tap(showListAndWait(activity, segments, log).getButton(AlertDialog.BUTTON_POSITIVE))
        return ShadowAlertDialog.getLatestAlertDialog()
    }

    private fun tap(view: View) {
        view.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun AlertDialog.tap(label: String) = tap(buttonsOf(window!!.decorView).first { label in it.text })

    private fun AlertDialog.type(vararg texts: String) =
        allViews(window!!.decorView).filterIsInstance<EditText>().zip(texts).forEach { (field, text) -> field.setText(text) }

    private fun AlertDialog.typed() = allViews(window!!.decorView).filterIsInstance<EditText>().map { it.text.toString() }

    private fun mark(from: Double, to: Double, category: String, action: String, locked: Int = 0, madeForSec: Double = 120.0) =
        RawSegment(from, to, page.cid.toString(), "uuid-$category", category, action, madeForSec, locked, 5)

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
        assertTrue("撤回" in ShadowToast.getTextOfLatestToast())
        assertTrue(urls.last().contains("type=20"))

        buttons.first { it.text.toString() == "👍" }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val upvoteToast = ShadowToast.getTextOfLatestToast()
        assertTrue(upvoteToast, "已发出" in upvoteToast && "可能不计" in upvoteToast)
        assertTrue(urls.last().contains("type=1"))

        buttons.first { it.text.toString() == "👎" }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val downvoteToast = ShadowToast.getTextOfLatestToast()
        assertTrue(downvoteToast, "已发出" in downvoteToast && "可能不计" in downvoteToast)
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

        assertEquals(setOf("👎", "撤销投票"), toasts.filterValues { "锁定" in it }.keys)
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
        assertTrue(texts.any { it == "惊吓片段 · 静音，这里会跳过" })
        assertTrue(texts.any { it == "恰饭 · 静音，这里不处理" })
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

        AccountWindow(activity, userIdStore, log).show()
        shadowOf(Looper.getMainLooper()).idle()
        val accountDialog = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(textsOf(accountDialog.window!!.decorView).any { "alice" in it })
        accountDialog.tap("更换私人 ID")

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
        submitDialog.type("30", "45")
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

    @Test
    fun aMarkForAnotherCutOfTheVideoOffersNoJump() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val list = showListAndWait(activity, listOf(mark(10.0, 20.0, "sponsor", "skip"), mark(30.0, 40.0, "intro", "skip", madeForSec = 60.0)))
        assertEquals(1, buttonsOf(list.window!!.decorView).count { "跳过去看看" in it.text })
        list.tap("跳过去看看")
        assertEquals(listOf(10_000L), sought)
        assertFalse(list.isShowing)
    }

    @Test
    fun aVoteWithAWeakIdStaysHere() {
        val urls = ArrayList<String>()
        SponsorHttp.api = fakeApi { _, url -> HttpReply(200, "").also { urls += url } }
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        showListAndWait(activity, listOf(mark(10.0, 20.0, "sponsor", "skip")), id = "abcd").tap("👍")
        assertTrue("太短" in ShadowToast.getTextOfLatestToast())
        assertEquals(emptyList<String>(), urls)
    }

    @Test
    fun aCategoryChangeProposesThePickedOne() {
        val urls = ArrayList<String>()
        SponsorHttp.api = fakeApi { _, url -> HttpReply(200, "").also { urls += url } }
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        showListAndWait(activity, listOf(mark(10.0, 20.0, "sponsor", "skip"))).tap("改分类")
        val choices = shadowOf(ShadowAlertDialog.getLatestAlertDialog())
        choices.clickOnItem(choices.items.indexOf("片头"))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(urls.single().endsWith("&category=intro"))
    }

    @Test
    fun aSubmissionSendsWhatWasTypedAndForgetsTheDraft() {
        val requests = ArrayList<String>()
        SponsorHttp.api = SponsorApi(servers = listOf("https://fake.test"), primaryHint = "https://fake.test", transport = { _, url, body, _, _ ->
            if (body != null) requests += body
            HttpReply(200, if (url.endsWith("/api/capabilities")) """{"role":"primary"}""" else "")
        })
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val submit = showSubmit(activity)
        assertEquals(listOf("0:15.0", "0:15.0"), submit.typed())
        submit.type("0:30", "0:45")
        position = 50_000
        submit.tap("再加一段")
        assertEquals(listOf("0:30", "0:45", "0:50.0", "0:50.0"), submit.typed())
        submit.tap("去掉")
        submit.type("0:30", "0:45")
        tap(submit.getButton(AlertDialog.BUTTON_POSITIVE))

        assertTrue(requests.single(), "\"segment\":[30,45]" in requests.single().replace(".0", ""))
        assertEquals(1, refreshed)
        assertFalse(submit.isShowing)
        assertEquals("0:15.0", showSubmit(activity).typed().first())
    }

    @Test
    fun aRefusedSubmissionKeepsTheDraftAndTheWindow() {
        SponsorHttp.api = fakeApi { _, _ -> HttpReply(403, "no") }
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val submit = showSubmit(activity)
        submit.type("30", "45")
        tap(submit.getButton(AlertDialog.BUTTON_POSITIVE))
        assertTrue("403" in ShadowToast.getTextOfLatestToast())
        assertTrue(submit.isShowing && submit.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled)
        assertEquals(0, refreshed)

        submit.tap("跳过去看看")
        assertFalse(submit.isShowing)
        assertEquals(30_000L, sought.last())
        val again = showSubmit(activity)
        assertEquals(listOf("30", "45"), again.typed())
        again.tap("去掉")
    }

    @Test
    fun aDuplicateIsOnlySentAfterAQuestion() {
        val posts = ArrayList<String>()
        SponsorHttp.api = fakeApi { method, url -> HttpReply(200, "").also { if (method == "POST") posts += url } }
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val submit = showSubmit(activity, listOf(mark(10.0, 20.0, "sponsor", "skip")))
        submit.type("10", "20")
        tap(submit.getButton(AlertDialog.BUTTON_POSITIVE))
        assertEquals(emptyList<String>(), posts)

        val question = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue("0:10.0 – 0:20.0" in shadowOf(question).message)
        tap(question.getButton(AlertDialog.BUTTON_POSITIVE))
        assertEquals(1, posts.size)
        assertFalse(submit.isShowing)
    }

    @Test
    fun aSecondTapOnSubmitAsksNoSecondQuestion() {
        val posts = ArrayList<String>()
        SponsorHttp.api = fakeApi { method, url -> HttpReply(200, "").also { if (method == "POST") posts += url } }
        position = null
        val submit = showSubmit(newActivity())
        submit.type("30", "45")
        val questions = List(2) { submit.submit(); ShadowAlertDialog.getLatestAlertDialog() }
        assertEquals(1, questions.distinct().size)
        questions.first().submit()
        assertEquals(1, posts.size)
    }

    @Test
    fun aQuestionThatIsOutOfDateSendsNothing() {
        val posts = ArrayList<String>()
        SponsorHttp.api = fakeApi { method, url -> HttpReply(200, "").also { if (method == "POST") posts += url } }
        position = null
        val activity = newActivity()
        val questions = List(2) {
            showSubmit(activity).run { type("30", "45"); submit() }
            ShadowAlertDialog.getLatestAlertDialog()
        }
        questions.forEach { it.submit() }
        assertEquals(1, posts.size)
    }

    @Test
    fun theCopiedIdIsTheOneOnTheScreen() {
        val held = Held()
        val oldId = "old".repeat(12)
        val ids = SponsorUserIdStore(ConfigWriter(RecordingLogger(), { PutResult(true) }, held, { it.run() }), RecordingLogger(), { true }, { oldId })
        val activity = newActivity()
        val account = showAccount(activity, ids)
        account.tap("更换私人 ID")
        ShadowAlertDialog.getLatestAlertDialog().run { type("new".repeat(12)); submit() }
        ShadowAlertDialog.getLatestAlertDialog().submit()
        account.tap("查看私人 ID")
        val shown = ShadowAlertDialog.getLatestAlertDialog()
        held.runAll()
        assertTrue(oldId in shadowOf(shown).message)
        shown.submit()
        assertEquals(oldId, activity.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString())
    }

    @Test
    fun aNewNameIsSentAndAWrongOneIsNot() {
        val urls = ArrayList<String>()
        SponsorHttp.api = fakeApi { method, url -> HttpReply(200, "{}").also { if (method == "POST") urls += url } }
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        AccountWindow(activity, store(), RecordingLogger()).show()
        shadowOf(Looper.getMainLooper()).idle()
        ShadowAlertDialog.getLatestAlertDialog().tap("设置用户名")
        val prompt = ShadowAlertDialog.getLatestAlertDialog()
        for (bad in listOf(" ", "x".repeat(65), validUserId)) {
            prompt.type(bad)
            tap(prompt.getButton(AlertDialog.BUTTON_POSITIVE))
        }
        assertEquals(emptyList<String>(), urls)
        prompt.type(" alice ")
        tap(prompt.getButton(AlertDialog.BUTTON_POSITIVE))
        assertTrue(urls.single().endsWith("&username=alice"))
        assertFalse(prompt.isShowing)
    }

    @Test
    fun anIdOnItsWayOutCannotBecomeTheName() {
        val posts = ArrayList<String>()
        SponsorHttp.api = fakeApi { method, url -> HttpReply(200, "{}").also { if (method == "POST") posts += url } }
        val held = Held()
        val oldId = "old".repeat(12)
        val ids = SponsorUserIdStore(ConfigWriter(RecordingLogger(), { PutResult(true) }, held, { it.run() }), RecordingLogger(), { true }, { oldId })
        val account = showAccount(newActivity(), ids)
        account.tap("更换私人 ID")
        ShadowAlertDialog.getLatestAlertDialog().run { type("new".repeat(12)); submit() }
        ShadowAlertDialog.getLatestAlertDialog().submit()

        account.tap("设置用户名")
        val prompt = ShadowAlertDialog.getLatestAlertDialog()
        held.runAll()
        for (name in listOf(oldId, "$oldId!", "我是${"new".repeat(12)}")) {
            prompt.type(name)
            prompt.submit()
        }
        assertEquals(emptyList<String>(), posts)
        assertEquals(PrivateId.EXPOSED_NOTE, ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun onlyAnIdThatIsNewAndSoundIsAskedAbout() {
        val account = showAccount(newActivity())
        fun answerTo(typed: String): String? {
            account.tap("更换私人 ID")
            val prompt = ShadowAlertDialog.getLatestAlertDialog()
            prompt.type(typed)
            prompt.submit()
            val next = ShadowAlertDialog.getLatestAlertDialog()
            return if (next === prompt) null else shadowOf(next).message.toString().also { next.dismiss() }
        }
        assertEquals(null, answerTo("ab"))
        assertEquals(null, answerTo(validUserId))
        assertTrue(PrivateId.WEAK_NOTE in answerTo("abcdefg")!!)
        assertFalse(PrivateId.WEAK_NOTE in answerTo("b".repeat(36))!!)
    }

    @Test
    fun anErrorAboutTheAccountDoesNotShowTheId() {
        SponsorHttp.api = fakeApi { _, _ -> HttpReply(400, "unknown $validUserId") }
        val texts = textsOf(showAccount(newActivity()).window!!.decorView)
        assertTrue(texts.any { "unknown ***" in it })
        assertFalse(texts.any { validUserId in it })
    }

    @Test
    fun aClosedAccountWindowAsksNothing() {
        val urls = ArrayList<String>()
        SponsorHttp.api = fakeApi { _, url -> HttpReply(200, "{}").also { urls += url } }
        val held = Held().also { Background.executor = it }
        showAccount(newActivity()).dismiss()
        held.runAll()
        assertEquals(emptyList<String>(), urls)
    }

    @Test
    fun aWindowReopenedDuringARequestCatchesUp() {
        val held = Held()
        val activity = newActivity()
        fun sendAndReopen(): AlertDialog {
            val first = showSubmit(activity)
            first.type("30", "45")
            Background.executor = held
            first.submit()
            Background.executor = Executor { it.run() }
            first.dismiss()
            return showSubmit(activity).also { assertFalse(it.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled) }
        }
        val same = sendAndReopen()
        held.runAll()
        assertFalse(same.isShowing)

        val edited = sendAndReopen()
        edited.type("60", "75")
        held.runAll()
        assertTrue(edited.isShowing)
        assertEquals(listOf("60", "75"), edited.typed())
        edited.tap("去掉")
        edited.dismiss()

        val more = sendAndReopen()
        more.tap("再加一段")
        more.type("30", "45", "60", "70")
        held.runAll()
        assertEquals(listOf("60", "70"), more.typed())
        assertTrue(more.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled)
        more.tap("去掉")
        assertEquals(emptyList<String>(), more.typed())
    }

    @Test
    fun everyWindowOfAPageHearsTheAnswer() {
        SponsorHttp.api = fakeApi { method, _ -> HttpReply(if (method == "POST") 403 else 200, "[]") }
        val activity = newActivity()
        val held = Held()
        val first = showSubmit(activity)
        first.type("30", "45")
        Background.executor = held
        first.submit()
        Background.executor = Executor { it.run() }
        showSubmit(activity).dismiss()
        held.runAll()
        assertTrue(first.isShowing && first.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled)
        assertEquals(listOf("30", "45"), first.typed())
    }

    @Test
    fun anUnsentDraftOutlivesManySentAndEmptiedOnes() {
        val activity = newActivity()
        showSubmit(activity).run { type("31", "47"); dismiss() }
        val mine = snapshot
        repeat(20) {
            snapshot = playing(VideoPage(170001L, nextCid++))
            showSubmit(activity, listOf(mark(100.0, 110.0, "intro", "skip"))).run { type("30", "45"); submit() }
            snapshot = playing(VideoPage(170001L, nextCid++))
            showSubmit(activity).run { tap("去掉"); dismiss() }
        }
        snapshot = mine
        assertEquals(listOf("31", "47"), showSubmit(activity).typed())
    }

    @Test
    fun marksOfAVideoThatIsGoneAreOnlySentAfterAQuestion() {
        val posts = ArrayList<String>()
        SponsorHttp.api = fakeApi { method, url -> HttpReply(200, "").also { if (method == "POST") posts += url } }
        val submit = showSubmit(newActivity())
        submit.type("30", "45")
        position = null
        submit.submit()
        assertTrue(snapshot.bvid in shadowOf(ShadowAlertDialog.getLatestAlertDialog()).message)
        assertEquals(emptyList<String>(), posts)
    }

    @Test
    fun aSecondTapOnAVoteWaitsForTheFirst() {
        val posts = ArrayList<String>()
        SponsorHttp.api = fakeApi { method, url -> HttpReply(200, "").also { if (method == "POST") posts += url } }
        val list = showListAndWait(newActivity(), listOf(mark(10.0, 20.0, "sponsor", "skip")))
        val held = Held().also { Background.executor = it }
        repeat(2) { list.tap("👍") }
        list.dismiss()
        Background.executor = Executor { it.run() }
        showListAndWait(newActivity(), listOf(mark(10.0, 20.0, "sponsor", "skip"))).tap("👍")
        held.runAll()
        assertEquals(1, posts.size)
        list.tap("👎")
        assertEquals(2, posts.size)
    }

    private companion object {
        var nextCid = 123456L
    }
}
