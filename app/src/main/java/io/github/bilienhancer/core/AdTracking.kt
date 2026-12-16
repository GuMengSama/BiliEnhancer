package io.github.bilienhancer.core

import java.lang.reflect.Modifier

/** The legacy sender of third-party monitoring links: `k` sends one link as an HTTP GET, new or retried. */
private const val LEGACY_MMA = "com.bilibili.ad.core.report.fee_mma.f"

/** The KMP uploader of `RecordType.MMA` reports, the one `upload.a` that reads a report's `url`. */
private const val KMP_MMA_UPLOADER = "lrh1"

private val LEGACY_SEND = MethodRef(LEGACY_MMA, "k", listOf("java.lang.String", "boolean", "$LEGACY_MMA\$b"))
private val KMP_SEND = MethodRef(
    KMP_MMA_UPLOADER, "b",
    listOf("zr72", "boolean", "kotlin.jvm.functions.Function1", "kotlin.jvm.functions.Function0", "kotlin.jvm.functions.Function2", "kotlin.coroutines.jvm.internal.ContinuationImpl"),
)

/** The game center's conversion callbacks, which fill the same device macros into an advertiser's link. */
private const val GAME_MMA = "com.bilibili.biligame.report.mma.MMAReportProcess"

private const val AD_INFO = "com.bilibili.adcommon.utils.AdInfoUtil"
private const val AD_PLATFORM_SPEC = "com.bilibili.ad.comm.utils.PlatformSpec"
private const val KMP_PLATFORM_SPEC = "kntr.app.ad.common.platformspec.AdPlatformSpec"
private const val KDEVICE = "kntr.base.device.KDevice"
private const val CONTEXT = "android.content.Context"

/** What `AdInfoUtil.getMacAddress` answers when it has no address, and the KMP stack's default too. */
internal const val NO_MAC = "02:00:00:00:00:00"

/** The keys a KMP report's `base_info` carries the ad identifiers under. */
private val KMP_ID_KEYS = setOf("androidid", "oaid", "mac", "dns_client_ip")

/** A saved legacy fee record's identifier fields: `Record`'s, and `ContentRecord`'s spelling of the Android ID. */
private val RECORD_ID_FIELDS = setOf("androidId", "androiDid", "oaid", "mac", "dnsClientIp")

/**
 * Ads ask third-party monitors (MMA: AdMaster, Miaozhen and the like) for every exposure and click, through links whose
 * macros the client fills with the touch's down and up coordinates, the ad's size, the device identifiers, the IP and
 * the user agent. Legacy reports go out one GET each through [LEGACY_MMA]`.k`, retried ones from disk as well; with it
 * answered, a link is neither sent nor saved again. KMP reports go through [KMP_MMA_UPLOADER]`.b`, whose `true` means
 * delivered, so the report is dropped instead of saved for retry, cached ones included. Bilibili's own fee reports
 * (`Record`, `/cm/api/fees/wise`) have their own senders and stay, and so do the click's jump and the UI events.
 */
internal val adMma = Feature(
    key = Features.AD_MMA,
    tally = Tally.BLOCKS,
    title = "阻止第三方广告监测",
    summary = "广告曝光和点击不再请求第三方监测链接，不再把触摸坐标、广告尺寸和设备标识交给监测方。广告跳转和哔哩哔哩自己的计费上报照常。",
    category = Category.PRIVACY,
    subprocesses = Contract.SUBPROCESSES,
    rules = listOf(
        Rule.Method(LEGACY_SEND) {
            Blocked.add(1)
            Outcome.Return(null)
        },
        Rule.Method(KMP_SEND, optional = true) {
            Blocked.add(1)
            Outcome.Return(true)
        },
        Rule.Method(MethodRef(GAME_MMA, "report", listOf("com.bilibili.biligame.report.mma.MMARecord")), optional = true) { call ->
            if (call.args[0] != null) Blocked.add(1)
            Outcome.Return(null)
        },
    ),
)

