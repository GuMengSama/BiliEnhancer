package io.github.bilienhancer.core

internal val BUGLY_USER_DATA = MethodRef(
    "com.bilibili.lib.crashreport.CrashReporter", "putUserData",
    listOf("android.content.Context", "java.lang.String", "java.lang.String"),
)

private const val CRASH_REPORT = "com.tencent.bugly.crashreport.CrashReport"
private const val CRASH_DETAIL = "com.tencent.bugly.crashreport.crash.CrashDetailBean"

/** Where a Bugly session record becomes a packet, with each user data entry as `C03_<key>`. */
internal val BUGLY_SESSION_UPLOAD = MethodRef(
    "com.tencent.bugly.proguard.a", "a", listOf("com.tencent.bugly.crashreport.biz.UserInfoBean"),
)

/** The session record's public user data map. */
internal const val BUGLY_SESSION_DATA = "r"

/** Bugly's own user ID before anything sets one. Bugly skips a `setUserId` that names the ID it holds. */
internal const val BUGLY_NO_USER = "unknown"

/** The user data key Bilibili gives its buvid under. Bugly uploads it as `C03_buvid` with each crash, ANR and session. */
internal const val BUVID_USER_DATA = "buvid"

/**
 * Takes the account and the device off a Bugly [record] about to upload: its public String [userField], the user ID,
 * becomes [BUGLY_NO_USER], and its public Map [dataField], the user data, loses [BUVID_USER_DATA]. The map is replaced,
 * never changed, since Bugly may share it. A record without either field keeps what it has.
 */
internal fun forgetUploadedIdentity(record: Any?, userField: String, dataField: String) {
    record ?: return
    val fields = record.javaClass
    runCatching { fields.getField(userField) }.getOrNull()?.takeIf { it.type == String::class.java }?.let { id ->
        if (id.get(record) != BUGLY_NO_USER) id.set(record, BUGLY_NO_USER)
    }
    runCatching { fields.getField(dataField) }.getOrNull()?.takeIf { it.type == Map::class.java }?.let { data ->
        val map = data.get(record) as? Map<*, *> ?: return
        if (BUVID_USER_DATA in map) data.set(record, LinkedHashMap<Any?, Any?>(map).apply { remove(BUVID_USER_DATA) })
    }
}

/** A rule that runs [forgetUploadedIdentity] on the call's argument at [index] before the host reads it. */
private fun uploadRule(target: MethodRef, index: Int, userField: String, dataField: String) = Rule.Method(target) { call ->
    forgetUploadedIdentity(call.args[index], userField, dataField)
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
 * before that, whether by this launch, an earlier one, or the native handler's crash file.
 *
 * Bilibili also puts its custom buvid in Bugly's user data at each cold start. Bugly copies the user data into the
 * native handler and each crash, ANR and session record, so records saved by earlier launches carry it too. The same
 * builders drop [BUVID_USER_DATA], so no `C03_buvid` goes out. Bugly's own device ID stays: Bilibili never enables
 * Android ID collection or sets one, so it is a random UUID Bugly keeps for itself, and its crash and user counts need
 * it. Stack, versions, device model and the other user data and extras still reach Bugly.
 *
 * A block counts a real ID kept from `setUserId`. The builders do not count: a record is built again on each retry.
 */
internal val crashPrivacy = Feature(
    key = Features.CRASH_PRIVACY,
    tally = Tally.BLOCKS,
    title = "隐藏 Bugly 报告中的账号和设备标识",
    category = Category.PRIVACY,
    topic = Topic.PRIVACY_LOG,
    subprocesses = Contract.SUPPORTED_SUBPROCESSES,
    rules = listOf(
        Rule.Method(BUGLY_USER_DATA, optional = true) { call ->
            if (call.args[1] == BUVID_USER_DATA) Outcome.Return(null) else Outcome.Proceed
        },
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
            userField = "m",
            dataField = "S",
        ),
        uploadRule(BUGLY_SESSION_UPLOAD, index = 0, userField = "d", dataField = BUGLY_SESSION_DATA),
    ),
)
