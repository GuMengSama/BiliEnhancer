package io.github.bilienhancer.hook

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.SwitchPreferenceCompat
import com.bilibili.app.preferences.fragment.WatermarkSettingsPrefFragment
import io.github.bilienhancer.core.Appearance
import io.github.bilienhancer.core.AppEntry
import io.github.bilienhancer.core.CDN_NODES
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.CdnReport
import io.github.bilienhancer.core.ChoiceOption
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.NodeSpeed
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.Region
import io.github.bilienhancer.core.TextSetting
import io.github.bilienhancer.core.Write
import io.github.bilienhancer.core.flags
import io.github.bilienhancer.core.inAppCategorySummary
import io.github.bilienhancer.core.section
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** An activity whose intent says whether the settings activity was started for BiliEnhancer's page and optional category. */
class FakeActivity(
    private val inApp: Boolean,
    private val category: String? = null,
    private val failWith: RuntimeException? = null,
) : Activity() {
    val started = ArrayList<Intent>()
    var finished = 0

    private val marked = object : Intent() {
        override fun getBooleanExtra(name: String?, defaultValue: Boolean) =
            if (name == Contract.EXTRA_IN_APP) inApp else defaultValue

        override fun getStringExtra(name: String?): String? =
            if (name == Contract.EXTRA_CATEGORY) category else null
    }

    override fun getIntent(): Intent = marked

    override fun startActivity(intent: Intent?) {
        failWith?.let { throw it }
        started.add(intent!!)
    }

    override fun finish() {
        finished++
    }
}

class RecordingIntent : Intent() {
    var targetPackage: String? = null
    var targetClass: String? = null
    val extras = HashMap<String, Any>()
    var addedFlags: Int = 0

    override fun setClassName(packageName: String, className: String): Intent {
        targetPackage = packageName
        targetClass = className
        return this
    }

    override fun putExtra(name: String?, value: String?): Intent {
        if (name != null && value != null) extras[name] = value
        return this
    }

    override fun putExtra(name: String?, value: Boolean): Intent {
        if (name != null) extras[name] = value
        return this
    }

    override fun addFlags(flags: Int): Intent {
        addedFlags = addedFlags or flags
        return this
    }
}

class InAppSettingsTest {
    private val xposed = FakeXposed()
    private val log = RecordingLogger()
    private val config = Config(Features.all).also { it.reload(flags(Features.TRACE to true)) }

    @After
    fun resetAppearance() {
        Appearance.all.forEach { it.value = it.default }
    }
    private val texts = HashMap<String, String>()

    private val sent = ArrayList<Write>()
    private var reply = PutResult(true)
    private val toasts = ArrayList<String>()

    /** Results come back on the main thread after the click returns, as in the host. */
    private val mainQueue = ArrayList<Runnable>()
    private val writer = ConfigWriter(log, { write -> sent.add(write); reply }, Executor { task -> held?.add(task) ?: task.run() }, Executor { mainQueue.add(it) })

    /** When set, the background thread is busy and tasks wait here. */
    private var held: ArrayList<Runnable>? = null

    private val answers = ArrayDeque<Any>()
    private val prompts = object : Prompts {
        override fun pick(context: Context, title: String, labels: List<String>, checked: Int, onPick: (Int) -> Unit) {
            shown += "$title|${labels.joinToString(",")}|$checked"
            onPick(answers.removeFirst() as Int)
        }

        override fun pickMulti(context: Context, title: String, labels: List<String>, checked: BooleanArray, onSave: (BooleanArray) -> Unit) {
            shown += "$title|${labels.joinToString(",")}|${checked.joinToString(",")}"
            onSave(answers.removeFirst() as BooleanArray)
        }

        @Suppress("UNCHECKED_CAST")
        override fun editList(context: Context, title: String, hint: String, entries: List<String>, rejects: (String) -> Boolean, onSave: (List<String>) -> Unit) {
            shown += "$title|$hint|${entries.joinToString(",")}"
            rejected += listOf("ok", "/(/").filter(rejects)
            onSave(answers.removeFirst() as List<String>)
        }

        override fun editText(context: Context, setting: TextSetting, current: String, onSave: (String) -> Unit) {
            shown += "${setting.title}|${setting.hint}|$current"
            setting.accept(answers.removeFirst() as String)?.let(onSave) ?: refusals.add(setting.title)
        }

        override fun report(context: Context, title: String, text: String): (String) -> Unit {
            shown += "$title|$text"
            return { shown += "$title|$it" }
        }

        override fun speeds(context: Context, title: String, onClose: () -> Unit, onPick: (ChoiceOption) -> Unit): SpeedList {
            shown += title
            tapNode = onPick
            closeSpeeds = onClose
            return object : SpeedList {
                override fun show(report: CdnReport) {
                    shown += "${report.status}|${report.speeds.joinToString(",") { "${it.node.key} ${it.label}" }}"
                }

                override fun close() = onClose()
            }
        }

        override fun offer(context: Context, title: String, text: String, action: String, onAction: () -> Unit, onClose: () -> Unit) {
            offers += Offer("$title|$text|$action", onAction, onClose)
        }

        override fun toast(context: Context, text: String) {
            toasts.add(text)
        }
    }
    private class Offer(val text: String, val accept: () -> Unit, val close: () -> Unit)
    private val offers = ArrayList<Offer>()
    private var tapNode: (ChoiceOption) -> Unit = {}
    private var closeSpeeds: () -> Unit = {}
    private val shown = ArrayList<String>()
    private val rejected = ArrayList<String>()
    private val refusals = ArrayList<String>()

