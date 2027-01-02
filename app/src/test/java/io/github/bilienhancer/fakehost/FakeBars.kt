package io.github.bilienhancer.fakehost

import androidx.compose.ui.graphics.Path

/** The lambda that draws the new page's progress bar. */
class SeekBarLambda(@JvmField val a: Int, @JvmField val b: Path?) {
    fun invoke(scope: Any?): Any? = scope
}

/** The Material progress bar's, which 9.22 has by the name that is the other one's in 9.25. */
class MaterialBarLambda(@JvmField val a: Long, @JvmField val b: Int, @JvmField val c: Float) {
    fun invoke(scope: Any?): Any? = scope
}
