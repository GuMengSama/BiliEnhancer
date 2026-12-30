package io.github.bilienhancer.core

import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

private const val RESPONSE = "com.bilibili.pegasus.data.base.PegasusResponse"

private const val R8_FEED_CONFIG = "n120"
private const val INTEREST_CHOOSE = "com.bilibili.pegasus.data.interestchoose.InterestChoose"
internal const val PEGASUS_BASE_DATA = "com.bilibili.pegasus.data.base.BasePegasusData"
private const val AD_INFO_API = "com.bilibili.adcommon.data.IAdInfo"
private const val SERIALIZED_NAME = "com.google.gson.annotations.SerializedName"

internal val PEGASUS_RESPONSE_CTOR = MethodRef(RESPONSE, "<init>", listOf("java.util.List", R8_FEED_CONFIG, INTEREST_CHOOSE))

internal val PEGASUS_BANNER_CARDS = setOf("banner_v8", "banner_single_v8")

private const val AD_PREFIX = "ad"
private const val AD_AV = "av_ad"

internal object PegasusSerialName {
    const val IS_AD = "is_ad"
    const val BANNER_ITEM = "banner_item"
    const val TYPE = "type"
}

private fun fieldsBySerialName(type: Class<*>): Map<String, Field> =
    generateSequence(type) { it.superclass }.toList().asReversed().flatMap { it.declaredFields.asList() }.mapNotNull { field ->
        if (Modifier.isStatic(field.modifiers)) return@mapNotNull null
        val note = field.annotations.firstOrNull { it.annotationClass.java.name == SERIALIZED_NAME } ?: return@mapNotNull null
        field.isAccessible = true
        note.annotationClass.java.getMethod("value").invoke(note) as String to field
    }.toMap()

private val serializedFields = ConcurrentHashMap<Class<*>, Map<String, Field>>()

internal fun pegasusField(owner: Any, name: String): Field? =
    serializedFields.computeIfAbsent(owner.javaClass, ::fieldsBySerialName)[name]

internal fun pegasusSerialized(owner: Any, name: String): Field =
    pegasusField(owner, name)
        ?: error("${owner.javaClass.name} has no field serialized as $name")

internal enum class Banners { UNTOUCHED, STRIPPED, EMPTIED }

internal fun stripBannerItems(card: Any, drop: (Any) -> Boolean): Banners {
    val field = pegasusSerialized(card, PegasusSerialName.BANNER_ITEM)
    val banners = field.get(card) as? List<*> ?: return Banners.UNTOUCHED
    val organic = banners.filterNot { it != null && drop(it) }
    Blocked.add(banners.size - organic.size)
    return when {
        organic.size == banners.size -> Banners.UNTOUCHED
        organic.isEmpty() -> Banners.EMPTIED
        else -> Banners.STRIPPED.also { field.set(card, organic) }
    }
}

private class FeedHost(loader: ClassLoader) {
    private val adInfoApi = Class.forName(AD_INFO_API, false, loader)
    private val data = Class.forName(PEGASUS_BASE_DATA, false, loader)
    private val cardType = data.getMethod("getCardType")
    private val cardGoto = data.getMethod("getCardGoto")
    private val goTo = data.getMethod("getGoTo")
    private val adInfo = data.getMethod("getAdInfo")

    fun isAd(item: Any): Boolean {
        if (adInfoApi.isInstance(item)) return true
        if (!data.isInstance(item)) return false
        return isAdGoto(cardGoto.invoke(item)) || isAdGoto(goTo.invoke(item)) || flaggedAd(adInfo.invoke(item))
    }

    fun isBanner(item: Any): Boolean = data.isInstance(item) && cardType.invoke(item) in PEGASUS_BANNER_CARDS

    fun stripAdBanners(card: Any): Banners = stripBannerItems(card, ::isAdBanner)

    private fun isAdGoto(value: Any?): Boolean = value is String && (value.startsWith(AD_PREFIX) || value == AD_AV)

    private fun flaggedAd(info: Any?): Boolean = info != null && pegasusSerialized(info, PegasusSerialName.IS_AD).getBoolean(info)

    private fun isAdBanner(banner: Any): Boolean =
        (pegasusSerialized(banner, PegasusSerialName.TYPE).get(banner) as? String)?.startsWith(AD_PREFIX) == true
}

private fun note(code: EventCode, count: Int = 1) = Trail.note(Features.FEED_AD, code, count)

private fun dropAds(call: Call): Outcome {
    val items = call.args[0] as? List<*> ?: return Outcome.Proceed.also { note(EventCode.FEED_UNREADABLE) }
    if (items.isEmpty()) note(EventCode.FEED_EMPTY) else note(EventCode.FEED_CARDS_SEEN, items.size)
    val host = FeedHost(call.loader)
    val kept = ArrayList<Any?>(items.size)
    var changed = false
    var banners = 0
    for (item in items) {
        when {
            item == null -> kept.add(null)
            host.isAd(item) -> {
                Blocked.add(1)
                changed = true
            }
            host.isBanner(item) -> when (host.stripAdBanners(item)) {
                Banners.UNTOUCHED -> kept.add(item)
                Banners.STRIPPED -> {
                    kept.add(item)
                    changed = true
                    banners++
                }
                Banners.EMPTIED -> changed = true
            }
            else -> kept.add(item)
        }
    }
    note(EventCode.FEED_CARDS_REMOVED, items.size - kept.size)
    note(EventCode.FEED_BANNERS_REMOVED, banners)
    if (!changed) {
        if (items.isNotEmpty()) note(EventCode.FEED_NO_MATCH)
        return Outcome.Proceed
    }
    note(EventCode.FEED_REWRITTEN)
    return Outcome.Rewrite(listOf(kept, call.args[1], call.args[2]))
}

internal val feedAd = Feature(
    key = Features.FEED_AD,
    tally = Tally.ITEMS,
    title = "屏蔽推荐流广告",
    category = Category.HOME,
    topic = Topic.HOME_FEED,
    defaultOn = false,
    rules = listOf(
        Rule.Method(PEGASUS_RESPONSE_CTOR, decide = ::dropAds),
    ),
)
