@file:JvmName("VertexContext_androidKt")

package kntr.common.trio.vertex

import androidx.activity.contextaware.ContextAware
import kotlinx.coroutines.CoroutineScope

/** Bilibili's own, by its real name: where a part of a new page belongs. */
class VertexContext(val coroutineScope: CoroutineScope, private val page: ContextAware?) {
    fun getCompositionLocal(local: Any): Any? = page.takeIf { local === LocalContextAware }
}

val LocalContextAware = Any()