    private val moduleApp = object : ModuleApp(log, ::RecordingIntent) {
        var opened = 0
        var mineEditorOpened = 0
        var openResult = true

        override fun openSettings(context: Context): Boolean {
            opened++
            return openResult
        }

        override fun openMineEditor(context: Context) {
            mineEditorOpened++
        }
    }
    private val inApp = InAppSettings(
        xposed,
        log,
        Features.all,
        config,
        { texts[it] },
        writer,
        moduleApp,
        restart = { restarts++; restartError?.let { throw it } },
        prompts = prompts,
        newIntent = { RecordingIntent() },
        checkServers = { servers, done -> checks += servers to done },
        testCdn = { stopped, show -> cdnTests += stopped to show },
    )
    private var restarts = 0
    private var restartError: RuntimeException? = null
    private val checks = ArrayList<Pair<Map<Region, String>, (String) -> Unit>>()
    private val cdnTests = ArrayList<Pair<() -> Boolean, (CdnReport) -> Unit>>()

    private val create = WatermarkSettingsPrefFragment::class.java.getDeclaredMethod("onCreatePreferences", android.os.Bundle::class.java, String::class.java)

    private fun flush() {
        while (mainQueue.isNotEmpty()) mainQueue.removeAt(0).run()
    }

    private fun page(inApp: Boolean, category: String? = null): WatermarkSettingsPrefFragment {
        this.inApp.point.scan(testLoader)
        return WatermarkSettingsPrefFragment().also {
            it.activity = FakeActivity(inApp, category)
            xposed.call(create, it, null, null)
        }
    }

    private fun groups(page: WatermarkSettingsPrefFragment) = List(page.screen.preferenceCount) { page.screen.getPreference(it) as PreferenceGroup }

    private fun rows(group: PreferenceGroup) = List(group.preferenceCount) { group.getPreference(it) }

    private fun row(page: WatermarkSettingsPrefFragment, key: String): Preference =
        groups(page).flatMap(::rows).single { it.key == "bilienhancer:$key" }

    @Test
    fun aCategoryPageTitlesOneGroupPerTopicAndLeavesAShortCategoryUntitled() {
        fun titles(category: Category) = groups(page(inApp = true, category = category.name)).map { it.title }
        assertEquals(listOf("推广与弹窗", "相关推荐", "片段跳过", "画质与网络", "倍速", "后台、小窗与投屏", "下载与缓存", "信息显示"), titles(Category.PLAYER))
        assertEquals(listOf("解析服务器", "CDN"), titles(Category.REGION))
        assertEquals(listOf(null), titles(Category.COMMENTS))
    }

    @Test
    fun togglingASwitchUpdatesItsSettingAndSavesEachChangeOnce() {
        val page = page(inApp = true, category = Category.COMMENTS.name)
        val level = row(page, "reply_level_min")
        assertFalse(level.isEnabled)
        val switch = row(page, Features.REPLY_LEVEL) as SwitchPreferenceCompat
        switch.performClick()
        assertTrue(level.isEnabled)
        switch.performClick()
        assertFalse(level.isEnabled)
        flush()
        assertEquals(listOf(Write.Flag(Features.REPLY_LEVEL, true), Write.Flag(Features.REPLY_LEVEL, false)), sent)
    }

    @Test
    fun aRefusedPutTakesTheSwitchAndItsSettingRowBackAndNamesTheReason() {
        val page = page(inApp = true, category = Category.COMMENTS.name)
        val switch = row(page, Features.REPLY_LEVEL) as SwitchPreferenceCompat
        reply = PutResult(false, "框架未连接")
        switch.performClick()
        assertTrue("shown at once", switch.isChecked)
        flush()
        assertFalse(switch.isChecked)
        assertFalse(row(page, "reply_level_min").isEnabled)
        assertEquals(listOf("保存失败：框架未连接"), toasts)
    }

    @Test
    fun aModuleAppOutOfReachTakesTheSwitchBackAndOffersToOpenItOnce() {
        val index = page(inApp = true).activity as FakeActivity
        val page = page(inApp = true, category = Category.COMMENTS.name)
        val activity = page.activity as FakeActivity
        val switches = listOf(Features.REPLY_LEVEL, Features.REPLY_AD).map { row(page, it) as SwitchPreferenceCompat }
        reply = PutResult(false, "连不上", unreachable = true)
        switches.forEach { it.performClick() }
        flush()
        assertTrue(switches.none { it.isChecked })
        assertEquals(emptyList<String>(), toasts)
        val first = offers.single()
        assertEquals(
            "保存失败|哔哩哔哩连不上 BiliEnhancer，设置没有保存。可能是系统阻止了连接。\n\n" +
                "可以直接在 BiliEnhancer 中修改。要继续在这里修改，请在系统设置中允许 BiliEnhancer 自启动和关联启动，再重试。|打开模块设置",
            first.text,
        )

        moduleApp.openResult = false
        first.accept()
        first.close()
        assertEquals(1, moduleApp.opened)
        assertEquals("the page stays when the module app does not open", 0, activity.finished)
        assertEquals(0, index.finished)

        switches[0].performClick()
        flush()
        assertEquals("a later failure offers again", 2, offers.size)
        moduleApp.openResult = true
        offers[1].accept()
        assertEquals(1, activity.finished)
        assertEquals("the index would keep its old counts", 1, index.finished)
    }

