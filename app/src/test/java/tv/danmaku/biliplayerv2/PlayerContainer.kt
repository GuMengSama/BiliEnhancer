package tv.danmaku.biliplayerv2

import tv.danmaku.biliplayerv2.service.IPlayDirector
import tv.danmaku.biliplayerv2.service.IPlayerCoreService

interface IPlayerContainer {
    fun getPlayerCoreService(): IPlayerCoreService
}

abstract class PlayerContainer(val director: IPlayDirector) : IPlayerContainer

fun getPlayDirector(container: PlayerContainer): IPlayDirector = container.director
