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
import io.github.bilienhancer.core.IdChangeCheck
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.SponsorApi
import io.github.bilienhancer.core.SponsorContributor
import io.github.bilienhancer.core.SponsorUserInfo
import io.github.bilienhancer.core.Spacing
import io.github.bilienhancer.core.UserIdCheck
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

private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

private sealed interface AccountSubDialog {
    data object None : AccountSubDialog
    data object Username : AccountSubDialog
    data object ShowPrivateId : AccountSubDialog
    data object ChangePrivateId : AccountSubDialog
    data class ConfirmChange(val newId: String, val warning: String?) : AccountSubDialog
}

private val SubDialogSaver = Saver<AccountSubDialog, ArrayList<String>>(
    save = { dialog ->
        when (dialog) {
            AccountSubDialog.None -> arrayListOf("none")
            AccountSubDialog.Username -> arrayListOf("username")
            AccountSubDialog.ShowPrivateId -> arrayListOf("show")
            AccountSubDialog.ChangePrivateId -> arrayListOf("change")
            is AccountSubDialog.ConfirmChange -> arrayListOf("confirm", dialog.newId, dialog.warning.orEmpty())
        }
    },
    restore = { saved ->
        when (saved.firstOrNull()) {
            "username" -> AccountSubDialog.Username
            "show" -> AccountSubDialog.ShowPrivateId
            "change" -> AccountSubDialog.ChangePrivateId
            "confirm" -> saved.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let {
                AccountSubDialog.ConfirmChange(it, saved.getOrNull(2)?.takeIf { w -> w.isNotEmpty() })
            } ?: AccountSubDialog.None
            else -> AccountSubDialog.None
        }
    },
)

private sealed interface AccountStats {
    data object Loading : AccountStats
    data class Loaded(val publicId: String, val info: SponsorUserInfo) : AccountStats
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
    var activeId by remember(storedPrivateId) { mutableStateOf(storedPrivateId.trim()) }
    var reloadSeq by remember { mutableIntStateOf(0) }
    var stats by remember { mutableStateOf<AccountStats>(AccountStats.Loading) }

