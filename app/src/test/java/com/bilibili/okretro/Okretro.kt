package com.bilibili.okretro

import java.lang.reflect.Method
import java.lang.reflect.Proxy

abstract class BaseResponse {
    @JvmField var code = 0
}

class GeneralResponse<T> : BaseResponse() {
    @JvmField var data: T? = null
}

object ServiceGenerator {
    /** Answers every method of every service, as the test sets it. */
    @Volatile var server: (Method, Array<Any?>) -> Any? = { method, _ -> error("unexpected ${method.name}") }

    @JvmStatic
    fun <T> createService(type: Class<T>): T =
        type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args -> server(method, args) })!!
}