    @Test
    fun theHomeRowOpensTheModuleHomeWhichHasNoOtherWayInWhileItsIconIsHidden() {
        val index = page(inApp = true)
        row(index, "home").performClick()
        val opened = (index.activity as FakeActivity).started.single() as RecordingIntent
        assertEquals(Contract.SETTINGS_ACTIVITY, opened.targetClass)
        assertEquals(AppEntry.HOME.name, opened.extras[Contract.EXTRA_ENTRY])
    }

    @Test
    fun theRestartRowWaitsForTheWritesBeforeItAndSaysWhenItFails() {
        val index = page(inApp = true)
        val switch = row(page(inApp = true, category = Category.COMMENTS.name), Features.REPLY_LEVEL) as SwitchPreferenceCompat
        val waiting = ArrayList<Runnable>().also { held = it }
        switch.performClick()
        row(index, "restart").performClick()
        assertEquals("the write is not sent yet", 0, restarts)
        waiting.removeAt(0).run()
        assertEquals(listOf(Write.Flag(Features.REPLY_LEVEL, true)), sent)
        assertEquals(0, restarts)
        waiting.removeAt(0).run()
        assertEquals("only the main thread restarts", 0, restarts)
        flush()
        assertEquals(1, restarts)
        assertEquals(emptyList<String>(), toasts)
        held = null

        restartError = IllegalStateException("no launcher activity")
        row(index, "restart").performClick()
        flush()
        assertEquals(listOf("重启失败，请手动重启"), toasts)
    }

    @Test
    fun aChangeThatIsNotSavedKeepsBilibiliOpenAndShowsItsUsualMessageOnly() {
        val index = page(inApp = true)
        val switch = row(page(inApp = true, category = Category.COMMENTS.name), Features.REPLY_LEVEL) as SwitchPreferenceCompat
        for (answer in listOf(PutResult(false, "框架未连接"), PutResult(false, unreachable = true))) {
            reply = answer
            switch.performClick()
            row(index, "restart").performClick()
            flush()
        }
        assertEquals(0, restarts)
        assertEquals(listOf("保存失败：框架未连接"), toasts)
        assertEquals(1, offers.size)
        row(index, "restart").performClick()
        flush()
        assertEquals("the failure was shown before", 1, restarts)
    }

    @Test
    fun refusedChangesThatLeaveARowAsItWasDoNotKeepBilibiliFromRestarting() {
        val index = page(inApp = true)
        val switch = row(page(inApp = true, category = Category.COMMENTS.name), Features.REPLY_LEVEL) as SwitchPreferenceCompat
        reply = PutResult(false, "框架未连接")
        repeat(2) { switch.performClick() }
        row(index, "restart").performClick()
        flush()
        assertEquals("nothing is told, so the tap must not seem lost", emptyList<String>(), toasts)
        assertEquals(1, restarts)
    }

    /** Every way three writes in a row can be answered, true for saved. */
    private val threeAnswers = List(8) { bits -> List(3) { bits shr it and 1 == 1 } }

    private fun answerWith(saved: Boolean) {
        reply = if (saved) PutResult(true) else PutResult(false, "框架未连接")
    }

    @Test
    fun aSwitchTappedAgainBeforeTheAnswersEndsOnWhatWasSavedLast() {
        val total = section(Features.all, Category.REGION)!!.switchable.size
        for (key in listOf(Features.REGION_UNLOCK, "region_credential")) {
            for (saves in threeAnswers) {
                val index = page(inApp = true)
                val page = page(inApp = true, category = Category.REGION.name)
                val switch = row(page, key) as SwitchPreferenceCompat
                toasts.clear()

                var saved = false
                for (accepted in saves) {
                    answerWith(accepted)
                    switch.performClick()
                    if (accepted) saved = switch.isChecked
                }
                assertTrue("tapped on, off, on", switch.isChecked)
                flush()

                val case = "$key, saved: $saves"
                assertEquals(case, saved, switch.isChecked)
                assertEquals(case, if (saved) emptyList() else listOf("保存失败：框架未连接"), toasts)
                if (key == Features.REGION_UNLOCK) {
                    assertEquals(case, saved, row(page, "region_credential").isEnabled)
                    assertEquals(case, inAppCategorySummary(Category.REGION, if (saved) 1 else 0, total), row(index, "category:REGION").summary)
                }
            }
        }
    }

    @Test
    fun anAddressChangedAgainBeforeTheAnswersEndsOnWhatWasSavedLastForEveryRowThatReadsIt() {
        for (saves in threeAnswers) {
            val page = page(inApp = true, category = Category.REGION.name)
            val server = row(page, "region_server_tw")
            answerWith(true)
            (row(page, Features.REGION_UNLOCK) as SwitchPreferenceCompat).performClick()
            answers.add(2)
            row(page, "region_default").performClick()
            flush()
            toasts.clear()
            checks.clear()

            var saved: String? = null
            for ((accepted, host) in saves.zip(listOf("a.example.com", "b.example.com", "a.example.com"))) {
                answerWith(accepted)
                answers.add(host)
                server.performClick()
                if (accepted) saved = "https://$host"
            }
            assertEquals("https://a.example.com", server.summary)
            flush()

            val case = "saved: $saves"
            assertEquals(case, saved ?: "未设置", server.summary)
            assertEquals(case, if (saved == null) "台湾（未设置服务器）" else "台湾", row(page, "region_default").summary)
            row(page, "region_check").performClick()
            assertEquals(case, listOfNotNull(saved).associateBy { Region.TW }, checks.single().first)
            assertEquals(case, if (saved == "https://a.example.com") emptyList() else listOf("保存失败：框架未连接"), toasts)
        }
    }

