package io.github.bilienhancer.hook

import android.content.Context
import android.content.ContextWrapper
import android.view.View
import com.bilibili.lib.homepage.mine.MenuGroup
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.MineBlock
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.Router
import io.github.bilienhancer.core.SettingsPoints
import io.github.bilienhancer.core.flags
import io.github.bilienhancer.core.minePurify
import io.github.bilienhancer.core.minePurifySetting
import java.net.UnknownHostException
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.danmaku.bili.ui.main2.api.AccountMine
import tv.danmaku.bili.ui.main2.mine.HomeUserCenterFragment

class MinePurifyHookTest {
    @After
    fun resetHiddenSet() {
        minePurifySetting.value = ""
    }

    @Test
    fun liveReloadRestoresHiddenRowsGroupsAndLiveTipAndTurningOffKeepsTheRawMenu() {
        val page = Page(post = true)
        page.hook.start()
        page.install()
        val fragment = page.fragment()
        val mine = account(
            group(item("历史记录", HISTORY), item("我的钱包", WALLET)),
            group(item("运营", "bilibili://notice")).also { it.moduleType = 3; it.title = "通知" },
            group(item("联系客服", SUPPORT), item("设置", SettingsPoints.MINE_PREFERENCE_URI)).also { it.title = "更多服务" },
        )
        val tip = Tip(true)
        mine.liveTip = tip
        page.show("${item(WALLET)}\n${MineBlock.NOTICE.token}\n${MineBlock.LIVE_TIP.token}")

        page.open(mine, fragment)
        assertEquals(listOf(null, "更多服务"), mine.sectionListV2.map { it.title })
        assertEquals(listOf(HISTORY), mine.sectionListV2[0].itemList.map { it.uri })
        assertNull(mine.liveTip)

        page.show("")
        assertEquals(listOf(null, "通知", "更多服务"), mine.sectionListV2.map { it.title })
        assertEquals(listOf(HISTORY, WALLET), mine.sectionListV2[0].itemList.map { it.uri })
        assertEquals(listOf("bilibili://notice"), mine.sectionListV2[1].itemList.map { it.uri })
        assertSame(tip, mine.liveTip)
        assertTrue(mine.sectionListV2[2].itemList.any { it.uri == SettingsPoints.MINE_ENTRY_URI })
        assertEquals(1, mine.sectionListV2[2].itemList.count { it.uri == SettingsPoints.MINE_ENTRY_URI })

        page.show("${item(WALLET)}\n${MineBlock.NOTICE.token}\n${MineBlock.LIVE_TIP.token}")
        assertNull(mine.liveTip)
        assertFalse(mine.sectionListV2.flatMap { it.itemList.orEmpty() }.any { it.uri == WALLET })

        page.show("")
        assertEquals(listOf(HISTORY, WALLET), mine.sectionListV2[0].itemList.map { it.uri })
        assertEquals(listOf("bilibili://notice"), mine.sectionListV2[1].itemList.map { it.uri })
        assertSame(tip, mine.liveTip)
        assertEquals(1, mine.sectionListV2.flatMap { it.itemList.orEmpty() }.count { it.uri == SettingsPoints.MINE_ENTRY_URI })
    }

    @Test
    fun creatorBannerWithServerItemsIsControlledByCreatorBlockToken() {
        val page = Page(post = true)
        page.hook.start()
        page.install()
        val fragment = page.fragment()
        val mine = account(
            group(item("稿件管理", "bilibili://creator/archive")).also { it.moduleType = 1; it.title = "创作中心" },
            group(item("设置", SettingsPoints.MINE_PREFERENCE_URI)).also { it.title = "更多服务" },
        )
        mine.showCreative = 0
        mine.showVideoup = 1
        page.show(MineBlock.CREATOR.token)

        page.open(mine, fragment)
        assertEquals(listOf("更多服务"), mine.sectionListV2.map { it.title })

        page.show("")
        assertEquals(listOf("创作中心", "更多服务"), mine.sectionListV2.map { it.title })
    }

