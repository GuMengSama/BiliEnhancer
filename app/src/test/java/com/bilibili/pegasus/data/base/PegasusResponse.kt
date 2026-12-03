package com.bilibili.pegasus.data.base

import com.bilibili.pegasus.data.interestchoose.InterestChoose
import n120

/** Kotlin, because Java cannot name the root-package [n120]. */
class PegasusResponse(val items: List<Any?>, val config: n120?, val interestChoose: InterestChoose?) {
    constructor() : this(emptyList(), null, null)
}
