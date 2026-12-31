package io.github.bilienhancer.app

import android.os.Build
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateBounds
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bilienhancer.R
import io.github.bilienhancer.core.AccountSetting
import io.github.bilienhancer.core.AppEntry
import io.github.bilienhancer.core.Appearance
import io.github.bilienhancer.core.BoolSetting
import io.github.bilienhancer.core.CDN_NODES
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.CdnReport
import io.github.bilienhancer.core.CdnTestItem
import io.github.bilienhancer.core.ChoiceOption
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.EntriesView
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import io.github.bilienhancer.core.Feature
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.FlagSource
import io.github.bilienhancer.core.IntSetting
import io.github.bilienhancer.core.LinesSetting
import io.github.bilienhancer.core.ModesSetting
import io.github.bilienhancer.core.MultiChoiceSetting
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.Region
import io.github.bilienhancer.core.Row as SettingRow
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.VisualSetting
import io.github.bilienhancer.core.Section
import io.github.bilienhancer.core.ServerCheckItem
import io.github.bilienhancer.core.Spacing
import io.github.bilienhancer.core.TextSetting
import io.github.bilienhancer.core.cdnTargetTitle
import io.github.bilienhancer.core.cdnTargets
import io.github.bilienhancer.core.choiceNote
import io.github.bilienhancer.core.minePurifySetting
import io.github.bilienhancer.core.minePurifySummary
import io.github.bilienhancer.core.modesSummary
import io.github.bilienhancer.core.multiChoiceSummary
import io.github.bilienhancer.core.presetIndex
import io.github.bilienhancer.core.presetLabels
import io.github.bilienhancer.core.restartStamps
import io.github.bilienhancer.core.Write
import io.github.bilienhancer.core.section
import io.github.bilienhancer.core.sectionGroups
import io.github.bilienhancer.core.serversIn
import io.github.bilienhancer.core.textSummary
import io.github.bilienhancer.net.CdnTest
import io.github.bilienhancer.net.ServerCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.TextStyles
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.defaultTextStyles
import top.yukonga.miuix.kmp.utils.overScrollVertical

sealed interface Link {
    fun isOn(feature: Feature): Boolean

    fun value(setting: IntSetting): Int

    /** The text as typed, which [LinesSetting.parse] turns into entries. */
    fun text(setting: LinesSetting): String

    /** The stored line of a [TextSetting]. */
    fun text(setting: TextSetting): String

    /** The raw string a [MultiChoiceSetting] stores. */
    fun text(setting: MultiChoiceSetting): String

    /** The raw string a [ModesSetting] stores. */
    fun text(setting: ModesSetting): String

    /** The raw string a [VisualSetting] stores, which its own editor reads. */
    fun text(setting: VisualSetting): String

    /** The stored flag of a [BoolSetting]. */
    fun bool(setting: BoolSetting): Boolean

    /** The stored private user ID of an [AccountSetting]. */
    fun text(setting: AccountSetting): String

    data object Disconnected : Link {
        override fun isOn(feature: Feature) = feature.alwaysOn || feature.defaultOn

        override fun value(setting: IntSetting) = setting.default

        override fun text(setting: LinesSetting) = ""

        override fun text(setting: TextSetting) = ""

        override fun text(setting: MultiChoiceSetting) = ""

        override fun text(setting: ModesSetting) = ""

        override fun text(setting: VisualSetting) = ""

        override fun bool(setting: BoolSetting) = setting.default

        override fun text(setting: AccountSetting) = ""
    }

    data class Connected(
        val info: FrameworkInfo,
        val on: Map<String, Boolean>,
        val simulatedRename: Set<String> = emptySet(),
        val values: Map<String, Int> = emptyMap(),
        val texts: Map<String, String> = emptyMap(),
        val bools: Map<String, Boolean> = emptyMap(),
        /** Names the last save of the settings, null when an older module app made it. */
        val revision: String? = null,
    ) : Link {
        override fun isOn(feature: Feature) = feature.alwaysOn || (on[feature.key] ?: feature.defaultOn)

        override fun value(setting: IntSetting) = values[setting.key] ?: setting.default

        override fun text(setting: LinesSetting) = texts[setting.key].orEmpty()

        override fun text(setting: TextSetting) = texts[setting.key].orEmpty()

        override fun text(setting: MultiChoiceSetting) = texts[setting.key].orEmpty()

        override fun text(setting: ModesSetting) = texts[setting.key].orEmpty()

        override fun text(setting: VisualSetting) = texts[setting.key].orEmpty()

        override fun bool(setting: BoolSetting) = bools[setting.key] ?: setting.default

        override fun text(setting: AccountSetting) = texts[setting.key].orEmpty()

        /** What the page shows once [write] is stored. */
        fun with(write: Write): Connected = when (write) {
            is Write.Flag -> if (write.key in on) copy(on = on + (write.key to write.on)) else copy(bools = bools + (write.key to write.on))
            is Write.Number -> copy(values = values + (write.key to write.value))
            is Write.Text -> copy(texts = texts + (write.key to write.text))
        }

        /** What is stored, as the host's config reads it. */
        fun flags() = object : FlagSource {
            override fun getBoolean(key: String, default: Boolean) = on[key] ?: bools[key] ?: default

            override fun getInt(key: String, default: Int) = values[key] ?: default

            override fun getString(key: String, default: String?) = if (key == Contract.KEY_CONFIG_REVISION) revision ?: default else texts[key] ?: default
        }
    }
}

