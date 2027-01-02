package io.github.bilienhancer.hook

import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * The seek bar of the old vertical page, where one player plays every video swiped to and each video has a bar of its own.
 * R8 renamed the fields on the way from the bar to the player, so they are found by their types.
 */
internal class StoryBar(loader: ClassLoader, bar: Class<*>) {
    private val containerType = loader.load("tv.danmaku.biliplayerv2.IPlayerContainer")
    private val controller: Field
    private val getPlayer: Method
    private var player: Field? = null
    private var container: Field? = null

    init {
        val (field, method) = bar.declaredFields.firstNotNullOf { field ->
            field.type.methods.singleOrNull { it.name == "getPlayer" && it.parameterCount == 0 }?.let { field to it }
        }
        controller = field.apply { isAccessible = true }
        getPlayer = method
    }

    /** Null while the page has no player. */
    fun container(bar: Any): Any? {
        val pager = controller.get(bar)?.let { getPlayer.invoke(it) } ?: return null
        val playing = (player ?: pager.javaClass.field { it.simpleName == "StoryPlayer" }.also { player = it }).get(pager) ?: return null
        return (container ?: playing.javaClass.field { it == containerType }.also { container = it }).get(playing)
    }

    private fun Class<*>.field(wanted: (Class<*>) -> Boolean) =
        declaredFields.single { wanted(it.type) }.apply { isAccessible = true }
}
