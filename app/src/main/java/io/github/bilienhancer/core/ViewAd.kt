package io.github.bilienhancer.core

import java.lang.reflect.Modifier
import org.json.JSONObject

private val PROMOTION = setOf(
    Viewunite.ModuleType.ACTIVITY,
    Viewunite.ModuleType.ACTIVITY_ENTRANCE,
    Viewunite.ModuleType.BANNER,
    Viewunite.ModuleType.ACTIVITY_STAR_RAIL,
    Viewunite.ModuleType.ACTIVITY_IFRAME,
    Viewunite.ModuleType.MERCHANDISE,
    Viewunite.ModuleType.ACTIVITY_GUIDANCE_BAR,
    Viewunite.ModuleType.VIDEO_MENTIONS,
)

private fun isPromotion(module: ProtoMessage) = module.varint(Viewunite.Module.TYPE) in PROMOTION

/** True when a `google.protobuf.Any` wrapping `SourceContentDto` carries an actual `ad_content`. */
internal fun hasSourceAd(any: ProtoMessage): Boolean =
    any.message(Viewunite.ProtoAny.VALUE)?.has(Viewunite.SourceContentDto.AD_CONTENT) == true

private fun hasAd(cm: ProtoMessage): Boolean =
    cm.has(Viewunite.CM.CM_UNDER_PLAYER) ||
        cm.has(Viewunite.CM.CM_HALF_PANEL) ||
        cm.messages(Viewunite.CM.SOURCE_CONTENT).any(::hasSourceAd) ||
        cm.messages(Viewunite.CM.SOURCE_CONTENT_ITEM).any { item ->
            item.message(Viewunite.SourceContentItem.SOURCE_CONTENT)?.let(::hasSourceAd) == true
        } ||
        cm.message(Viewunite.CM.PAD_RELATE_CM)?.let { pad ->
            pad.has(Viewunite.PadRelateCM.LIVE) ||
                pad.message(Viewunite.PadRelateCM.CM)?.message(Viewunite.RelateCM.SOURCE_CONTENT)?.let(::hasSourceAd) == true
        } == true ||
        cm.message(Viewunite.CM.OVERSEAS_AD_INFO)?.has(Viewunite.OverseasAdInfo.SLOTS) == true

/** Always drops the CM envelope, but only counts a block when it actually carried an ad. */
private fun removeCm(reply: ProtoMessage, field: Int) {
    val counted = reply.messages(field).any(::hasAd)
    if (reply.remove(field) > 0 && counted) Blocked.add(1)
}

private fun editView(reply: ProtoMessage) {
    removeCm(reply, Viewunite.ViewReply.CM)
    introductionTabs(reply).forEach { Blocked.add(it.removeIf(Viewunite.IntroductionTab.MODULES, ::isPromotion)) }
}

// The async relate reply carries goods and video mention modules too, and the host adds them to the introduction.
// Its CM replaces the one of the view reply, which is the ad under the player and not a related card.
private fun editAsync(reply: ProtoMessage) {
    removeCm(reply, Viewunite.AIRelateAsyncReply.CM)
    Blocked.add(reply.message(Viewunite.AIRelateAsyncReply.MODULE)?.removeIf(Viewunite.AsyncModule.MODULES, ::isPromotion) ?: 0)
}

internal const val OGV_ACTIVITY_PATH = "/pgc/activity/deliver/material/receive"
private const val OGV_ACTIVITY = "com.bilibili.ship.theseus.ogv.activity"
private const val OGV_ACTIVITY_V2 = "com.bilibili.ship.theseus2.ogv.activity.OgvActivityVo"
private val OGV_PROMOTION_KEYS = listOf("independent_win", "pp_float_layer", "play_half_container", "float_ball")

/** The anime page's promotions: the bottom coupon bar, the pop-up, the half-screen pop-up and the floating ball. */
private val OGV_PROMOTION = setOf(
    "$OGV_ACTIVITY.OgvOperationGuideFloatingVo",
    "$OGV_ACTIVITY.OgvActivityDialogVo",
    "$OGV_ACTIVITY.OgvActivityHalfScreenPopup",
    "$OGV_ACTIVITY.OgvIntroFloatingBall",
)

private fun clearOgvPromotionJson(data: JSONObject) {
    for (key in OGV_PROMOTION_KEYS) {
        if (!data.isNull(key)) {
            data.remove(key)
            Blocked.add(1)
        }
    }
}

private fun instanceFields(target: Any) =
    target.javaClass.declaredFields.filter { !Modifier.isStatic(it.modifiers) && !it.type.isPrimitive }.onEach { it.isAccessible = true }

/** Field names are obfuscated and the model types are not, so fields are found by type. The host takes null for each of them. */
internal fun clearOgvPromotion(body: Any, activityType: String = "$OGV_ACTIVITY.OgvActivityVo", promotion: Set<String> = OGV_PROMOTION): Any {
    val activity = instanceFields(body).firstNotNullOfOrNull { field -> field.get(body)?.takeIf { it.javaClass.name == activityType } } ?: return body
    for (field in instanceFields(activity)) {
        if (field.type.name !in promotion || field.get(activity) == null) continue
        field.set(activity, null)
        Blocked.add(1)
    }
    return body
}

internal val viewAd = Feature(
    key = Features.VIEW_AD,
    tally = Tally.ITEMS,
    title = "屏蔽视频详情页广告",
    category = Category.PLAYER,
    topic = Topic.PLAYER_PROMOTION,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("${Viewunite.SERVICE}/View") { ProtoMessage.edit(it, ::editView) },
        Rule.Moss("${Viewunite.SERVICE}/AIRelateAsync") { ProtoMessage.edit(it, ::editAsync) },
        Rule.Rest(OGV_ACTIVITY_PATH, optional = true) { clearOgvPromotion(it) },
        Rule.Kx(OGV_ACTIVITY_V2, optional = true, edit = ::clearOgvPromotionJson),
    ),
)