/** Saves an [AccountSetting] in the background, over a stored one only without `onlyIfUnset`, and hands the answer to the main thread. */
internal typealias SaveAccount = (setting: AccountSetting, privateId: String, onlyIfUnset: Boolean, done: (PutResult) -> Unit) -> Unit

private fun compactTextStyles(): TextStyles {
    val base = defaultTextStyles()
    return base.copy(
        main = base.main.copy(fontSize = 15.sp),
        paragraph = base.paragraph.copy(fontSize = 15.sp),
        body1 = base.body1.copy(fontSize = 14.5.sp),
        body2 = base.body2.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
        button = base.button.copy(fontSize = 15.sp),
        headline1 = base.headline1.copy(fontSize = 15.sp),
        headline2 = base.headline2.copy(fontSize = 14.5.sp),
        subtitle = base.subtitle.copy(fontSize = 13.sp),
        title3 = base.title3.copy(fontSize = 18.sp),
        title4 = base.title4.copy(fontSize = 16.5.sp),
    )
}

@Composable
fun SettingsScreen(
    link: Link,
    report: StoredReport?,
    rescan: Rescan,
    backup: ConfigBackup,
    updates: Updates,
    onToggle: (Feature, Boolean) -> Unit,
    onIntSetting: (IntSetting, Int) -> Unit,
    onLinesSetting: (LinesSetting, String) -> Unit,
    onRescan: () -> Unit,
    onSimulateRename: (pointId: String, on: Boolean) -> Unit,
    entry: AppEntry = AppEntry.HOME,
    entrySeq: Int = 0,
    mineSnapshot: MineSnapshot? = null,
    onMultiChoiceSetting: (MultiChoiceSetting, String) -> Unit = { _, _ -> },
    onModesSetting: (ModesSetting, String) -> Unit = { _, _ -> },
    onBoolSetting: (BoolSetting, Boolean) -> Unit = { _, _ -> },
    onAccountSetting: SaveAccount = { _, _, _, _ -> },
    onVisualSetting: (VisualSetting, String) -> Unit = { _, _ -> },
    onTextSetting: (TextSetting, String) -> Unit = { _, _ -> },
    exporting: Boolean = false,
    onExportLog: () -> Unit = {},
    onRestartHost: () -> Unit = {},
    iconState: IconState = IconState.SHOWN,
    onHideIcon: (Boolean) -> Unit = {},
    onOpenHome: () -> Unit = {},
    onExit: () -> Unit = {},
) {
    val root = entry.rootPage()
    var page by rememberSaveable(stateSaver = PageSaver) { mutableStateOf(root) }
    LaunchedEffect(entrySeq) {
        if (entrySeq > 0) page = root
    }
    val homeList = rememberLazyListState()
    val settingsList = rememberLazyListState()
    val diagnostics = report?.diagnostics
    val state = ModuleState.of(link, diagnostics, rescan)
    val stamps = (link as? Link.Connected)?.let { restartStamps(Features.all, it.flags()) }
    // Stands in for the report where the system keeps Bilibili from sending one.
    var firstStamps by rememberSaveable(stateSaver = StampsSaver) { mutableStateOf<Map<String, String>?>(null) }
    LaunchedEffect(stamps != null) {
        if (firstStamps == null) firstStamps = stamps
    }
    val pending = pendingRestart(diagnostics?.startedWith ?: firstStamps, stamps)
    var dismissed by rememberSaveable(stateSaver = KeysSaver) { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(pending) {
        if (pending.isEmpty()) dismissed = emptySet()
    }
    val broken = (state as? ModuleState.Degraded)?.broken.orEmpty().map { it.feature.key }.toSet()
    MiuixTheme(
        controller = remember { ThemeController(ColorSchemeMode.System) },
        textStyles = remember { compactTextStyles() },
    ) {
        val settingsScroll = MiuixScrollBehavior()
        val active by remember {
            derivedStateOf {
                when (val current = page) {
                    Page.Home, Page.Settings, Page.MineEditor, is Page.Status -> current
                    is Page.CategoryPage -> if (section(Features.all, current.category) == null) Page.Settings else current
                }
            }
        }
        val back = active.back(root)
        val goBack = { back?.let { page = it } ?: onExit() }
        var pull by remember { mutableStateOf<Pull?>(null) }
        val pulling by remember { derivedStateOf { pull != null } }
        PredictiveBackHandler(enabled = back != null) { gesture ->
            val from = active
            try {
                gesture.collect { if (back != null) pull = Pull(from, back, it.progress) }
                // An entry from Bilibili can open another page under the gesture. That page stays.
                if (active == from) goBack()
            } finally {
                pull = null
            }
        }
        // The pages follow [active] and [pull] and never the other way round, so no gesture can leave them half way or hold up a page.
        val shown = remember { SeekableTransitionState(active) }
        LaunchedEffect(shown) {
            snapshotFlow { active to pull?.takeIf { it.from == active } }.collectLatest { (page, pull) ->
                when {
                    pull != null -> shown.seekTo(pull.progress, pull.to)
                    shown.currentState != page -> shown.animateTo(page)
                    // The gesture was given up, or back came before the page was all in: the way so far runs backwards.
                    shown.targetState != page -> {
                        coroutineScope { animate(shown.fraction, 0f) { fraction, _ -> launch { shown.seekTo(fraction) } } }
                        shown.snapTo(page)
                    }
                }
            }
        }
        Box(Modifier.fillMaxSize()) {
            rememberTransition(shown, label = "page").AnimatedContent(
                transitionSpec = {
                    // A pulled page stays under the finger, so it moves evenly.
                    val move: FiniteAnimationSpec<IntOffset> =
                        if (pulling) tween(easing = LinearEasing) else spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset.VisibilityThreshold)
                    val slide = if (targetState.depth >= initialState.depth) {
                        slideInHorizontally(move) { it } togetherWith slideOutHorizontally(move) { -it / 4 }
                    } else {
                        slideInHorizontally(move) { -it / 4 } togetherWith slideOutHorizontally(move) { it }
                    }
                    // The deeper page is on top both ways, or the page that back returns to would cover the one that leaves.
                    slide.apply { targetContentZIndex = targetState.depth.toFloat() }
                },
            ) { target ->
                when (target) {
                    Page.Home -> HomePage(
                        link = link,
                        diagnostics = diagnostics,
                        state = state,
                        list = homeList,
                        backup = backup,
                        updates = updates,
                        onOpenStatus = { page = Page.Status(Page.Home) },
                        onOpenSettings = { page = Page.Settings },
                        onRestartHost = onRestartHost,
                        onIntSetting = onIntSetting,
                        iconState = iconState,
                        onHideIcon = onHideIcon,
                    )
                    Page.Settings -> SettingsPage(
                        link = link,
                        diagnostics = diagnostics,
                        state = state,
                        broken = broken,
                        list = settingsList,
                        scroll = settingsScroll,
                        onBack = goBack.takeIf { target != root },
                        onIntSetting = onIntSetting,
                        iconState = iconState,
                        onHideIcon = onHideIcon,
                        onOpenHome = onOpenHome.takeIf { target == root },
                        onOpenStatus = { page = Page.Status(Page.Settings) },
                        onOpenCategory = { page = Page.CategoryPage(it) },
                    )
                    is Page.Status -> StatusPage(link, report, rescan, exporting, onBack = goBack, onExportLog, onRescan, onSimulateRename)
                    is Page.CategoryPage -> section(Features.all, target.category)?.let { categorySection ->
                        CategoryDetailPage(
                            section = categorySection,
                            link = link,
                            broken = broken,
                            pending = pending,
                            mineSnapshot = mineSnapshot,
                            onBack = goBack,
                            onToggle = onToggle,
                            onIntSetting = onIntSetting,
                            onLinesSetting = onLinesSetting,
                            onTextSetting = onTextSetting,
                            onMultiChoiceSetting = onMultiChoiceSetting,
                            onModesSetting = onModesSetting,
                            onBoolSetting = onBoolSetting,
                            onAccountSetting = onAccountSetting,
                            onOpenMineEditor = { page = Page.MineEditor },
                        )
                    }
                    Page.MineEditor -> MinePurifyPage(
                        link = link,
                        snapshot = mineSnapshot ?: MineSnapshot.defaultTemplate(),
                        onBack = goBack,
                        onSaveHidden = { onVisualSetting(minePurifySetting, it) },
                    )
                }
            }
            val barPage = active is Page.Settings || active is Page.CategoryPage
            AnimatedContent(
                // Null for no bar. The state, unlike the live count, keeps its number while the bar leaves.
                targetState = pending.size.takeIf { barPage && it > 0 && pending != dismissed },
                modifier = Modifier.align(Alignment.BottomCenter),
                transitionSpec = { slideInVertically { it } + fadeIn() togetherWith slideOutVertically { it } + fadeOut() using null },
                contentKey = { it != null },
                label = "restart bar",
            ) { count ->
                if (count != null) RestartBar(count, { dismissed = pending }, onRestartHost)
            }
        }
    }
}

