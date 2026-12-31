package io.github.bilienhancer.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.withResumed
import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.R
import io.github.bilienhancer.core.Apk
import io.github.bilienhancer.core.CategoryGroup
import io.github.bilienhancer.core.NoteBlock
import io.github.bilienhancer.core.NoteSpan
import io.github.bilienhancer.core.Release
import io.github.bilienhancer.core.Spacing
import io.github.bilienhancer.net.ReleaseHttp
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

sealed interface UpdateState {
    data object Unchecked : UpdateState
    data object Checking : UpdateState
    data object Latest : UpdateState
    data class Found(val release: Release) : UpdateState
    data class Failed(val reason: String) : UpdateState
}

/** How far the installation of a found release is. */
sealed interface InstallState {
    data object None : InstallState
    data class Running(val step: InstallStep) : InstallState
    data class Failed(val reason: String) : InstallState
}

/** Looks for a newer version of the module and installs it. A view model, so turning the screen neither asks again nor loses the answer. */
class Updates(
    private val prefs: SharedPreferences,
    private val installer: ApkInstaller,
    internal val installed: String = BuildConfig.VERSION_NAME,
    private val fetch: () -> Release = ReleaseHttp::latest,
) : ViewModel() {
    var state by mutableStateOf<UpdateState>(UpdateState.Unchecked)
        private set

    /** Whether the dialog about the found release is up. Apart from [state], so the dialog keeps its text while it leaves. */
    var offering by mutableStateOf(false)
        private set

    var install by mutableStateOf<InstallState>(InstallState.None)
        private set

    private var installing: Job? = null

    /** Held until a cancelled installation is all gone, as its download can go on reading for a while. */
    private val oneInstall = Mutex()

    /** The system's page is opened once by itself. After that only the person's tap opens it again. */
    private var asked = false

    var automatic by mutableStateOf(prefs.getBoolean(KEY_AUTOMATIC, false))
        private set

    private var homeShown = false

    fun onHomeShown() {
        if (homeShown) return
        homeShown = true
        if (automatic) check()
    }

    fun changeAutomatic(on: Boolean) {
        automatic = on
        prefs.edit { putBoolean(KEY_AUTOMATIC, on) }
    }

    fun check() {
        if (state == UpdateState.Checking) return
        state = UpdateState.Checking
        viewModelScope.launch {
            state = try {
                val release = withContext(Dispatchers.IO) { fetch() }
                if (release.isNewerThan(installed)) UpdateState.Found(release) else UpdateState.Latest
            } catch (e: IOException) {
                AppLog.warn("update check failed", e)
                UpdateState.Failed(e.message ?: e.javaClass.simpleName)
            }
            offering = state is UpdateState.Found
        }
    }

    /** Shows the installation that is under way, or else asks GitHub. */
    fun onRowClick() {
        if (install == InstallState.None) check() else offering = true
    }

    fun install(apk: Apk) {
        if (install is InstallState.Running) return
        install = InstallState.Running(InstallStep.Downloading(0))
        asked = false
        installing = viewModelScope.launch {
            val end = try {
                oneInstall.withLock { installer.install(apk).collect { install = InstallState.Running(it) } }
                InstallState.None
            } catch (e: IOException) {
                AppLog.warn("update not installed", e)
                InstallState.Failed(e.message ?: e.javaClass.simpleName)
            }
            // A cancelled one can still fail by itself, and [install] may be about the next one by then.
            ensureActive()
            install = end
        }
    }

    /** The system's page did not open. */
    fun onAskFailed(reason: String) {
        installing?.cancel()
        install = InstallState.Failed(reason)
    }

    /** Whether this is the first call for the installation under way. */
    fun firstAsk(): Boolean = !asked.also { asked = true }

    /** Hides the dialog. An installation goes on without it. */
    fun dismiss() {
        offering = false
        if (install is InstallState.Failed) install = InstallState.None
    }

    fun cancel() {
        installing?.cancel()
        install = InstallState.None
        dismiss()
    }

    companion object {
        const val PREFS = "updates"
        private const val KEY_AUTOMATIC = "automatic"
    }
}