    @Test
    fun aSetThatHoldsOnlyTheCreatorBlockStillHidesACreatorGroupShownAsItems() {
        val page = Page(post = true)
        page.hook.start()
        page.install()
        val mine = account(
            group(item("稿件管理", "bilibili://creator/archive")).also { it.moduleType = 1; it.title = "创作中心" },
            group(item("设置", SettingsPoints.MINE_PREFERENCE_URI)).also { it.title = "更多服务" },
        )
        mine.showCreative = 1
        mine.showVideoup = 1
        page.show(MineBlock.CREATOR.token)
        page.open(mine, page.fragment())
        assertEquals(listOf("更多服务"), mine.sectionListV2.map { it.title })
    }

    @Test
    fun fixedViewsHideOnlyWhileRequestedAndNeverRevealANaturallyGoneView() {
        val scan = MineView(hostContext(), View.VISIBLE)
        val msg = MineView(hostContext(), View.GONE)
        val vip = MineView(hostContext(), View.VISIBLE)
        val root = MineView(hostContext(), View.VISIBLE)
        val views = mapOf(
            MineBlock.SCAN.viewIdName!! to scan,
            MineBlock.MESSAGE.viewIdName!! to msg,
            MineBlock.VIP_BANNER.viewIdName!! to vip,
        )
        val page = Page(views = views, post = true)
        page.hook.start()
        page.install()
        val fragment = page.fragment().also { it.view = root }
        page.show("${MineBlock.SCAN.token}\n${MineBlock.MESSAGE.token}\n${MineBlock.VIP_BANNER.token}")

        page.open(account(group(item("历史记录", HISTORY), item("设置", SettingsPoints.MINE_PREFERENCE_URI))), fragment)
        assertEquals(View.GONE, scan.shown)
        assertEquals(View.GONE, msg.shown)
        assertEquals(View.GONE, vip.shown)
        assertEquals(1, root.listeners.size)

        scan.shown = View.VISIBLE
        root.relayout()
        assertEquals(View.GONE, scan.shown)
        assertEquals(View.GONE, msg.shown)

        page.show("")
        assertEquals(View.VISIBLE, scan.shown)
        assertEquals(View.VISIBLE, vip.shown)
        assertEquals(View.GONE, msg.shown)

        page.show(MineBlock.SCAN.token)
        assertEquals(View.GONE, scan.shown)
        page.show("")
        assertEquals(View.VISIBLE, scan.shown)
        assertEquals(View.GONE, msg.shown)
    }

    @Test
    fun theTwoThemeButtonsHideApartAndAVersionWithOneIsUnchanged() {
        for (both in listOf(true, false)) {
            val dressUp = MineView(hostContext(), View.VISIBLE)
            val theme = MineView(hostContext(), View.VISIBLE)
            val root = MineView(hostContext(), View.VISIBLE)
            val views = if (both) mapOf("mine_theme_layout" to dressUp, "mine_theme_entrance" to theme) else mapOf("mine_theme_layout" to dressUp)
            val page = Page(views = views, post = true)
            page.hook.start()
            page.install()
            val fragment = page.fragment().also { it.view = root }
            val label = "both=$both"

            page.show("block:theme")
            page.open(account(group(item("设置", SettingsPoints.MINE_PREFERENCE_URI))), fragment)
            assertEquals(label, View.GONE, dressUp.shown)
            assertEquals(label, View.VISIBLE, theme.shown)
            assertEquals(
                label,
                if (both) listOf(MineBlock.THEME, MineBlock.THEME_ENTRANCE) else listOf(MineBlock.THEME),
                page.hook.snapshot()!!.topBar,
            )

            page.show("block:theme_entrance")
            assertEquals(label, View.VISIBLE, dressUp.shown)
            assertEquals(label, if (both) View.GONE else View.VISIBLE, theme.shown)

            // Bilibili sets the visibility again on every data refresh.
            theme.shown = View.VISIBLE
            root.relayout()
            assertEquals(label, if (both) View.GONE else View.VISIBLE, theme.shown)

            page.show("")
            assertEquals(label, View.VISIBLE, theme.shown)
        }
    }

