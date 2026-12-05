package io.github.bilienhancer.core

import java.io.FileNotFoundException

private const val HELPER = "tv.danmaku.bili.update.api.UpdateHelper"

internal val updateCheck = Feature(
    key = Features.UPDATE_CHECK,
    title = "屏蔽自动检查更新",
    summary = "不再在启动和网络变化时自动检查更新，也不再弹出缓存的强制更新提示。「关于」页里的手动检查更新照常可用。",
    category = Category.MISC,
    defaultOn = false,
    rules = listOf(
        Rule.Method(MethodRef(HELPER, "checkUpdateInStartup", listOf("android.app.Activity", "tv.danmaku.bili.update.api.updater.IUpdater"))) {
            Outcome.Return(null)
        },
        // Answers like an empty cache: the host's own lookup then fails with FileNotFoundException, and its callers
        // skip the update dialog. A null result would reach `onSuccess` and queue an empty dialog.
        Rule.Method(MethodRef(HELPER, "getExistingForceUpdate", listOf("android.app.Activity"))) { call ->
            Outcome.Return(call.returnType.getMethod("forError", Exception::class.java).invoke(null, FileNotFoundException()))
        },
    ),
)