@Composable
internal fun UpdateRows(updates: Updates) {
    val accent = appearanceAccentColor()
    val badge = Modifier.padding(end = (Spacing.PART - MIUIX_START_GAP).dp)
    ArrowPreference(
        title = stringResource(R.string.update_check_title),
        summary = installSummary(updates.install) ?: when (val state = updates.state) {
            UpdateState.Unchecked -> stringResource(R.string.update_installed, BuildConfig.VERSION_NAME)
            UpdateState.Checking -> stringResource(R.string.update_checking)
            UpdateState.Latest -> stringResource(R.string.update_latest, BuildConfig.VERSION_NAME)
            is UpdateState.Found -> stringResource(R.string.update_found, state.release.version)
            is UpdateState.Failed -> stringResource(R.string.update_failed, state.reason)
        },
        startAction = { CategoryIconBadge(SettingsIcons.RotateCw, accent, badge) },
        onClick = updates::onRowClick,
    )
    SwitchPreference(
        checked = updates.automatic,
        onCheckedChange = updates::changeAutomatic,
        title = stringResource(R.string.update_automatic_title),
        summary = stringResource(R.string.update_automatic_summary),
        startAction = { CategoryIconBadge(SettingsIcons.Power, accent, badge) },
    )
}

@Composable
private fun installSummary(install: InstallState): String? = when (install) {
    InstallState.None -> null
    is InstallState.Running -> when (val step = install.step) {
        is InstallStep.Downloading -> stringResource(R.string.update_downloading, step.percent)
        is InstallStep.Confirm -> stringResource(R.string.update_unconfirmed)
    }
    is InstallState.Failed -> stringResource(R.string.update_install_failed, install.reason)
}