    ArrowPreference(
        title = setting.title,
        summary = setting.summary,
        startAction = startAction,
        enabled = enabled,
        onClick = {
            // Conditional, so neither a generated id nor a stale one replaces an id imported while this page was showing.
            val id = storedPrivateId.trim().ifEmpty { activeId.trim() }.ifEmpty { SponsorContributor.generateUserId() }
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
            val pub = SponsorContributor.publicUserId(targetId)
            pub to SponsorHttp.getUserInfo(pub)
        }
        stats = result.fold(
            onSuccess = { AccountStats.Loaded(publicId, it) },
            onFailure = { AccountStats.Failed(publicId, redactAccountError(it.message, targetId)) },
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
                            AccountStats.Loading -> WaitingText("正在获取贡献统计…")
                            is AccountStats.Failed -> {
                                Text("获取失败：${current.error}", fontSize = 14.sp, color = MiuixTheme.colorScheme.error)
                                Text("公开 ID：${current.publicId}", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = summaryColor)
                            }
                            is AccountStats.Loaded -> {
                                Text(SponsorContributor.formatUserInfo(current.info), fontSize = 14.sp)
                                Text("公开 ID：${current.publicId}", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = summaryColor)
                            }
                        }
                    }
                }
                if (SponsorContributor.checkUserId(activeId) == UserIdCheck.BELOW_SERVER_MINIMUM) {
                    Text(SponsorContributor.SHORT_ID_WARNING, fontSize = 12.5.sp, color = Tone.Warn.color())
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
                    TextButton(
                        "复制公开 ID",
                        onClick = {
                            val idToHash = activeId
                            scope.launch {
                                val pub = withContext(Dispatchers.Default) { SponsorContributor.publicUserId(idToHash) }
                                copyToClipboard(appContext, pub, "已复制公开 ID", sensitive = false)
                            }
                        },
                        modifier = Modifier.weight(1f),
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
        onRequestConfirm = { newId, warning -> subDialog = AccountSubDialog.ConfirmChange(newId, warning) },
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
        warning = confirm?.warning,
        onDismiss = { subDialog = AccountSubDialog.None },
        onApply = { newId ->
            onSavePrivateId(newId, false) { result ->
                if (!result.saved) return@onSavePrivateId
                activeId = newId
                subDialog = AccountSubDialog.None
                reloadSeq++
                Toast.makeText(appContext, "私人 ID 已更换", Toast.LENGTH_SHORT).show()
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
            label = "1–64 个字符",
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(it, Modifier.padding(top = Spacing.RELATED.dp), fontSize = 13.sp, color = MiuixTheme.colorScheme.error) }
        Row(Modifier.padding(top = Spacing.PART.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
            TextButton("取消", { if (!busy) onDismiss() }, Modifier.weight(1f), enabled = !busy)
            TextButton(
                if (busy) "提交中…" else "保存",
                onClick = {
                    val trimmed = name.trim()
                    when {
                        trimmed.isEmpty() || trimmed.length > 64 -> error = "用户名需为 1–64 个字符"
                        trimmed == privateId -> error = "用户名不能与私人 ID 相同"
                        else -> {
                            busy = true
                            scope.launch {
                                val result = withContext(Dispatchers.IO) { SponsorHttp.setUsername(privateId, trimmed) }
                                busy = false
                                if (result.success) {
                                    Toast.makeText(appContext, result.message, Toast.LENGTH_LONG).show()
                                    onUpdated()
                                    onDismiss()
                                } else {
                                    error = "失败（${result.httpCode ?: "—"}）：${redactAccountError(result.message, privateId)}"
                                }
                            }
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                enabled = !busy,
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
        title = "查看 / 备份私人 ID",
        summary = "私人 ID 相当于密码，别人拿到就能冒充你提交和投票，请勿分享。",
        onDismissRequest = onDismiss,
    ) {
        Text(privateId, fontSize = 13.5.sp, fontFamily = FontFamily.Monospace)
        Row(Modifier.padding(top = Spacing.PART.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
            TextButton("关闭", onDismiss, Modifier.weight(1f))
            TextButton(
                "复制",
                onClick = {
                    copyToClipboard(appContext, privateId, "已复制私人 ID，请妥善保存", sensitive = true)
                    onDismiss()
                },
                modifier = Modifier.weight(1f),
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
    onRequestConfirm: (String, String?) -> Unit,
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
        summary = "可沿用浏览器插件等其他平台的私人 ID，让贡献合并到同一账号。至少 ${SponsorContributor.MIN_USER_ID_LENGTH} 个字符，不能包含空格。",
        onDismissRequest = onDismiss,
    ) {
        TextField(
            value = typed,
            onValueChange = {
                typed = it
                error = null
            },
            label = "粘贴其他平台的私人 ID",
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(it, Modifier.padding(top = Spacing.RELATED.dp), fontSize = 13.sp, color = MiuixTheme.colorScheme.error) }
        Row(Modifier.padding(top = Spacing.PART.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
            TextButton(
                "随机生成",
                onClick = { onRequestConfirm(SponsorContributor.generateUserId(), null) },
                modifier = Modifier.weight(1f),
            )
            TextButton("取消", onDismiss, Modifier.weight(1f))
            TextButton(
                "保存",
                onClick = {
                    when (val check = SponsorContributor.checkNewUserId(currentId, typed)) {
                        IdChangeCheck.Unchanged -> onDismiss()
                        is IdChangeCheck.Rejected -> error = check.message
                        is IdChangeCheck.Ready -> onRequestConfirm(check.newId, check.warning)
                    }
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
    warning: String?,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit,
) {
    val appContext = LocalContext.current.applicationContext
    OverlayDialog(show = show, title = "确认更换私人 ID", onDismissRequest = onDismiss) {
        Text("更换后，之前的提交与投票将不再属于这个设备，除非你保留旧 ID 并在以后换回。请先备份旧 ID。", fontSize = 14.sp)
        if (warning != null) {
            Text(warning, Modifier.padding(top = Spacing.RELATED.dp), fontSize = 12.5.sp, color = Tone.Warn.color())
        }
        Row(Modifier.padding(top = Spacing.PART.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.RELATED.dp)) {
            TextButton(
                "复制旧 ID",
                onClick = { copyToClipboard(appContext, currentId, "已复制私人 ID，请妥善保存", sensitive = true) },
                modifier = Modifier.weight(1f),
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

private fun redactAccountError(message: String?, privateId: String): String {
    val raw = message?.takeIf { it.isNotBlank() } ?: return ""
    val out = SponsorApi.redactCredentials(raw)
    return if (privateId.isNotEmpty() && privateId in out) out.replace(privateId, "***") else out
}

private fun copyToClipboard(context: Context, text: String, toastMessage: String, sensitive: Boolean) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText("BiliEnhancer", text)
    if (sensitive) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(EXTRA_IS_SENSITIVE, true)
        }
    }
    clipboard.setPrimaryClip(clip)
    Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
}
