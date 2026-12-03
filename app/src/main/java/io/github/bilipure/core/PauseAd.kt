package io.github.bilipure.core

import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

private const val PAGE = "com.bilibili.ad.adview.videodetail.pausedpage.VDPausedPage"
private const val RESULT = "kntr.app.ad.base.protocol.biz.vd.pausedpage.IAdPausedPageRequestResult"
private const val RESULT_TYPE = "getResultType"
private const val NO_AD = "NO_AD"

private val REQUEST_PAUSED_PAGE = MethodRef(
    PAGE,
    "requestPausedPage",
    listOf(
        "long", "long", "com.bapis.bilibili.app.viewunite.v1.KTabType", "java.lang.String", "int", "long", "long", "int", "int",
        "java.util.List", "int", "java.lang.String", "java.lang.String", "kotlin.jvm.functions.Function2", "kotlin.coroutines.Continuation",
    ),
)

/** A result the host reads as "the server has no pause ad": no panel, no countdown, nothing to report but that. */
private class NoAd(private val resultType: Any) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? =
        when {
            method.declaringClass == Any::class.java -> when (method.name) {
                "equals" -> proxy === args?.get(0)
                "hashCode" -> System.identityHashCode(proxy)
                else -> "IAdPausedPageRequestResult(NO_AD)"
            }
            method.name == RESULT_TYPE -> resultType
            else -> null
        }
}

private fun noAdResult(loader: ClassLoader): Any {
    val result = Class.forName(RESULT, false, loader)
    val type = result.getMethod(RESULT_TYPE).returnType
    val noAd = type.enumConstants!!.first { (it as Enum<*>).name == NO_AD }
    return Proxy.newProxyInstance(loader, arrayOf(result), NoAd(noAd))
}

internal val pauseAd = Feature(
    key = Features.PAUSE_AD,
    title = "屏蔽暂停广告",
    summary = "视频暂停时不再请求暂停广告，暂停面板和倒计时也不会出现。暂停和继续播放照常。",
    category = Category.AD,
    defaultOn = true,
    rules = listOf(
        // A suspend function that returns something other than COROUTINE_SUSPENDED has completed, so no request goes out.
        Rule.Method(REQUEST_PAUSED_PAGE) { call -> Outcome.Return(noAdResult(call.loader)) },
    ),
)