/**
 * `AdInfoUtil` reads the identifiers for the ad module alone: ad requests (`androidid`, `oaid`, `mac`,
 * `dns_client_ip`), fee and UI reports, MMA macros, ad lead forms, and through the KMP provider the KMP ad stack.
 * Login, payment and risk control read theirs through `PhoneIdHelper`, `MsaHelper` and the like, untouched. `boot_mark`
 * and `update_mark` come from `PlatformSpec`, which answers "" itself when the server turns them off. Each getter is
 * answered with the host's own value for none.
 *
 * The KMP stack copies the Android ID from `KDevice` into a holder when it starts, at `AdPlatformSpec.h`, so the copy is
 * forgotten right after. KMP reports write `base_info` through [KMP_REPORT_FIELDS] each time they are sent or saved
 * again, which drops the identifier keys, and legacy fee records saved before have theirs blanked when read back.
 * Both MMA senders receive false for a cached upload and true for a fresh one. A stored URL may contain
 * identifiers no longer available on the device. Skip that retry without reading identifiers or editing signed URLs.
 */
internal val adDeviceIds = Feature(
    key = Features.AD_DEVICE_ID,
    title = "限制广告采集设备标识",
    summary = "广告请求、计费和监测上报不再附带 Android ID、OAID、MAC 地址、开机标记、目录时间标记和 DNS 出口 IP。跳过可能带有旧标识的第三方广告监测重试。登录、支付和安全验证照常。",
    category = Category.PRIVACY,
    needsRestart = true,
    subprocesses = Contract.SUBPROCESSES,
    rules = listOf(
        Rule.Method(MethodRef(AD_INFO, "getAndroidId", listOf(CONTEXT))) { Outcome.Return("") },
        Rule.Method(MethodRef(AD_INFO, "getOaid")) { Outcome.Return("") },
        Rule.Method(MethodRef(AD_INFO, "getMacAddress", listOf(CONTEXT))) { Outcome.Return(NO_MAC) },
        Rule.Method(MethodRef(AD_INFO, "getDnsClientIp")) { Outcome.Return("") },
        Rule.Method(MethodRef(AD_PLATFORM_SPEC, "getBootMark")) { Outcome.Return("") },
        Rule.Method(MethodRef(AD_PLATFORM_SPEC, "getUpdateMark")) { Outcome.Return("") },
        Rule.Method(MethodRef(KMP_PLATFORM_SPEC, "h", listOf("kntr.app.ad.base.protocol.platformspec.IAdPlatformSpecProvider")), optional = true) { call ->
            Outcome.After { runCatching { forgetAndroidId(call.owner, call.loader) } }
        },
        Rule.Method(MethodRef(KMP_REPORT_FIELDS, "put", listOf("java.lang.String", "java.lang.String")), optional = true) { call ->
            if (call.args[0] in KMP_ID_KEYS) Outcome.Return(null) else Outcome.Proceed
        },
        Rule.Method(LEGACY_SEND, optional = true) { call ->
            if (call.args[1] == false) Outcome.Return(null) else Outcome.Proceed
        },
        Rule.Method(KMP_SEND, optional = true) { call ->
            if (call.args[1] == false) Outcome.Return(true) else Outcome.Proceed
        },
        Rule.Method(MethodRef(FEE_FILES, "b", listOf("int")), optional = true) {
            Outcome.Transform { records ->
                (records as? List<*>)?.forEach { record -> record?.let { runCatching { blankIds(it) } } }
                records
            }
        },
    ),
)

/**
 * Nulls every String that [spec]'s static holders keep equal to `KDevice`'s Android ID. The holder and its fields have
 * R8 names, so they are found by value rather than by name.
 */
internal fun forgetAndroidId(spec: Class<*>, loader: ClassLoader) {
    val device = Class.forName(KDEVICE, false, loader)
    val androidId = device.getMethod("getAndroidId").invoke(device.getField("INSTANCE").get(null)) as? String
    if (androidId.isNullOrEmpty()) return
    for (holderField in spec.declaredFields) {
        if (!Modifier.isStatic(holderField.modifiers) || holderField.type.isPrimitive || holderField.type == String::class.java) continue
        holderField.isAccessible = true
        val holder = holderField.get(null) ?: continue
        for (field in holder.javaClass.declaredFields) {
            if (Modifier.isStatic(field.modifiers) || field.type != String::class.java) continue
            field.isAccessible = true
            if (field.get(holder) == androidId) field.set(holder, null)
        }
    }
}

/** Blanks a saved fee record's identifiers. MMA records keep theirs inside the link, which [adMma] stops instead. */
private fun blankIds(record: Any) {
    for (field in record.javaClass.fields) {
        if (field.name in RECORD_ID_FIELDS && field.type == String::class.java) field.set(record, if (field.name == "mac") NO_MAC else "")
    }
}
