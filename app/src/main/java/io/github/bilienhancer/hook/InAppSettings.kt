package io.github.bilienhancer.hook

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import io.github.bilienhancer.core.Appearance
import io.github.bilienhancer.core.CDN_NODES
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.CdnReport
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Feature
import io.github.bilienhancer.core.IntSetting
import io.github.bilienhancer.core.LinesSetting
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.MineEditorChange
import io.github.bilienhancer.core.MineEditorController
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.MineTargets
import io.github.bilienhancer.core.ModesSetting
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.Region
import io.github.bilienhancer.core.Row
import io.github.bilienhancer.core.Section
import io.github.bilienhancer.core.SettingsPoints
import io.github.bilienhancer.core.SettingsStyle
import io.github.bilienhancer.core.TextSetting
import io.github.bilienhancer.core.VisualSetting
import io.github.bilienhancer.core.Write
import io.github.bilienhancer.core.categoryByName
import io.github.bilienhancer.core.cdnTargetTitle
import io.github.bilienhancer.core.cdnTargets
import io.github.bilienhancer.core.choiceSummary
import io.github.bilienhancer.core.inAppCategorySummary
import io.github.bilienhancer.core.linesSummary
import io.github.bilienhancer.core.minePurifySetting
import io.github.bilienhancer.core.minePurifySummary
import io.github.bilienhancer.core.modesSummary
import io.github.bilienhancer.core.multiChoiceSummary
import io.github.bilienhancer.core.presetIndex
import io.github.bilienhancer.core.presetLabels
import io.github.bilienhancer.core.section
import io.github.bilienhancer.core.sectionGroups
import io.github.bilienhancer.core.serversIn
import io.github.bilienhancer.core.textSummary
import io.github.bilienhancer.net.CdnTest
import io.github.bilienhancer.net.ServerCheck
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Executable
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * BiliEnhancer's settings inside Bilibili. [open] starts Bilibili's own settings activity on a small page of
 * its (the carrier), and the [point] swaps that page's rows for either BiliEnhancer's category index or a single
 * category's sub-page when [Contract.EXTRA_CATEGORY] is set. The host cannot write the config, so a change goes to
 * the module app through [writer], and a refused write is taken back on the page. The Mine page editor opens inside
 * the host through [openEditor] when [mineEditor] is given, and in the module app otherwise. The index page ends with the
 * [Appearance] settings, and choosing [SettingsStyle.APP] there moves to the module app's settings.
 */
