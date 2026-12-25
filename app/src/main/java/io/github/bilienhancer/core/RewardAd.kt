package io.github.bilienhancer.core

import java.lang.reflect.Proxy

// Every reward ad but those of Bilibili's Compose engine plays in this display, a mini-game's included. Its R8-named grant
// method is the only one taking (String, RendererRewardTransition); the countdown calls it with "countdown" and
// NATURAL_COMPLETION.
private const val DISPLAY = "com.bilibili.ad.reward.RewardAdDisplay"
private const val TRANSITION = "$DISPLAY\$RendererRewardTransition"
private const val HOST_PROFILE = "com.bilibili.ad.reward.RewardAdDisplayHostProfile"
private const val COUNTDOWN = "countdown"
private const val NATURAL_COMPLETION = "NATURAL_COMPLETION"
private const val FULLSCREEN = "FULLSCREEN_LEGACY"

// The Compose engine, which only the KMP vertical feed asks for, takes every event of an ad through this one method.
internal val COMPOSE_INTENT = MethodRef("kntr.app.ad.func.reward.vm.q", "g", listOf("kntr.app.ad.func.reward.vm.h"))

// Both vertical feeds put the ad on a page of its own, right before the episode it unlocks, and wait there for a swipe.
internal val EPISODE_EVENT = MethodRef(
    "com.bilibili.video.story.action.service.StorySeasonIaaCoordinator", "onEvent",
    listOf("com.bilibili.gripper.api.ad.reward.RewardAdEpisodeSessionEvent"),
)
internal val KMP_RECOVER = MethodRef("kntr.app.ad.biz.story.season.StorySeasonIaaCoordinator\$recover\$1", "invokeSuspend", listOf("java.lang.Object"))

private fun enumNamed(type: Class<*>, name: String): Any = type.enumConstants!!.first { (it as Enum<*>).name == name }

/**
 * Grants the reward as a finished countdown does, then closes a fullscreen display, which ends its page. An embedded display
 * stays: it holds the grant until it is on screen, and closing it first would cancel the reward. [turnPage] leaves it.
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

/**
 * Sends the Compose ad [model] the event its countdown ends with. The host drops it for an ad that is only preloaded or was
 * already rewarded, so it can follow every resume of the page.
 */
private fun grantCompose(model: Any, intent: Class<*>) {
    val constructor = intent.declaredClasses.firstNotNullOfOrNull { type ->
        type.declaredConstructors.singleOrNull { it.parameterTypes.singleOrNull()?.simpleName == "EffectiveSource" }
    }
    checkNotNull(constructor) { "no reward event in ${intent.name}" }.isAccessible = true
    val reward = constructor.newInstance(enumNamed(constructor.parameterTypes[0], "COUNTDOWN"))
    val send = model.javaClass.declaredMethods.single { it.returnType == Void.TYPE && it.parameterTypes.contentEquals(arrayOf(intent)) }
    send.isAccessible = true
    send.invoke(model, reward)
}

/** Moves the vertical player on from the ad of [event], unless the user already left it. */
private fun turnPage(coordinator: Any, event: Any) {
    val handle = event.javaClass.getMethod("getHandle")
    val unlocked = handle.returnType.getMethod("getId").invoke(handle.invoke(event))
    val shown = coordinator.javaClass.declaredFields.single { it.type == String::class.java }.apply { isAccessible = true }.get(coordinator)
    if (shown != unlocked) return
    val player = coordinator.fieldValues().single { it.javaClass.simpleName == "StoryPagerPlayer" }
    val pager = player.fieldValues().single { it.javaClass.simpleName == "StoryViewPagerWrapper" }
    val current = pager.javaClass.getMethod("getCurrentItem").invoke(pager) as Int
    val scroll = pager.javaClass.declaredMethods.single {
        it.returnType == Void.TYPE && it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType))
    }
    scroll.invoke(pager, current + 1, true)
}

private fun seasonState(placement: Any): Any? =
    placement.javaClass.declaredMethods.singleOrNull { it.parameterCount == 0 && it.returnType.simpleName == "SeasonIaaState" }
        ?.apply { isAccessible = true }?.invoke(placement)

