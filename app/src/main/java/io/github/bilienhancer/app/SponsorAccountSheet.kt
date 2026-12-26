package io.github.bilienhancer.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bilienhancer.core.AccountSetting
import io.github.bilienhancer.core.Contributor
import io.github.bilienhancer.core.PrivateId
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.Sent
import io.github.bilienhancer.core.Spacing
import io.github.bilienhancer.core.SponsorApi
import io.github.bilienhancer.net.SponsorHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private sealed interface AccountSubDialog {
    data object None : AccountSubDialog
    data object Username : AccountSubDialog
    data object ShowPrivateId : AccountSubDialog
    data object ChangePrivateId : AccountSubDialog
    data class ConfirmChange(val newId: String) : AccountSubDialog
}

private val SubDialogSaver = Saver<AccountSubDialog, ArrayList<String>>(
    save = { dialog ->
        when (dialog) {
            AccountSubDialog.None -> arrayListOf("none")
            AccountSubDialog.Username -> arrayListOf("username")
            AccountSubDialog.ShowPrivateId -> arrayListOf("show")
            AccountSubDialog.ChangePrivateId -> arrayListOf("change")
            is AccountSubDialog.ConfirmChange -> arrayListOf("confirm", dialog.newId)
        }
    },
    restore = { saved ->
        when (saved.firstOrNull()) {
            "username" -> AccountSubDialog.Username
            "show" -> AccountSubDialog.ShowPrivateId
            "change" -> AccountSubDialog.ChangePrivateId
            "confirm" -> AccountSubDialog.ConfirmChange(saved[1])
            else -> AccountSubDialog.None
        }
    },
)

private sealed interface AccountStats {
    data object Loading : AccountStats
    data class Loaded(val publicId: String, val info: Contributor) : AccountStats
    data class Failed(val publicId: String, val error: String) : AccountStats
}

