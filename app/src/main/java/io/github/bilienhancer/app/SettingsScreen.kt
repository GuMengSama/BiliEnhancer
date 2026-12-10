package io.github.bilienhancer.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.R
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.EntriesView
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import io.github.bilienhancer.core.Feature
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.IntSetting
import io.github.bilienhancer.core.LinesSetting
import io.github.bilienhancer.core.MultiChoiceSetting
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.Row as SettingRow
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.VisualSetting
import io.github.bilienhancer.core.Section
import io.github.bilienhancer.core.minePurifySetting
import io.github.bilienhancer.core.multiChoiceSummary
import io.github.bilienhancer.core.categoryByName
import io.github.bilienhancer.core.section
import io.github.bilienhancer.core.sectionGroups
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardColors
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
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
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical

sealed interface Link {
    fun isOn(feature: Feature): Boolean

    fun value(setting: IntSetting): Int

    /** The text as typed, which [LinesSetting.parse] turns into entries. */
    fun text(setting: LinesSetting): String

    /** The raw string a [MultiChoiceSetting] stores. */
    fun text(setting: MultiChoiceSetting): String

    /** The raw string a [VisualSetting] stores, which its own editor reads. */
    fun text(setting: VisualSetting): String

    data object Disconnected : Link {
        override fun isOn(feature: Feature) = feature.alwaysOn || feature.defaultOn

        override fun value(setting: IntSetting) = setting.default

        override fun text(setting: LinesSetting) = ""

        override fun text(setting: MultiChoiceSetting) = ""

        override fun text(setting: VisualSetting) = ""
    }

    data class Connected(
        val info: FrameworkInfo,
        val on: Map<String, Boolean>,
        val simulatedRename: Set<String> = emptySet(),
        val values: Map<String, Int> = emptyMap(),
        val texts: Map<String, String> = emptyMap(),
    ) : Link {
        override fun isOn(feature: Feature) = feature.alwaysOn || (on[feature.key] ?: feature.defaultOn)

        override fun value(setting: IntSetting) = values[setting.key] ?: setting.default

        override fun text(setting: LinesSetting) = texts[setting.key].orEmpty()

        override fun text(setting: MultiChoiceSetting) = texts[setting.key].orEmpty()

        override fun text(setting: VisualSetting) = texts[setting.key].orEmpty()
    }
}

private sealed interface Page {
    data object Main : Page
    data object Status : Page
    data object MineEditor : Page
    data class CategoryPage(val category: Category) : Page
}

