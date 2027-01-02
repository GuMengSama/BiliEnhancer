package io.github.bilienhancer.fakehost

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.widget.SeekBar
import tv.danmaku.biliplayerv2.IPlayerContainer

/** The old vertical page: every video has its own seek bar, and all of them lead to the one player. */
@Suppress("unused")
class FakeStoryPage(private val context: Context, player: FakeOldWindow.Player?) {
    private val pager = StoryPagerPlayer(StoryPlayer(player))

    fun bar() = StorySeekBar(context).also { it.h = Controller(pager) }

    class StorySeekBar(context: Context) : SeekBar(context) {
        val a = "not the controller"
        var h: StoryController? = null

        init {
            progressDrawable = ColorDrawable(0)
            thumb = null
            setPadding(0, 0, 0, 0)
        }
    }

    interface StoryPlayable

    interface StoryController {
        fun getPlayer(): StoryPlayable?
    }

    class Controller(private val b: StoryPlayable?) : StoryController {
        override fun getPlayer() = b
    }

    class StoryPagerPlayer(private val g: StoryPlayer?) : StoryPlayable {
        val b = 3
    }

    class StoryPlayer(private val a: IPlayerContainer?) {
        val c = a?.getPlayerCoreService()
    }
}
