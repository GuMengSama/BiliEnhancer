package io.github.bilienhancer.fakehost

import android.content.Context
import android.widget.ProgressBar
import io.github.bilienhancer.core.VideoPage
import tv.danmaku.biliplayerv2.IPlayerContainer
import tv.danmaku.biliplayerv2.PlayerContainer
import tv.danmaku.biliplayerv2.service.IPlayDirector
import tv.danmaku.biliplayerv2.service.IPlayerCoreService
import tv.danmaku.biliplayerv2.service.PlayerProgressObserver
import tv.danmaku.biliplayerv2.service.Video
import tv.danmaku.video.bilicardplayer.ICardPlayerContext

/** The old page's small window: the step of its progress bar, and the way from there to the player. */
@Suppress("unused")
class FakeOldWindow(context: Context) {
    val bar = Bar(context)
    val step = Step(bar)

    fun play(player: Player?) {
        bar.a = Panel(Token(CardPlayer(player)))
    }

    class Step(private val a: Bar)

    class Bar(context: Context) : ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal) {
        var a: Panel? = null
        val b = Runnable {}
    }

    class Panel(private val b: Token) {
        val a = "a title"
    }

    class Token(private val a: ICardPlayerContext) : ICardPlayerContext

    class CardPlayer(private val a: IPlayerContainer?) : ICardPlayerContext {
        val b = 1
    }

    class Player(private val video: Director) : PlayerContainer(video) {
        constructor(page: VideoPage) : this(Director(page))

        var page by video::page
        var at = 0
        val sought = ArrayList<Int>()
        private val observers = ArrayList<PlayerProgressObserver>()

        private val core = object : IPlayerCoreService {
            override fun getCurrentPosition() = at
            override fun seekTo(ms: Int, accurate: Boolean) {
                sought += ms
                at = ms
            }
            override fun registerPlayerProgressObserver(observer: PlayerProgressObserver) {
                observers += observer
            }
        }

        override fun getPlayerCoreService() = core

        fun goOn(ms: Int) {
            at += ms
            observers.forEach { it.onPlayerProgressChange(at, 60_000) }
        }
    }

    class Director(var page: VideoPage) : IPlayDirector {
        override fun getCurrentPlayableParams() = Video.PlayableParams(Video.DisplayParams(page.aid, page.cid))
    }
}