private val PageSaver = Saver<Page, String>(
    save = { page ->
        when (page) {
            Page.Main -> "main"
            Page.Status -> "status"
            Page.MineEditor -> "mine_editor"
            is Page.CategoryPage -> "category:${page.category.name}"
        }
    },
    restore = { saved ->
        when {
            saved == "status" -> Page.Status
            saved == "mine_editor" -> Page.MineEditor
            saved.startsWith("category:") ->
                categoryByName(saved.removePrefix("category:"))?.let(Page::CategoryPage) ?: Page.Main
            else -> Page.Main
        }
    },
)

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
    statusStyle: StatusStyle,
    onToggle: (Feature, Boolean) -> Unit,
    onIntSetting: (IntSetting, Int) -> Unit,
    onLinesSetting: (LinesSetting, String) -> Unit,
    onRescan: () -> Unit,
    onSimulateRename: (pointId: String, on: Boolean) -> Unit,
    onStatusStyle: (StatusStyle) -> Unit,
    openStatus: Boolean = false,
    statusLaunchSeq: Int = 0,
    mineSnapshot: MineSnapshot? = null,
    onMultiChoiceSetting: (MultiChoiceSetting, String) -> Unit = { _, _ -> },
    onVisualSetting: (VisualSetting, String) -> Unit = { _, _ -> },
    openMineEditor: Boolean = false,
    mineEditorLaunchSeq: Int = 0,
    onExit: () -> Unit = {},
) {
    var page by rememberSaveable(stateSaver = PageSaver) {
        mutableStateOf(
            when {
                openMineEditor -> Page.MineEditor
                openStatus -> Page.Status
                else -> Page.Main
            },
        )
    }
    LaunchedEffect(statusLaunchSeq) {
        if (statusLaunchSeq > 0 && openStatus) page = Page.Status
    }
    LaunchedEffect(mineEditorLaunchSeq) {
        if (mineEditorLaunchSeq > 0 && openMineEditor) page = Page.MineEditor
    }
    val mainList = rememberLazyListState()
    val diagnostics = report?.diagnostics
    val state = ModuleState.of(link, diagnostics)
    var baseline by rememberSaveable(stateSaver = BaselineSaver) { mutableStateOf<Map<String, Boolean>?>(null) }
    val connected = link is Link.Connected
    LaunchedEffect(connected) {
        if (connected && baseline == null) baseline = restartBaseline(Features.all, link::isOn)
    }
    val pending = pendingRestart(Features.all, baseline, link::isOn)
    var dismissed by rememberSaveable(stateSaver = KeysSaver) { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(pending) {
        if (pending.isEmpty()) dismissed = emptySet()
    }
    val broken = (state as? ModuleState.Degraded)?.broken.orEmpty().map { it.feature.key }.toSet()
    MiuixTheme(
        controller = remember { ThemeController(ColorSchemeMode.System) },
        textStyles = remember { compactTextStyles() },
    ) {
        val mainScroll = MiuixScrollBehavior()
        val active = when (val current = page) {
            Page.Main -> Page.Main
            Page.Status -> if (report == null) Page.Main else current
            is Page.CategoryPage -> if (section(Features.all, current.category) == null) Page.Main else current
            Page.MineEditor -> current
        }
        val directStatus = openStatus && active is Page.Status
        val directMineEditor = openMineEditor && active is Page.MineEditor
        BackHandler(enabled = active is Page.MineEditor && !directMineEditor) {
            page = Page.CategoryPage(Category.MINE)
        }
        BackHandler(enabled = active !is Page.Main && active !is Page.MineEditor && !directStatus) { page = Page.Main }
        Box(Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = active,
                transitionSpec = {
                    if (targetState !is Page.Main) {
                        slideInHorizontally { it } + fadeIn() togetherWith slideOutHorizontally { -it / 4 } + fadeOut()
                    } else {
                        slideInHorizontally { -it / 4 } + fadeIn() togetherWith slideOutHorizontally { it } + fadeOut()
                    }
                },
                label = "page",
            ) { target ->
                when (target) {
                    Page.Main -> MainPage(
                        link = link,
                        diagnostics = diagnostics,
                        state = state,
                        broken = broken,
                        statusStyle = statusStyle,
                        list = mainList,
                        scroll = mainScroll,
                        onStatusStyle = onStatusStyle,
                        onOpenStatus = { page = Page.Status },
                        onOpenCategory = { page = Page.CategoryPage(it) },
                    )
                    Page.Status -> report?.let {
                        StatusPage(link, it, rescan, onBack = if (openStatus) onExit else { { page = Page.Main } }, onRescan, onSimulateRename)
                    }
                    is Page.CategoryPage -> section(Features.all, target.category)?.let { categorySection ->
                        CategoryDetailPage(
                            section = categorySection,
                            link = link,
                            broken = broken,
                            pending = pending,
                            onBack = { page = Page.Main },
                            onToggle = onToggle,
                            onIntSetting = onIntSetting,
                            onLinesSetting = onLinesSetting,
                            onMultiChoiceSetting = onMultiChoiceSetting,
                            onOpenMineEditor = { page = Page.MineEditor },
                        )
                    }
                    Page.MineEditor -> MinePurifyPage(
                        link = link,
                        snapshot = mineSnapshot ?: MineSnapshot.defaultTemplate(),
                        onBack = if (directMineEditor) onExit else { { page = Page.CategoryPage(Category.MINE) } },
                        onSaveHidden = { onVisualSetting(minePurifySetting, it) },
                    )
                }
            }
            val barPage = active is Page.Main || active is Page.CategoryPage
            if (barPage && pending.isNotEmpty() && pending != dismissed) {
                RestartBar(pending.size, { dismissed = pending }, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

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
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
        if (refused) Text(stringResource(R.string.lines_rejected), Modifier.padding(top = 8.dp), fontSize = 13.sp, color = MiuixTheme.colorScheme.error)
        val view = EntriesView(entries, typed, expanded)
        val summaryColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
        when {
            entries.isEmpty() -> Text(stringResource(R.string.lines_none), Modifier.padding(vertical = 16.dp), fontSize = 14.sp, color = summaryColor)
            view.filtering -> Text(stringResource(R.string.lines_matched, view.total, view.shown.size), Modifier.padding(top = 10.dp), fontSize = 12.sp, color = summaryColor)
            else -> Text(stringResource(R.string.lines_total, view.total), Modifier.padding(top = 10.dp), fontSize = 12.sp, color = summaryColor)
        }
        if (view.filtering && view.shown.isEmpty()) {
            Text(stringResource(R.string.lines_no_match), Modifier.padding(vertical = 12.dp), fontSize = 14.sp, color = summaryColor)
        } else if (view.shown.isNotEmpty()) {
            FlowRow(
                Modifier.padding(top = 10.dp).heightIn(max = CHIPS_MAX_HEIGHT).verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (entry in view.shown) {
                    EntryChip(entry, view.matchStart(entry), view.query.length, broken = setting.rejects(entry)) { draft = LinesSetting.text(entries - entry) }
                }
            }
        }
        if (view.toggles) {
            Text(
                if (expanded) stringResource(R.string.lines_collapse) else stringResource(R.string.lines_expand, view.total),
                Modifier.padding(top = 10.dp).clickable { expanded = !expanded },
                fontSize = 14.sp,
                color = MiuixTheme.colorScheme.primary,
            )
        }
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(stringResource(R.string.cancel), { editing = false }, Modifier.weight(1f))
            TextButton(
                stringResource(R.string.save),
                {
                    editing = false
                    onSave(LinesSetting.text(LinesSetting.added(entries, typed).takeUnless { setting.rejects(typed) } ?: entries))
                },
                Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

/**
 * One entry with a cross that removes it, the [matchLength] characters from [matchStart] highlighted when it is not -1.
 * A [broken] one, a regex that does not compile, is drawn in the error color.
 */
@Composable
private fun EntryChip(entry: String, matchStart: Int, matchLength: Int, broken: Boolean, onRemove: () -> Unit) {
    val color = if (broken) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface
    val highlight = SpanStyle(color = MiuixTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
    val label = buildAnnotatedString {
        append(entry)
        if (matchStart >= 0) addStyle(highlight, matchStart, matchStart + matchLength)
    }
    Row(
        Modifier
            .background(MiuixTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp))
            .clickable(onClick = onRemove)
            .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 14.sp, color = color)
        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.lines_remove, entry), Modifier.padding(start = 4.dp).size(16.dp), tint = color.copy(alpha = 0.6f))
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
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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

@Composable
private fun MainPage(
    link: Link,
    diagnostics: Diagnostics?,
    state: ModuleState,
    broken: Set<String>,
    statusStyle: StatusStyle,
    list: LazyListState,
    scroll: ScrollBehavior,
    onStatusStyle: (StatusStyle) -> Unit,
    onOpenStatus: () -> Unit,
    onOpenCategory: (Category) -> Unit,
) {
    val onOpen = onOpenStatus.takeIf { state is ModuleState.Working || state is ModuleState.Degraded }
    val groups = remember { sectionGroups(Features.all) }
    val name = stringResource(R.string.app_name)
    Scaffold(topBar = { TopAppBar(title = name, largeTitle = name, scrollBehavior = scroll) }) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().overScrollVertical().nestedScroll(scroll.nestedScrollConnection),
            state = list,
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
        ) {
            item("status") {
                when (statusStyle) {
                    StatusStyle.GLOW -> GlowStatus(state, onOpen)
                    StatusStyle.BENTO -> BentoStatus(state, diagnostics, onOpen)
                }
            }
            item("info") { InfoCard(link, diagnostics) }
            for (sectionGroup in groups) {
                item("group-title-${sectionGroup.group}") { SmallTitle(sectionGroup.title) }
                item("group-${sectionGroup.group}") {
                    Card(Modifier.padding(horizontal = 12.dp)) {
                        for (section in sectionGroup.sections) {
                            val enabledCount = if (link is Link.Connected) section.switchable.count { link.isOn(it) } else null
                            val brokenCount = section.features.count { it.key in broken }
                            val accent = section.category.accentColor()
                            ArrowPreference(
                                title = section.title,
                                summary = section.summary,
                                startAction = { CategoryIconBadge(section.category.icon(), accent, Modifier.padding(end = 14.dp)) },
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
            item("appearance-title") { SmallTitle(stringResource(R.string.appearance_title)) }
            item("appearance") {
                Card(Modifier.padding(horizontal = 12.dp)) {
                    SwitchPreference(
                        checked = statusStyle == StatusStyle.BENTO,
                        onCheckedChange = { onStatusStyle(if (it) StatusStyle.BENTO else StatusStyle.GLOW) },
                        title = stringResource(R.string.status_layout_title),
                        summary = stringResource(R.string.status_layout_summary),
                        startAction = { CategoryIconBadge(SettingsIcons.LayoutDashboard, appearanceAccentColor(), Modifier.padding(end = 14.dp)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryDetailPage(
    section: Section,
    link: Link,
    broken: Set<String>,
    pending: Set<String>,
    onBack: () -> Unit,
    onToggle: (Feature, Boolean) -> Unit,
    onIntSetting: (IntSetting, Int) -> Unit,
    onLinesSetting: (LinesSetting, String) -> Unit,
    onMultiChoiceSetting: (MultiChoiceSetting, String) -> Unit,
    onOpenMineEditor: () -> Unit,
) {
    Scaffold(topBar = { PageBar(section.title, onBack) }) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().overScrollVertical(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
        ) {
            item("rows") {
                Card(Modifier.padding(horizontal = 12.dp)) {
                    for (row in section.rows) {
                        when (row) {
                            is SettingRow.Toggle -> SwitchPreference(
                                checked = link.isOn(row.feature),
                                onCheckedChange = { onToggle(row.feature, it) },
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
                                selectedIndex = link.value(row.setting) - row.setting.values.first,
                                title = row.setting.title,
                                startAction = { FeatureLeadingIcon(SettingsIcons.ChoiceSetting, enabled = link is Link.Connected && link.isOn(row.feature)) },
                                enabled = link is Link.Connected && link.isOn(row.feature),
                                onSelectedIndexChange = { onIntSetting(row.setting, row.setting.values.first + it) },
                            )
                            is SettingRow.Lines -> LinesPreference(
                                setting = row.setting,
                                text = link.text(row.setting),
                                enabled = link is Link.Connected && link.isOn(row.feature),
                                onSave = { onLinesSetting(row.setting, it) },
                                startAction = { FeatureLeadingIcon(SettingsIcons.LinesSetting, enabled = link is Link.Connected && link.isOn(row.feature)) },
                            )
                            is SettingRow.MultiChoice -> MultiChoicePreference(
                                setting = row.setting,
                                text = link.text(row.setting),
                                enabled = link is Link.Connected && link.isOn(row.feature),
                                onSave = { onMultiChoiceSetting(row.setting, it) },
                                startAction = { FeatureLeadingIcon(SettingsIcons.MultiChoiceSetting, enabled = link is Link.Connected && link.isOn(row.feature)) },
                            )
                            is SettingRow.Visual -> ArrowPreference(
                                title = row.setting.title,
                                summary = row.setting.summary(link.text(row.setting)),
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

internal enum class Tone { Info, Good, Warn, Bad }

@Composable
internal fun Tone.color(): Color {
    val dark = isSystemInDarkTheme()
    return when (this) {
        Tone.Info -> MiuixTheme.colorScheme.primary
        Tone.Good -> if (dark) Color(0xFF3ED598) else Color(0xFF1FA463)
        Tone.Warn -> if (dark) Color(0xFFFFB540) else Color(0xFFE8920C)
        Tone.Bad -> MiuixTheme.colorScheme.error
    }
}

@Composable
private fun Tone.secondColor(): Color {
    val dark = isSystemInDarkTheme()
    return when (this) {
        Tone.Info -> if (dark) Color(0xFF7B87FF) else Color(0xFF5B6CF0)
        Tone.Good -> if (dark) Color(0xFF2EC4B6) else Color(0xFF0EA5A0)
        Tone.Warn -> if (dark) Color(0xFFF97316) else Color(0xFFE8590C)
        Tone.Bad -> if (dark) Color(0xFFF43F75) else Color(0xFFD92D6B)
    }
}

internal fun PointStatus.tone() = when (this) {
    is PointStatus.Installed -> Tone.Good
    is PointStatus.NotFound -> Tone.Warn
    is PointStatus.InstallFailed -> Tone.Bad
    PointStatus.Pending -> Tone.Info
}

internal class StatusLook(val tone: Tone, val title: String, val summary: String, val icon: ImageVector, val brief: String = summary)

@Composable
internal fun ModuleState.look(): StatusLook = when (this) {
    ModuleState.Inactive -> StatusLook(
        Tone.Bad,
        stringResource(R.string.state_inactive),
        stringResource(R.string.framework_disconnected_hint),
        Icons.Rounded.Close,
        stringResource(R.string.bento_inactive),
    )
    ModuleState.Waiting -> StatusLook(
        Tone.Info,
        stringResource(R.string.state_waiting),
        stringResource(R.string.state_waiting_hint),
        Icons.Rounded.Refresh,
        stringResource(R.string.bento_waiting),
    )
    ModuleState.Working -> StatusLook(Tone.Good, stringResource(R.string.state_working), stringResource(R.string.state_working_hint), Icons.Rounded.Check)
    is ModuleState.Degraded ->
        StatusLook(Tone.Warn, stringResource(R.string.state_degraded), stringResource(R.string.state_degraded_summary, broken.size), Icons.Rounded.Warning)
}

/** The label of the way into the status page: a call to action when something is wrong. */
@Composable
private fun ModuleState.openLabel() =
    stringResource(if (this is ModuleState.Degraded) R.string.status_open_details else R.string.status_page_title)

@Composable
private fun StatusCard(modifier: Modifier, onOpen: (() -> Unit)?, colors: CardColors = CardDefaults.defaultColors(), content: @Composable ColumnScope.() -> Unit) {
    if (onOpen == null) {
        Card(modifier, colors = colors, content = content)
    } else {
        Card(modifier, colors = colors, pressFeedbackType = PressFeedbackType.Sink, onClick = onOpen, content = content)
    }
}

@Composable
private fun BrokenLine() {
    WarnLine(stringResource(R.string.status_broken))
}

/** The features that need a restart of the host and whose switch differs from [baseline], the state when the module connected. */
internal fun pendingRestart(features: List<Feature>, baseline: Map<String, Boolean>?, isOn: (Feature) -> Boolean): Set<String> =
    if (baseline == null) emptySet() else features.filter { it.needsRestart && baseline[it.key]?.let { was -> was != isOn(it) } == true }.map { it.key }.toSet()

internal fun restartBaseline(features: List<Feature>, isOn: (Feature) -> Boolean): Map<String, Boolean> =
    features.filter { it.needsRestart }.associate { it.key to isOn(it) }

private val BaselineSaver = Saver<Map<String, Boolean>?, ArrayList<String>>(
    save = { map -> map?.let { ArrayList(it.map { (key, on) -> "$key=$on" }) } },
    restore = { saved -> saved.associate { it.substringBeforeLast('=') to it.substringAfterLast('=').toBoolean() } },
)

private val KeysSaver = Saver<Set<String>, ArrayList<String>>(save = { ArrayList(it) }, restore = { it.toSet() })

@Composable
private fun RowScope.RestartBadge(enabled: Boolean) {
    val color = Tone.Warn.color()
    val bgAlpha = if (isSystemInDarkTheme()) 0.22f else 0.14f
    Text(
        stringResource(R.string.restart_badge),
        Modifier
            .padding(end = 6.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .background(color.copy(alpha = bgAlpha), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        fontSize = 10.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = color,
    )
}

@Composable
private fun RestartBar(count: Int, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .fillMaxWidth()
            .background(Color(0xFF2B2B30), RoundedCornerShape(16.dp))
            .padding(start = 16.dp, top = 6.dp, end = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.restart_bar_text, count),
            Modifier.weight(1f),
            fontSize = 14.sp,
            color = Color.White,
        )
        TextButton(
            stringResource(R.string.restart_bar_dismiss),
            onDismiss,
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

@Composable
private fun GlowStatus(state: ModuleState, onOpen: (() -> Unit)?) {
    val look = state.look()
    val accent by animateColorAsState(look.tone.color(), tween(400))
    StatusCard(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), onOpen) {
        Row(Modifier.fillMaxWidth().glow(accent).padding(start = 18.dp, top = 20.dp, end = 18.dp, bottom = 20.dp)) {
            Column(Modifier.weight(1f)) {
                Text(look.title, fontSize = 30.sp, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
                Text(look.summary, Modifier.padding(top = 4.dp), fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                if (onOpen != null) {
                    val label = if (state is ModuleState.Degraded) accent else MiuixTheme.colorScheme.onSurfaceVariantSummary
                    Row(
                        Modifier.padding(top = 12.dp).background(label.copy(alpha = 0.13f), CircleShape).padding(start = 12.dp, top = 5.dp, end = 6.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(state.openLabel(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = label)
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, Modifier.size(16.dp), tint = label)
                    }
                }
            }
            StatusOrb(accent, look.icon, Modifier.padding(start = 12.dp))
        }
    }
}

private fun Modifier.glow(color: Color) = drawBehind {
    ellipse(color.copy(alpha = 0.36f), Offset(size.width, 0f), 0.95f * size.width, 1.2f * size.height, 0.62f)
    ellipse(color.copy(alpha = 0.13f), Offset(0f, 1.15f * size.height), 0.7f * size.width, 0.9f * size.height, 0.72f)
}

private fun DrawScope.ellipse(color: Color, center: Offset, radiusX: Float, radiusY: Float, fade: Float) {
    val squash = radiusY / radiusX
    withTransform({ scale(1f, squash, center) }) {
        drawRect(
            Brush.radialGradient(0f to color, fade to color.copy(alpha = 0f), center = center, radius = radiusX),
            topLeft = Offset(0f, center.y - center.y / squash),
            size = Size(size.width, size.height / squash),
        )
    }
}

@Composable
private fun StatusOrb(color: Color, icon: ImageVector, modifier: Modifier = Modifier) {
    Box(
        modifier.size(56.dp).shadow(12.dp, CircleShape, ambientColor = color, spotColor = color).background(color, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(30.dp), tint = Color.White)
    }
}

@Composable
private fun BentoStatus(state: ModuleState, diagnostics: Diagnostics?, onOpen: (() -> Unit)?) {
    val look = state.look()
    val accent by animateColorAsState(look.tone.color(), tween(400))
    val second by animateColorAsState(look.tone.secondColor(), tween(400))
    val hits = diagnostics?.let { hitsByCategory(it) }
    Row(Modifier.padding(12.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatusCard(Modifier.weight(1f).fillMaxHeight(), onOpen, CardDefaults.defaultColors(color = Color.Transparent)) {
            Column(Modifier.fillMaxSize().gradient(accent, second).padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Box(Modifier.size(42.dp).background(Color.White.copy(alpha = 0.22f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(look.icon, contentDescription = null, Modifier.size(24.dp), tint = Color.White)
                }
                Column(Modifier.padding(top = 24.dp)) {
                    Text(look.title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(look.brief, Modifier.padding(top = 4.dp), fontSize = 13.sp, color = Color.White.copy(alpha = 0.9f))
                    if (onOpen != null) {
                        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(state.openLabel(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, Modifier.size(14.dp), tint = Color.White)
                        }
                    }
                }
            }
        }
        Card(Modifier.weight(1f).fillMaxHeight()) {
            Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Caption(stringResource(R.string.bento_hits))
                    Text(
                        hits?.sumOf { it.second }?.toString() ?: stringResource(R.string.value_none),
                        Modifier.padding(top = 4.dp),
                        fontSize = 32.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                }
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (hits == null) Caption(stringResource(R.string.bento_no_data))
                    for ((category, count) in hits.orEmpty()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Caption(category.title)
                            Text(count.toString(), fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }
    }
}

private fun hitsByCategory(diagnostics: Diagnostics): List<Pair<Category, Int>> =
    diagnostics.features.mapNotNull { report ->
        val hits = (report.status as? HookStatus.Active)?.hits ?: return@mapNotNull null
        val category = Features.byKey(report.key)?.category ?: return@mapNotNull null
        category to hits
    }.groupBy({ it.first }, { it.second }).map { (category, counts) -> category to counts.sum() }.sortedByDescending { it.second }

private fun Modifier.gradient(from: Color, to: Color) = drawBehind {
    val direction = Offset(0.342f, 0.940f)
    val half = (size.width * direction.x + size.height * direction.y) / 2
    drawRect(Brush.linearGradient(listOf(from, to), start = center - direction * half, end = center + direction * half))
}

@Composable
private fun Caption(text: String) {
    Text(text, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
}

@Composable
internal fun StatusDot(color: Color) {
    Box(Modifier.padding(end = 4.dp).size(10.dp).background(color, CircleShape))
}

@Composable
private fun InfoCard(link: Link, diagnostics: Diagnostics?) {
    SpecCard(
        Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
        stringResource(R.string.info_module) to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
        stringResource(R.string.info_framework) to when (link) {
            is Link.Connected -> stringResource(R.string.framework_version, link.info.name, link.info.version, link.info.api)
            Link.Disconnected -> stringResource(R.string.info_not_connected)
        },
        stringResource(R.string.bilibili) to
            if (diagnostics == null) stringResource(R.string.info_no_report) else diagnostics.host ?: stringResource(R.string.info_host_unknown),
    )
}

@Composable
internal fun SpecCard(modifier: Modifier, vararg rows: Pair<String, String>) {
    Card(modifier) {
        rows.forEachIndexed { i, (label, value) ->
            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 18.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                Text(
                    value,
                    Modifier.weight(1f).padding(start = 24.dp),
                    fontSize = 12.5.sp,
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.End,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}
