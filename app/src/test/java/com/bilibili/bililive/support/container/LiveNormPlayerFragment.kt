package com.bilibili.bililive.support.container

/** Stands in for Bilibili's class of this name, which the live double tap rule looks up. */
class LiveNormPlayerFragment(private val bridges: Map<*, *>) {
    @Suppress("unused") fun getBridges(): Map<*, *> = bridges
}
