package io.github.bilienhancer.core

internal object FakeWifi {
    private const val REACHABILITY = "kntr.base.reachability.impl.a"
    private const val MOSS_NET_METADATA = "qw01"
    private const val JAVA_MOSS_HEADER = "t4q0"
    private const val REST_NETWORK_HEADER = "l7s1"
    private const val IJK_NETWORK = "tv.danmaku.ijk.media.player.IjkNetworkUtils"
    private const val NETWORK_CAPABILITIES = "android.net.NetworkCapabilities"
    private const val TYPE_MOBILE = 0
    private const val TYPE_WIFI = 1
    private const val TYPE_MOBILE_MMS = 2
    private const val TYPE_WIMAX = 6
    private const val MOSS_WIFI = 1
    private const val MOSS_CELLULAR = 2
    private const val NETWORK_TYPE_FIELD = 1
    private const val NETWORK_TF_FIELD = 2
    private const val NETWORK_CELLULAR_FIELD = 4
    private val cellularLabels = setOf("2G", "3G", "4G", "5G")
    private val mossCellularTypes = setOf(2, 22, 32, 42, 52)
    private val mossCellularEnums = setOf("C_2G", "C_3G", "C_4G", "C_5G")
    private val mossTfEnums = setOf("U_CARD", "U_PKG", "C_CARD", "C_PKG", "T_CARD", "T_PKG")

    val reachabilityCurrent = MethodRef(REACHABILITY, "getCurrentState")
    val mossNetType = MethodRef(MOSS_NET_METADATA, "getNetType")
    val mossCellular = MethodRef(MOSS_NET_METADATA, "getCellular")
    val mossTfType = MethodRef(MOSS_NET_METADATA, "getTfType")
    val javaMossNetworkHeader = MethodRef(JAVA_MOSS_HEADER, "c")
    val restNetworkHeader = MethodRef(REST_NETWORK_HEADER, "a", listOf("java.lang.String", "java.lang.String"))
    val runtimeHelperNet = MethodRef("com.bilibili.lib.moss.utils.RuntimeHelper", "net")
    val ijkManagerState = MethodRef("com.bilibili.ijk.media.IJKNetworkManager", "getNetworkState")
    val ijkUtilsState = MethodRef(IJK_NETWORK, "getNetworkState", listOf("android.content.Context"))
    val ijkUtilsType = MethodRef(IJK_NETWORK, "getNetworkType", listOf(NETWORK_CAPABILITIES))
    val ijkMonitorType = MethodRef("tv.danmaku.ijk.media.player.utils.IjkMediaPlayerMonitor", "getActiveNetworkInfoType")
    val playerNetworkBadge = MethodRef("tv.danmaku.android.ConnectivityManagerHelper", "getNetworkClassName", listOf("android.net.NetworkInfo"))

    fun wifiForMobile(original: Any?): Any? {
        if (original !is Enum<*>) return original
        val target = when (original.name) {
            "ViaWWAN" -> "ViaWiFi"
            "MOBILE", "CELLULAR" -> "WIFI"
            in mossCellularEnums, in mossTfEnums -> "NONE"
            else -> return original
        }
        return original.declaringJavaClass.enumConstants?.firstOrNull { it.name == target } ?: original
    }

    fun wifiTypeForMobile(original: Any?): Any? {
        val type = original as? Int ?: return original
        return if (type == TYPE_MOBILE || type in TYPE_MOBILE_MMS..TYPE_WIMAX) TYPE_WIFI else original
    }

    fun mossWifiForMobile(original: Any?): Any? {
        val type = original as? Int ?: return original
        return if (type in mossCellularTypes) MOSS_WIFI else original
    }

    fun wifiNetworkHeader(original: Any?): Any? {
        val bytes = original as? ByteArray ?: return original
        if (bytes.isEmpty()) return original
        return ProtoMessage.edit(bytes) { message ->
            val type = message.varint(NETWORK_TYPE_FIELD)
            if (type == MOSS_CELLULAR.toLong()) {
                message.setVarint(NETWORK_TYPE_FIELD, MOSS_WIFI.toLong())
            }
            if (type == MOSS_CELLULAR.toLong() || type == MOSS_WIFI.toLong()) {
                if ((message.varint(NETWORK_TF_FIELD) ?: 0L) != 0L) message.remove(NETWORK_TF_FIELD)
                if ((message.varint(NETWORK_CELLULAR_FIELD) ?: 0L) != 0L) message.remove(NETWORK_CELLULAR_FIELD)
            }
        }
    }

    fun wifiLabelForMobile(original: Any?): Any? {
        val label = original as? String ?: return original
        return if (label in cellularLabels) "wifi" else original
    }
}

internal val fakeWifi = Feature(
    key = Features.FAKE_WIFI,
    title = "伪装 Wi-Fi",
    summary = "将播放器和哔哩哔哩网络头中的蜂窝网络伪装为 Wi-Fi，减少自动降画质。可能增加移动流量消耗并使运营商免流卡失效。",
    category = Category.PLAYER,
    rules = listOf(
        FakeWifi.reachabilityCurrent,
        FakeWifi.mossNetType,
        FakeWifi.mossCellular,
        FakeWifi.mossTfType,
        FakeWifi.ijkManagerState,
        FakeWifi.ijkUtilsState,
        FakeWifi.ijkUtilsType,
    ).map { target -> Rule.Method(target) { Outcome.Transform(FakeWifi::wifiForMobile) } } + listOf(
        Rule.Method(FakeWifi.javaMossNetworkHeader) { Outcome.Transform(FakeWifi::wifiNetworkHeader) },
        Rule.Method(FakeWifi.restNetworkHeader, optional = true) { Outcome.Transform(FakeWifi::wifiNetworkHeader) },
        Rule.Method(FakeWifi.runtimeHelperNet) { Outcome.Transform(FakeWifi::mossWifiForMobile) },
        Rule.Method(FakeWifi.ijkMonitorType, optional = true) { Outcome.Transform(FakeWifi::wifiTypeForMobile) },
        Rule.Method(FakeWifi.playerNetworkBadge, optional = true) { Outcome.Transform(FakeWifi::wifiLabelForMobile) },
    ),
)