    @Test
    fun aLateAppearingTopBarButtonUpdatesItsRecordStaysInSnapshotAndRestoresVisible() {
        for (initial in listOf(View.INVISIBLE, View.GONE)) {
            for (viaRelayout in listOf(true, false)) {
                val sender = RecordingMineSender(pageLog)
                val scan = MineView(hostContext(), View.VISIBLE)
                val answer = MineView(hostContext(), initial)
                val root = MineView(hostContext(), View.VISIBLE)
                val views = mapOf(
                    MineBlock.SCAN.viewIdName!! to scan,
                    MineBlock.ANSWER.viewIdName!! to answer,
                )
                val page = Page(views = views, sender = sender, post = true)
                page.hook.start()
                page.install()
                val fragment = page.fragment().also { it.view = root }
                val mine = account(group(item("历史记录", HISTORY), item("设置", SettingsPoints.MINE_PREFERENCE_URI)))
                mine.answer = AccountMine.Answer()
                page.show(MineBlock.ANSWER.token)

                // First pass: answer is not visible yet, so it is absent from the snapshot.
                page.open(mine, fragment)
                assertEquals(View.GONE, answer.shown)
                assertEquals(listOf(MineBlock.SCAN), page.hook.snapshot()!!.topBar)

                // The host makes answer visible later; either relayout or a refresh sees it.
                answer.shown = View.VISIBLE
                if (viaRelayout) root.relayout() else page.open(mine, fragment)

                val label = "initial=$initial, viaRelayout=$viaRelayout"
                assertEquals(label, View.GONE, answer.shown)
                assertEquals(label, listOf(MineBlock.SCAN, MineBlock.ANSWER), page.hook.snapshot()!!.topBar)
                assertEquals(label, listOf(MineBlock.SCAN, MineBlock.ANSWER), sender.snapshots.last().topBar)

                // A later refresh still keeps answer in the snapshot, and unhiding restores View.VISIBLE.
                page.open(mine, fragment)
                assertEquals(label, listOf(MineBlock.SCAN, MineBlock.ANSWER), page.hook.snapshot()!!.topBar)
                page.show("")
                assertEquals(label, View.VISIBLE, answer.shown)
            }
        }
    }

    @Test
    fun aThemeButtonWithdrawnWhileHiddenStaysGoneWhenUnhidden() {
        fun mine(vararg entries: AccountMine.TopEntrance) =
            account(group(item("设置", SettingsPoints.MINE_PREFERENCE_URI))).also { it.topEntrances = entries.asList() }
        val offered = AccountMine.TopEntrance("theme", "bilibili://theme")
        val cases = listOf(
            Triple("still offered", mine(offered), true),
            Triple("only others left", mine(AccountMine.TopEntrance("garb", "bilibili://garb")), false),
            Triple("without a link", mine(AccountMine.TopEntrance("theme", "")), false),
            Triple("no list", mine().also { it.topEntrances = null }, false),
        )
        for ((label, refreshed, kept) in cases) {
            val theme = MineView(hostContext(), View.VISIBLE)
            val page = Page(views = mapOf(MineBlock.THEME_ENTRANCE.viewIdName!! to theme), post = true)
            page.hook.start()
            page.install()
            val fragment = page.fragment().also { it.view = MineView(hostContext(), View.VISIBLE) }
            page.show("block:theme_entrance")
            page.open(mine(offered), fragment)
            assertEquals(label, View.GONE, theme.shown)
            page.open(refreshed, fragment)
            assertEquals(label, kept, MineBlock.THEME_ENTRANCE in page.hook.snapshot()!!.topBar)
            page.show("")
            assertEquals(label, if (kept) View.VISIBLE else View.GONE, theme.shown)
        }
    }

