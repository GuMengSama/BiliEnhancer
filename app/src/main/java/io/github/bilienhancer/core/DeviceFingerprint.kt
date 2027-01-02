package io.github.bilienhancer.core

import java.lang.reflect.Modifier

private const val CONTEXT = "android.content.Context"
private const val MAP = "java.util.Map"
private const val ATOMIC_REF = "kotlinx.atomicfu.AtomicRef"

/** The Runnable that posts the encrypted fingerprint to `/x/resource/fingerprint` and puts itself back in line on a failure. */
internal val FINGERPRINT_UPLOAD = MethodRef("jy52", "run")

/** Collects what risk control reports. (api, atStartup, methods, files, continuation), and null means nothing to report. */
internal val RISK_COLLECT = MethodRef(
    "com.bilibili.gripper.riskcontrol.FingerPrintReporterImpl", "collect",
    listOf("java.lang.String", "boolean", "java.lang.String", "java.lang.String", "kotlin.coroutines.Continuation"),
)

/** The fingerprint itself: (main, properties, system), each a map of strings. */
internal val FINGERPRINT_DATA = MethodRef(
    "com.bilibili.lib.biliid.internal.fingerprint.model.Data", "<init>", listOf(MAP, MAP, MAP),
)

/** The second half of the device info that the legacy sign-in and risk control send with [FINGERPRINT_DATA]. */
internal val DEVICE_META = MethodRef("e0h\$a", "a", listOf(CONTEXT))

/** The device info the KMP sign-in sends, the fingerprint included. */
internal val KMP_DEVICE_META = MethodRef("lc90", "k")

/**
 * `dt2` of the risk report and the ticket request: (context, JSON list of package names from the server) becomes one bit
 * per package, set when it is installed.
 */
internal val INSTALLED_APP_BITS = MethodRef(
    "com.bilibili.gripper.riskcontrol.RiskCollect\$a", "b", listOf(CONTEXT, "java.lang.String"),
)

/** Each package name in the JSON list [INSTALLED_APP_BITS] gets. */
private val PACKAGE_NAME = Regex("\"[^\"]*\"")

/**
 * Requests `/x/v2/feed/coldstart` at each start until it has succeeded once. The request has nothing but
 * [DEVICE_INFO_HEADER] to say.
 */
internal val DEVICE_INFO_REPORT = MethodRef("tv.danmaku.bili.report.umeng.UmengReportUtilKt", "a")

/** The header of the first feed request after an update, with the IMEI, Android ID and OAID, encrypted. */
private const val DEVICE_INFO_HEADER = "DeviceInfo"

/**
 * The switch of `fingerprint2`, the device ID of the Shumeng SDK. Up to 9.25 it reads `dd.fingerprint2.enable` once, when it
 * is built. Since 9.26 it is built unresolved, and the client's setup reads it unless the state is set by then.
 */
internal val SHUMENG_SWITCH = MethodRef("puh0", "<init>", listOf("kntr.base.dd.IDeviceDecision"))

/**
 * Its class in 9.21 to 9.24 and since 9.26. The SDK starts before the first scan of a new Bilibili version is over, so a name
 * has to do. Where another class has one of these names, its constructor takes something else.
 */
internal val SHUMENG_OTHER_NAMES = listOf("g7g0", "eug0", "f9h0", "pvg0", "kntr.base.fingerprint2.config.Fingerprint2Feature")

/** The lists of installed apps, up to 20 names each or those with an accessibility service, and the counts. */
private val APP_NAME_KEYS = setOf("apps", "androidapp20", "androidsysapp20", "accessibility_service")
private val APP_COUNT_KEYS = setOf("androidappcnt", "sys_app_cnt")

/** One digit for each package the server names, 1 when it is installed. */
private const val INSTALLED_APP_DIGITS = "rc_app_code"

/** The name, IP and MAC address of every network interface that is up. */
private const val NETWORK_INTERFACES = "net"

/** What tells one device or SIM from another: its IDs, serial and addresses, and the Wi-Fi and place it is at. */
private val DEVICE_ID_KEYS = setOf(
    "adid", "udid", "oaid", "vaid", "aaid", "gadid", "drmid", "guid", "serial", "imei", "imsi", "iccid",
    "mac", "wifimac", "btmac", "ssid", "bssid", "wifimaclist", "cell", "location", "city",
    "ro.serialno", "ro.boot.serialno", "net.hostname", "net.gprs.local-ip",
)

/** A JSON object of system properties that would tell an emulator, the serial number among them. */
private const val EMULATOR_PROPERTIES = "simulator_attr"
private val SERIAL_PROPERTY = Regex("(\"ro\\.serialno\":)\"[^\"]*\"")

private const val DEVICE_FINGERPRINT_EVENT = "app.active.devicefingerprint.sys"
private const val DEVICE_ID_EVENT = "app.active.collect_general_device_id.sys"
private const val DEVICE_ID_TEST_EVENT = "app.active.collect_general_device_id_test.sys"

/** The Neurons events that say nothing but device IDs, and the keys those are under. */
private val DEVICE_EVENT_KEYS = mapOf(
    DEVICE_FINGERPRINT_EVENT to setOf("android_id", "serial", "guid"),
    DEVICE_ID_EVENT to setOf("imei", "androidId", "oaid"),
    DEVICE_ID_TEST_EVENT to setOf("imei", "androidId", "oaid"),
)

/** The InfoEyes task that is [DEVICE_FINGERPRINT_EVENT]'s twin. */
private const val DEVICE_FINGERPRINT_TASK = "000773"

