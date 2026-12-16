package io.github.bilienhancer.core

// Every reward ad, a mini-game's included, plays in this display, the only class that builds one. Its R8-named grant method
// is the only one taking (String, RendererRewardTransition); the countdown calls it with "countdown" and NATURAL_COMPLETION.
private const val DISPLAY = "com.bilibili.ad.reward.RewardAdDisplay"
private const val TRANSITION = "$DISPLAY\$RendererRewardTransition"
private const val HOST_PROFILE = "com.bilibili.ad.reward.RewardAdDisplayHostProfile"
private const val COUNTDOWN = "countdown"
private const val NATURAL_COMPLETION = "NATURAL_COMPLETION"
private const val FULLSCREEN = "FULLSCREEN_LEGACY"

private fun enumNamed(type: Class<*>, name: String): Any = type.enumConstants!!.first { (it as Enum<*>).name == name }

/**
 * Grants the reward as a finished countdown does, then closes a fullscreen display, which ends its page. An embedded display
 * stays: it holds the grant until it is on screen, and closing it first would cancel the reward.
 */
private fun skip(display: Any) {
    val type = display.javaClass
    val transition = Class.forName(TRANSITION, false, type.classLoader)
    val grant = type.declaredMethods.single { !it.isSynthetic && it.parameterTypes.contentEquals(arrayOf(String::class.java, transition)) }
    grant.isAccessible = true
    grant.invoke(display, COUNTDOWN, enumNamed(transition, NATURAL_COMPLETION))
    val profile = Class.forName(HOST_PROFILE, false, type.classLoader)
    val host = type.declaredFields.single { it.type == profile }.apply { isAccessible = true }.get(display)
    if (host == enumNamed(profile, FULLSCREEN)) type.getMethod("close").invoke(display)
    Blocked.add(1)
}

internal val rewardAd = Feature(
    key = Features.REWARD_AD,
    tally = Tally.SKIPS,
    title = "跳过激励广告",
    summary = "视频激励广告与小游戏激励广告一打开就直接发放奖励并关闭，无需观看。",
    category = Category.PLAYER,
    defaultOn = false,
    subprocesses = setOf(Contract.WEB_PROCESS),
    rules = listOf(
        Rule.Method(MethodRef(DISPLAY, "attach", listOf("android.os.Bundle"))) { call ->
            val display = checkNotNull(call.receiver)
            Outcome.After { skip(display) }
        },
    ),
)
