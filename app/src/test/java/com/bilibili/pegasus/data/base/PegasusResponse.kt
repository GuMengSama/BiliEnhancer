package com.bilibili.pegasus.data.base

import com.bilibili.pegasus.data.interestchoose.InterestChoose
import com.google.gson.annotations.SerializedName
import n120

/** Kotlin, because Java cannot name the root-package [n120]. */
class PegasusResponse(
    @field:SerializedName("items") val items: List<Any?>,
    @field:SerializedName("config") val config: n120?,
    val interestChoose: InterestChoose?,
) {
    constructor() : this(emptyList(), null, null)
}
