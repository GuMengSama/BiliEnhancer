package com.bilibili.ship.theseus2.united.page.screenstate

enum class PlayerMode { HalfScreen, Fullscreen }

class ScreenState(var mode: PlayerMode) {
    fun f(): ScreenState = this
}