internal fun withoutDeviceEventIds(event: Any?, extras: Any?): Map<*, *>? {
    val keys = DEVICE_EVENT_KEYS[event] ?: return null
    if (extras !is Map<*, *> || extras.keys.none { it in keys }) return null
    return LinkedHashMap(extras).apply { this.keys.removeAll(keys) }
}

/** A copy of [info] with no app names and no device IDs, each replaced by what the host itself sends when it has none. */
internal fun withoutDeviceIds(info: Map<*, *>): Map<*, *> = info.mapValues { (key, value) ->
    when (key) {
        in APP_NAME_KEYS, NETWORK_INTERFACES -> "[]"
        in APP_COUNT_KEYS -> if (value is Number) 0 else "0"
        EMULATOR_PROPERTIES -> (value as? String)?.replace(SERIAL_PROPERTY, "$1\"\"") ?: value
        INSTALLED_APP_DIGITS -> (value as? String)?.replace('1', '0') ?: value
        in DEVICE_ID_KEYS -> if (value is Collection<*>) emptyList<Any>() else ""
        else -> value
    }
}

private fun cleaned(info: Any?): Any? = if (info is Map<*, *>) withoutDeviceIds(info) else info

/**
 * Three senders exist only to report the device and stop: the upload to `/x/resource/fingerprint`, risk control's report at
 * each cold start, whose answer the host only logs, and [DEVICE_INFO_REPORT]. Without the upload it uses the hash it makes itself, as before a first
 * answer, and saves nothing. The ticket request, the sign-in and the report the server asks for go out as usual, as each
 * needs its answer, and only lose the app names and device IDs. The Shumeng SDK is off the way Bilibili turns it off itself,
 * so requests leave out its header, and the feed request leaves out [DEVICE_INFO_HEADER]. Every queue is filtered for rows
 * saved earlier.
 *
 * Two parts stay. `dt1` is yes-or-no answers about root, hooks, debugging and emulators. `x-exbadbasket` is the native
 * library's check for the same: on an emulator it held a time and no ID, and the ticket request is signed with it.
 */
internal val deviceFingerprint = Feature(
    key = Features.DEVICE_FINGERPRINT,
    tally = Tally.BLOCKS,
    title = "阻止设备指纹上报",
    summary = "登录或风控可能要求更多验证",
    category = Category.PRIVACY,
    topic = Topic.PRIVACY_STATISTICS,
    needsRestart = true,
    subprocesses = Contract.SUPPORTED_SUBPROCESSES,
    rules = listOf(
        Rule.Method(FINGERPRINT_UPLOAD) {
            Blocked.add(1)
            Outcome.Return(null)
        },
        Rule.Method(RISK_COLLECT) { call ->
            if (call.args[1] != true) return@Method Outcome.Proceed
            Blocked.add(1)
            Outcome.Return(null)
        },
        Rule.Method(DEVICE_INFO_REPORT) {
            Blocked.add(1)
            Outcome.Return(null)
        },
        Rule.Method(FINGERPRINT_DATA) { call -> Outcome.Rewrite(call.args.map(::cleaned)) },
        Rule.Method(DEVICE_META) { Outcome.Transform(::cleaned) },
        Rule.Method(KMP_DEVICE_META) { Outcome.Transform(::cleaned) },
        // The answer has a checksum, so the host works it out itself, for as many packages that no phone has.
        Rule.Method(INSTALLED_APP_BITS) { call ->
            Outcome.Rewrite(listOf(call.args[0], (call.args[1] as String?)?.replace(PACKAGE_NAME, "\"-\"")))
        },
        Rule.Method(ADD_HEADER, optional = true) { call ->
            if (call.args[0] == DEVICE_INFO_HEADER) Outcome.Return(call.receiver) else Outcome.Proceed
        },
        Rule.Method(SHUMENG_SWITCH) { call -> Outcome.After { switchOff(call.receiver!!) } },
        Rule.Method(NEURONS_REPORT_FULL) { call ->
            if (call.args[2] !in DEVICE_EVENT_KEYS) return@Method Outcome.Proceed
            Blocked.add(1)
            Outcome.Return(null)
        },
        Rule.Method(NEURONS_TRACK, optional = true) { call ->
            if (call.args[1] != FINGERPRINT_APP_LIST_EVENT) return@Method Outcome.Proceed
            Blocked.add(1)
            Outcome.Return(null)
        },
        Rule.Method(INFO_EYES_REPORT, optional = true) { call ->
            if (call.args[1] == DEVICE_FINGERPRINT_TASK) Outcome.Return(null) else Outcome.Proceed
        },
        replayRule(NEURON_EVENT_CTOR, ::withoutDeviceEventIds),
        replayRule(STORED_EVENT_CTOR, ::withoutDeviceEventIds),
        replayRule(KMP_STORED_EVENT_CTOR, ::withoutDeviceEventIds),
    ),
)

/** Gives [feature] the state it has when Bilibili turns the SDK off itself: its one flag false, or since 9.26 its one enum `DISABLED`. */
private fun switchOff(feature: Any) {
    val field = feature.javaClass.declaredFields.single { !Modifier.isStatic(it.modifiers) && (it.type == Boolean::class.javaPrimitiveType || it.type.name == ATOMIC_REF) }
    field.isAccessible = true
    if (field.type.isPrimitive) return field.setBoolean(feature, false)
    val state = field.get(feature)!!
    val now = state.javaClass.getMethod("getValue").invoke(state) as Enum<*>
    state.javaClass.getMethod("setValue", Any::class.java).invoke(state, now.declaringJavaClass.enumConstants!!.first { it.name == "DISABLED" })
}
