package io.github.bilienhancer.hook

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import io.github.bilienhancer.core.MineSnapshot
import androidx.preference.SwitchPreferenceCompat
import com.bilibili.app.preferences.fragment.WatermarkSettingsPrefFragment
import io.github.bilienhancer.core.Appearance
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.SettingsPoints
import io.github.bilienhancer.core.Write
import io.github.bilienhancer.core.flags
import io.github.bilienhancer.core.inAppCategorySummary
import io.github.bilienhancer.core.section
import io.github.bilienhancer.core.sectionGroups
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
    private val writer = ConfigWriter(log, { write -> sent.add(write); reply }, Executor { it.run() }, Executor { mainQueue.add(it) })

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

        override fun toast(context: Context, text: String) {
            toasts.add(text)
        }
    }
    private val shown = ArrayList<String>()
    private val rejected = ArrayList<String>()

    private val moduleApp = object : ModuleApp(log) {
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
        prompts,
        newIntent = { RecordingIntent() },
    )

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
    fun withoutTheMarkerTheHostsPageIsLeftAlone() {
        val page = page(inApp = false)
        assertEquals(1, page.screen.preferenceCount)
        assertEquals(listOf<CharSequence?>("反馈", "关于哔哩哔哩", "Advanced"), rows(page.category).map { it.title })
        assertTrue(rows(page.category).all { it.key == null && it.isPersistent })
    }

    @Test
    fun aPageWithoutAnActivityIsLeftAlone() {
        inApp.point.scan(testLoader)
        val page = WatermarkSettingsPrefFragment()
        xposed.call(create, page, null, null)
        assertEquals(listOf<CharSequence?>("反馈", "关于哔哩哔哩", "Advanced"), rows(page.category).map { it.title })
    }

    @Test
    fun clickingACategoryRowOnTheIndexPageOpensThatCategory() {
        val page = page(inApp = true)
        val activity = page.activity as FakeActivity
        row(page, "category:STARTUP").performClick()
        assertEquals(1, activity.started.size)
        val started = activity.started.single() as RecordingIntent
        assertEquals(Contract.HOST_PACKAGE, started.targetPackage)
        assertEquals(SettingsPoints.HOST_ACTIVITY, started.targetClass)
        assertEquals(Category.STARTUP.name, started.extras[Contract.EXTRA_CATEGORY])
        assertEquals(Category.STARTUP.title, started.extras[SettingsPoints.EXTRA_TITLE])
        assertEquals(true, started.extras[Contract.EXTRA_IN_APP])
    }

    @Test
    fun anUnknownCategoryExtraFallsBackToTheIndexPage() {
        val page = page(inApp = true, category = "UNKNOWN")
        val expectedGroups = sectionGroups(Features.all)
        assertEquals(expectedGroups.map { it.title } + "外观", groups(page).map { it.title })
        assertTrue(groups(page).flatMap(::rows).none { it is SwitchPreferenceCompat })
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
    fun savingARestartSwitchToastsOnceToRestartAndSavingANormalOneDoesNot() {
        val restart = row(page(inApp = true, category = Category.STARTUP.name), Features.SPLASH_AD) as SwitchPreferenceCompat
        restart.performClick()
        flush()
        assertEquals(listOf("重启哔哩哔哩后生效"), toasts)

        toasts.clear()
        val normal = row(page(inApp = true, category = Category.HOME.name), Features.FEED_AD) as SwitchPreferenceCompat
        normal.performClick()
        flush()
        assertTrue(toasts.isEmpty())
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
    fun aChoiceRowShowsTheCurrentLabelAndSavesWhatIsPicked() {
        val page = page(inApp = true, category = Category.COMMENTS.name)
        val level = row(page, "reply_level_min")
        assertEquals("Lv3", level.summary)
        answers.add(4)
        level.performClick()
        assertEquals(listOf("最低等级|Lv1,Lv2,Lv3,Lv4,Lv5,Lv6|2"), shown)
        assertEquals("Lv5", level.summary)
        flush()
        assertEquals(listOf<Write>(Write.Number("reply_level_min", 5)), sent)
        assertTrue(toasts.isEmpty())
    }

    @Test
    fun aRefusedChoiceGoesBackToTheLabelBeforeAndTheNextDialogStartsFromIt() {
        val page = page(inApp = true, category = Category.COMMENTS.name)
        val level = row(page, "reply_level_min")
        reply = PutResult(false, "BiliEnhancer 没有回应")
        answers.add(0)
        level.performClick()
        flush()
        assertEquals("Lv3", level.summary)
        assertEquals(listOf("保存失败：BiliEnhancer 没有回应"), toasts)
        answers.add(2)
        level.performClick()
        assertTrue(shown.last().endsWith("|2"))
    }

    @Test
    fun aLinesRowShowsTheStoredTextAndSavesWhatIsTyped() {
        texts["reply_block_names"] = "甲\n乙"
        val page = page(inApp = true, category = Category.COMMENTS.name)
        val names = row(page, "reply_block_names")
        assertEquals("2 个", names.summary)
        answers.add(listOf("乙", "丙"))
        names.performClick()
        assertTrue(shown.single().endsWith("|甲,乙"))
        assertEquals(listOf("/(/"), rejected)
        assertEquals("2 个", names.summary)
        flush()
        assertEquals(listOf<Write>(Write.Text("reply_block_names", "乙\n丙")), sent)
    }

    @Test
    fun anEmptyLinesRowSaysItIsNotSetAndARefusedTextComesBack() {
        val page = page(inApp = true, category = Category.COMMENTS.name)
        val names = row(page, "reply_block_names")
        assertEquals("未设置", names.summary)
        reply = PutResult(false, "框架未连接")
        answers.add(listOf("丙"))
        names.performClick()
        assertEquals("1 个", names.summary)
        flush()
        assertEquals("未设置", names.summary)
        assertEquals(1, toasts.size)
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

        answers.add(booleanArrayOf(true, false, true, false, false, false, false))
        types.performClick()
        assertEquals(listOf("过滤的卡片类型|图文,游戏推广,直播,课堂,番剧,竖屏,大屏|false,false,true,false,true,false,false"), shown)
        assertEquals("已选 2 项：图文、直播", types.summary)
        flush()
        assertEquals(listOf<Write>(Write.Text("feed_filter_types", "picture,live")), sent)
        assertTrue(toasts.isEmpty())

        sent.clear()
        answers.add(booleanArrayOf(true, false, true, false, false, false, false))
        types.performClick()
        flush()
        assertTrue("unchanged selection sends no write", sent.isEmpty())

        reply = PutResult(false, "框架未连接")
        answers.add(booleanArrayOf(false, false, false, false, false, false, false))
        types.performClick()
        assertEquals("未选择", types.summary)
        flush()
        assertEquals("已选 2 项：图文、直播", types.summary)
        assertEquals(listOf("保存失败：框架未连接"), toasts)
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
    fun aRefusedAppStyleStaysOnThePageWithTheOldLabelAndSaysWhy() {
        val page = page(inApp = true)
        val activity = page.activity as FakeActivity
        val style = row(page, "settings_style")
        reply = PutResult(false, "框架未连接")
        answers.add(1)
        style.performClick()
        flush()
        assertEquals("哔哩哔哩风格", style.summary)
        assertEquals(listOf("保存失败：框架未连接"), toasts)
        assertEquals(0, moduleApp.opened)
        assertEquals(0, activity.finished)
    }

    @Test
    fun whenTheModuleAppCannotBeOpenedThePageStaysSoTheStyleCanBePickedBack() {
        val page = page(inApp = true)
        val activity = page.activity as FakeActivity
        moduleApp.openResult = false
        answers.add(1)
        row(page, "settings_style").performClick()
        flush()
        assertEquals(1, moduleApp.opened)
        assertEquals(0, activity.finished)
    }

    @Test
    fun moduleAppOpensTheRequestedEntryInTheSettingsActivity() {
        val app = ModuleApp(log, ::RecordingIntent)
        val activity = FakeActivity(inApp = false)
        assertTrue(app.openSettings(activity))
        val intent = activity.started.single() as RecordingIntent
        assertEquals(Contract.MODULE_PACKAGE, intent.targetPackage)
        assertEquals(Contract.SETTINGS_ACTIVITY, intent.targetClass)
        assertEquals(mapOf<String, Any>(Contract.EXTRA_ENTRY to "SETTINGS"), intent.extras)
        assertEquals(0, intent.addedFlags)
        app.openMineEditor(activity)
        val editor = activity.started.last() as RecordingIntent
        assertEquals(Contract.SETTINGS_ACTIVITY, editor.targetClass)
        assertEquals("MINE_EDITOR", editor.extras[Contract.EXTRA_ENTRY])
    }

    @Test
    fun anInaccessibleSettingsActivityReportsFailure() {
        val app = ModuleApp(log, ::RecordingIntent)
        val hidden = FakeActivity(inApp = false, failWith = SecurityException("hidden"))
        assertFalse(app.openSettings(hidden))
        assertEquals(listOf("settings entry: could not open ${Contract.SETTINGS_ACTIVITY}"), log.warns)
    }

    @Test
    fun theMineCategoryPageHasNoSwitchAndItsRowIsEnabledAndOpensTheEditor() {
        texts[Features.MINE_PURIFY_HIDDEN] = "block:vip\nitem:bilibili://podcast"
        val page = page(inApp = true, category = Category.MINE.name)
        assertTrue("the feature has no switch", groups(page).flatMap(::rows).none { it.key == "bilienhancer:${Features.MINE_PURIFY}" || it is SwitchPreferenceCompat })
        val visual = row(page, Features.MINE_PURIFY_HIDDEN)
        assertEquals("自定义「我的」页面", visual.title)
        assertEquals("已隐藏 2 项", visual.summary)
        assertTrue(visual.isEnabled)
        assertEquals(0, moduleApp.mineEditorOpened)
        visual.performClick()
        assertEquals(1, moduleApp.mineEditorOpened)
        assertEquals(0, moduleApp.opened)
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
        xposed, log, Features.all, config, { texts[it] }, writer, moduleApp, prompts,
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
    fun withNoPageInThisProcessTheSheetAsksTheModuleAppAndShowsTheStoredPageWhenItArrives() {
        val source = FakeEditorSource(null)
        val opened = ArrayList<MineEditorSession>()
        val visual = visualRow(editorInApp(source, opened))
        visual.performClick()
        val session = opened.single()
        var redraws = 0
        session.redraw = { redraws++ }
        assertEquals("the template shows while the module app answers", MineSnapshot.defaultTemplate(), session.controller.snapshot)
        assertFalse(session.live)
        assertFalse("no unsynced hint while waiting", session.unsynced)
        assertEquals(1, source.storedAsks.size)

        source.storedAsks.single()(storedPage)
        assertEquals(storedPage, session.controller.snapshot)
        assertTrue(session.live)
        assertFalse(session.unsynced)
        assertEquals(1, redraws)
    }

    @Test
    fun whenTheModuleAppHasNoStoredPageTheTemplateStaysAndTheHintShows() {
        val source = FakeEditorSource(null)
        val opened = ArrayList<MineEditorSession>()
        visualRow(editorInApp(source, opened)).performClick()
        val session = opened.single()
        var redraws = 0
        session.redraw = { redraws++ }
        source.storedAsks.single()(null)
        assertEquals(MineSnapshot.defaultTemplate(), session.controller.snapshot)
        assertFalse(session.live)
        assertTrue(session.unsynced)
        assertEquals(1, redraws)
    }

    @Test
    fun aStoredPageArrivingAfterTheSheetClosedIsKeptForTheNextOneWhichDoesNotAskAgain() {
        val source = FakeEditorSource(null)
        val opened = ArrayList<MineEditorSession>()
        val visual = visualRow(editorInApp(source, opened))
        visual.performClick()
        opened[0].close()
        source.storedAsks.single()(storedPage)
        visual.performClick()
        assertEquals(storedPage, opened[1].controller.snapshot)
        assertEquals(1, source.storedAsks.size)
    }

    @Test
    fun anEditInTheHostEditorSavesAtOnceAndWritesOnlyTheHiddenSet() {
        val opened = ArrayList<MineEditorSession>()
        val visual = visualRow(editorInApp(FakeEditorSource(null), opened))
        visual.performClick()
        var redraws = 0
        opened.single().redraw = { redraws++ }
        opened.single().toggle("item:bilibili://podcast")
        assertEquals(listOf<Write>(Write.Text(Features.MINE_PURIFY_HIDDEN, "item:bilibili://podcast")), sent.toList())
        mainQueue.toList().forEach { it.run() }
        assertEquals(0, redraws)
        assertTrue(toasts.isEmpty())
        opened.single().close()
        assertEquals("已隐藏 1 项", visual.summary)
    }

    @Test
    fun aRefusedEditorSaveRollsTheEditBackRedrawsAndToasts() {
        reply = PutResult(false, "被拒绝")
        val opened = ArrayList<MineEditorSession>()
        val visual = visualRow(editorInApp(FakeEditorSource(null), opened))
        visual.performClick()
        val session = opened.single()
        var redraws = 0
        session.redraw = { redraws++ }
        session.toggle("item:bilibili://podcast")
        assertEquals(setOf("item:bilibili://podcast"), session.controller.hidden)
        mainQueue.toList().forEach { it.run() }
        assertTrue(session.controller.hidden.isEmpty())
        assertEquals(1, redraws)
        assertTrue(toasts.any { it.startsWith("保存失败") })
        session.close()
        assertEquals("未隐藏任何模块", visual.summary)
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
    fun theEditorStateIsOneControllerPerRowAndTheNextSheetOpensOnTheNewestCapturedPage() {
        var shot: MineSnapshot? = null
        val source = object : MineEditorSource {
            override fun snapshot() = shot

            override fun stored(onReady: (MineSnapshot?) -> Unit) = onReady(null)

            override fun icon(key: String, onReady: (android.graphics.Bitmap?) -> Unit) = onReady(null)
        }
        val opened = ArrayList<MineEditorSession>()
        val visual = visualRow(editorInApp(source, opened))
        visual.performClick()
        assertFalse(opened[0].live)
        opened[0].close()
        shot = MineSnapshot.defaultTemplate().copy(capturedAt = 9L, hasVipBanner = false)
        visual.performClick()
        assertSame(opened[0].controller, opened[1].controller)
        assertTrue(opened[1].live)
        assertEquals(shot, opened[1].controller.snapshot)
    }

    @Test
    fun aSecondTapWhileTheSheetIsOpenDoesNothingAndATapAfterItClosesOpensANewOne() {
        val opened = ArrayList<MineEditorSession>()
        val visual = visualRow(editorInApp(FakeEditorSource(null), opened))
        visual.performClick()
        visual.performClick()
        assertEquals(1, opened.size)
        opened.single().close()
        visual.performClick()
        assertEquals(2, opened.size)
    }

    @Test
    fun openingSettingsMarksTheCarrierWithoutSelectingACategory() {
        val activity = FakeActivity(inApp = false)
        assertTrue(inApp.open(activity))
        assertEquals(1, activity.started.size)
        val started = activity.started.single() as RecordingIntent
        assertEquals(Contract.HOST_PACKAGE, started.targetPackage)
        assertEquals(SettingsPoints.HOST_ACTIVITY, started.targetClass)
        assertEquals(SettingsPoints.CARRIER_FRAGMENT, started.extras[SettingsPoints.EXTRA_FRAGMENT])
        assertEquals(true, started.extras[Contract.EXTRA_IN_APP])
        assertFalse(started.extras.containsKey(Contract.EXTRA_CATEGORY))
        assertNull(log.warns.firstOrNull())
    }
}