    @Test
    fun aQuizButtonWithdrawnWhileHiddenStaysGoneWhenUnhidden() {
        fun mine(answer: AccountMine.Answer?) =
            account(group(item("历史记录", HISTORY), item("设置", SettingsPoints.MINE_PREFERENCE_URI))).also { it.answer = answer }
        val activityQuiz = AccountMine.Answer().also { it.activityAnswer = Any() }
        for ((label, next, kept) in listOf(
            Triple("still offered", mine(AccountMine.Answer()), true),
            Triple("passed", mine(null), false),
            Triple("moved to an activity", mine(activityQuiz), false),
            Triple("signed out", null, false),
        )) {
            val scan = MineView(hostContext(), View.VISIBLE)
            val answer = MineView(hostContext(), View.VISIBLE)
            val views = mapOf(MineBlock.SCAN.viewIdName!! to scan, MineBlock.ANSWER.viewIdName!! to answer)
            val page = Page(views = views, post = true)
            page.hook.start()
            page.install()
            val root = MineView(hostContext(), View.VISIBLE)
            val fragment = page.fragment().also { it.view = root }
            page.show(MineBlock.ANSWER.token)
            page.open(mine(AccountMine.Answer()), fragment)
            assertEquals(label, View.GONE, answer.shown)

            page.open(next, fragment)
            if (next != null) assertEquals(label, kept, MineBlock.ANSWER in page.hook.snapshot()!!.topBar)
            page.show("")
            assertEquals(label, if (kept) View.VISIBLE else View.GONE, answer.shown)
        }

        // Offered again later: Bilibili shows the button, and unhiding keeps it.
        val answer = MineView(hostContext(), View.VISIBLE)
        val page = Page(views = mapOf(MineBlock.ANSWER.viewIdName!! to answer), post = true)
        page.hook.start()
        page.install()
        val root = MineView(hostContext(), View.VISIBLE)
        val fragment = page.fragment().also { it.view = root }
        page.show(MineBlock.ANSWER.token)
        page.open(mine(null), fragment)
        answer.shown = View.VISIBLE
        root.relayout()
        page.show("")
        assertEquals(View.VISIBLE, answer.shown)
    }

    @Test
    fun snapshotCapturesTheRealPageAndSkipsAnUnchangedRefresh() {
        var clock = 10L
        val sender = RecordingMineSender(pageLog)
        val scan = MineView(hostContext(), View.VISIBLE)
        val theme = MineView(hostContext(), View.VISIBLE)
        val msg = MineView(hostContext(), View.GONE)
        val vip = MineView(hostContext(), View.VISIBLE)
        val views = mapOf(
            MineBlock.SCAN.viewIdName!! to scan,
            MineBlock.THEME.viewIdName!! to theme,
            MineBlock.MESSAGE.viewIdName!! to msg,
            MineBlock.VIP_BANNER.viewIdName!! to vip,
        )
        val rooted = Page(views = views, sender = sender, now = { ++clock })
        rooted.hook.start()
        rooted.install()
        val fragment = rooted.fragment().also { it.view = MineView(hostContext()) }
        val mine = account(
            group(item("历史记录", HISTORY, 383L)),
            group().also {
                it.moduleType = 1
                it.beUpTitle = "发布你的第一个视频"
                it.tipTitle = "领限定头像挂件"
                it.button = MenuGroup.MineButton("有奖发布")
                it.itemList = ArrayList()
            },
            group(item("联系客服", SUPPORT, 395L)).also { it.title = "更多服务"; it.style = 2 },
        )
        mine.showCreative = 0
        mine.showVideoup = 1
        mine.liveTip = Tip(false)

        rooted.open(mine, fragment)
        rooted.open(mine, fragment)

        assertEquals(1, sender.dispatches)
        assertEquals(2, sender.snapshots.size)
        assertEquals(listOf(11L, 12L), sender.snapshots.map { it.capturedAt })
        val shot = sender.snapshots.last()
        assertEquals(listOf(MineBlock.SCAN, MineBlock.THEME), shot.topBar)
        assertTrue(shot.hasVipBanner)
        assertFalse(shot.hasLiveTip)
        assertEquals(listOf("", "", "更多服务"), shot.groups.map { it.title })
        assertEquals("发布你的第一个视频", shot.groups[1].bannerTitle)
        assertEquals("领限定头像挂件", shot.groups[1].bannerSubtitle)
        assertEquals("有奖发布", shot.groups[1].buttonText)
        assertTrue(shot.groups[1].items.isEmpty())
        assertEquals(HISTORY, shot.groups[0].items.single().uri)
        assertEquals(
            listOf(SUPPORT, SettingsPoints.MINE_ENTRY_URI, SettingsPoints.MINE_PREFERENCE_URI),
            shot.groups[2].items.map { it.uri },
        )
        assertEquals(listOf(false, true, true), shot.groups[2].items.map { it.protected })
        assertEquals(SettingsPoints.MINE_ENTRY_ID, shot.groups[2].items[1].id)
        assertEquals(10L, shot.groups[2].items[2].id)

        val changed = account(group(item("历史记录", HISTORY), item("稍后再看", LATER)))
        rooted.open(changed, fragment)
        assertEquals(2, sender.dispatches)
        assertEquals(3, sender.snapshots.size)
    }