/** Belongs outside a lazy list, as [ImportDialog] does. */
@Composable
internal fun UpdateDialog(updates: Updates) {
    val context = LocalContext.current
    val release = (updates.state as? UpdateState.Found)?.release
    val install = updates.install
    val confirm = (install as? InstallState.Running)?.step as? InstallStep.Confirm
    val noInstaller = stringResource(R.string.update_no_installer)
    val ask = { intent: Intent ->
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            AppLog.warn("no page to confirm the update", e)
            updates.onAskFailed(noInstaller)
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (confirm != null) {
        // The system drops a page opened from the background, so it waits for the person to come back.
        LaunchedEffect(confirm) { lifecycle.withResumed { if (updates.firstAsk()) ask(confirm.ask) } }
    }
    OverlayDialog(
        show = updates.offering && release != null,
        onDismissRequest = updates::dismiss,
    ) {
        if (release == null) return@OverlayDialog
        Column(Modifier.fillMaxWidth()) {
            UpdateHeader(release, updates.installed)
            if (release.notes.isNotEmpty()) {
                UpdateNotes(
                    notes = release.notes,
                    onOpenUrl = { openUrl(context, it) },
                    modifier = Modifier
                        .padding(top = Spacing.PART.dp)
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 480.dp),
                )
            }
            if (install is InstallState.Failed) {
                Text(
                    stringResource(R.string.update_install_failed, install.reason),
                    Modifier.padding(top = Spacing.PART.dp),
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.error,
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = Spacing.INSET.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.PART.dp)) {
                val browse = {
                    openUrl(context, release.apk?.url ?: release.page)
                    updates.dismiss()
                }
                if (install is InstallState.Failed) {
                    TextButton(stringResource(R.string.update_browser), browse, Modifier.weight(1f))
                } else {
                    TextButton(stringResource(R.string.cancel), updates::cancel, Modifier.weight(1f))
                }
                val apk = release.apk
                val downloading = (install as? InstallState.Running)?.step as? InstallStep.Downloading
                TextButton(
                    when {
                        apk == null -> stringResource(R.string.update_browser)
                        downloading != null -> stringResource(R.string.update_downloading, downloading.percent)
                        confirm != null -> stringResource(R.string.update_confirm)
                        install is InstallState.Failed -> stringResource(R.string.update_retry)
                        else -> stringResource(R.string.update_install)
                    },
                    {
                        when {
                            apk == null -> browse()
                            confirm != null -> ask(confirm.ask)
                            else -> updates.install(apk)
                        }
                    },
                    Modifier.weight(1f),
                    enabled = downloading == null,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}

private enum class NoteTag { ADDED, FIXED }

private const val HEADING_ADDED = "新功能"
private const val HEADING_FIXED = "修复"

@Composable
private fun UpdateHeader(release: Release, installed: String) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.PART.dp),
    ) {
        AppIcon(52.dp, 15.dp)
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.TIGHT.dp)) {
            Text(
                stringResource(R.string.update_found, release.version),
                fontSize = 20.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
            )
            val apk = release.apk
            val subtitle = if (apk != null) {
                stringResource(R.string.update_current_with_size, installed, Formatter.formatShortFileSize(LocalContext.current, apk.size))
            } else {
                stringResource(R.string.update_current, installed)
            }
            Text(
                subtitle,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
private fun UpdateNotes(notes: List<NoteBlock>, onOpenUrl: (String) -> Unit, modifier: Modifier = Modifier) {
    val scroll = rememberScrollState()
    val canScrollDown by remember { derivedStateOf { scroll.canScrollForward } }
    val primary = MiuixTheme.colorScheme.onSurface
    val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val linkColor = CategoryGroup.GENERAL.accentColor()
    val fadeHeight = 28.dp

    Column(
        modifier
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                if (canScrollDown) {
                    val fadePx = fadeHeight.toPx().coerceAtMost(size.height)
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Black,
                            1f to Color.Transparent,
                            startY = size.height - fadePx,
                            endY = size.height,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
            }
            .verticalScroll(scroll),
    ) {
        var currentTag: NoteTag? = null
        var seenHeading = false
        var hasContent = false
        var previousWasCompactItem = false

        for (block in notes) {
            when (block) {
                is NoteBlock.Heading -> {
                    seenHeading = true
                    previousWasCompactItem = false
                    when (block.text) {
                        HEADING_ADDED -> currentTag = NoteTag.ADDED
                        HEADING_FIXED -> currentTag = NoteTag.FIXED
                        else -> {
                            currentTag = null
                            val top = if (hasContent) Spacing.INSET.dp else 0.dp
                            Text(
                                block.text,
                                Modifier.padding(top = top, bottom = Spacing.RELATED.dp),
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = secondary,
                            )
                            hasContent = true
                        }
                    }
                }

                is NoteBlock.Paragraph -> {
                    previousWasCompactItem = false
                    if (isLinksOnly(block.spans)) {
                        LinksRow(block.spans, linkColor, onOpenUrl)
                    } else if (!seenHeading) {
                        val top = if (hasContent) Spacing.RELATED.dp else 0.dp
                        RichNoteText(
                            spans = block.spans,
                            baseColor = primary,
                            boldColor = primary,
                            linkColor = linkColor,
                            fontSize = 14.sp,
                            lineHeight = 22.sp,
                            onOpenUrl = onOpenUrl,
                            modifier = Modifier.padding(top = top),
                        )
                    } else {
                        val top = if (hasContent) Spacing.PART.dp else 0.dp
                        RichNoteText(
                            spans = block.spans,
                            baseColor = secondary,
                            boldColor = primary,
                            linkColor = linkColor,
                            fontSize = 13.5.sp,
                            lineHeight = 21.5.sp,
                            onOpenUrl = onOpenUrl,
                            modifier = Modifier.padding(top = top),
                        )
                    }
                    hasContent = true
                }

                is NoteBlock.Item -> {
                    val tag = if (block.level == 0) currentTag else null
                    val compact = block.title == null && tag == null
                    val top = when {
                        !hasContent -> 0.dp
                        compact && previousWasCompactItem -> Spacing.RELATED.dp
                        previousWasCompactItem -> Spacing.INSET.dp
                        compact -> 0.dp
                        else -> Spacing.INSET.dp
                    }
                    val indent = (block.level * Spacing.INSET).dp
                    UpdateNoteItem(
                        item = block,
                        tag = tag,
                        primary = primary,
                        secondary = secondary,
                        linkColor = linkColor,
                        onOpenUrl = onOpenUrl,
                        modifier = Modifier.padding(start = indent, top = top),
                    )
                    hasContent = true
                    previousWasCompactItem = compact
                }
            }
        }
    }
}

@Composable
private fun UpdateNoteItem(
    item: NoteBlock.Item,
    tag: NoteTag?,
    primary: Color,
    secondary: Color,
    linkColor: Color,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (item.title != null) {
        Column(modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
                if (tag != null) NoteTagBadge(tag, Modifier.alignByBaseline())
                if (item.ordinal != null) {
                    Text(
                        "${item.ordinal}.",
                        Modifier.alignByBaseline(),
                        fontSize = 15.sp,
                        lineHeight = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = secondary,
                    )
                }
                Text(
                    item.title,
                    Modifier.alignByBaseline(),
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = primary,
                )
            }
            RichNoteText(
                spans = item.body,
                baseColor = secondary,
                boldColor = primary,
                linkColor = linkColor,
                fontSize = 13.5.sp,
                lineHeight = 21.5.sp,
                onOpenUrl = onOpenUrl,
                modifier = Modifier.padding(top = Spacing.TIGHT.dp),
            )
        }
    } else {
        Row(
            modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp),
        ) {
            when {
                tag != null -> NoteTagBadge(tag, Modifier.alignByBaseline())
                item.ordinal != null -> Text(
                    "${item.ordinal}.",
                    Modifier.alignByBaseline(),
                    fontSize = 13.5.sp,
                    lineHeight = 21.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = secondary,
                )
                else -> Text(
                    "•",
                    Modifier.alignByBaseline(),
                    fontSize = 13.5.sp,
                    lineHeight = 21.5.sp,
                    color = secondary,
                )
            }
            RichNoteText(
                spans = item.body,
                baseColor = if (tag != null) primary else secondary,
                boldColor = primary,
                linkColor = linkColor,
                fontSize = if (tag != null) 14.sp else 13.5.sp,
                lineHeight = 21.5.sp,
                onOpenUrl = onOpenUrl,
                modifier = Modifier.weight(1f).alignByBaseline(),
            )
        }
    }
}

@Composable
private fun NoteTagBadge(tag: NoteTag, modifier: Modifier = Modifier) {
    val accent = when (tag) {
        NoteTag.ADDED -> CategoryGroup.GENERAL.accentColor()
        NoteTag.FIXED -> appearanceAccentColor()
    }
    val bgAlpha = if (isSystemInDarkTheme()) 0.14f else 0.10f
    val label = stringResource(
        when (tag) {
            NoteTag.ADDED -> R.string.update_tag_added
            NoteTag.FIXED -> R.string.update_tag_fixed
        },
    )
    Box(
        modifier
            .defaultMinSize(minHeight = BADGE_HEIGHT)
            .background(accent.copy(alpha = bgAlpha), RoundedCornerShape(6.dp))
            .padding(horizontal = Spacing.RELATED.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = accent,
        )
    }
}

@Composable
private fun LinksRow(spans: List<NoteSpan>, linkColor: Color, onOpenUrl: (String) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalArrangement = Arrangement.Center,
    ) {
        for (span in spans) {
            val url = span.url
            if (url != null) {
                Text(
                    span.text,
                    Modifier.alignByBaseline().clickable { onOpenUrl(url) }.padding(vertical = Spacing.PART.dp),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = if (span.bold) FontWeight.SemiBold else null,
                    color = linkColor,
                )
            } else {
                Text(
                    span.text,
                    Modifier.alignByBaseline().padding(vertical = Spacing.PART.dp),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = linkColor,
                )
            }
        }
    }
}

@Composable
private fun RichNoteText(
    spans: List<NoteSpan>,
    baseColor: Color,
    boldColor: Color,
    linkColor: Color,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val annotated = buildAnnotatedString {
        for (span in spans) {
            val weight = if (span.bold) FontWeight.SemiBold else null
            val url = span.url
            if (url != null) {
                val style = SpanStyle(color = linkColor, fontWeight = weight)
                withLink(LinkAnnotation.Url(url, TextLinkStyles(style)) { onOpenUrl(url) }) {
                    append(span.text)
                }
            } else if (span.bold) {
                withStyle(SpanStyle(color = boldColor, fontWeight = FontWeight.SemiBold)) {
                    append(span.text)
                }
            } else {
                append(span.text)
            }
        }
    }
    Text(annotated, modifier, fontSize = fontSize, lineHeight = lineHeight, color = baseColor)
}

private fun isLinksOnly(spans: List<NoteSpan>): Boolean =
    spans.any { it.url != null } && spans.all { it.url != null || it.text.all { ch -> ch.isWhitespace() || ch == '·' || ch == '|' || ch == '/' } }
