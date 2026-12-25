package com.bilibili.base

import android.app.Activity

object BiliContext {
    var top: Activity? = null

    @JvmStatic
    fun topActivity(): Activity? = top
}