    @Test
    fun anAnswerDoesNotChangeARowWhoseLaterWriteIsStillUnderWay() {
        val page = page(inApp = true, category = Category.REGION.name)
        val switch = row(page, Features.REGION_UNLOCK) as SwitchPreferenceCompat
        val server = row(page, "region_server_hk")
        answerWith(false)
        repeat(3) { switch.performClick() }
        for (host in listOf("a.example.com", "b.example.com", "a.example.com")) {
            answers.add(host)
            server.performClick()
        }

        repeat(2) {
            mainQueue.removeAt(0).run()
            assertTrue(switch.isChecked)
            assertTrue(server.isEnabled)
        }
        mainQueue.removeAt(0).run()
        assertFalse(switch.isChecked)
        assertFalse(server.isEnabled)

        repeat(2) {
            mainQueue.removeAt(0).run()
            assertEquals("https://a.example.com", server.summary)
        }
        mainQueue.removeAt(0).run()
        assertEquals("未设置", server.summary)
        assertEquals(List(2) { "保存失败：框架未连接" }, toasts)
    }

    @Test
    fun aMultiChoiceRowShowsSummarySavesEncodedKeysAndRollsBackWhenRefused() {
        texts["feed_filter_types"] = "live,bangumi"
        val page = page(inApp = true, category = Category.HOME.name)
        val types = row(page, "feed_filter_types")
        assertFalse(types.isEnabled)
        val toggle = row(page, Features.FEED_FILTER) as SwitchPreferenceCompat
        toggle.performClick()
        flush()
        sent.clear()
        assertTrue(types.isEnabled)
        assertEquals("已选 2 项：直播、番剧", types.summary)

        answers.add(booleanArrayOf(true, false, true, false, false, false, false, false))
        types.performClick()
        assertEquals(listOf("过滤的卡片类型|图文,游戏推广,直播,课堂,番剧,竖屏,大屏,轮播图|false,false,true,false,true,false,false,false"), shown)
        assertEquals("已选 2 项：图文、直播", types.summary)
        flush()
        assertEquals(listOf<Write>(Write.Text("feed_filter_types", "picture,live")), sent)
        assertTrue(toasts.isEmpty())

        sent.clear()
        answers.add(booleanArrayOf(true, false, true, false, false, false, false, false))
        types.performClick()
        flush()
        assertTrue("unchanged selection sends no write", sent.isEmpty())

        reply = PutResult(false, "框架未连接")
        answers.add(booleanArrayOf(false, false, false, false, false, false, false, false))
        types.performClick()
        assertEquals("未选择", types.summary)
        flush()
        assertEquals("已选 2 项：图文、直播", types.summary)
        assertEquals(listOf("保存失败：框架未连接"), toasts)
    }

    @Test
    fun aSettingOfAFeatureThatNeedsARestartAsksForOneOnceSaved() {
        config.reload(flags(Features.HIDE_BOTTOM_BAR to true))
        val tabs = row(page(inApp = true, category = Category.HOME.name), "hide_bottom_tabs")
        answers.add(booleanArrayOf(false, false, true, false, false))
        tabs.performClick()
        assertTrue(toasts.isEmpty())
        flush()
        assertEquals(listOf("重启哔哩哔哩后生效"), toasts)
    }

    @Test
    fun aServerRowSavesTheNormalizedAddressAndRefusesOneThatIsNot() {
        val page = page(inApp = true, category = Category.REGION.name)
        val server = row(page, "region_server_hk")
        assertEquals("未设置", server.summary)
        (row(page, Features.REGION_UNLOCK) as SwitchPreferenceCompat).performClick()
        flush()
        sent.clear()

        answers.add("http://example.com")
        server.performClick()
        assertEquals(listOf("香港/澳门解析服务器"), refusals)
        assertTrue(sent.isEmpty())

        answers.add("example.com/")
        server.performClick()
        flush()
        assertEquals(listOf<Write>(Write.Text("region_server_hk", "https://example.com")), sent)
        assertEquals("https://example.com", server.summary)
    }

