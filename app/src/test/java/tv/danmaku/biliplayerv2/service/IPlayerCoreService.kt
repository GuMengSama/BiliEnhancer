package tv.danmaku.biliplayerv2.service

interface IPlayerCoreService {
    fun getCurrentPosition(): Int
    fun seekTo(ms: Int, accurate: Boolean)
    fun registerPlayerProgressObserver(observer: PlayerProgressObserver)
}

fun interface PlayerProgressObserver {
    fun onPlayerProgressChange(position: Int, duration: Int)
}

interface IPlayDirector {
    fun getCurrentPlayableParams(): Video.PlayableParams?
}

class Video {
    class PlayableParams(private val shown: DisplayParams) {
        fun getDisplayParams() = shown
    }

    class DisplayParams(private val avid: Long, private val cid: Long) {
        fun getAvid() = avid
        fun getCid() = cid
    }
}