    @Test
    fun snapshotSenderRetriesTheSameSnapshotAfterFailureAndSkipsOnceDelivered() {
        val log = RecordingLogger()
        var app: Context? = null
        var failDeliver = true
        var failDispatch = false
        var attempts = 0
        val delivered = ArrayList<String>()
        val sender = object : MineSnapshotSender(
            log,
            context = { app },
            dispatch = { task ->
                if (failDispatch) throw IllegalStateException("queue full")
                task()
            },
        ) {
            override fun deliver(app: Context, payload: String) {
                attempts++
                if (failDeliver) throw IllegalStateException("provider down")
                delivered += payload
            }
        }
        val shot = MineSnapshot.defaultTemplate().copy(capturedAt = 1L)

        // Null context fails: must retry next time.
        sender.send(shot)
        assertEquals(0, attempts)

        // Throwing deliver fails: must retry next time.
        app = hostContext()
        sender.send(shot.copy(capturedAt = 2L))
        assertEquals(1, attempts)
        assertTrue(delivered.isEmpty())

        // Throwing dispatch fails: must retry next time.
        failDispatch = true
        sender.send(shot.copy(capturedAt = 3L))
        assertEquals(1, attempts)

        // Successful delivery records the fingerprint so an identical page is skipped.
        failDispatch = false
        failDeliver = false
        sender.send(shot.copy(capturedAt = 4L))
        assertEquals(2, attempts)
        assertEquals(1, delivered.size)

        sender.send(shot.copy(capturedAt = 5L))
        assertEquals("unchanged page skipped after success", 2, attempts)
        assertEquals(1, delivered.size)
    }

    @Test
    fun thePageDeliveredLastIsTheOneCapturedLastEvenWhenItEqualsAnEarlierOne() {
        val queue = ArrayDeque<() -> Unit>()
        val delivered = ArrayList<MineSnapshot>()
        val sender = object : MineSnapshotSender(RecordingLogger(), { hostContext() }, { queue.add(it) }) {
            override fun deliver(app: Context, payload: String) {
                delivered += io.github.bilienhancer.core.MineSnapshotCodec.decode(payload)!!
            }
        }
        val first = MineSnapshot.defaultTemplate().copy(capturedAt = 1L)
        val other = first.copy(topBar = emptyList(), capturedAt = 2L)
        fun deliverAll() { while (queue.isNotEmpty()) queue.removeFirst()() }

        sender.send(first)
        deliverAll()
        sender.send(other)
        sender.send(first.copy(capturedAt = 3L))
        deliverAll()

        assertEquals(listOf(1L, 2L, 3L), delivered.map { it.capturedAt })

        sender.send(other.copy(capturedAt = 4L))
        sender.send(first.copy(capturedAt = 5L))
        sender.send(other.copy(capturedAt = 6L))
        repeat(2) { queue.removeFirst()() }
        sender.send(first.copy(capturedAt = 7L))
        deliverAll()

        assertEquals("capture 7 equals the delivered 5, with 6 still on its way", listOf(4L, 5L, 6L, 7L), delivered.drop(3).map { it.capturedAt })
    }

