package io.github.bilienhancer.core

import java.util.Collections
import java.util.WeakHashMap

/** The recommended videos at the right edge of the landscape full screen, shown with the player's controls. */
object FullscreenRelate {
    /** Whether the page shows them, asked again at every change of the controls. */
    val shown = MethodRef(
        "com.bilibili.ship.theseus.ugc.recommend.d", "a",
        listOf("tv.danmaku.biliplayerv2.service.setting.IPlayerSettingService"), returns = "boolean",
    )

    /** The same on the new page: answers what to compose there, null for nothing. */
    val newContent = MethodRef(
        "com.bilibili.ship.theseus2.ugc.recommend.TheseusSideBarWidget", "invoke", returns = "kotlin.jvm.functions.Function3",
    )
}

/** What has counted already, asked on the main thread only. Each object counts once; on the old page that is once per video. */
private val counted = Collections.newSetFromMap(WeakHashMap<Any?, Boolean>())

/** [hidden] is the host's own answer for a page without recommendations. The host still runs, to tell when it would show some. */
private fun hideRule(target: MethodRef, hidden: Any?, optional: Boolean = false) = Rule.Method(target, optional) { call ->
    Outcome.Transform { answer ->
        if (answer != hidden && counted.add(call.receiver)) Blocked.add(1)
        hidden
    }
}

internal val fullscreenRelate = Feature(
    key = Features.FULLSCREEN_RELATE,
    tally = Tally.BLOCKS,
    title = "去除全屏播放推荐",
    summary = "横屏全屏时右下角的推荐视频",
    category = Category.PLAYER,
    topic = Topic.PLAYER_RELATE,
    defaultOn = false,
    rules = listOf(
        hideRule(FullscreenRelate.shown, hidden = false),
        hideRule(FullscreenRelate.newContent, hidden = null, optional = true),
    ),
)
