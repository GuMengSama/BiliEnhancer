package io.github.bilienhancer.core

import java.io.FileNotFoundException

private const val HELPER = "tv.danmaku.bili.update.api.UpdateHelper"

internal val updateCheck = Feature(
    key = Features.UPDATE_CHECK,
    tally = Tally.BLOCKS,
    title = "屏蔽自动检查更新",
    summary = "禁止自动检查更新与强制更新提示，手动检查仍可用。",
    category = Category.STARTUP,
    defaultOn = false,
    needsRestart = true,
    rules = listOf(
        Rule.Method(MethodRef(HELPER, "checkUpdateInStartup", listOf("android.app.Activity", "tv.danmaku.bili.update.api.updater.IUpdater"))) {
            Blocked.add(1)
            Outcome.Return(null)
        },
        // Answers like an empty cache: the host's own lookup then fails with FileNotFoundException, and its callers
        // skip the update dialog. A null result would reach `onSuccess` and queue an empty dialog.
        Rule.Method(MethodRef(HELPER, "getExistingForceUpdate", listOf("android.app.Activity"))) { call ->
            Outcome.Return(call.returnType.getMethod("forError", Exception::class.java).invoke(null, FileNotFoundException()))
        },
    ),
)