class InAppSettings(
    private val xposed: XposedInterface,
    private val log: Logger,
    private val features: List<Feature>,
    private val config: Config,
    private val text: (String) -> String?,
    private val writer: ConfigWriter,
    private val moduleApp: ModuleApp,
    private val restart: () -> Unit,
    private val prompts: Prompts = AlertPrompts,
    private val newIntent: () -> Intent = ::Intent,
    private val mineEditor: MineEditorSource? = null,
    private val openEditor: (Activity, MineEditorSession) -> Unit = MineEditorDialog::show,
    private val openSponsorAccount: ((Activity) -> Unit)? = null,
    private val checkServers: (Map<Region, String>, (String) -> Unit) -> Unit = ::checkInBackground,
    private val testCdn: (stopped: () -> Boolean, show: (CdnReport) -> Unit) -> Unit = ::testCdnInBackground,
) {
    val point: HookPoint = CarrierPoint()
    private val restartKeys = features.filter { it.needsRestart }.flatMapTo(HashSet()) { feature -> feature.allSettings.map { it.key } + feature.key }
    private val indexPages = ArrayList<WeakReference<IndexPage>>()

    /** Starts the host's settings activity on BiliEnhancer's index or a [category] sub-page. False when the host refuses. */
    fun open(context: Context, category: Category? = null): Boolean =
        try {
            val intent = newIntent().also { it.setClassName(Contract.HOST_PACKAGE, SettingsPoints.HOST_ACTIVITY) }
            for ((name, value) in SettingsPoints.inAppExtras(category?.title ?: TITLE, category)) {
                when (value) {
                    is String -> intent.putExtra(name, value)
                    is Boolean -> intent.putExtra(name, value)
                }
            }
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            log.warn("settings entry: could not open ${SettingsPoints.HOST_ACTIVITY}", t)
            false
        }

    private fun registerIndexPage(page: IndexPage) {
        synchronized(indexPages) {
            indexPages.removeAll { it.get() == null }
            indexPages.add(WeakReference(page))
        }
    }

    private fun notifyFlagChanged(feature: Feature, on: Boolean) = eachIndexPage { it.onFlagChanged(feature, on) }

    private fun eachIndexPage(tell: (IndexPage) -> Unit) {
        val live = synchronized(indexPages) {
            indexPages.removeAll { it.get() == null }
            indexPages.mapNotNull { it.get() }
        }
        live.forEach { page -> guarded(Unit) { tell(page) } }
    }

    private fun render(w: HostWidgets, screen: Any, groups: List<Pair<Any, List<Any>>>) {
        w.clear(screen)
        for ((group, rows) in groups) {
            w.add(screen, group)
            rows.forEach { w.add(group, it) }
        }
    }

    private inner class CarrierPoint : HookPoint(SettingsPoints.CARRIER_CREATE.id, xposed, log) {
        @Volatile private var widgets: HostWidgets? = null

        override fun find(classLoader: ClassLoader): Executable = classLoader.resolve(SettingsPoints.CARRIER_CREATE)

        override fun bind(target: Executable, classLoader: ClassLoader) {
            widgets = HostWidgets(classLoader, HostPreferences(classLoader))
        }

        /** The host builds the page. Ours replaces its rows only when [Contract.EXTRA_IN_APP] is on the activity's intent. */
        override fun intercept(chain: XposedInterface.Chain): Any? {
            val result = chain.proceed()
            val fragment = chain.thisObject ?: return result
            try {
                val activity = fragment.javaClass.getMethod("getActivity").invoke(fragment) as? Activity
                if (activity?.intent?.getBooleanExtra(Contract.EXTRA_IN_APP, false) == true) {
                    val screen = fragment.javaClass.getMethod("getPreferenceScreen").invoke(fragment)
                    if (screen != null) {
                        val w = checkNotNull(widgets)
                        val category = categoryByName(activity.intent.getStringExtra(Contract.EXTRA_CATEGORY))
                        val target = category?.let { section(features, it) }
                        if (target != null) {
                            CategoryPage(w, activity, screen, target).fill()
                        } else {
                            IndexPage(w, activity, screen).fill()
                        }
                    }
                }
            } catch (t: Throwable) {
                warnOnce("could not build the page", t)
            }
            return result
        }
    }

    /** Category index page: one row per non-empty category with live enabled counts, then the [Appearance] rows. */
    private inner class IndexPage(w: HostWidgets, activity: Activity, screen: Any) : Page(w, activity, screen) {
        private val flags: MutableMap<String, Boolean> = features.associateTo(HashMap()) { it.key to config.isEnabled(it.key) }
        private val categoryRows = HashMap<Category, Pair<Section, Any>>()

        fun fill() {
            val groups = sectionGroups(features).map { sectionGroup ->
                val categoryNodes = sectionGroup.sections.map { section ->
                    val enabledCount = section.switchable.count { flags[it.key] == true }
                    val row = w.plain(
                        screen,
                        key("category:${section.category.name}"),
                        section.title,
                        inAppCategorySummary(section.category, enabledCount, section.switchable.size),
                    )
                    guarded(Unit) { w.icon(row, categoryBadge(activity, section.category)) }
                    w.onClick(row) { guarded(Unit) { open(activity, section.category) } }
                    categoryRows[section.category] = section to row
                    row
                }
                w.category(screen, key("group:${sectionGroup.group.name}"), sectionGroup.title) to categoryNodes
            } + listOf(w.category(screen, key("group:appearance"), APPEARANCE_TITLE) to listOf(styleRow()))
            val status = w.plain(screen, key("status"), "运行状态", null)
            guarded(Unit) { w.icon(status, statusBadge(activity)) }
            w.onClick(status) { guarded(Unit) { moduleApp.openStatus(activity) } }
            val restartRow = w.plain(screen, key("restart"), "重启哔哩哔哩", null)
            guarded(Unit) { w.icon(restartRow, restartBadge(activity)) }
            w.onClick(restartRow) { guarded(Unit) { writer.afterWrites(failed = { restartFailed() }, restart) } }
            val home = w.plain(screen, key("home"), "BiliEnhancer 主页", "检查更新、配置备份、隐藏桌面图标")
            guarded(Unit) { w.icon(home, homeBadge(activity)) }
            w.onClick(home) { guarded(Unit) { moduleApp.openHome(activity) } }
            render(w, screen, listOf(w.category(screen, key("group:status"), null) to listOf(status, restartRow, home)) + groups)
            registerIndexPage(this)
        }

        private fun restartFailed() = guarded(Unit) { prompts.toast(activity, RESTART_FAILED) }

        fun close() = activity.finish()

        fun onFlagChanged(feature: Feature, on: Boolean) {
            if (activity.isDestroyed) return
            flags[feature.key] = on
            val (section, row) = categoryRows[feature.category] ?: return
            val enabledCount = section.switchable.count { flags[it.key] == true }
            w.summary(row, inAppCategorySummary(section.category, enabledCount, section.switchable.size))
        }

        private fun styleRow(): Any =
            appearanceRow(Appearance.SETTINGS_STYLE, settingsStyleBadge(activity)) { value ->
                if (SettingsStyle.of(value) == SettingsStyle.APP && moduleApp.openSettings(activity)) activity.finish()
            }

        private fun appearanceRow(setting: IntSetting, badge: Drawable, saved: (Int) -> Unit = {}): Any {
            val node = w.plain(screen, key(setting.key), setting.title, setting.label(setting.value))
            guarded(Unit) { w.icon(node, badge) }
            pickOnClick(node, setting, saved)
            return node
        }
    }

    /** One category's sub-page. It shows what it last saved, so a row follows a change before the config does. */
    private inner class CategoryPage(
        w: HostWidgets,
        activity: Activity,
        screen: Any,
        private val section: Section,
    ) : Page(w, activity, screen) {
        private val texts = HashMap<String, String>()

        /** Saves a [TextSetting] as its row does, by key. */
        private val stores = HashMap<String, (String) -> Unit>()
        private val settingRows = HashMap<String, MutableList<Any>>()
        private val afterAdd = ArrayList<() -> Unit>()
        private val choices = ArrayList<() -> Unit>()
        private var liveEditor: MineEditorSession? = null
        private val editors = HashMap<String, MineEditorController>()

        fun fill() {
            render(w, screen, section.cards.map { (topic, rows) ->
                w.category(screen, key("topic:${topic?.name ?: section.category.name}"), topic?.title) to rows.map(::row)
            })
            afterAdd.forEach { it() }
        }

        override fun summaryOf(setting: IntSetting, value: Int) = choiceSummary(setting, value) { texts[it.key] }

        override fun changed() = choices.forEach { it() }

        private fun row(row: Row): Any =
            when (row) {
                is Row.Toggle -> toggle(row.feature)
                is Row.Choice -> choice(row)
                is Row.Lines -> lines(row)
                is Row.Text -> textRow(row)
                is Row.ServerCheck -> serverCheck(row)
                is Row.CdnTest -> cdnTest(row)
                is Row.MultiChoice -> multiChoice(row)
                is Row.Modes -> modes(row)
                is Row.Bool -> boolSetting(row)
                is Row.Visual -> visual(row)
                is Row.Account -> accountSetting(row)
            }

        private fun toggle(feature: Feature): Any {
            val node = w.switch(screen, key(feature.key), switchTitle(feature), feature.summary)
            w.onChange(node) { value -> guarded(false) { toggled(feature, node, value) } }
            afterAdd += { w.checked(node, config.isEnabled(feature.key)) }
            return node
        }

        private fun toggled(feature: Feature, node: Any, value: Any?): Boolean {
            val on = value as? Boolean ?: return false
            val follow = { shown: Boolean ->
                settingRows[feature.key]?.forEach { w.enabled(it, shown) }
                notifyFlagChanged(feature, shown)
            }
            follow(on)
            submit(Write.Flag(feature.key, on), !on, on) { saved ->
                w.checked(node, saved)
                follow(saved)
            }
            return true
        }

        private fun choice(row: Row.Choice): Any {
            val setting = row.setting
            val node = settingRow(row.feature, setting.key, setting.title, null)
            pickOnClick(node, setting)
            val show = { w.summary(node, summaryOf(setting, numbers.getValue(setting.key))) }
            show()
            choices += show
            return node
        }

        private fun lines(row: Row.Lines): Any {
            val setting = row.setting
            texts[setting.key] = text(setting.key).orEmpty()
            val node = settingRow(row.feature, setting.key, setting.title, linesSummary(setting, texts[setting.key]))
            w.onClick(node) {
                guarded(Unit) {
                    prompts.editList(activity, setting.title, setting.hint, LinesSetting.parse(texts.getValue(setting.key)), setting::rejects) { entries ->
                        val text = LinesSetting.text(entries)
                        save(Write.Text(setting.key, text), text, node, texts) { linesSummary(setting, it) }
                    }
                }
            }
            return node
        }

        private fun textRow(row: Row.Text): Any {
            val setting: TextSetting = row.setting
            texts[setting.key] = text(setting.key).orEmpty()
            val node = settingRow(row.feature, setting.key, setting.title, textSummary(setting, texts[setting.key]))
            val store = { value: String -> save(Write.Text(setting.key, value), value, node, texts) { textSummary(setting, it) } }
            stores[setting.key] = store
            val edit = { prompts.editText(activity, setting, texts.getValue(setting.key), store) }
            w.onClick(node) {
                guarded(Unit) {
                    if (setting.presets.isEmpty()) return@guarded edit()
                    prompts.pick(activity, setting.title, presetLabels(setting), presetIndex(setting, texts[setting.key])) { index ->
                        setting.presets.getOrNull(index)?.let { store(it.key) } ?: edit()
                    }
                }
            }
            return node
        }

        /** Tests the addresses this page shows, which the config may not have yet. */
        private fun serverCheck(row: Row.ServerCheck): Any {
            val node = settingRow(row.feature, row.item.key, row.item.title, null)
            w.onClick(node) {
                guarded(Unit) {
                    val show = prompts.report(activity, row.item.title, "正在测试…")
                    checkServers(serversIn { texts[it.key] }) { result -> guarded(Unit) { show(result) } }
                }
            }
            return node
        }

        /** Tapping a node asks which regions to use it for. The results stay until one is picked, so a pick can be taken back. */
        private fun cdnTest(row: Row.CdnTest): Any {
            val node = settingRow(row.feature, row.item.key, row.item.title, row.item.summary)
            w.onClick(node) {
                guarded(Unit) {
                    val closed = AtomicBoolean()
                    lateinit var list: SpeedList
                    list = prompts.speeds(activity, row.item.title, onClose = { closed.set(true) }) { cdn ->
                        guarded(Unit) {
                            val targets = cdnTargets()
                            prompts.pick(activity, cdnTargetTitle(cdn), targets.map { it.first }, -1) { index ->
                                for (region in targets[index].second) stores.getValue(region.cdn.key)(cdn.key)
                                list.close()
                            }
                        }
                    }
                    testCdn({ closed.get() || activity.isDestroyed }) { report -> guarded(Unit) { list.show(report) } }
                }
            }
            return node
        }

        private fun multiChoice(row: Row.MultiChoice): Any {
            val setting = row.setting
            texts[setting.key] = text(setting.key).orEmpty()
            val node = settingRow(row.feature, setting.key, setting.title, multiChoiceSummary(setting, texts[setting.key]))
            w.onClick(node) {
                guarded(Unit) {
                    val selected = setting.parse(texts.getValue(setting.key))
                    val labels = setting.options.map { it.label }
                    val checked = BooleanArray(setting.options.size) { setting.options[it].key in selected }
                    prompts.pickMulti(activity, setting.title, labels, checked) { next ->
                        val picked = setting.options.indices.filter { next[it] }.mapTo(LinkedHashSet()) { setting.options[it].key }
                        val encoded = setting.encode(picked)
                        save(Write.Text(setting.key, encoded), encoded, node, texts) { multiChoiceSummary(setting, it) }
                    }
                }
            }
            return node
        }

        /** Tapping lists the items with their modes, and picking one lists the modes with the item's checked. */
        private fun modes(row: Row.Modes): Any {
            val setting = row.setting
            texts[setting.key] = text(setting.key).orEmpty()
            val node = settingRow(row.feature, setting.key, setting.title, modesSummary(setting, texts[setting.key]))
            w.onClick(node) {
                guarded(Unit) {
                    val chosen = setting.parse(texts.getValue(setting.key))
                    val labels = setting.items.map { item -> "${item.label}：${setting.modes.first { it.key == chosen[item.key] }.label}" }
                    prompts.pick(activity, setting.title, labels, -1) { itemIndex ->
                        val item = setting.items[itemIndex]
                        val current = setting.parse(texts.getValue(setting.key))
                        prompts.pick(activity, item.label, setting.modes.map { it.label }, setting.modes.indexOfFirst { it.key == current[item.key] }) { modeIndex ->
                            val encoded = setting.encode(setting.parse(texts.getValue(setting.key)) + (item.key to setting.modes[modeIndex].key))
                            save(Write.Text(setting.key, encoded), encoded, node, texts) { modesSummary(setting, it) }
                        }
                    }
                }
            }
            return node
        }

        private fun boolSetting(row: Row.Bool): Any {
            val setting = row.setting
            val node = w.switch(screen, key(setting.key), setting.title, setting.summary)
            w.enabled(node, config.isEnabled(row.feature.key))
            settingRows.getOrPut(row.feature.key, ::ArrayList).add(node)
            w.onChange(node) { value ->
                guarded(false) {
                    val on = value as? Boolean ?: return@guarded false
                    submit(Write.Flag(setting.key, on), !on, on) { saved -> w.checked(node, saved) }
                    true
                }
            }
            afterAdd += { w.checked(node, setting.value) }
            return node
        }

        private fun accountSetting(row: Row.Account): Any {
            val setting = row.setting
            val node = settingRow(row.feature, setting.key, setting.title, setting.summary)
            w.onClick(node) {
                guarded(Unit) {
                    openSponsorAccount?.invoke(activity) ?: prompts.toast(activity, "请在哔哩哔哩内使用此功能")
                }
            }
            return node
        }

        /** A [VisualSetting] opens its editor, in the host when it can. */
        private fun visual(row: Row.Visual): Any {
            val setting = row.setting
            texts[setting.key] = text(setting.key).orEmpty()
            val controller = mineEditor?.let { source ->
                MineEditorController(
                    source.snapshot() ?: MineSnapshot.defaultTemplate(),
                    MineTargets.parse(texts.getValue(setting.key)),
                    readCurrent = { MineTargets.parse(text(setting.key)) },
                ).also { editors[row.feature.key] = it }
            }
            val live = mineEditor?.snapshot()
            val node = w.plain(screen, key(setting.key), setting.title, visualSummary(setting, texts.getValue(setting.key), live))
            w.onClick(node) { guarded(Unit) { editVisual(row, node) } }
            // Before 「我的」 was opened in this run, only the module app knows the page.
            if (controller != null && live == null) mineEditor?.stored { page ->
                if (page != null && mineEditor.snapshot() == null) guarded(Unit) {
                    controller.useSnapshot(page)
                    w.summary(node, visualSummary(setting, MineTargets.encode(controller.saved), page))
                }
            }
            return node
        }

        private fun visualSummary(setting: VisualSetting, raw: String, snapshot: MineSnapshot?): String =
            if (setting === minePurifySetting) minePurifySummary(raw, snapshot) else setting.summary(raw)

        /**
         * The row's controller keeps the edit state, so a sheet only attaches to it: it opens on what the controller holds now,
         * and a result that lands while no sheet is open still updates the controller.
         */
        private fun editVisual(row: Row.Visual, node: Any) {
            val source = mineEditor
            val controller = editors[row.feature.key]
            if (source == null || controller == null) {
                moduleApp.openMineEditor(activity)
                return
            }
            if (liveEditor != null) return
            val updateSummary = {
                val shown = MineTargets.encode(controller.saved)
                texts[row.setting.key] = shown
                guarded(Unit) { w.summary(node, visualSummary(row.setting, shown, controller.snapshot)) }
            }
            val liveSnapshot = source.snapshot()
            if (liveSnapshot != null) controller.useSnapshot(liveSnapshot)
            if (controller.refresh() || liveSnapshot != null) updateSummary()
            lateinit var session: MineEditorSession
            session = MineEditorSession(
                controller, source,
                save = { change -> saveEdit(row, controller, node, change) },
                closed = {
                    if (liveEditor === session) liveEditor = null
                    updateSummary()
                },
                onSnapshot = updateSummary,
            )
            liveEditor = session
            session.loadStored()
            try {
                openEditor(activity, session)
            } catch (t: Throwable) {
                liveEditor = null
                throw t
            }
        }

        /**
         * An edit already shows in the editor. The row and [texts] follow only what the config is known to hold, so a
         * result that lands after the editor closed still leaves them right. A refused write takes the edit back in the
         * controller, draws the sheet that is open now if there is one, and says why.
         */
        private fun saveEdit(row: Row.Visual, controller: MineEditorController, node: Any, change: MineEditorChange) {
            for (write in change.writes) {
                writer.send(write) { result ->
                    when {
                        result.saved -> {
                            controller.textSaved(change)
                            guarded(Unit) {
                                val shown = MineTargets.encode(controller.saved)
                                texts[row.setting.key] = shown
                                w.summary(node, visualSummary(row.setting, shown, controller.snapshot))
                            }
                        }
                        else -> if (controller.textRefused(change)) guarded(Unit) { liveEditor?.let { it.redraw() } }
                    }
                    if (!result.saved) failed(result)
                }
            }
        }

        private fun settingRow(feature: Feature, name: String, title: String, summary: String?): Any {
            val node = w.plain(screen, key(name), title, summary)
            w.enabled(node, config.isEnabled(feature.key))
            settingRows.getOrPut(feature.key, ::ArrayList).add(node)
            return node
        }
    }

    /** What both pages share: the widgets they draw with, and saving a change the module app may refuse. */
    private abstract inner class Page(protected val w: HostWidgets, protected val activity: Activity, protected val screen: Any) {
        protected val numbers = HashMap<String, Int>()
        private val unsettled = HashMap<String, Unsettled>()
        private var offering = false

        protected open fun summaryOf(setting: IntSetting, value: Int): String = setting.label(value)

        /** A row shows another value than before, so one that depends on it may have to follow. */
        protected open fun changed() = Unit

        /** Makes [node], the row of [setting], offer its labels when clicked and save the pick. [saved] runs once the module app has kept it. */
        protected fun pickOnClick(node: Any, setting: IntSetting, saved: (Int) -> Unit = {}) {
            numbers[setting.key] = setting.value
            w.onClick(node) {
                guarded(Unit) {
                    val labels = setting.values.map(setting.label)
                    prompts.pick(activity, setting.title, labels, setting.values.indexOf(numbers.getValue(setting.key))) { index ->
                        val value = setting.values[index]
                        save(Write.Number(setting.key, value), value, node, numbers, onSaved = { saved(value) }) { summaryOf(setting, it) }
                    }
                }
            }
        }

        /** Shows [value] on [node] right away, then has [submit] save it. */
        protected fun <T : Any> save(
            write: Write,
            value: T,
            node: Any,
            shown: MutableMap<String, T>,
            onSaved: () -> Unit = {},
            summary: (T) -> String,
        ) {
            val before = shown.getValue(write.key)
            if (value == before) return
            val show = { now: T ->
                shown[write.key] = now
                w.summary(node, summary(now))
                changed()
            }
            show(value)
            submit(write, before, value, onSaved = { if (shown[write.key] == value) onSaved() }, takeBack = show)
        }

        /**
         * Sends [write] for a row that already shows its [value] and showed [before] until then. Answers come in the order
         * the writes were sent, so only the last one under way for a key settles its row: [takeBack] then gets the value
         * saved last, unless the row shows it already.
         */
        protected fun <T : Any> submit(write: Write, before: T, value: T, onSaved: () -> Unit = {}, takeBack: (T) -> Unit) {
            val state = unsettled.getOrPut(write.key) { Unsettled(before) }
            state.writes++
            writer.send(write) { result ->
                state.writes--
                if (result.saved) {
                    state.saved = value
                    guarded(Unit) { onSaved() }
                    if (write.key in restartKeys) guarded(Unit) { prompts.toast(activity, RESTART_TOAST) }
                }
                if (state.writes > 0) return@send
                unsettled.remove(write.key)
                if (state.saved == value) return@send
                @Suppress("UNCHECKED_CAST")
                takeBack(state.saved as T)
                failed(result)
            }
        }

        protected fun failed(result: PutResult) {
            writer.cancelAwaited()
            guarded(Unit) {
                if (result.unreachable && !activity.isFinishing && !activity.isDestroyed) {
                    offerModuleApp()
                } else {
                    prompts.toast(activity, "$SAVE_FAILED：${result.reason ?: "未知原因"}")
                }
            }
        }

        /** Every write fails the same way then, so one that fails while the offer is open adds nothing. */
        private fun offerModuleApp() {
            if (offering) return
            prompts.offer(
                activity, SAVE_FAILED, UNREACHABLE_TEXT, OPEN_MODULE_APP,
                onAction = { guarded(Unit) { if (moduleApp.openSettings(activity)) closePages() } },
                onClose = { offering = false },
            )
            offering = true
        }

        /** Neither this page nor the index below it would follow what is changed in the module app. */
        private fun closePages() {
            activity.finish()
            eachIndexPage { it.close() }
        }
    }

    /** The [writes] of one key that are still to be answered, and the value known to be [saved] under it. */
    private class Unsettled(var saved: Any, var writes: Int = 0)

    /** The host calls listeners on its main thread, where a throw would take the app down. */
    private fun <T> guarded(onError: T, block: () -> T): T =
        try {
            block()
        } catch (t: Throwable) {
            log.warn("settings page: a row failed", t)
            onError
        }

    private fun key(name: String) = "$KEY_PREFIX$name"

    private fun switchTitle(feature: Feature): String =
        if (feature.needsRestart) feature.title + RESTART_SUFFIX else feature.title

    private companion object {
        const val TITLE = "BiliEnhancer"
        const val KEY_PREFIX = "bilienhancer:"
        const val RESTART_SUFFIX = "（重启生效）"
        const val RESTART_TOAST = "重启哔哩哔哩后生效"
        const val APPEARANCE_TITLE = "模块界面"
        const val SAVE_FAILED = "保存失败"
        const val OPEN_MODULE_APP = "打开模块设置"
        const val UNREACHABLE_TEXT = "哔哩哔哩连不上 BiliEnhancer，设置没有保存。可能是系统阻止了连接。\n\n" +
            "可以直接在 BiliEnhancer 中修改。要继续在这里修改，请在系统设置中允许 BiliEnhancer 自启动和关联启动，再重试。"
    }
}

private fun checkInBackground(servers: Map<Region, String>, done: (String) -> Unit) {
    thread(isDaemon = true, name = "BiliEnhancer-check") {
        val result = ServerCheck.run(servers)
        Handler(Looper.getMainLooper()).post { done(result) }
    }
}

private fun testCdnInBackground(stopped: () -> Boolean, show: (CdnReport) -> Unit) {
    val main = Handler(Looper.getMainLooper())
    thread(isDaemon = true, name = "BiliEnhancer-cdn") {
        CdnTest().run(CDN_NODES, stopped) { report -> main.post { show(report) } }
    }
}
