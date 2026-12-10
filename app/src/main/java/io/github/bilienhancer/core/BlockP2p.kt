package io.github.bilienhancer.core

private const val P2P = "tv.danmaku.ijk.media.player.P2P"
private const val P2P_CONFIG_PROVIDER = "tv.danmaku.ijk.media.player.P2P\$OnlineConfigProvider"
private const val P2P_TYPE = "com.bilibili.bililive.playercore.p2p.P2PType"
private const val DOLBY_BIT = 0x1000
private const val DOLBY_CODE = 13
private const val UNUSED_CODE = 0

private fun rewriteLiveType(call: Call, filter: (Int) -> Int): Outcome {
    val code = call.args.firstOrNull() as? Int ?: return Outcome.Proceed
    val kept = filter(code)
    return if (kept == code) Outcome.Proceed else Outcome.Rewrite(listOf(kept))
}

internal val blockP2p = Feature(
    key = Features.BLOCK_P2P,
    title = "禁用客户端 P2P",
    summary = "禁止点播与直播客户端初始化 P2P 及 WebRTC 分发，避免占用上行带宽。直播修改后下次进入直播间即生效。",
    category = Category.PLAYER,
    defaultOn = false,
    needsRestart = true,
    rules = listOf(
        Rule.Method(MethodRef(P2P, "getInstance", listOf("android.content.Context", "java.lang.String", P2P_CONFIG_PROVIDER))) {
            Outcome.Return(null)
        },
        Rule.Method(MethodRef(P2P_TYPE, "create", listOf("int"))) { call ->
            rewriteLiveType(call) { it and DOLBY_BIT }
        },
        Rule.Method(MethodRef(P2P_TYPE, "createTo", listOf("int"))) { call ->
            rewriteLiveType(call) { if (it == DOLBY_CODE) it else UNUSED_CODE }
        },
    ),
)
