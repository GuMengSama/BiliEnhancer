package com.bilibili.okretro.call

import com.bilibili.okretro.converter.IParser
import java.util.concurrent.CountDownLatch
import okhttp3.Request
import retrofit2.Converter
import retrofit2.Response

/** Stands in for the host's call. [send] is the network and the parser together. */
class BiliCall<T>(private val target: Request, private val send: (BiliCall<T>) -> Response<T>) {
    /** R8 leaves the parser's field a meaningless name. */
    @JvmField var j: Converter<Any, T>? = null

    val canceled = CountDownLatch(1)

    fun request(): Request = target

    fun setParser(parser: IParser<T>): BiliCall<T> {
        j = parser
        return this
    }

    /** [around] plays the framework's hook, which a reflective call of this method goes through too on a device. */
    @Suppress("UNCHECKED_CAST")
    fun execute(): Response<T> {
        val hook = around
        if (hook == null || hooked.get() === this) return send(this)
        hooked.set(this)
        try {
            return hook(this) as Response<T>
        } finally {
            hooked.remove()
        }
    }

    fun cancel() = canceled.countDown()

    fun isCanceled(): Boolean = canceled.count == 0L

    companion object {
        @Volatile var around: ((BiliCall<*>) -> Any?)? = null
        private val hooked = ThreadLocal<BiliCall<*>?>()
    }
}
