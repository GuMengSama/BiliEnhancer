package io.github.bilienhancer.core

// The legacy page's VDPausedPage.requestPausedPage and the theseus2 page's PausedPageAdFlowImpl.request both ask this
// R8-named API for the pause ad, and both cast its answer to the API's own result class.
private const val API = "kntr.app.ad.biz.videodetail.pausedpage.b"
private const val RESULT = "kntr.app.ad.base.protocol.biz.vd.pausedpage.IAdPausedPageRequestResult"
private const val NO_AD = "NO_AD"

private val REQUEST = MethodRef(
    API,
    "c",
    listOf(
        "long", "long", "com.bapis.bilibili.app.viewunite.v1.KTabType", "java.lang.String", "int", "long", "long", "int", "int",
        "boolean", "java.util.List", "int", "java.lang.String", "java.lang.String", "kotlin.jvm.functions.Function2",
        "kotlin.coroutines.jvm.internal.ContinuationImpl",
    ),
)

/** The API's nested result class, found by what it implements, built with NO_AD and every other field null. */
private fun noAdResult(call: Call): Any {
    val result = Class.forName(RESULT, false, call.loader)
    val type = result.getMethod("getResultType").returnType
    val noAd = type.enumConstants!!.first { (it as Enum<*>).name == NO_AD }
    val concrete = call.owner.declaredClasses.single { result.isAssignableFrom(it) }
    val constructor = concrete.declaredConstructors.single { type in it.parameterTypes }
    return constructor.newInstance(*constructor.parameterTypes.map { if (it == type) noAd else null }.toTypedArray())
}

internal val pauseAd = Feature(
    key = Features.PAUSE_AD,
    tally = Tally.BLOCKS,
    title = "屏蔽暂停广告",
    summary = "暂停视频时不请求也不显示暂停广告面板。",
    category = Category.PLAYER,
    defaultOn = false,
    rules = listOf(
        // A suspend function that returns something other than COROUTINE_SUSPENDED has completed, so no request goes out.
        Rule.Method(REQUEST) { call ->
            Blocked.add(1)
            Outcome.Return(noAdResult(call))
        },
    ),
)