private const val CONTINUATION = "kotlin.coroutines.Continuation"

/**
 * The KMP feed's own way to go on when a live card ends: `(item id, generation, Boolean, Continuation)`. It moves only from
 * the item that is on screen and only for the current generation, so it can be offered every number the page holds.
 */
private fun adjacentRequest(page: Any) = page.javaClass.declaredMethods.singleOrNull {
    val params = it.parameterTypes
    params.size == 4 && params[1] == Long::class.javaPrimitiveType && params[2] == Boolean::class.javaPrimitiveType && params[3].name == CONTINUATION
}

/** A host coroutine's caller that drops the result. */
private fun nobody(type: Class<*>): Any {
    // Not Class.forName: R8 renames a Kotlin class named in it to the module's own copy.
    val context = type.classLoader!!.loadClass("kotlin.coroutines.EmptyCoroutineContext").getField("INSTANCE").get(null)
    return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
        when (method.name) {
            "getContext" -> context
            "equals" -> proxy === args[0]
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> "nobody"
            else -> null
        }
    }
}

/**
 * Moves the KMP feed on from the ad whose unlocking [recover] just finished, which happens once for each reward. A host whose
 * feed has no such request stays put.
 */
private fun turnKmpPage(recover: Any) {
    val parts = recover.fieldValues()
    val placement = parts.firstOrNull { (seasonState(it) as? Enum<*>)?.name == "REWARDED" } ?: return
    Blocked.add(1)
    val coordinator = parts.single { it.javaClass.simpleName == "StorySeasonIaaCoordinator" }
    val (page, request) = coordinator.fieldValues().filter { it.javaClass.simpleName == "StorySeasonIaaService" }
        .flatMap { it.fieldValues() }
        .firstNotNullOfOrNull { page -> adjacentRequest(page)?.let { page to it } } ?: return
    val ad = placement.fieldValues().singleOrNull { it.javaClass == request.parameterTypes[0] } ?: return
    val generations = page.javaClass.declaredFields.filter { it.type == Long::class.javaPrimitiveType }
        .map { it.isAccessible = true; it.getLong(page) }
    request.isAccessible = true
    for (generation in generations.distinct()) request.invoke(page, ad, generation, false, nobody(request.parameterTypes[3]))
}

/**
 * Runs a [step] in a vertical feed. One whose inside has changed keeps the host's own way, as failing the feature would stop
 * the fullscreen skip too.
 */
private fun inFeed(step: () -> Unit) {
    val _ = runCatching(step)
}

internal val rewardAd = Feature(
    key = Features.REWARD_AD,
    tally = Tally.SKIPS,
    title = "跳过激励广告",
    summary = "奖励照常发放，竖屏合集里会自动播放解锁的剧集",
    category = Category.PLAYER,
    topic = Topic.PLAYER_PROMOTION,
    defaultOn = false,
    subprocesses = setOf(Contract.WEB_PROCESS),
    rules = listOf(
        Rule.Method(MethodRef(DISPLAY, "attach", listOf("android.os.Bundle"))) { call ->
            val display = checkNotNull(call.receiver)
            Outcome.After { skip(display) }
        },
        Rule.Method(EPISODE_EVENT, optional = true) { call ->
            val event = checkNotNull(call.args[0])
            if (!event.javaClass.name.endsWith("TargetAccessReady")) return@Method Outcome.Proceed
            Outcome.After { inFeed { turnPage(checkNotNull(call.receiver), event) } }
        },
        Rule.Method(COMPOSE_INTENT, optional = true) { call ->
            if (call.args[0].toString() != "PageResume") return@Method Outcome.Proceed
            Outcome.After { inFeed { grantCompose(checkNotNull(call.receiver), call.params[0]) } }
        },
        Rule.Method(KMP_RECOVER, optional = true) { call ->
            Outcome.Transform { result ->
                if (result.toString() != "COROUTINE_SUSPENDED") inFeed { turnKmpPage(checkNotNull(call.receiver)) }
                result
            }
        },
    ),
)