    /** A hook on a real [MineIconSender] whose deliveries to the module app are recorded in [delivered]. */
    private class IconRig(
        scan: View? = null,
        capture: (View) -> android.graphics.Bitmap? = { null },
        samePicture: (android.graphics.Bitmap, android.graphics.Bitmap) -> Boolean = { _, _ -> false },
    ) {
        val delivered = ArrayList<String>()
        val log = RecordingLogger()
        val iconSender = MineIconSender(
            log, { hostContext() },
            load = { request, _ -> byteArrayOf(request.key.length.toByte()) },
            deliver = { _, key, _ -> delivered += key },
        )
        val config = Config(listOf(minePurify))
        val hook = MinePurifyHook(
            config, Router(listOf(minePurify), config, log), log, snapshotSender = null,
            findViewByName = { _, name -> if (name == MineBlock.SCAN.viewIdName) scan else null },
            iconSender = iconSender,
            capture = capture,
            samePicture = samePicture,
        )
        val xposed = FakeXposed()
        private val moduleApp = ModuleApp(log)
        private val inApp = InAppSettings(
            xposed, log, listOf(minePurify), config, { null },
            ConfigWriter(log, { PutResult(true) }, Executor { it.run() }, Executor { it.run() }), moduleApp, restart = {},
        )
        val fragment = HomeUserCenterFragment().apply { context = hostContext(); view = MineView(hostContext()) }

        init {
            SettingsEntry(xposed, log, inApp, moduleApp, minePurify = hook, appContext = { null }) { false }.points.scanAll()
        }

        fun build(vararg icons: String) {
            val items = icons.mapIndexed { i, url -> item("项$i", "bilibili://x/$i", 400L + i).also { it.icon = url } }
            xposed.call(uf, fragment, account(group(*items.toTypedArray())))
        }
    }

    @Test
    fun anIconAnEarlierPageDroppedIsSentAgainWhenALaterPageShowsItAgain() {
        val a = "https://i0.hdslb.com/a.png"
        val b = "https://i0.hdslb.com/b.png"
        val rig = IconRig()
        rig.build(a, b)
        rig.build(a, b)
        assertEquals(listOf(a, b), rig.delivered)
        rig.build(a)
        assertEquals("the module app drops b now, and a stays", listOf(a, b), rig.delivered)
        rig.build(a, b)
        assertEquals("b is back, so the module app gets it again", listOf(a, b, b), rig.delivered)
    }

    @Test
    fun aTopBarButtonThatNowDrawsDifferentlyIsSentAgainAndOneThatDrawsTheSameIsNot() {
        var look = "moon"
        val looks = java.util.IdentityHashMap<android.graphics.Bitmap, String>()
        val rig = IconRig(
            MineView(hostContext()),
            capture = { picture().also { looks[it] = look } },
            samePicture = { a, b -> looks[a] == looks[b] },
        )
        rig.build()
        rig.build()
        assertEquals(listOf("top:scan"), rig.delivered)
        look = "sun"
        rig.build()
        assertEquals("the new look replaces the old one", listOf("top:scan", "top:scan"), rig.delivered)
        rig.build()
        assertEquals(listOf("top:scan", "top:scan"), rig.delivered)
    }

    /** A bitmap object to tell pictures apart by identity: the android.jar stub cannot make a real one. */
    private fun picture(): android.graphics.Bitmap {
        val field = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = field.get(null)
        return unsafe.javaClass.getMethod("allocateInstance", Class::class.java)
            .invoke(unsafe, android.graphics.Bitmap::class.java) as android.graphics.Bitmap
    }