/** A back gesture that has pulled [from] aside by [progress], with [to] behind it. */
private data class Pull(val from: Page, val to: Page, val progress: Float)

/** Shows the entries of a [LinesSetting] and opens a dialog to add them one at a time and remove any of them. */
@Composable
private fun LinesPreference(
    setting: LinesSetting,
    text: String,
    enabled: Boolean,
    onSave: (String) -> Unit,
    startAction: (@Composable () -> Unit)? = null,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    var typed by rememberSaveable { mutableStateOf("") }
    var refused by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val lines = LinesSetting.parse(text)
    val invalid = invalidMessage(setting, text)
    ArrowPreference(
        title = setting.title,
        summary = if (lines.isEmpty()) stringResource(R.string.lines_none) else stringResource(R.string.lines_count, lines.size) + entriesPreview(lines) + invalid?.let { "，$it" }.orEmpty(),
        startAction = startAction,
        enabled = enabled,
        onClick = {
            draft = LinesSetting.text(lines)
            typed = ""
            refused = false
            expanded = false
            editing = true
        },
    )
    OverlayDialog(show = editing, title = setting.title, summary = setting.hint, onDismissRequest = { editing = false }) {
        val entries = LinesSetting.parse(draft)
        val add = {
            if (setting.rejects(typed)) {
                refused = true
            } else if (typed.isNotBlank() && !LinesSetting.contains(entries, typed.trim())) {
                draft = LinesSetting.text(LinesSetting.added(entries, typed))
                typed = ""
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
            TextField(
                value = typed,
                onValueChange = {
                    typed = it
                    refused = false
                },
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.lines_new),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
            )
            val exists = LinesSetting.contains(entries, typed.trim())
            TextButton(
                stringResource(if (exists) R.string.lines_exists else R.string.lines_add),
                add,
                enabled = typed.isNotBlank() && !exists,
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
        val view = EntriesView(entries, typed, expanded)
        val summaryColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
        Column(Modifier.fillMaxWidth().animateContentSize()) {
            if (refused) Text(stringResource(R.string.lines_rejected), Modifier.padding(top = Spacing.RELATED.dp), fontSize = 13.sp, color = MiuixTheme.colorScheme.error)
            when {
                entries.isEmpty() -> Text(stringResource(R.string.lines_none), Modifier.padding(top = Spacing.RELATED.dp), fontSize = 14.sp, color = summaryColor)
                view.filtering -> Text(stringResource(R.string.lines_matched, view.total, view.shown.size), Modifier.padding(top = Spacing.RELATED.dp), fontSize = 12.sp, color = summaryColor)
                else -> Text(stringResource(R.string.lines_total, view.total), Modifier.padding(top = Spacing.RELATED.dp), fontSize = 12.sp, color = summaryColor)
            }
            if (view.filtering && view.shown.isEmpty()) {
                Text(stringResource(R.string.lines_no_match), Modifier.padding(top = Spacing.RELATED.dp), fontSize = 14.sp, color = summaryColor)
            } else if (view.shown.isNotEmpty()) {
                Box(Modifier.fillMaxWidth().padding(top = Spacing.RELATED.dp).heightIn(max = CHIPS_MAX_HEIGHT).verticalScroll(rememberScrollState())) {
                    LookaheadScope {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp), verticalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
                            for (entry in view.shown) {
                                key(entry) {
                                    EntryChip(entry, view.matchStart(entry), view.query.length, broken = setting.rejects(entry), Modifier.animateBounds(this@LookaheadScope)) {
                                        draft = LinesSetting.text(entries - entry)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (view.toggles) {
                Text(
                    if (expanded) stringResource(R.string.lines_collapse) else stringResource(R.string.lines_expand, view.total),
                    Modifier.padding(top = Spacing.RELATED.dp).clickable { expanded = !expanded },
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.primary,
                )
            }
        }
        Row(Modifier.padding(top = Spacing.PART.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
            TextButton(stringResource(R.string.cancel), { editing = false }, Modifier.weight(1f))
            TextButton(
                stringResource(R.string.save),
                {
                    if (typed.isNotBlank() && setting.rejects(typed)) {
                        refused = true
                    } else {
                        editing = false
                        onSave(LinesSetting.text(LinesSetting.added(entries, typed)))
                    }
                },
                Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

/** Shows the line of a [TextSetting] and opens a dialog to edit it, which stays open on text the setting refuses. */
@Composable
private fun TextPreference(
    setting: TextSetting,
    text: String,
    enabled: Boolean,
    onSave: (String) -> Unit,
    startAction: (@Composable () -> Unit)? = null,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var typed by rememberSaveable { mutableStateOf("") }
    var refused by rememberSaveable { mutableStateOf(false) }
    val edit = {
        typed = setting.accept(text).orEmpty()
        refused = false
        editing = true
    }
    if (setting.presets.isEmpty()) {
        ArrowPreference(title = setting.title, summary = textSummary(setting, text), startAction = startAction, enabled = enabled, onClick = edit)
    } else {
        val picked = presetIndex(setting, text)
        OverlayDropdownPreference(
            items = presetLabels(setting),
            selectedIndex = picked,
            title = setting.title,
            summary = textSummary(setting, text).takeIf { picked == setting.presets.size },
            startAction = startAction,
            enabled = enabled,
            onSelectedIndexChange = { index -> setting.presets.getOrNull(index)?.let { onSave(it.key) } ?: edit() },
        )
    }
    OverlayDialog(show = editing, title = setting.title, summary = setting.hint, onDismissRequest = { editing = false }) {
        val save = {
            val accepted = setting.accept(typed)
            if (accepted == null) {
                refused = true
            } else {
                editing = false
                onSave(accepted)
            }
        }
        TextField(
            value = typed,
            onValueChange = {
                typed = it
                refused = false
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = when (setting.input) {
                    TextSetting.Input.ADDRESS -> KeyboardType.Uri
                    TextSetting.Input.RANGE -> KeyboardType.Ascii
                    TextSetting.Input.NUMBER -> KeyboardType.Number
                },
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { save() }),
        )
        if (refused) Text(stringResource(R.string.text_refused), Modifier.padding(top = Spacing.RELATED.dp), fontSize = 13.sp, color = MiuixTheme.colorScheme.error)
        Row(Modifier.padding(top = Spacing.PART.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
            TextButton(stringResource(R.string.cancel), { editing = false }, Modifier.weight(1f))
            TextButton(stringResource(R.string.save), save, Modifier.weight(1f), colors = ButtonDefaults.textButtonColorsPrimary())
        }
    }
}

/** Opens a dialog that tests [servers] and shows what came of it. Closing it, or the page, drops the result. */
@Composable
private fun ServerCheckPreference(
    item: ServerCheckItem,
    servers: Map<Region, String>,
    enabled: Boolean,
    startAction: (@Composable () -> Unit)? = null,
) {
    // Not saveable: a rotation would send the requests again.
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(testing) {
        if (testing) result = withContext(Dispatchers.IO) { ServerCheck.run(servers) }
    }
    ArrowPreference(
        title = item.title,
        startAction = startAction,
        enabled = enabled,
        onClick = {
            result = null
            testing = true
        },
    )
    OverlayDialog(show = testing, title = item.title, onDismissRequest = { testing = false }) {
        AnimatedContent(result, Modifier.fillMaxWidth(), label = "server check") { text ->
            if (text == null) WaitingText(stringResource(R.string.server_check_running)) else Text(text, fontSize = 14.sp, lineHeight = 22.sp)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN && servers.values.any(LAN_ADDRESS::containsMatchIn)) {
            Text(stringResource(R.string.server_check_lan), Modifier.padding(top = Spacing.RELATED.dp), fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        TextButton(stringResource(R.string.close), { testing = false }, Modifier.padding(top = Spacing.PART.dp).fillMaxWidth())
    }
}

/**
 * Opens a dialog that tests every CDN node and lists the results as they come. Tapping a node asks which regions to use it for.
 * Closing the dialog, or the page, stops the test.
 */
@Composable
private fun CdnTestPreference(
    item: CdnTestItem,
    enabled: Boolean,
    onPick: (Region, String) -> Unit,
    startAction: (@Composable () -> Unit)? = null,
) {
    // Not saveable: a rotation would run the test, and use its traffic, again.
    var testing by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<CdnReport?>(null) }
    var picked by remember { mutableStateOf<ChoiceOption?>(null) }
    LaunchedEffect(testing) {
        if (testing) withContext(Dispatchers.IO) { CdnTest().run(CDN_NODES, { !isActive }) { if (isActive) report = it } }
    }
    ArrowPreference(
        title = item.title,
        summary = item.summary,
        startAction = startAction,
        enabled = enabled,
        onClick = {
            picked = null
            report = null
            testing = true
        },
    )
    val node = picked
    OverlayDialog(
        show = testing,
        title = node?.let(::cdnTargetTitle) ?: item.title,
        summary = report?.status.takeIf { node == null },
        onDismissRequest = { if (picked == null) testing = false else picked = null },
    ) {
        Column {
            // The list gets the height that the title and the button leave.
            AnimatedContent(
                node,
                Modifier.weight(1f, fill = false),
                transitionSpec = {
                    val side = if (targetState == null) -1 else 1
                    slideInHorizontally { side * it } + fadeIn() togetherWith slideOutHorizontally { -side * it } + fadeOut()
                },
                label = "cdn",
            ) { target ->
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (target == null) {
                        LookaheadScope {
                            Column {
                                for (speed in report?.speeds.orEmpty()) {
                                    key(speed.node.key) { DialogRow(speed.node.label, Modifier.animateBounds(this@LookaheadScope), speed.label) { if (picked == null) picked = speed.node } }
                                }
                            }
                        }
                    } else {
                        for ((label, regions) in cdnTargets()) {
                            DialogRow(label) {
                                // The list still takes taps while it slides away.
                                if (testing && picked == target) {
                                    testing = false
                                    for (region in regions) onPick(region, target.key)
                                }
                            }
                        }
                    }
                }
            }
            TextButton(
                stringResource(if (node == null) R.string.close else R.string.back),
                { if (node == null) testing = false else picked = null },
                Modifier.padding(top = Spacing.PART.dp).fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun DialogRow(label: String, modifier: Modifier = Modifier, value: String = "", onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().clickable(onClick = onClick).defaultMinSize(minHeight = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 15.sp)
        Text(value, fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

/** This app targets Android 17 and does not ask for `ACCESS_LOCAL_NETWORK`. Bilibili's older target needs no permission. */
private val LAN_ADDRESS = Regex("""://(10|192\.168|172\.(1[6-9]|2\d|3[01]))\.[\d.]+(:\d+)?$""")

/**
 * One entry with a cross that removes it, the [matchLength] characters from [matchStart] highlighted when it is not -1.
 * A [broken] one, a regex that does not compile, is drawn in the error color.
 */
@Composable
private fun EntryChip(entry: String, matchStart: Int, matchLength: Int, broken: Boolean, modifier: Modifier, onRemove: () -> Unit) {
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) { alpha.animateTo(1f) }
    val color = if (broken) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface
    val highlight = SpanStyle(color = MiuixTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
    val label = buildAnnotatedString {
        append(entry)
        if (matchStart >= 0) addStyle(highlight, matchStart, matchStart + matchLength)
    }
    Row(
        modifier
            .graphicsLayer { this.alpha = alpha.value }
            .background(MiuixTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp))
            .clickable(onClick = onRemove)
            .heightIn(min = CHIP_MIN_HEIGHT)
            .padding(start = Spacing.PART.dp, end = Spacing.RELATED.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 14.sp, color = color)
        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.lines_remove, entry), Modifier.padding(start = Spacing.TIGHT.dp).size(16.dp), tint = color.copy(alpha = 0.6f))
    }
}

/** "第 2、5 行正则无效" for the lines of [text] the setting rejects, null when there are none. */
@Composable
private fun invalidMessage(setting: LinesSetting, text: String): String? =
    setting.invalidLines(text).takeIf { it.isNotEmpty() }?.let { stringResource(R.string.lines_invalid, it.joinToString("、")) }

private const val PREVIEW_ENTRIES = 3
private const val PREVIEW_CHARS = 24
private val CHIPS_MAX_HEIGHT = 240.dp

/** The first few entries joined by 、, cut with … when there are more or the text runs long. */
private fun entriesPreview(lines: List<String>): String {
    val head = lines.take(PREVIEW_ENTRIES).joinToString("、")
    return when {
        head.length > PREVIEW_CHARS -> head.take(PREVIEW_CHARS) + "…"
        lines.size > PREVIEW_ENTRIES -> "$head…"
        else -> head
    }
}

@Composable
private fun MultiChoicePreference(
    setting: MultiChoiceSetting,
    text: String,
    enabled: Boolean,
    onSave: (String) -> Unit,
    startAction: (@Composable () -> Unit)? = null,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    ArrowPreference(
        title = setting.title,
        summary = multiChoiceSummary(setting, text),
        startAction = startAction,
        enabled = enabled,
        onClick = {
            draft = setting.encode(setting.parse(text))
            editing = true
        },
    )
    OverlayDialog(show = editing, title = setting.title, onDismissRequest = { editing = false }) {
        val selected = setting.parse(draft)
        Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
            for (option in setting.options) {
                CheckboxPreference(
                    title = option.label,
                    checked = option.key in selected,
                    onCheckedChange = { checked ->
                        val next = if (checked) selected + option.key else selected - option.key
                        draft = setting.encode(next)
                    },
                )
            }
        }
        Row(Modifier.padding(top = Spacing.PART.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
            TextButton(stringResource(R.string.cancel), { editing = false }, Modifier.weight(1f))
            TextButton(
                stringResource(R.string.save),
                {
                    editing = false
                    onSave(setting.encode(selected))
                },
                Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

/** Shows the mode of each item of a [ModesSetting] and opens a dialog with one dropdown per item. */
@Composable
private fun ModesPreference(
    setting: ModesSetting,
    text: String,
    enabled: Boolean,
    onSave: (String) -> Unit,
    startAction: (@Composable () -> Unit)? = null,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    ArrowPreference(
        title = setting.title,
        summary = modesSummary(setting, text),
        startAction = startAction,
        enabled = enabled,
        onClick = {
            draft = setting.encode(setting.parse(text))
            editing = true
        },
    )
    OverlayDialog(show = editing, title = setting.title, onDismissRequest = { editing = false }) {
        val chosen = setting.parse(draft)
        Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
            for (item in setting.items) {
                OverlayDropdownPreference(
                    items = setting.modes.map { it.label },
                    selectedIndex = setting.modes.indexOfFirst { it.key == chosen[item.key] },
                    title = item.label,
                    onSelectedIndexChange = { draft = setting.encode(chosen + (item.key to setting.modes[it].key)) },
                )
            }
        }
        Row(Modifier.padding(top = Spacing.PART.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
            TextButton(stringResource(R.string.cancel), { editing = false }, Modifier.weight(1f))
            TextButton(
                stringResource(R.string.save),
                {
                    editing = false
                    onSave(setting.encode(chosen))
                },
                Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

@Composable
private fun SettingsPage(
    link: Link,
    diagnostics: Diagnostics?,
    state: ModuleState,
    broken: Set<String>,
    list: LazyListState,
    scroll: ScrollBehavior,
    onBack: (() -> Unit)?,
    onIntSetting: (IntSetting, Int) -> Unit,
    iconState: IconState,
    onHideIcon: (Boolean) -> Unit,
    onOpenHome: (() -> Unit)?,
    onOpenStatus: () -> Unit,
    onOpenCategory: (Category) -> Unit,
) {
    val groups = remember { sectionGroups(Features.all) }
    val name = stringResource(R.string.app_name)
    Scaffold(
        topBar = {
            TopAppBar(
                title = name,
                largeTitle = name,
                scrollBehavior = scroll,
                navigationIcon = { onBack?.let { BackButton(it) } },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().overScrollVertical().nestedScroll(scroll.nestedScrollConnection),
            state = list,
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + Spacing.SECTION.dp),
        ) {
            statusCards(link, diagnostics, state, onOpenStatus)
            for (sectionGroup in groups) {
                item("group-title-${sectionGroup.group}") { SectionTitle(sectionGroup.title) }
                item("group-${sectionGroup.group}") {
                    Card(Modifier.padding(horizontal = Spacing.GUTTER.dp)) {
                        for (section in sectionGroup.sections) {
                            val enabledCount = if (link is Link.Connected) section.switchable.count { link.isOn(it) } else null
                            val brokenCount = section.features.count { it.key in broken }
                            val accent = section.category.accentColor()
                            ArrowPreference(
                                title = section.title,
                                summary = section.summary,
                                startAction = { CategoryIconBadge(section.category.icon(), accent, Modifier.padding(end = (Spacing.PART - MIUIX_START_GAP).dp)) },
                                endActions = {
                                    if (enabledCount != null && enabledCount > 0) CountPill(enabledCount, accent)
                                },
                                bottomAction = if (brokenCount > 0) {
                                    { WarnLine(stringResource(R.string.state_degraded_summary, brokenCount)) }
                                } else {
                                    null
                                },
                                onClick = { onOpenCategory(section.category) },
                            )
                        }
                    }
                }
            }
            item("appearance-title") { SectionTitle(stringResource(R.string.appearance_title)) }
            item("appearance") {
                Card(Modifier.padding(horizontal = Spacing.GUTTER.dp)) {
                    AppearancePreference(Appearance.SETTINGS_STYLE, SettingsIcons.Palette, link, onIntSetting)
                    HideIconPreference(iconState, onHideIcon)
                    // Bilibili opened this page, so back does not lead to the home page.
                    if (onOpenHome != null) {
                        ArrowPreference(
                            title = stringResource(R.string.open_home_title),
                            summary = stringResource(R.string.open_home_summary),
                            startAction = { CategoryIconBadge(SettingsIcons.Home, appearanceAccentColor(), Modifier.padding(end = (Spacing.PART - MIUIX_START_GAP).dp)) },
                            onClick = onOpenHome,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearancePreference(setting: IntSetting, icon: ImageVector, link: Link, onIntSetting: (IntSetting, Int) -> Unit) {
    OverlayDropdownPreference(
        items = setting.values.map(setting.label),
        selectedIndex = setting.values.indexOf(link.value(setting)),
        title = setting.title,
        startAction = { CategoryIconBadge(icon, appearanceAccentColor(), Modifier.padding(end = (Spacing.PART - MIUIX_START_GAP).dp)) },
        enabled = link is Link.Connected,
        onSelectedIndexChange = { onIntSetting(setting, setting.values[it]) },
    )
}

@Composable
internal fun CategoryDetailPage(
    section: Section,
    link: Link,
    broken: Set<String>,
    pending: Set<String>,
    mineSnapshot: MineSnapshot? = null,
    onBack: () -> Unit,
    onToggle: (Feature, Boolean) -> Unit,
    onIntSetting: (IntSetting, Int) -> Unit,
    onLinesSetting: (LinesSetting, String) -> Unit,
    onTextSetting: (TextSetting, String) -> Unit,
    onMultiChoiceSetting: (MultiChoiceSetting, String) -> Unit,
    onModesSetting: (ModesSetting, String) -> Unit,
    onBoolSetting: (BoolSetting, Boolean) -> Unit,
    onAccountSetting: SaveAccount,
    onOpenMineEditor: () -> Unit,
) {
    Scaffold(topBar = { PageBar(section.title, onBack) }) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().overScrollVertical(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + Spacing.SECTION.dp),
        ) {
            // One item for all cards: the rows hold their open dialogs, and a card of its own would take them along when it is off screen.
            item("rows") {
                for (card in section.cards) {
                    card.topic?.let { SectionTitle(it.title) }
                    Card(Modifier.padding(horizontal = Spacing.GUTTER.dp)) {
                        for (row in card.rows) {
                            when (row) {
                                is SettingRow.Toggle -> SwitchPreference(
                                    checked = link.isOn(row.feature),
                                    onCheckedChange = { onToggle(row.feature, it) },
                                    modifier = Modifier.animateContentSize(),
                                    title = row.feature.title,
                                    summary = row.feature.summary,
                                    startAction = { FeatureLeadingIcon(featureIcon(row.feature.key), enabled = link is Link.Connected) },
                                    endActions = {
                                        if (row.feature.needsRestart) RestartBadge(enabled = link is Link.Connected)
                                    },
                                    bottomAction = if (row.feature.key in broken || row.feature.key in pending) {
                                        {
                                            Column {
                                                if (row.feature.key in pending) WarnLine(stringResource(R.string.restart_pending_line))
                                                if (row.feature.key in broken) BrokenLine()
                                            }
                                        }
                                    } else {
                                        null
                                    },
                                    enabled = link is Link.Connected,
                                )
                                is SettingRow.Choice -> OverlayDropdownPreference(
                                    items = row.setting.values.map(row.setting.label),
                                    selectedIndex = row.setting.values.indexOf(link.value(row.setting)),
                                    title = row.setting.title,
                                    summary = choiceNote(row.setting, link.value(row.setting), link::text),
                                    startAction = { FeatureLeadingIcon(SettingsIcons.ChoiceSetting, enabled = link is Link.Connected && link.isOn(row.feature)) },
                                    enabled = link is Link.Connected && link.isOn(row.feature),
                                    onSelectedIndexChange = { onIntSetting(row.setting, row.setting.values[it]) },
                                )
                                is SettingRow.Lines -> LinesPreference(
                                    setting = row.setting,
                                    text = link.text(row.setting),
                                    enabled = link is Link.Connected && link.isOn(row.feature),
                                    onSave = { onLinesSetting(row.setting, it) },
                                    startAction = { FeatureLeadingIcon(SettingsIcons.LinesSetting, enabled = link is Link.Connected && link.isOn(row.feature)) },
                                )
                                is SettingRow.Text -> TextPreference(
                                    setting = row.setting,
                                    text = link.text(row.setting),
                                    enabled = link is Link.Connected && link.isOn(row.feature),
                                    onSave = { onTextSetting(row.setting, it) },
                                    startAction = {
                                        FeatureLeadingIcon(
                                            if (row.setting.input == TextSetting.Input.ADDRESS) SettingsIcons.TextSetting else SettingsIcons.Filter,
                                            enabled = link is Link.Connected && link.isOn(row.feature),
                                        )
                                    },
                                )
                                is SettingRow.ServerCheck -> ServerCheckPreference(
                                    item = row.item,
                                    servers = serversIn(link::text),
                                    enabled = link is Link.Connected && link.isOn(row.feature),
                                    startAction = { FeatureLeadingIcon(SettingsIcons.ServerCheck, enabled = link is Link.Connected && link.isOn(row.feature)) },
                                )
                                is SettingRow.CdnTest -> CdnTestPreference(
                                    item = row.item,
                                    enabled = link is Link.Connected && link.isOn(row.feature),
                                    onPick = { region, host -> onTextSetting(region.cdn, host) },
                                    startAction = { FeatureLeadingIcon(SettingsIcons.ServerCheck, enabled = link is Link.Connected && link.isOn(row.feature)) },
                                )
                                is SettingRow.MultiChoice -> MultiChoicePreference(
                                    setting = row.setting,
                                    text = link.text(row.setting),
                                    enabled = link is Link.Connected && link.isOn(row.feature),
                                    onSave = { onMultiChoiceSetting(row.setting, it) },
                                    startAction = { FeatureLeadingIcon(SettingsIcons.MultiChoiceSetting, enabled = link is Link.Connected && link.isOn(row.feature)) },
                                )
                                is SettingRow.Modes -> ModesPreference(
                                    setting = row.setting,
                                    text = link.text(row.setting),
                                    enabled = link is Link.Connected && link.isOn(row.feature),
                                    onSave = { onModesSetting(row.setting, it) },
                                    startAction = { FeatureLeadingIcon(SettingsIcons.ModesSetting, enabled = link is Link.Connected && link.isOn(row.feature)) },
                                )
                                is SettingRow.Bool -> SwitchPreference(
                                    checked = link.bool(row.setting),
                                    onCheckedChange = { onBoolSetting(row.setting, it) },
                                    title = row.setting.title,
                                    summary = row.setting.summary,
                                    startAction = { FeatureLeadingIcon(SettingsIcons.Upload, enabled = link is Link.Connected && link.isOn(row.feature)) },
                                    enabled = link is Link.Connected && link.isOn(row.feature),
                                )
                                is SettingRow.Account -> SponsorAccountPreference(
                                    setting = row.setting,
                                    storedPrivateId = link.text(row.setting),
                                    enabled = link is Link.Connected && link.isOn(row.feature),
                                    onSavePrivateId = { id, onlyIfUnset, done -> onAccountSetting(row.setting, id, onlyIfUnset, done) },
                                    startAction = { FeatureLeadingIcon(SettingsIcons.User, enabled = link is Link.Connected && link.isOn(row.feature)) },
                                )
                                is SettingRow.Visual -> ArrowPreference(
                                    title = row.setting.title,
                                    summary = if (row.setting === minePurifySetting) {
                                        minePurifySummary(link.text(row.setting), mineSnapshot)
                                    } else {
                                        row.setting.summary(link.text(row.setting))
                                    },
                                    startAction = { FeatureLeadingIcon(SettingsIcons.VisualSetting, enabled = link is Link.Connected) },
                                    bottomAction = if (row.feature.key in broken) {
                                        { BrokenLine() }
                                    } else {
                                        null
                                    },
                                    enabled = link is Link.Connected,
                                    onClick = onOpenMineEditor,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrokenLine() {
    WarnLine(stringResource(R.string.status_broken))
}

/** The features that need a restart of the host and are set to something else than it [started] with. Both hold [restartStamps]. */
internal fun pendingRestart(started: Map<String, String>?, now: Map<String, String>?): Set<String> =
    now.orEmpty().filter { (key, stamp) -> started?.get(key)?.let { it != stamp } == true }.keys

private val StampsSaver = Saver<Map<String, String>?, ArrayList<String>>(
    save = { map -> map?.let { ArrayList(it.map { (key, stamp) -> "$key=$stamp" }) } },
    restore = { saved -> saved.associate { it.substringBefore('=') to it.substringAfter('=') } },
)

private val KeysSaver = Saver<Set<String>, ArrayList<String>>(save = { ArrayList(it) }, restore = { it.toSet() })

@Composable
private fun RowScope.RestartBadge(enabled: Boolean) {
    val color = Tone.Warn.color()
    val bgAlpha = if (isSystemInDarkTheme()) 0.22f else 0.14f
    Box(
        Modifier
            .padding(end = Spacing.RELATED.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .background(color.copy(alpha = bgAlpha), RoundedCornerShape(6.dp))
            .defaultMinSize(minHeight = BADGE_HEIGHT)
            .padding(horizontal = Spacing.RELATED.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.restart_badge),
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = color,
        )
    }
}

@Composable
private fun RestartBar(count: Int, onDismiss: () -> Unit, onRestart: () -> Unit) {
    Row(
        Modifier
            .navigationBarsPadding()
            .padding(Spacing.GUTTER.dp)
            .fillMaxWidth()
            .shadow(8.dp, RoundedCornerShape(16.dp))
            .background(MiuixTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
            .padding(start = Spacing.INSET.dp, top = Spacing.TIGHT.dp, end = Spacing.TIGHT.dp, bottom = Spacing.TIGHT.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.restart_bar_text, count),
            Modifier.weight(1f),
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onSurface,
        )
        TextButton(
            stringResource(R.string.restart_bar_dismiss),
            onDismiss,
            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary),
        )
        TextButton(
            stringResource(R.string.restart_bar_action),
            onRestart,
            colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = Tone.Warn.color()),
        )
    }
}

@Composable
private fun WarnLine(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = Tone.Warn.color(),
    )
}
