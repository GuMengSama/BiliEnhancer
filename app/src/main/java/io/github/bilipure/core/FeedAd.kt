package io.github.bilipure.core

import java.lang.reflect.Field
import java.util.concurrent.ConcurrentHashMap

private const val RESPONSE = "com.bilibili.pegasus.data.base.PegasusResponse"

// R8 left this class in the root package, so the binary name has no dot. A new build renames it and the fingerprint finds the constructor.
private const val CONFIG = "n120"
private const val INTEREST_CHOOSE = "com.bilibili.pegasus.data.interestchoose.InterestChoose"
private const val BASE_DATA = "com.bilibili.pegasus.data.base.BasePegasusData"
private const val AD_INFO_API = "com.bilibili.adcommon.data.IAdInfo"
private const val SERIALIZED_NAME = "com.google.gson.annotations.SerializedName"

private val BANNER_CARDS = setOf("banner_v8", "banner_single_v8")

private const val AD_PREFIX = "ad"
private const val AD_AV = "av_ad"

/** Gson names, the server's own words, of the host's obfuscated fields. */
private object SerialName {
    const val IS_AD = "is_ad"
    const val BANNER_ITEM = "banner_item"
    const val TYPE = "type"
}

private fun fieldsBySerialName(type: Class<*>): Map<String, Field> =
    type.declaredFields.mapNotNull { field ->
        val note = field.annotations.firstOrNull { it.annotationClass.java.name == SERIALIZED_NAME } ?: return@mapNotNull null
        field.isAccessible = true
        note.annotationClass.java.getMethod("value").invoke(note) as String to field
    }.toMap()

// Not ClassValue: Android has it only from API 34, and minSdk is 28.
private val serializedFields = ConcurrentHashMap<Class<*>, Map<String, Field>>()

private fun serialized(owner: Any, name: String): Field =
    serializedFields.computeIfAbsent(owner.javaClass, ::fieldsBySerialName)[name]
        ?: error("${owner.javaClass.name} has no field serialized as $name")

private enum class Banners { UNTOUCHED, STRIPPED, EMPTIED }

private class FeedHost(loader: ClassLoader) {
    private val adInfoApi = Class.forName(AD_INFO_API, false, loader)
    private val data = Class.forName(BASE_DATA, false, loader)
    private val cardType = data.getMethod("getCardType")
    private val cardGoto = data.getMethod("getCardGoto")
    private val goTo = data.getMethod("getGoTo")
    private val adInfo = data.getMethod("getAdInfo")

    fun isAd(item: Any): Boolean {
        if (adInfoApi.isInstance(item)) return true
        if (!data.isInstance(item)) return false
        return isAdGoto(cardGoto.invoke(item)) || isAdGoto(goTo.invoke(item)) || flaggedAd(adInfo.invoke(item))
    }

    fun isBanner(item: Any): Boolean = data.isInstance(item) && cardType.invoke(item) in BANNER_CARDS

    /** Takes the ad banners out of the card in place. A card left with none is for the caller to drop. */
    fun stripAdBanners(card: Any): Banners {
        val field = serialized(card, SerialName.BANNER_ITEM)
        val banners = field.get(card) as? List<*> ?: return Banners.UNTOUCHED
        val organic = banners.filterNot { it != null && isAdBanner(it) }
        return when {
            organic.size == banners.size -> Banners.UNTOUCHED
            organic.isEmpty() -> Banners.EMPTIED
            else -> Banners.STRIPPED.also { field.set(card, organic) }
        }
    }

    private fun isAdGoto(value: Any?): Boolean = value is String && (value.startsWith(AD_PREFIX) || value == AD_AV)

    // `is_ad_loc` is an ad slot filled with organic content and stays.
    private fun flaggedAd(info: Any?): Boolean = info != null && serialized(info, SerialName.IS_AD).getBoolean(info)

    private fun isAdBanner(banner: Any): Boolean = (serialized(banner, SerialName.TYPE).get(banner) as? String)?.startsWith(AD_PREFIX) == true
}

private fun dropAds(call: Call): Outcome {
    val items = call.args[0] as? List<*> ?: return Outcome.Proceed
    val host = FeedHost(call.loader)
    val kept = ArrayList<Any?>(items.size)
    var changed = false
    for (item in items) {
        when {
            item == null -> kept.add(null)
            host.isAd(item) -> changed = true
            host.isBanner(item) -> when (host.stripAdBanners(item)) {
                Banners.UNTOUCHED -> kept.add(item)
                Banners.STRIPPED -> {
                    kept.add(item)
                    changed = true
                }
                Banners.EMPTIED -> changed = true
            }
            else -> kept.add(item)
        }
    }
    return if (changed) Outcome.Rewrite(listOf(kept, call.args[1], call.args[2])) else Outcome.Proceed
}

internal val feedAd = Feature(
    key = Features.FEED_AD,
    title = "屏蔽推荐流广告",
    summary = "去掉首页推荐流里的广告卡片和轮播图里的广告项，下拉刷新、加载更多、补充请求和离线缓存的推荐都一样。其他卡片和轮播图的其余内容照常显示。",
    category = Category.AD,
    defaultOn = true,
    rules = listOf(
        Rule.Method(MethodRef(RESPONSE, "<init>", listOf("java.util.List", CONFIG, INTEREST_CHOOSE)), decide = ::dropAds),
    ),
)
