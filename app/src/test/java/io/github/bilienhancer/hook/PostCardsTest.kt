package io.github.bilienhancer.hook

import org.junit.Assert.assertEquals
import org.junit.Test

class PostCardsTest {
    private fun cards(vararg parts: Pair<Float, Float>, startsPost: Boolean = true) =
        postCards(parts.toList(), height = 1000, beyond = 50f) { startsPost }.map { it.top to it.bottom }

    @Test
    fun `parts without space between them share a card`() {
        assertEquals(
            listOf(10f to 400f, 420f to 900f),
            cards(10f to 100f, 100f to 400f, 420f to 500f, 500f to 900f),
        )
    }

    @Test
    fun `rounding between two parts does not split a card`() {
        assertEquals(listOf(10f to 400f), cards(10f to 100.4f, 100.9f to 400f))
    }

    @Test
    fun `a card cut off at the top hides its corners unless it starts there`() {
        assertEquals(listOf(-52f to 300f), cards(-2f to 300f, startsPost = false))
        assertEquals(listOf(-2f to 300f), cards(-2f to 300f, startsPost = true))
        assertEquals(listOf(5f to 300f), cards(5f to 300f, startsPost = false))
    }

    @Test
    fun `a card cut off at the bottom hides its corners`() {
        assertEquals(listOf(10f to 1050f), cards(10f to 1000f))
        assertEquals(listOf(10f to 999f), cards(10f to 999f))
    }

    @Test
    fun `no parts, no cards`() {
        assertEquals(emptyList<Pair<Float, Float>>(), cards())
    }
}
