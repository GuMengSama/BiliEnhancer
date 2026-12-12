package io.github.bilienhancer.hook

import android.content.Context
import android.content.ContextWrapper
import android.view.View
import io.github.bilienhancer.core.Call
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.MineBlock
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.Router
import io.github.bilienhancer.core.SettingsPoints
import io.github.bilienhancer.core.flags
import io.github.bilienhancer.core.minePurify
import io.github.bilienhancer.core.minePurifySetting
import io.github.libxposed.api.XposedModule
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
import com.bilibili.lib.homepage.mine.MenuGroup

class MinePurifyHookTest {
    @After
    fun resetHiddenSet() {
        minePurifySetting.value = ""
    }

    @Test
    fun hidesRowsAndCardsKeepsTheAnchorAndStillInjectsTheEntry() {
        val page = Page()
        page.hook.start()
        page.install()
        page.show(
            listOf(
                item(WALLET),
                item(SUPPORT),
                MineBlock.CREATOR.token,
                MineBlock.COMPOSE.token,
                MineBlock.NOTICE.token,
                MineBlock.LIVE_TIP.token,
            ).joinToString("\n"),
        )
        val tip = Tip(true)
        val mine = account(
            group(item("历史记录", HISTORY), item("我的钱包", WALLET)),
            group(item("推广", "bilibili://promo")).also { it.moduleType = 1 },
            group(item("推荐更新", "bilibili://compose")).also { it.gwType = 1 },
            group(item("运营", "bilibili://notice")).also { it.moduleType = 3 },
            group(item("联系客服", SUPPORT), item("设置", SettingsPoints.MINE_PREFERENCE_URI)).also { it.title = "更多服务" },
        )
        mine.liveTip = tip
        mine.showCreative = 0
        mine.showVideoup = 1

        page.open(mine)

        assertEquals(listOf(null, "更多服务"), mine.sectionListV2.map { it.title })
        assertEquals(listOf(HISTORY), mine.sectionListV2[0].itemList.map { it.uri })
        assertEquals(
            listOf(SettingsPoints.MINE_ENTRY_URI, SettingsPoints.MINE_PREFERENCE_URI),
            mine.sectionListV2[1].itemList.map { it.uri },
        )
        assertNull(mine.liveTip)
        assertEquals(HookStatus.Active(1), page.status())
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
    fun reloadFallsBackToMainWhenTheViewRejectsTheTask() {
        val page = Page()
        val fragment = page.fragment().also { it.view = MineView(hostContext(), View.VISIBLE) }
        val queued = ArrayList<Runnable>()
        val hook = MinePurifyHook(
            page.config, page.router, page.log,
            postOnView = { _, _ -> false },
            postMain = { queued += it },
        )
        hook.start()
        hook.beforeSectionsUpdate(fragment, null)
        page.show(MineBlock.SCAN.token)
        assertEquals(1, queued.size)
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
    fun snapshotItemsCarryTheirIconKey() {
        val sender = RecordingMineSender(pageLog)
        val page = Page(sender = sender)
        page.hook.start()
        page.install()
        val remote = item("历史记录", HISTORY, 383L).also { it.icon = "//i0.hdslb.com/history.png"; it.iconResId = 5 }
        val local = item("我的钱包", WALLET, 390L).also { it.iconResId = 6 }
        val bare = item("联系客服", SUPPORT, 395L)
        val unnumbered = item("无编号", "bilibili://x").also { it.iconResId = 7 }
        page.open(account(group(remote, local, bare, unnumbered)))
        val items = sender.snapshots.single().groups.single().items
        assertEquals(
            listOf("https://i0.hdslb.com/history.png", "local:390", "", ""),
            items.take(4).map { it.icon },
        )
    }

    @Test
    fun iconsGoToTheIconSenderOnceAndTopBarsWaitForALaidOutView() {
        val requested = ArrayList<List<MineIconRequest>>()
        val iconSender = object : MineIconSender(pageLog, { null }) {
            override fun needs(key: String) = true

            override fun send(requests: List<MineIconRequest>) {
                requested += requests
            }
        }
        val scan = MineView(hostContext(), View.VISIBLE)
        val sender = RecordingMineSender(pageLog)
        val log = RecordingLogger()
        val config = Config(listOf(minePurify))
        val hook = MinePurifyHook(
            config, Router(listOf(minePurify), config, log), log, sender,
            findViewByName = { _, name -> if (name == MineBlock.SCAN.viewIdName) scan else null },
            iconSender = iconSender,
        )
        val xposed = FakeXposed()
        val moduleApp = ModuleApp(log)
        val inApp = InAppSettings(
            xposed, log, listOf(minePurify), config, { null },
            ConfigWriter(log, { PutResult(true) }, Executor { it.run() }, Executor { it.run() }), moduleApp,
        )
        SettingsEntry(xposed, log, inApp, moduleApp, minePurify = hook, appContext = { null }) { false }.points.scanAll()
        val fragment = HomeUserCenterFragment().apply {
            context = hostContext()
            view = MineView(hostContext())
        }
        val remote = item("历史记录", HISTORY, 383L).also { it.icon = "https://i0.hdslb.com/history.png" }
        val local = item("我的钱包", WALLET, 390L).also { it.iconResId = 6 }
        xposed.call(uf, fragment, account(group(remote, local)))

        val all = requested.flatten()
        assertEquals(
            listOf("https://i0.hdslb.com/history.png" to MineIconRequest.Remote::class.java, "local:390" to MineIconRequest.Resource::class.java),
            all.map { it.key to it.javaClass },
        )
        assertEquals(6, (all[1] as MineIconRequest.Resource).resId)
    }

    @Test
    fun theEditorSourceHasNoSnapshotUntilThePageBuildsThenServesTheLatestOne() {
        val log = RecordingLogger()
        val config = Config(listOf(minePurify))
        val hook = MinePurifyHook(config, Router(listOf(minePurify), config, log), log, snapshotSender = null)
        assertNull(hook.snapshot())
        val xposed = FakeXposed()
        val moduleApp = ModuleApp(log)
        val inApp = InAppSettings(
            xposed, log, listOf(minePurify), config, { null },
            ConfigWriter(log, { PutResult(true) }, Executor { it.run() }, Executor { it.run() }), moduleApp,
        )
        SettingsEntry(xposed, log, inApp, moduleApp, minePurify = hook, appContext = { null }) { false }.points.scanAll()
        val fragment = HomeUserCenterFragment().apply { context = hostContext() }
        xposed.call(uf, fragment, account(group(item("历史记录", HISTORY, 383L))))
        assertEquals(listOf("历史记录"), hook.snapshot()!!.groups.flatMap { g -> g.items.map { it.title } }.take(1))
        xposed.call(uf, fragment, account(group(item("我的钱包", WALLET, 390L))))
        assertEquals("我的钱包", hook.snapshot()!!.groups.first().items.first().title)
    }

    @Test
    fun theEditorSourceLoadsEveryIconOfThePageOnceEvenWhenTheModuleAppAlreadyGotIt() {
        val log = RecordingLogger()
        val loads = ArrayList<String>()
        val decoded = ArrayList<List<Byte>>()
        val posted = ArrayList<Runnable>()
        val iconSender = MineIconSender(
            log,
            { hostContext() },
            load = { request, _ -> loads += request.key; byteArrayOf(request.key.length.toByte()) },
            deliver = { _, _, _ -> },
        )
        val config = Config(listOf(minePurify))
        val hook = MinePurifyHook(
            config, Router(listOf(minePurify), config, log), log, snapshotSender = null,
            iconSender = iconSender,
            postMain = { posted += it },
            decode = { decoded += it.toList(); null },
        )
        val xposed = FakeXposed()
        val moduleApp = ModuleApp(log)
        val inApp = InAppSettings(
            xposed, log, listOf(minePurify), config, { null },
            ConfigWriter(log, { PutResult(true) }, Executor { it.run() }, Executor { it.run() }), moduleApp,
        )
        SettingsEntry(xposed, log, inApp, moduleApp, minePurify = hook, appContext = { null }) { false }.points.scanAll()
        val fragment = HomeUserCenterFragment().apply { context = hostContext(); view = MineView(hostContext()) }
        val remote = item("历史记录", HISTORY, 383L).also { it.icon = "https://i0.hdslb.com/history.png" }
        val local = item("我的钱包", WALLET, 390L).also { it.iconResId = 6 }
        xposed.call(uf, fragment, account(group(remote, local)))
        assertEquals(listOf("https://i0.hdslb.com/history.png", "local:390"), loads)

        val ready = ArrayList<String>()
        hook.icon("https://i0.hdslb.com/history.png") { ready += "remote" }
        hook.icon("local:390") { ready += "local" }
        hook.icon("local:999") { ready += "unknown" }
        assertEquals("nothing is delivered before the main thread runs it", emptyList<String>(), ready)
        posted.toList().forEach { it.run() }

        assertEquals(listOf("remote", "local", "unknown"), ready)
        assertEquals("the page's bytes were already in memory, the unknown key is asked for once", 3, loads.size)
        assertEquals("local:999", loads.last())
        assertEquals(3, decoded.size)
    }

    @Test
    fun anIconTheModuleAppHasNotAskedForYetLoadsOnDemandForTheEditor() {
        val log = RecordingLogger()
        val loads = ArrayList<String>()
        val iconSender = object : MineIconSender(log, { hostContext() }, load = { request, _ -> loads += request.key; byteArrayOf(1) }, deliver = { _, _, _ -> }) {
            override fun needs(key: String) = false
        }
        val config = Config(listOf(minePurify))
        val hook = MinePurifyHook(
            config, Router(listOf(minePurify), config, log), log, snapshotSender = null,
            iconSender = iconSender, postMain = { it.run() }, decode = { null },
        )
        val xposed = FakeXposed()
        val moduleApp = ModuleApp(log)
        val inApp = InAppSettings(
            xposed, log, listOf(minePurify), config, { null },
            ConfigWriter(log, { PutResult(true) }, Executor { it.run() }, Executor { it.run() }), moduleApp,
        )
        SettingsEntry(xposed, log, inApp, moduleApp, minePurify = hook, appContext = { null }) { false }.points.scanAll()
        val fragment = HomeUserCenterFragment().apply { context = hostContext() }
        xposed.call(uf, fragment, account(group(item("历史记录", HISTORY, 383L).also { it.icon = "https://i0.hdslb.com/history.png" })))
        assertEquals("the sender was told nothing is needed", emptyList<String>(), loads)

        var calls = 0
        repeat(2) { hook.icon("https://i0.hdslb.com/history.png") { calls++ } }
        assertEquals(2, calls)
        assertEquals(listOf("https://i0.hdslb.com/history.png"), loads)
    }

    @Test
    fun iconSenderTriesEachKeyOncePerProcessEvenWhenItFails() {
        val log = RecordingLogger()
        var attempts = 0
        val delivered = ArrayList<String>()
        val sender = MineIconSender(
            log,
            { hostContext() },
            load = { request, _ -> attempts++; if (request.key.endsWith("bad.png")) null else byteArrayOf(1, 2, 3) },
            deliver = { _, key, _ -> delivered += key },
        )
        val good = MineIconRequest.Remote("https://x/a.png")
        val bad = MineIconRequest.Remote("https://x/bad.png")

        repeat(3) { sender.send(listOf(good, bad)) }

        assertEquals(listOf("https://x/a.png"), delivered)
        assertEquals(2, attempts)
        assertFalse(sender.needs("https://x/a.png"))
        assertFalse(sender.needs("https://x/bad.png"))
        assertEquals(1, log.warns.size)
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
            ConfigWriter(log, { PutResult(true) }, Executor { it.run() }, Executor { it.run() }), moduleApp,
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
    fun aTopBarPictureAlreadyInMemoryIsSentAgainWhenItsButtonReturns() {
        val scan = MineView(hostContext(), View.VISIBLE)
        val rig = IconRig(scan)
        val key = "top:scan"
        rig.iconSender.send(listOf(MineIconRequest.Remote(key)))
        assertEquals(listOf(key), rig.delivered)
        rig.build()
        assertEquals("still shown, still in the module app", listOf(key), rig.delivered)
        scan.shown = View.GONE
        rig.build()
        scan.shown = View.VISIBLE
        rig.build()
        assertEquals(listOf(key, key), rig.delivered)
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
    fun aTopBarButtonThatCannotBeDrawnIsLoggedOncePerBlockNotOnEveryRefresh() {
        val scan = MineView(hostContext())
        val rig = IconRig(scan, capture = { throw IllegalStateException("cannot draw") })
        repeat(3) { rig.build("https://i0.hdslb.com/a$it.png") }
        assertEquals(1, rig.log.warns.count { it.contains("could not draw") })
    }

    private class StoredSender(private val reply: MineSnapshot?) : MineSnapshotSender(RecordingLogger(), { null }) {
        var asks = 0

        override fun stored(onReady: (MineSnapshot?) -> Unit) {
            asks++
            onReady(reply)
        }
    }

    @Test
    fun theEditorSourceAsksTheModuleAppForItsStoredPageOnlyWhenItHasNoneInMemory() {
        val storedPage = MineSnapshot.defaultTemplate().copy(capturedAt = 3L)
        val sender = StoredSender(storedPage)
        val posted = ArrayList<Runnable>()
        val log = RecordingLogger()
        val config = Config(listOf(minePurify))
        val hook = MinePurifyHook(config, Router(listOf(minePurify), config, log), log, snapshotSender = sender, postMain = { posted += it })
        val got = ArrayList<MineSnapshot?>()
        hook.stored { got += it }
        assertTrue("delivered on the main thread, not before", got.isEmpty())
        posted.toList().forEach { it.run() }
        assertEquals(listOf<MineSnapshot?>(storedPage), got)
        assertEquals(1, sender.asks)
    }

    @Test
    fun theEditorSourceServesThePageInMemoryWithoutAskingTheModuleApp() {
        val sender = StoredSender(MineSnapshot.defaultTemplate().copy(capturedAt = 3L))
        val posted = ArrayList<Runnable>()
        val log = RecordingLogger()
        val config = Config(listOf(minePurify))
        val hook = MinePurifyHook(config, Router(listOf(minePurify), config, log), log, snapshotSender = sender, postMain = { posted += it })
        val xposed = FakeXposed()
        val moduleApp = ModuleApp(log)
        val inApp = InAppSettings(
            xposed, log, listOf(minePurify), config, { null },
            ConfigWriter(log, { PutResult(true) }, Executor { it.run() }, Executor { it.run() }), moduleApp,
        )
        SettingsEntry(xposed, log, inApp, moduleApp, minePurify = hook, appContext = { null }) { false }.points.scanAll()
        xposed.call(uf, HomeUserCenterFragment().apply { context = hostContext() }, account(group(item("历史记录", HISTORY, 383L))))
        val got = ArrayList<MineSnapshot?>()
        hook.stored { got += it }
        posted.toList().forEach { it.run() }
        assertEquals(hook.snapshot(), got.single())
        assertEquals(0, sender.asks)
    }

    @Test
    fun theEditorSourceWithoutASenderHasNoStoredPage() {
        val posted = ArrayList<Runnable>()
        val log = RecordingLogger()
        val config = Config(listOf(minePurify))
        val hook = MinePurifyHook(config, Router(listOf(minePurify), config, log), log, snapshotSender = null, postMain = { posted += it })
        val got = ArrayList<MineSnapshot?>(listOf(MineSnapshot.defaultTemplate()))
        hook.stored { got[0] = it }
        posted.toList().forEach { it.run() }
        assertNull(got.single())
    }

    @Test
    fun anIconOfAStoredPageIsReadBackFromTheModuleAppAndOnlyAUrlMayBeFetchedInstead() {
        val requests = ArrayList<MineIconRequest>()
        val posted = ArrayList<Runnable>()
        val decoded = ArrayList<List<Byte>>()
        val iconSender = MineIconSender(
            RecordingLogger(), { hostContext() },
            load = { request, _ -> requests += request; byteArrayOf(9) },
            deliver = { _, _, _ -> },
        )
        val log = RecordingLogger()
        val config = Config(listOf(minePurify))
        val hook = MinePurifyHook(
            config, Router(listOf(minePurify), config, log), log, snapshotSender = null, iconSender = iconSender,
            postMain = { posted += it }, decode = { decoded += it.toList(); null },
        )
        val ready = ArrayList<String>()
        hook.icon("https://i0.hdslb.com/a.png") { ready += "remote" }
        hook.icon("local:5") { ready += "local" }
        hook.icon("top:cast") { ready += "top" }
        posted.toList().forEach { it.run() }
        assertEquals(listOf("https://i0.hdslb.com/a.png", "local:5", "top:cast"), requests.map { it.key })
        assertEquals(listOf(true, false, false), requests.map { (it as MineIconRequest.Stored).orFetch })
        assertEquals(3, decoded.size)
        assertEquals(listOf("remote", "local", "top"), ready)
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
    fun iconSenderKeepsLoadedBytesAndServesThemWithoutAnotherLoad() {
        var loads = 0
        val sender = MineIconSender(RecordingLogger(), { hostContext() }, load = { _, _ -> loads++; byteArrayOf(7, 8) }, deliver = { _, _, _ -> })
        val request = MineIconRequest.Remote("https://x/a.png")
        sender.send(listOf(request))
        assertEquals(1, loads)
        assertEquals(listOf<Byte>(7, 8), sender.cached("https://x/a.png")!!.toList())

        val served = ArrayList<List<Byte>?>()
        repeat(2) { sender.bytes("https://x/a.png", request) { served += it?.toList() } }
        assertEquals(listOf(listOf<Byte>(7, 8), listOf<Byte>(7, 8)), served)
        assertEquals(1, loads)
    }

    @Test
    fun iconSenderLoadsAKeyNotLoadedYetOnDemandAndDoesNotRefetchItWhenSending() {
        var loads = 0
        val delivered = ArrayList<String>()
        val sender = MineIconSender(RecordingLogger(), { hostContext() }, load = { _, _ -> loads++; byteArrayOf(5) }, deliver = { _, key, _ -> delivered += key })
        val request = MineIconRequest.Remote("https://x/b.png")
        var got: List<Byte>? = null
        sender.bytes(request.key, request) { got = it?.toList() }
        assertEquals(listOf<Byte>(5), got)
        sender.send(listOf(request))
        assertEquals(1, loads)
        assertEquals(listOf("https://x/b.png"), delivered)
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
    fun iconSenderSendsNothingWithoutAHostApplication() {
        var loads = 0
        val sender = MineIconSender(RecordingLogger(), { null }, load = { _, _ -> loads++; byteArrayOf(1) }, deliver = { _, _, _ -> })
        sender.send(listOf(MineIconRequest.Remote("https://x/a.png")))
        assertEquals(0, loads)
        assertTrue(sender.needs("https://x/a.png"))
    }

    @Test
    fun aMissingRootFallsBackToTheOrdinaryTopBarAndStillPublishes() {
        val sender = RecordingMineSender(pageLog)
        val page = Page(sender = sender)
        page.hook.start()
        page.install()
        page.open(account(group(item("历史记录", HISTORY))))
        val shot = sender.snapshots.single()
        assertEquals(listOf(MineBlock.CAST, MineBlock.SCAN, MineBlock.THEME, MineBlock.DARK_MODE), shot.topBar)
        assertTrue(shot.hasVipBanner)
        assertEquals(1, sender.dispatches)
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

    @Test
    fun aPurifyFailureFailsOnlyMinePurifyAndStillInjectsTheEntry() {
        val page = Page()
        page.hook.start()
        page.install()
        page.show(item(WALLET))
        val field = MinePurifyHook::class.java.getDeclaredField("itemListField")
        field.isAccessible = true
        field.set(page.hook, ForeignItems::class.java.getDeclaredField("itemList"))
        val mine = account(group(item("历史记录", HISTORY), item("我的钱包", WALLET), item("设置", SettingsPoints.MINE_PREFERENCE_URI)))

        page.open(mine)

        assertEquals(listOf(HISTORY, WALLET, SettingsPoints.MINE_ENTRY_URI, SettingsPoints.MINE_PREFERENCE_URI), mine.sectionListV2[0].itemList.map { it.uri })
        assertTrue(page.status() is HookStatus.Failed)
        assertEquals(1, page.log.errors.size)
    }

    @Test
    fun senderDedupesByPageStructureAndNeverThrows() {
        val log = RecordingLogger()
        val base = MineSnapshot(listOf(MineBlock.SCAN), true, false, emptyList(), capturedAt = 1L)
        var calls = 0
        val sender = MineSnapshotSender(log, { null }) { task ->
            calls++
            task()
        }
        sender.send(base)
        sender.send(base.copy(capturedAt = 50L))
        sender.send(base.copy(topBar = listOf(MineBlock.THEME), capturedAt = 3L))
        assertEquals(2, calls)
        assertTrue(log.warns.isNotEmpty())

        val broken = RecordingLogger()
        var reached = 0
        MineSnapshotSender(broken, { throw SecurityException("hidden") }) { task ->
            reached++
            task()
        }.send(base)
        assertEquals(1, reached)
        assertEquals(1, broken.warns.size)
        assertEquals(1, broken.throwables.size)
    }

    @Test
    fun hostRuntimeKeepsASingleMinePointAndReportsMinePurify() {
        val runtime = runtime()
        val ids = runtime.points.map { it.id }
        assertEquals(ids.joinToString("\n"), 27, ids.size)
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(1, ids.count { it == SettingsPoints.MINE_SECTIONS_UPDATE.id })
        val unhooked = mineStatus(runtime) as HookStatus.Unhooked
        assertEquals(listOf(SettingsPoints.MINE_SECTIONS_UPDATE.id), unhooked.points)

        runtime.router.fail(Features.MINE_PURIFY, IllegalStateException("boom"))
        assertTrue(mineStatus(runtime) is HookStatus.Failed)

        val live = runtime()
        live.config.reload(
            flags(
                strings = mapOf(Features.MINE_PURIFY_HIDDEN to MineBlock.VIP_BANNER.token),
            ),
        )
        val point = live.points.first { it.id == SettingsPoints.MINE_SECTIONS_UPDATE.id }
        val status = HookPoint::class.java.getDeclaredField("status")
        status.isAccessible = true
        status.set(point, PointStatus.Installed(Locator.NAME))
        live.router.decide(SettingsPoints.MINE_SECTIONS_UPDATE, Call(emptyList(), java.lang.Void.TYPE))
        assertEquals(HookStatus.Active(1), mineStatus(live))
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

        fun status() = router.featureStatuses(entry.points.statuses()).first { it.key == Features.MINE_PURIFY }.status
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

    private class ForeignItems {
        @JvmField var itemList: MutableList<MenuGroup.Item>? = null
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

        fun runtime() = HostRuntime(object : XposedModule() {}, Contract.HOST_PACKAGE, "/host.apk", 9210000L, testLoader)

        fun mineStatus(runtime: HostRuntime) = runtime.diagnostics(null).features.first { it.key == Features.MINE_PURIFY }.status
    }
}
