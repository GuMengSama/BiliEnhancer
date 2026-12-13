package io.github.bilienhancer.core

private const val IJK_NETWORK = "tv.danmaku.ijk.media.player.IjkNetworkUtils"

internal fun wifiForMobile(original: Any?): Any? {
    if (original !is Enum<*>) return original
    val wifi = when (original.name) {
        "ViaWWAN" -> "ViaWiFi"
        "MOBILE" -> "WIFI"
        else -> return original
    }
    return original.declaringJavaClass.enumConstants?.firstOrNull { it.name == wifi } ?: original
}

internal val fakeWifi = Feature(
    key = Features.FAKE_WIFI,
    title = "伪装 Wi-Fi",
    summary = "让哔哩哔哩将蜂窝网络视为 Wi-Fi，减少自动降画质。可能增加移动流量消耗。",
    category = Category.PLAYER,
    rules = listOf(
        MethodRef("kntr.base.reachability.impl.a", "getCurrentState"),
        MethodRef("com.bilibili.ijk.media.IJKNetworkManager", "getNetworkState"),
        MethodRef(IJK_NETWORK, "getNetworkState", listOf("android.content.Context")),
        MethodRef(IJK_NETWORK, "getNetworkType", listOf("android.net.NetworkCapabilities")),
    ).map { target -> Rule.Method(target, optional = true) { Outcome.Transform(::wifiForMobile) } },
)