    @Test
    fun anIconAPageDroppedWhileItWasStillOnItsWayIsSentAgainWhenItReturns() {
        val queue = ArrayList<() -> Unit>()
        val delivered = ArrayList<String>()
        val sender = MineIconSender(
            RecordingLogger(), { hostContext() },
            dispatch = { queue += it },
            load = { _, _ -> byteArrayOf(1) },
            deliver = { _, key, _ -> delivered += key },
        )
        val key = "https://i0.hdslb.com/promo.png"
        sender.retain(setOf(key))
        sender.send(listOf(MineIconRequest.Remote(key)))
        sender.retain(emptySet())
        queue.toList().also { queue.clear() }.forEach { it() }
        sender.retain(setOf(key))
        sender.send(listOf(MineIconRequest.Remote(key)))
        queue.forEach { it() }
        assertEquals("the module app dropped it with the second page, so it goes out again", listOf(key, key), delivered)
    }

    @Test
    fun iconSenderGivesNullForAKeyWithNoSourceOrNoBytesAndKeepsAtMostSixtyFour() {
        val sender = MineIconSender(RecordingLogger(), { hostContext() }, load = { request, _ -> if (request.key == "none") null else byteArrayOf(1) }, deliver = { _, _, _ -> })
        var result: ByteArray? = byteArrayOf(0)
        sender.bytes("top:scan", null) { result = it }
        assertNull(result)
        sender.bytes("none", MineIconRequest.Remote("none")) { result = it }
        assertNull(result)
        assertNull(sender.cached("none"))
        repeat(70) { sender.bytes("k$it", MineIconRequest.Remote("k$it")) { } }
        assertNull(sender.cached("k0"))
        assertNull(sender.cached("k5"))
        assertTrue(sender.cached("k69") != null)
        assertEquals(64, (0 until 70).count { sender.cached("k$it") != null })
    }

    @Test
    fun iconsGoOutWithTheNextPageWhenTheFirstOneCameUpOffline() {
        val log = RecordingLogger()
        val delivered = ArrayList<String>()
        var online = false
        val sender = MineIconSender(
            log,
            { hostContext() },
            load = { _, _ -> if (online) byteArrayOf(9) else throw UnknownHostException("i0.hdslb.com") },
            deliver = { _, key, _ -> delivered += key },
        )
        val page = listOf("a", "b").map { MineIconRequest.Remote(it) }
        sender.send(page)
        sender.send(page)
        assertEquals(emptyList<String>(), delivered)
        assertEquals(emptyList<String>(), log.warns)
        assertEquals(1, log.infos.size)

        online = true
        sender.send(page)
        assertEquals(listOf("a", "b"), delivered)
    }

    @Test
    fun iconSenderDropsOversizedBytesAndSurvivesAThrowingLoader() {
        val log = RecordingLogger()
        val delivered = ArrayList<String>()
        val sender = MineIconSender(
            log,
            { hostContext() },
            load = { request, _ ->
                when (request.key) {
                    "big" -> ByteArray(io.github.bilienhancer.core.MineIcons.MAX_BYTES + 1)
                    "boom" -> throw IllegalStateException("no network")
                    else -> byteArrayOf(9)
                }
            },
            deliver = { _, key, _ -> delivered += key },
        )
        sender.send(listOf("big", "boom", "ok").map { MineIconRequest.Resource(it, 1) })
        assertEquals(listOf("ok"), delivered)
        assertFalse(sender.needs("big"))
        assertFalse(sender.needs("boom"))
        assertEquals(2, log.warns.size)
    }

    @Test
    fun offlineMenuDropsHiddenRowsAndComesBackWhenTheFeatureIsOff() {
        val page = Page()
        page.hook.start()
        page.install()
        page.show(item(HISTORY))
        val fragment = page.fragment()

        page.open(null, fragment)
        assertEquals(1, fragment.sections.size)
        assertEquals(
            listOf("activity://help", SettingsPoints.MINE_ENTRY_URI, SettingsPoints.MINE_PREFERENCE_URI),
            fragment.sections[0].itemList.map { it.uri },
        )

        page.show("")
        page.open(null, fragment)
        assertEquals(listOf(HISTORY), fragment.sections[0].itemList.map { it.uri })
        assertTrue(fragment.sections[1].itemList.any { it.uri == SettingsPoints.MINE_ENTRY_URI })
    }

