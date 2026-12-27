package io.github.bilienhancer.hook

import org.junit.Assert.assertEquals
import org.junit.Test

class TabSwipeTest {
    /** The publish button is the third of five. */
    private fun target(current: Int, x: Float, flick: Int = 0) =
        swipeTarget(listOf(100f, 300f, 500f, 700f, 900f), current, button = 2, x, flick)

    @Test
    fun `picks what the finger stops on, the button included`() {
        assertEquals(1, target(current = 0, x = 320f))
        assertEquals(2, target(current = 0, x = 510f))
        assertEquals(4, target(current = 0, x = 2000f, flick = 1))
        assertEquals(3, target(current = 3, x = 640f))
    }

    @Test
    fun `a flick that ends on the current tab goes to the next one`() {
        assertEquals(1, target(current = 0, x = 150f, flick = 1))
        assertEquals(3, target(current = 4, x = 850f, flick = -1))
    }

    @Test
    fun `a flick passes over the button`() {
        assertEquals(3, target(current = 1, x = 350f, flick = 1))
        assertEquals(3, target(current = 0, x = 480f, flick = 1))
        assertEquals(1, target(current = 4, x = 520f, flick = -1))
    }

    @Test
    fun `a flick with no tab ahead stays`() {
        assertEquals(0, target(current = 0, x = 60f, flick = -1))
        assertEquals(4, target(current = 4, x = 950f, flick = 1))
        assertEquals(0, swipeTarget(listOf(100f, 300f), current = 0, button = 1, x = 290f, flick = 1))
    }

    @Test
    fun `works without the button`() {
        assertEquals(1, swipeTarget(listOf(100f, 300f), current = 0, button = -1, x = 150f, flick = 1))
        assertEquals(0, swipeTarget(listOf(100f, 300f), current = 0, button = -1, x = 60f, flick = -1))
    }
}