    @Test
    fun testingServersUsesTheAddressesOnThePageAndSendsNoWrite() {
        texts["region_server_cn"] = "http://127.0.0.1:8080"
        val page = page(inApp = true, category = Category.REGION.name)
        (row(page, Features.REGION_UNLOCK) as SwitchPreferenceCompat).performClick()
        answers.add("example.com")
        row(page, "region_server_hk").performClick()
        flush()
        sent.clear()
        shown.clear()

        row(page, "region_check").performClick()

        val (servers, done) = checks.single()
        assertEquals(mapOf(Region.HK to "https://example.com", Region.CN to "http://127.0.0.1:8080"), servers)
        done("香港/澳门：可访问，12 毫秒")
        assertEquals(listOf("测试连接|正在测试…", "测试连接|香港/澳门：可访问，12 毫秒"), shown)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun theDefaultRegionSaysWhenItsServerIsMissingAndFollowsTheServerRow() {
        val page = page(inApp = true, category = Category.REGION.name)
        val default = row(page, "region_default")
        assertEquals("不指定", default.summary)
        (row(page, Features.REGION_UNLOCK) as SwitchPreferenceCompat).performClick()

        answers.add(2)
        default.performClick()
        assertEquals("台湾（未设置服务器）", default.summary)

        answers.add("example.com")
        row(page, "region_server_tw").performClick()
        flush()
        assertEquals("台湾", default.summary)

        reply = PutResult(false, "框架未连接")
        answers.add("")
        row(page, "region_server_tw").performClick()
        assertEquals("台湾（未设置服务器）", default.summary)
        flush()
        assertEquals("a refused write leaves the server in place", "台湾", default.summary)
    }

    @Test
    fun bothRecommendationSwitchesEnableTheirOwnFourEditors() {
        for ((key, category) in listOf(Features.FEED_VIDEO to Category.HOME, Features.RELATE_VIDEO to Category.PLAYER)) {
            val page = page(inApp = true, category = category.name)
            val settings = Features.byKey(key)!!.allSettings
            val rows = settings.map { row(page, it.key) }
            assertTrue(rows.none { it.isEnabled })
            (row(page, key) as SwitchPreferenceCompat).performClick()
            flush()
            assertTrue(rows.all { it.isEnabled })
            sent.clear()
            fun pick(name: String, index: Int, custom: String? = null) {
                answers.add(index)
                if (custom != null) answers.add(custom)
                row(page, "${key}_$name").performClick()
                flush()
            }
            pick("duration", (settings.first() as TextSetting).presets.size, " 10 - 90 ")
            pick("level", 4)
            pick("views", 1)
            pick("days", 1)
            assertEquals(listOf("10-90", "Lv4", "至少 1000 次", "最近 1 天"), rows.map { it.summary })
            assertEquals(
                listOf(
                    Write.Text("${key}_duration", "10-90"), Write.Number("${key}_level", 4),
                    Write.Text("${key}_views", "1000"), Write.Text("${key}_days", "1"),
                ),
                sent,
            )
            pick("views", 0)
            assertEquals("不限", row(page, "${key}_views").summary)
        }
    }

    @Test
    fun aCdnRowListsNodesToPickAndLetsAnotherHostBeTyped() {
        texts["region_cdn_hk"] = "a.example.com"
        val page = page(inApp = true, category = Category.REGION.name)
        val cdn = row(page, "region_cdn_hk")
        assertEquals("a.example.com", cdn.summary)
        (row(page, Features.REGION_UNLOCK) as SwitchPreferenceCompat).performClick()
        flush()
        sent.clear()
        val nodes = Region.HK.cdn.presets
        val custom = nodes.size

        answers.add(nodes.indexOfFirst { it.label == "腾讯云（cos）" })
        cdn.performClick()
        flush()
        assertEquals("香港/澳门番剧 CDN|${nodes.joinToString(",") { it.label }},自定义…|$custom", shown.single())
        assertEquals(listOf<Write>(Write.Text("region_cdn_hk", "upos-sz-mirrorcos.bilivideo.com")), sent)
        assertEquals("腾讯云（cos）", cdn.summary)

        answers.add(custom)
        answers.add("B.example.com")
        cdn.performClick()
        flush()
        assertEquals(Write.Text("region_cdn_hk", "b.example.com"), sent.last())
        assertEquals("b.example.com", cdn.summary)

        answers.add(0)
        cdn.performClick()
        flush()
        assertEquals(Write.Text("region_cdn_hk", ""), sent.last())
        assertEquals("不指定", cdn.summary)
    }

    @Test
    fun aNodeTappedInTheCdnTestIsSavedForTheRegionsPicked() {
        texts["region_cdn_hk"] = "a.example.com"
        val page = page(inApp = true, category = Category.REGION.name)
        (row(page, Features.REGION_UNLOCK) as SwitchPreferenceCompat).performClick()
        flush()
        sent.clear()
        val test = row(page, "region_cdn_test")
        val (cos, ali) = listOf("cos", "ali").map { id -> CDN_NODES.first { it.key == "upos-sz-mirror$id.bilivideo.com" } }

        test.performClick()
        val (stopped, show) = cdnTests.single()
        show(CdnReport("正在测速…", listOf(NodeSpeed(cos, 2048), NodeSpeed(ali))))
        assertEquals(listOf("番剧 CDN 测速", "正在测速…|${cos.key} 2.0 MB/s,${ali.key} …"), shown)
        assertTrue(sent.isEmpty())
        assertFalse(stopped())

        shown.clear()
        answers.add(2)
        tapNode(cos)
        flush()
        assertEquals(listOf("腾讯云（cos）用于哪个地区|全部地区,香港/澳门,台湾,东南亚,中国大陆|-1"), shown)
        assertEquals(listOf<Write>(Write.Text("region_cdn_tw", cos.key)), sent)
        assertEquals("腾讯云（cos）", row(page, "region_cdn_tw").summary)
        assertEquals("a.example.com", row(page, "region_cdn_hk").summary)
        assertTrue("picking closes the list, which stops the test", stopped())

        sent.clear()
        test.performClick()
        answers.add(0)
        tapNode(ali)
        flush()
        assertEquals(Region.entries.map { Write.Text(it.cdn.key, ali.key) }, sent)
        assertEquals(List(4) { "阿里云（ali）" }, Region.entries.map { row(page, it.cdn.key).summary })
    }

    @Test
    fun closingTheCdnTestStopsItAndSavesNothing() {
        val page = page(inApp = true, category = Category.REGION.name)
        (row(page, Features.REGION_UNLOCK) as SwitchPreferenceCompat).performClick()
        flush()
        sent.clear()

        row(page, "region_cdn_test").performClick()
        closeSpeeds()

        assertTrue(cdnTests.single().first())
        assertTrue(sent.isEmpty())
    }

    @Test
    fun aModesRowListsItemsThenModesAndSavesTheEncodedChoiceOrRollsBackWhenRefused() {
        val page = page(inApp = true, category = Category.PLAYER.name)
        val modes = row(page, "sponsor_categories")
        assertEquals("自动跳过：恰饭 · 手动跳过：精彩片段 · 仅标记：自我推广、三连提醒", modes.summary)
        (row(page, Features.SPONSOR_SKIP) as SwitchPreferenceCompat).performClick()
        flush()
        sent.clear()

        answers.add(3)
        answers.add(0)
        modes.performClick()
        assertEquals(
            listOf(
                "片段分类|恰饭：自动跳过,自我推广：仅标记,三连提醒：仅标记,片头：关闭,片尾：关闭,预览/回顾：关闭,闲聊/题外话：关闭,非音乐部分：关闭,前黑/后黑：关闭,惊吓片段：关闭,精彩片段：手动跳过|-1",
                "片头|自动跳过,手动跳过,仅标记,关闭|3",
            ),
            shown,
        )
        assertEquals("自动跳过：恰饭、片头 · 手动跳过：精彩片段 · 仅标记：自我推广、三连提醒", modes.summary)
        flush()
        val saved = "sponsor=skip,selfpromo=mark,interaction=mark,intro=skip,outro=off,preview=off,filler=off,music_offtopic=off,padding=off,jumpscare=off,poi_highlight=manual"
        assertEquals(listOf<Write>(Write.Text("sponsor_categories", saved)), sent)
        assertTrue(toasts.isEmpty())

        sent.clear()
        shown.clear()
        answers.add(3)
        answers.add(0)
        modes.performClick()
        assertEquals("片头|自动跳过,手动跳过,仅标记,关闭|0", shown.last())
        flush()
        assertTrue("an unchanged mode sends no write", sent.isEmpty())

        reply = PutResult(false, "框架未连接")
        answers.add(0)
        answers.add(3)
        modes.performClick()
        assertEquals("自动跳过：片头 · 手动跳过：精彩片段 · 仅标记：自我推广、三连提醒", modes.summary)
        flush()
        assertEquals("自动跳过：恰饭、片头 · 手动跳过：精彩片段 · 仅标记：自我推广、三连提醒", modes.summary)
        assertEquals(listOf("保存失败：框架未连接"), toasts)
    }

    @Test
    fun togglingSponsorSkipUpdatesAllChildRowsAndBoolSubSettingRollsBackWhenRefused() {
        val page = page(inApp = true, category = Category.PLAYER.name)
        val master = row(page, Features.SPONSOR_SKIP) as SwitchPreferenceCompat
        val modes = row(page, "sponsor_categories")
        val undo = row(page, "sponsor_skip_prompt") as SwitchPreferenceCompat
        val report = row(page, "sponsor_report_views") as SwitchPreferenceCompat
        val account = row(page, "sponsor_private_user_id")

        assertFalse(modes.isEnabled)
        assertFalse(undo.isEnabled)
        assertFalse(report.isEnabled)
        assertFalse(account.isEnabled)

        master.performClick()
        flush()
        assertTrue(modes.isEnabled)
        assertTrue(undo.isEnabled)
        assertTrue(undo.isChecked)
        assertTrue(report.isEnabled)
        assertTrue(account.isEnabled)
        assertTrue(report.isChecked)

        sent.clear()
        reply = PutResult(false, "框架未连接")
        report.performClick()
        assertFalse(report.isChecked)
        flush()
        assertTrue("refused sub-switch rolls back", report.isChecked)
        assertEquals(listOf("保存失败：框架未连接"), toasts)

        reply = PutResult(true)
        master.performClick()
        flush()
        assertFalse(modes.isEnabled)
        assertFalse(undo.isEnabled)
        assertFalse(report.isEnabled)
        assertFalse(account.isEnabled)
    }

    @Test
    fun clickingAnAccountRowInvokesCallbackOrShowsToastWhenUnavailable() {
        val pageWithoutCallback = page(inApp = true, category = Category.PLAYER.name)
        (row(pageWithoutCallback, Features.SPONSOR_SKIP) as SwitchPreferenceCompat).performClick()
        flush()
        row(pageWithoutCallback, "sponsor_private_user_id").performClick()
        assertEquals(listOf("请在哔哩哔哩内使用此功能"), toasts)

        var opened = 0
        val wiredXposed = FakeXposed()
        val wired = InAppSettings(
            wiredXposed, log, Features.all, config, { texts[it] }, writer, moduleApp, restart = {}, prompts = prompts,
            newIntent = { RecordingIntent() },
            openSponsorAccount = { opened++ },
        )
        wired.point.scan(testLoader)
        val pageWithCallback = WatermarkSettingsPrefFragment().also {
            it.activity = FakeActivity(inApp = true, category = Category.PLAYER.name)
            wiredXposed.call(create, it, null, null)
        }
        row(pageWithCallback, "sponsor_private_user_id").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun togglingASwitchUpdatesTheLiveIndexPageSummaryAndARefusedWriteRevertsIt() {
        val startupTotal = section(Features.all, Category.STARTUP)!!.switchable.size
        val homeTotal = section(Features.all, Category.HOME)!!.switchable.size
        val index = page(inApp = true)
        val startupIndexRow = row(index, "category:STARTUP")
        val homeIndexRow = row(index, "category:HOME")
        assertEquals(inAppCategorySummary(Category.STARTUP, 0, startupTotal), startupIndexRow.summary)
        assertEquals(inAppCategorySummary(Category.HOME, 0, homeTotal), homeIndexRow.summary)

        val startupPage = page(inApp = true, category = Category.STARTUP.name)
        val splashSwitch = row(startupPage, Features.SPLASH_AD) as SwitchPreferenceCompat
        splashSwitch.performClick()
        assertEquals(inAppCategorySummary(Category.STARTUP, 1, startupTotal), startupIndexRow.summary)
        flush()
        assertEquals(inAppCategorySummary(Category.STARTUP, 1, startupTotal), startupIndexRow.summary)

        val homePage = page(inApp = true, category = Category.HOME.name)
        val feedSwitch = row(homePage, Features.FEED_AD) as SwitchPreferenceCompat
        feedSwitch.performClick()
        assertEquals(inAppCategorySummary(Category.HOME, 1, homeTotal), homeIndexRow.summary)
        flush()
        assertEquals(inAppCategorySummary(Category.HOME, 1, homeTotal), homeIndexRow.summary)

        reply = PutResult(false, "框架未连接")
        splashSwitch.performClick()
        assertEquals(inAppCategorySummary(Category.STARTUP, 0, startupTotal), startupIndexRow.summary)
        flush()
        assertTrue(splashSwitch.isChecked)
        assertEquals(inAppCategorySummary(Category.STARTUP, 1, startupTotal), startupIndexRow.summary)
        assertEquals("only a saved change asks for a restart", listOf("重启哔哩哔哩后生效", "保存失败：框架未连接"), toasts)
    }

    @Test
    fun pickingTheAppStyleSavesItThenOpensTheModuleAppsSettingsAndClosesThePage() {
        val page = page(inApp = true)
        val activity = page.activity as FakeActivity
        val style = row(page, "settings_style")
        answers.add(1)
        style.performClick()
        assertEquals(listOf("设置页风格|哔哩哔哩风格,App 风格|0"), shown)
        assertEquals("App 风格", style.summary)
        assertEquals("not before the module app has kept it", 0, moduleApp.opened)
        flush()
        assertEquals(listOf<Write>(Write.Number("settings_style", 1)), sent)
        assertEquals(1, moduleApp.opened)
        assertEquals(1, activity.finished)
        assertTrue(toasts.isEmpty())
    }

    @Test
    fun aNumberThatGoesUpInStepsIsSavedAsShown() {
        val gap = row(page(inApp = true, category = Category.APPEARANCE.name), "floating_cards_gap")
        answers.add(3)
        gap.performClick()
        assertEquals(listOf("卡片间距|8 dp,12 dp,16 dp,20 dp|1"), shown)
        assertEquals("20 dp", gap.summary)
        flush()
        assertEquals(listOf<Write>(Write.Number("floating_cards_gap", 20)), sent)
    }

    private class FakeEditorSource(val shot: MineSnapshot?) : MineEditorSource {
        /** Asks for the module app's stored page that are not answered yet. */
        val storedAsks = ArrayList<(MineSnapshot?) -> Unit>()

        override fun snapshot() = shot

        override fun stored(onReady: (MineSnapshot?) -> Unit) {
            storedAsks += onReady
        }

        override fun icon(key: String, onReady: (android.graphics.Bitmap?) -> Unit) = onReady(null)
    }

    private fun editorInApp(source: MineEditorSource?, opened: MutableList<MineEditorSession>) = InAppSettings(
        xposed, log, Features.all, config, { texts[it] }, writer, moduleApp, restart = {}, prompts = prompts,
        newIntent = { RecordingIntent() },
        mineEditor = source,
        openEditor = { _, session -> opened += session },
    )

    private fun visualRow(app: InAppSettings): Preference {
        app.point.scan(testLoader)
        val page = WatermarkSettingsPrefFragment().also {
            it.activity = FakeActivity(inApp = true, category = Category.MINE.name)
            xposed.call(create, it, null, null)
        }
        return row(page, Features.MINE_PURIFY_HIDDEN)
    }

    private val storedPage = MineSnapshot.defaultTemplate().copy(capturedAt = 8L, hasVipBanner = false)

    @Test
    fun aStoredPageArrivingAfterTheSheetClosedIsKeptForTheNextOneWhichDoesNotAskAgain() {
        val source = FakeEditorSource(null)
        val opened = ArrayList<MineEditorSession>()
        val visual = visualRow(editorInApp(source, opened))
        visual.performClick()
        opened[0].close()
        val asks = source.storedAsks.toList()
        asks.last()(storedPage)
        visual.performClick()
        assertEquals(storedPage, opened[1].controller.snapshot)
        assertEquals(asks, source.storedAsks)
    }

    private val podcast = "item:bilibili://podcast"

    @Test
    fun aSaveRefusedAfterTheSheetClosedLeavesTheSummaryAndTheNextEditOnTheSavedSet() {
        reply = PutResult(false, "被拒绝")
        val opened = ArrayList<MineEditorSession>()
        val visual = visualRow(editorInApp(FakeEditorSource(null), opened))
        visual.performClick()
        opened[0].toggle(podcast)
        opened[0].close()
        flush()
        assertEquals("未隐藏任何模块", visual.summary)

        reply = PutResult(true)
        sent.clear()
        visual.performClick()
        assertTrue(opened[1].controller.hidden.isEmpty())
        opened[1].toggle("item:bilibili://main/drawer/offline")
        assertEquals(Write.Text(Features.MINE_PURIFY_HIDDEN, "item:bilibili://main/drawer/offline"), sent.first())
    }

    @Test
    fun aSheetReopenedBeforeASaveReturnsShowsTheEditAndALateRefusalTakesItBack() {
        reply = PutResult(false, "被拒绝")
        val opened = ArrayList<MineEditorSession>()
        val visual = visualRow(editorInApp(FakeEditorSource(null), opened))
        visual.performClick()
        var firstRedraws = 0
        opened[0].redraw = { firstRedraws++ }
        opened[0].toggle(podcast)
        opened[0].close()
        visual.performClick()
        var secondRedraws = 0
        opened[1].redraw = { secondRedraws++ }
        assertEquals(setOf(podcast), opened[1].controller.hidden)
        flush()
        assertTrue(opened[1].controller.hidden.isEmpty())
        assertEquals("未隐藏任何模块", visual.summary)
        assertEquals("the sheet that is open redraws, the closed one does not", listOf(0, 1), listOf(firstRedraws, secondRedraws))
    }

    @Test
    fun anInAppEditMergesExternalHiddenSetChangesMadeWhileThePageOrSheetWasOpen() {
        val opened = ArrayList<MineEditorSession>()
        val visual = visualRow(editorInApp(FakeEditorSource(null), opened))
        assertEquals("未隐藏任何模块", visual.summary)

        // External edit before opening the sheet is picked up on open.
        texts[Features.MINE_PURIFY_HIDDEN] = "block:vip"
        visual.performClick()
        assertEquals(setOf("block:vip"), opened[0].controller.hidden)
        assertEquals("已隐藏 1 项", visual.summary)

        // Another external edit while the sheet is open is preserved when toggling a single token.
        texts[Features.MINE_PURIFY_HIDDEN] = "block:vip\nblock:cast"
        opened[0].toggle(podcast)
        assertEquals(
            listOf<Write>(Write.Text(Features.MINE_PURIFY_HIDDEN, "block:vip\nblock:cast\n$podcast")),
            sent,
        )
        flush()
        assertEquals("已隐藏 3 项", visual.summary)

        // Refusing an edit after another external change rolls back to the external set, not stale state.
        reply = PutResult(false, "被拒绝")
        texts[Features.MINE_PURIFY_HIDDEN] = "block:cast"
        opened[0].toggle(podcast)
        flush()
        assertEquals(setOf("block:cast"), opened[0].controller.hidden)
        opened[0].close()
        assertEquals("已隐藏 1 项", visual.summary)
    }

    @Test
    fun anEditMadeBeforeTheSavedOneReachesThisProcessKeepsBoth() {
        val opened = ArrayList<MineEditorSession>()
        visualRow(editorInApp(FakeEditorSource(null), opened)).performClick()
        opened[0].toggle("block:vip")
        flush() // Saved, but [texts], the config as this process has it, still holds the old set.
        opened[0].toggle(podcast)
        assertEquals(Write.Text(Features.MINE_PURIFY_HIDDEN, "block:vip\n$podcast"), sent.last())
    }

    @Test
    fun visualRowCountsWhatIsStoredUntilThePageTheModuleAppKeptArrives() {
        texts[Features.MINE_PURIFY_HIDDEN] = "block:answer\nblock:cast\nitem:bilibili://removed"
        val source = FakeEditorSource(null)
        val visual = visualRow(editorInApp(source, ArrayList()))
        assertEquals("已隐藏 3 项", visual.summary)

        source.storedAsks.single()(storedPage)
        assertEquals("已隐藏 1 项", visual.summary)
    }

    @Test
    fun visualRowSummaryCountsCreatorItemsOnceWithLiveSnapshot() {
        val creatorPage = storedPage.copy(
            groups = listOf(
                io.github.bilienhancer.core.MineSnapshotGroup(
                    "创作中心", style = 1, moduleType = 1, gwType = 0,
                    items = listOf(
                        io.github.bilienhancer.core.MineSnapshotItem(1L, "稿件管理", "bilibili://creator/archive"),
                        io.github.bilienhancer.core.MineSnapshotItem(2L, "数据中心", "bilibili://creator/data"),
                    ),
                ),
            ),
        )
        texts[Features.MINE_PURIFY_HIDDEN] = "block:creator\nitem:bilibili://creator/archive\nitem:bilibili://creator/data"
        val liveVisual = visualRow(editorInApp(FakeEditorSource(creatorPage), ArrayList()))
        assertEquals("已隐藏 2 项", liveVisual.summary)
    }
}