@Composable
internal fun SponsorAccountPreference(
    setting: AccountSetting,
    storedPrivateId: String,
    enabled: Boolean,
    onSavePrivateId: (id: String, onlyIfUnset: Boolean, done: (PutResult) -> Unit) -> Unit,
    startAction: (@Composable () -> Unit)? = null,
) {
    val appContext = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var showMain by rememberSaveable { mutableStateOf(false) }
    var subDialog by rememberSaveable(stateSaver = SubDialogSaver) { mutableStateOf<AccountSubDialog>(AccountSubDialog.None) }
    // Empty for a moment after Android rebuilt the page: buttons that use the id wait for it.
    var activeId by remember(storedPrivateId) { mutableStateOf(storedPrivateId.trim()) }
    var reloadSeq by remember { mutableIntStateOf(0) }
    var stats by remember { mutableStateOf<AccountStats>(AccountStats.Loading) }
    SideEffect { PrivateId.remember(activeId) }

    ArrowPreference(
        title = setting.title,
        summary = setting.summary,
        startAction = startAction,
        enabled = enabled,
        onClick = {
            // Conditional, so neither a generated id nor a stale one replaces an id imported while this page was showing.
            val id = storedPrivateId.trim().ifEmpty { activeId.trim() }.ifEmpty { PrivateId.random() }
            onSavePrivateId(id, true) { result ->
                activeId = result.kept?.trim() ?: if (result.saved) id else return@onSavePrivateId
                reloadSeq++
                showMain = true
            }
        },
    )

    // Structured concurrency: cancels stale fetches automatically when activeId/reloadSeq/showMain changes.
    LaunchedEffect(showMain, activeId, reloadSeq) {
        if (!showMain || activeId.isEmpty()) return@LaunchedEffect
        val targetId = activeId
        stats = AccountStats.Loading
        val (publicId, result) = withContext(Dispatchers.IO) {
            val pub = PrivateId.publicId(targetId)
            pub to SponsorHttp.api.contributor(pub)
        }
        stats = result.fold(
            onSuccess = { AccountStats.Loaded(publicId, it) },
            onFailure = { AccountStats.Failed(publicId, SponsorApi.redact(it.message ?: it.javaClass.simpleName, targetId)) },
        )
    }

    OverlayDialog(
        show = showMain,
        title = setting.title,
        onDismissRequest = { showMain = false },
    ) {
        val summaryColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Spacing.PART.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
                AnimatedContent(stats, Modifier.fillMaxWidth(), label = "stats") { current ->
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
                        when (current) {
                            AccountStats.Loading -> WaitingText("正在查询你的贡献…")
                            is AccountStats.Failed -> {
                                Text("没有查到你的贡献：${current.error}", fontSize = 14.sp, color = MiuixTheme.colorScheme.error)
                                Text("公开 ID：${current.publicId}", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = summaryColor)
                            }
                            is AccountStats.Loaded -> {
                                Text(current.info.describe(), fontSize = 14.sp)
                                Text("公开 ID：${current.publicId}", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = summaryColor)
                            }
                        }
                    }
                }
                if (PrivateId.isWeak(activeId)) {
                    Text(PrivateId.WEAK_NOTE, fontSize = 12.5.sp, color = Tone.Warn.color())
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
                    TextButton(
                        "复制公开 ID",
                        onClick = {
                            val idToHash = activeId
                            scope.launch {
                                val pub = withContext(Dispatchers.Default) { PrivateId.publicId(idToHash) }
                                appContext.copy(pub, "公开 ID 已复制")
                            }
                        },
                        modifier = Modifier.weight(1f),
                        enabled = activeId.isNotEmpty(),
                    )
                    TextButton(
                        "设置用户名",
                        onClick = { subDialog = AccountSubDialog.Username },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
                    TextButton(
                        "查看私人 ID",
                        onClick = { subDialog = AccountSubDialog.ShowPrivateId },
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        "更换私人 ID",
                        onClick = { subDialog = AccountSubDialog.ChangePrivateId },
                        modifier = Modifier.weight(1f),
                    )
                }
                TextButton(
                    "关闭",
                    onClick = { showMain = false },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    UsernameSubDialog(
        show = subDialog is AccountSubDialog.Username,
        privateId = activeId,
        onDismiss = { subDialog = AccountSubDialog.None },
        onUpdated = { reloadSeq++ },
    )

    PrivateIdSubDialog(
        show = subDialog is AccountSubDialog.ShowPrivateId,
        privateId = activeId,
        onDismiss = { subDialog = AccountSubDialog.None },
    )

    ChangePrivateIdSubDialog(
        show = subDialog is AccountSubDialog.ChangePrivateId,
        currentId = activeId,
        onDismiss = { subDialog = AccountSubDialog.None },
        onRequestConfirm = { subDialog = AccountSubDialog.ConfirmChange(it) },
    )

    val confirm = subDialog as? AccountSubDialog.ConfirmChange
    // A save that ends after the page was rebuilt answers the old page, so the new one closes its dialog itself.
    LaunchedEffect(confirm, storedPrivateId) {
        if (confirm != null && confirm.newId == storedPrivateId.trim()) subDialog = AccountSubDialog.None
    }
    ConfirmChangeSubDialog(
        show = confirm != null,
        currentId = activeId,
        newId = confirm?.newId.orEmpty(),
        onDismiss = { subDialog = AccountSubDialog.None },
        onApply = { newId ->
            onSavePrivateId(newId, false) { result ->
                if (!result.saved) return@onSavePrivateId
                activeId = newId
                subDialog = AccountSubDialog.None
                reloadSeq++
                Toast.makeText(appContext, "私人 ID 换好了", Toast.LENGTH_SHORT).show()
            }
        },
    )
}

@Composable
private fun UsernameSubDialog(
    show: Boolean,
    privateId: String,
    onDismiss: () -> Unit,
    onUpdated: () -> Unit,
) {
    val appContext = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var busy by remember(show) { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(show) {
        if (!show) {
            name = ""
            error = null
        }
    }

    OverlayDialog(show = show, title = "设置用户名", onDismissRequest = { if (!busy) onDismiss() }) {
        TextField(
            value = name,
            onValueChange = {
                name = it
                error = null
            },
            label = "1 到 64 个字",
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(it, Modifier.padding(top = Spacing.RELATED.dp), fontSize = 13.sp, color = MiuixTheme.colorScheme.error) }
        Row(Modifier.padding(top = Spacing.PART.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
            TextButton("取消", { if (!busy) onDismiss() }, Modifier.weight(1f), enabled = !busy)
            TextButton(
                if (busy) "正在发送…" else "保存",
                onClick = {
                    val trimmed = name.trim()
                    when {
                        trimmed.length !in 1..64 -> error = "要有 1 到 64 个字"
                        PrivateId.isIn(trimmed) -> error = PrivateId.EXPOSED_NOTE
                        else -> {
                            busy = true
                            scope.launch {
                                val sent = withContext(Dispatchers.IO) { SponsorHttp.api.rename(trimmed, privateId) }
                                busy = false
                                error = sent.problem
                                if (sent == Sent.Accepted) {
                                    Toast.makeText(appContext, "用户名已发出，过一会儿生效", Toast.LENGTH_LONG).show()
                                    onUpdated()
                                    onDismiss()
                                }
                            }
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                enabled = !busy && privateId.isNotEmpty(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

@Composable
private fun PrivateIdSubDialog(
    show: Boolean,
    privateId: String,
    onDismiss: () -> Unit,
) {
    val appContext = LocalContext.current.applicationContext
    OverlayDialog(
        show = show,
        title = "你的私人 ID",
        summary = PrivateId.SECRET_NOTE,
        onDismissRequest = onDismiss,
    ) {
        Text(privateId, fontSize = 13.5.sp, fontFamily = FontFamily.Monospace)
        Row(Modifier.padding(top = Spacing.PART.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
            TextButton("关闭", onDismiss, Modifier.weight(1f))
            TextButton(
                "复制",
                onClick = {
                    appContext.copy(privateId, PrivateId.COPIED_NOTE, secret = true)
                    onDismiss()
                },
                modifier = Modifier.weight(1f),
                enabled = privateId.isNotEmpty(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

@Composable
private fun ChangePrivateIdSubDialog(
    show: Boolean,
    currentId: String,
    onDismiss: () -> Unit,
    onRequestConfirm: (String) -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(show) {
        if (!show) {
            typed = ""
            error = null
        }
    }

    OverlayDialog(
        show = show,
        title = "更换私人 ID",
        summary = PrivateId.IMPORT_NOTE,
        onDismissRequest = onDismiss,
    ) {
        TextField(
            value = typed,
            onValueChange = {
                typed = it
                error = null
            },
            label = "别处的私人 ID",
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(it, Modifier.padding(top = Spacing.RELATED.dp), fontSize = 13.sp, color = MiuixTheme.colorScheme.error) }
        Row(Modifier.padding(top = Spacing.PART.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
            TextButton(
                "随机生成",
                onClick = { onRequestConfirm(PrivateId.random()) },
                modifier = Modifier.weight(1f),
            )
            TextButton("取消", onDismiss, Modifier.weight(1f))
            TextButton(
                "保存",
                onClick = {
                    val id = typed.trim()
                    error = PrivateId.fault(id)
                    if (id == currentId) onDismiss() else if (error == null) onRequestConfirm(id)
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

@Composable
private fun ConfirmChangeSubDialog(
    show: Boolean,
    currentId: String,
    newId: String,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit,
) {
    val appContext = LocalContext.current.applicationContext
    OverlayDialog(show = show, title = "确认更换私人 ID", onDismissRequest = onDismiss) {
        Text(PrivateId.CHANGE_NOTE, fontSize = 14.sp)
        if (show && PrivateId.isWeak(newId)) {
            Text(PrivateId.WEAK_NOTE, Modifier.padding(top = Spacing.RELATED.dp), fontSize = 12.5.sp, color = Tone.Warn.color())
        }
        Row(Modifier.padding(top = Spacing.PART.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
            TextButton(
                "复制旧 ID",
                onClick = { appContext.copy(currentId, PrivateId.COPIED_NOTE, secret = true) },
                modifier = Modifier.weight(1f),
                enabled = currentId.isNotEmpty(),
            )
            TextButton("取消", onDismiss, Modifier.weight(1f))
            TextButton(
                "确认更换",
                onClick = { onApply(newId) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

/** Copies [text] and says [done]. Android keeps a [secret] out of its clipboard preview. */
private fun Context.copy(text: String, done: String, secret: Boolean = false) {
    val clip = ClipData.newPlainText("BiliEnhancer", text)
    // ClipDescription.EXTRA_IS_SENSITIVE, which Android only names from 13 on.
    if (secret) clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    Toast.makeText(this, done, Toast.LENGTH_SHORT).show()
}