    private class Page(
        views: Map<String, View> = emptyMap(),
        sender: MineSnapshotSender? = null,
        now: () -> Long = { 1L },
        post: Boolean = false,
    ) {
        val log = RecordingLogger()
        val xposed = FakeXposed()
        val config = Config(listOf(minePurify))
        val router = Router(listOf(minePurify), config, log)
        val hook = MinePurifyHook(
            config,
            router,
            log,
            sender,
            findViewByName = { _, name -> views[name] },
            postOnView = { _, runnable ->
                if (post) runnable.run()
                true
            },
            now = now,
            replaySections = { fragment, accountMine -> xposed.call(uf, fragment, accountMine) },
        )
        private val moduleApp = ModuleApp(log)
        private val inApp = InAppSettings(
            xposed,
            log,
            listOf(minePurify),
            config,
            { null },
            ConfigWriter(log, { PutResult(true) }, Executor { it.run() }, Executor { it.run() }),
            moduleApp,
            restart = {},
        )
        val entry = SettingsEntry(
            xposed,
            log,
            inApp,
            moduleApp,
            minePurify = hook,
            appContext = { null },
        ) { false }

        fun install() = entry.points.scanAll()

        fun show(hidden: String) {
            config.reload(flags(strings = mapOf(Features.MINE_PURIFY_HIDDEN to hidden)))
        }

        fun fragment(): HomeUserCenterFragment = HomeUserCenterFragment().apply { context = hostContext() }

        fun open(mine: AccountMine?, fragment: HomeUserCenterFragment = fragment()) {
            xposed.call(uf, fragment, mine)
        }
    }

    private class RecordingMineSender(
        log: io.github.bilienhancer.core.Logger,
        private val counter: DispatchCounter = DispatchCounter(),
    ) : MineSnapshotSender(log, { null }, { counter.n++ }) {
        val snapshots = ArrayList<MineSnapshot>()
        val dispatches: Int get() = counter.n

        override fun send(snapshot: MineSnapshot) {
            snapshots.add(snapshot)
            super.send(snapshot)
        }
    }

    private class DispatchCounter {
        var n = 0
    }

    private open class MineView(context: Context, var shown: Int = View.VISIBLE) : View(context) {
        val listeners = ArrayList<OnLayoutChangeListener>()

        override fun getVisibility(): Int = shown

        override fun setVisibility(visibility: Int) {
            shown = visibility
        }

        override fun addOnLayoutChangeListener(listener: OnLayoutChangeListener) {
            listeners.add(listener)
        }

        fun relayout() {
            listeners.toList().forEach { it.onLayoutChange(this, 0, 0, 0, 0, 0, 0, 0, 0) }
        }
    }

    private class Tip(private val valid: Boolean) {
        fun isValid(): Boolean = valid
    }

    private companion object {
        const val HISTORY = "activity://history"
        const val WALLET = "bilibili://bilipay/mine_wallet"
        const val SUPPORT = "https://www.bilibili.com/h5/customer-service"
        const val LATER = "bilibili://user_center/watch_later_v2"
        val uf: java.lang.reflect.Method = HomeUserCenterFragment::class.java.getDeclaredMethod("Uf", AccountMine::class.java)
        val pageLog = RecordingLogger()

        fun item(uri: String) = "item:$uri"

        fun item(title: String, uri: String, id: Long = 0L) = MenuGroup.Item(title, uri).also { it.id = id }

        fun group(vararg items: MenuGroup.Item) = MenuGroup(items.toMutableList())

        fun account(vararg groups: MenuGroup) = AccountMine(groups.toMutableList())

        fun hostContext(): Context = object : ContextWrapper(null) {
            override fun getPackageName(): String = Contract.HOST_PACKAGE
        }
    }
}
