package io.github.bilienhancer.core

/**
 * `AdStoryExposedManager.Companion.getExposedIds()`: the recent story ad exposures, `"{type}_{avid}_{millis}"` joined
 * by commas. The legacy ad extra (`bk2` in 9.23) sends it as `story_shown_ids` and the KMP ad extra reads it through
 * `IAdPlatformSpecProvider.storyShownIds()`. Both drop the field when it is null, as they do for an empty queue.
 */
internal val STORY_SHOWN_IDS = MethodRef("com.bilibili.adcommon.utils.AdStoryExposedManager\$Companion", "getExposedIds")

/**
 * Ad requests leave out the exposure history. `add` still fills the local queue, and every other field of the
 * request stays. The original getter runs, so only a non-empty history counts as blocked.
 */
internal val storyPrivacy = Feature(
    key = Features.STORY_PRIVACY,
    title = "阻止广告回传竖屏曝光历史",
    summary = "广告请求不再附带最近曝光的竖屏广告视频 ID、直播标记和时间。本地曝光队列照常更新。",
    category = Category.PRIVACY,
    tally = Tally.BLOCKS,
    subprocesses = Contract.SUBPROCESSES,
    rules = listOf(
        Rule.Method(STORY_SHOWN_IDS) {
            Blocked.add(1)
            Outcome.Transform { null }
        },
    ),
)
