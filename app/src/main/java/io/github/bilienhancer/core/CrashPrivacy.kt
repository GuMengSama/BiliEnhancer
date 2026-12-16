package io.github.bilienhancer.core

private const val CRASH_REPORT = "com.tencent.bugly.crashreport.CrashReport"
private const val CRASH_DETAIL = "com.tencent.bugly.crashreport.crash.CrashDetailBean"
private const val USER_INFO = "com.tencent.bugly.crashreport.biz.UserInfoBean"

/** Bugly's own user ID before anything sets one. Bugly skips a `setUserId` that names the ID it holds. */
internal const val BUGLY_NO_USER = "unknown"

/** Gives [record]'s public String [field], its Bugly user ID, [BUGLY_NO_USER]. A record without that field stays as it is. */
internal fun forgetUploadedUser(record: Any?, field: String) {
    record ?: return
    val id = runCatching { record.javaClass.getField(field) }.getOrNull()?.takeIf { it.type == String::class.java } ?: return
    if (id.get(record) != BUGLY_NO_USER) id.set(record, BUGLY_NO_USER)
}

/** A rule that runs [forgetUploadedUser] on the call's argument at [index] before the host reads it. */
private fun uploadRule(target: MethodRef, index: Int, field: String) = Rule.Method(target) { call ->
    runCatching { forgetUploadedUser(call.args[index], field) }
    Outcome.Watched
}

/**
 * Bilibili gives Bugly the account's MID as the user ID: `CrashReporter.init` sets it on every cold start, sign-in and
 * account switch set it again, and sign-out passes "", which Bugly turns away, so the last MID stays for the rest of the
 * process. Bugly copies the ID into the native handler, each crash and ANR record, and each session record, and keeps
 * those records in its database until they upload, possibly in a later launch.
 *
 * `setUserId(Context, String)` is the one way in, `setUserId(String)` included, and every ID is answered with Bugly's
 * own [BUGLY_NO_USER], which it already holds unless a MID got in before the switch was on: then it is put back. The
 * crash and session upload builders, the one place each record type becomes a packet, take the ID off records written
 * before that, whether by this launch, an earlier one, or the native handler's crash file. Stack, versions, device
 * fields and Bilibili's extra data still reach Bugly.
 *
 * A block counts a real ID kept from `setUserId`. The builders do not count: a record is built again on each retry.
 */
internal val crashPrivacy = Feature(
    key = Features.CRASH_PRIVACY,
    tally = Tally.BLOCKS,
    title = "隐藏 Bugly 报告中的账号 ID",
    summary = "将 Bugly 崩溃、ANR 和会话报告的用户 ID 替换为 unknown。保留堆栈、设备信息和其他诊断字段。",
    category = Category.PRIVACY,
    subprocesses = Contract.SUPPORTED_SUBPROCESSES,
    rules = listOf(
        Rule.Method(MethodRef(CRASH_REPORT, "setUserId", listOf("android.content.Context", "java.lang.String"))) { call ->
            val id = call.args[1] as? String
            if (id == BUGLY_NO_USER) return@Method Outcome.Proceed
            if (!id.isNullOrEmpty()) Blocked.add(1)
            Outcome.Rewrite(call.args.toMutableList().also { it[1] = BUGLY_NO_USER })
        },
        uploadRule(
            MethodRef(
                "com.tencent.bugly.crashreport.crash.b",
                "a",
                listOf("android.content.Context", CRASH_DETAIL, "com.tencent.bugly.crashreport.common.info.a"),
            ),
            index = 1,
            field = "m",
        ),
        uploadRule(MethodRef("com.tencent.bugly.proguard.a", "a", listOf(USER_INFO)), index = 0, field = "d"),
    ),
)
