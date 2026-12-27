package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private enum class LongPressSpeedExperiment { TripleSpeed, Speed1_5, Speed2, SmartLongPress, SmartLongPressAnd3x, Speed2And3x }

private enum class KmpLongPressSpeedExperiment { TripleSpeed, Speed1Point5, Speed2, SmartLongPress, SmartLongPressAnd3x, Speed2And3x }

private enum class TouchAction { Down, Move, Up }

class PlaySpeedTest {
    /** Plays at [base], or at [held] while a long press lasts. */
    private class FakePlayer(var base: Float, var held: Float? = null) : SpeedControl {
        override val player: Any get() = this

        override fun current() = held ?: base

        override fun setNormal(speed: Float) {
            base = speed
        }
    }

    private companion object {
        const val NATIVE = 2f
    }

    private val told = ArrayList<String>()
    private val lock = SpeedLock { told.add(it) }

    private fun FakePlayer.hold(speed: Float, slide: Float, sideways: Float = 0f) {
        val before = current()
        held = speed
        lock.pressed(this, before)
        lock.moved(100f, 100f, 1000)
        lock.moved(100f + sideways, 100f + slide, 1000)
        held = null
        lock.released()
    }

    private fun decide(feature: Feature, point: MethodRef, vararg args: Any?): Outcome =
        feature.rules.filterIsInstance<Rule.Method>().single { it.target == point }.decide(Call(args.toList(), Any::class.java))

    @Test
    fun slidingDownKeepsTheSpeedAndTheNextPressRestoresTheOldOne() {
        val player = FakePlayer(1.25f)
        player.hold(3f, slide = 200f)
        assertEquals(3f, player.current())
        assertTrue(lock.unlock(player))
        assertEquals(1.25f, player.current())
        assertEquals(listOf("已锁定倍速，再次长按恢复", "已恢复 1.25x"), told)
        assertFalse(lock.unlock(player))
    }

    @Test
    fun aShortUpwardOrSidewaysSlideLocksNothing() {
        val player = FakePlayer(1f)
        player.hold(3f, slide = 199f)
        player.hold(3f, slide = -500f)
        player.hold(3f, slide = 300f, sideways = -400f)
        assertEquals(1f, player.current())
        assertFalse(lock.unlock(player))
    }

    @Test
    fun aSpeedPickedInTheMenuEndsTheLock() {
        val player = FakePlayer(1f)
        player.hold(3f, slide = 400f)
        player.setNormal(1.5f)
        assertFalse(lock.unlock(player))
        assertEquals(1.5f, player.current())
    }

    @Test
    fun theLockBelongsToOnePlayer() {
        val player = FakePlayer(1f)
        player.hold(3f, slide = 400f)
        assertFalse(lock.unlock(FakePlayer(3f)))
        assertTrue(lock.unlock(player))
    }

    @Test
    fun lockingASecondPlayerKeepsTheFirstOnesLock() {
        val first = FakePlayer(1f)
        val second = FakePlayer(1.5f)
        first.hold(3f, slide = 400f)
        second.hold(3f, slide = 400f)
        assertTrue(lock.unlock(first))
        assertTrue(lock.unlock(second))
        assertEquals(listOf(1f, 1.5f), listOf(first.current(), second.current()))
    }

    @Test
    fun onlyAOneFingerMoveSlides() {
        assertTrue(isSlide(TouchAction.Move, fingers = 1))
        assertFalse(isSlide(TouchAction.Move, fingers = 2))
        assertFalse(isSlide(TouchAction.Up, fingers = 1))
    }

    @Test
    fun theCustomSpeedIsWhatALongPressPlaysAt() {
        val setting = longPressSpeed.setting as IntSetting
        assertEquals(listOf("0.5x", "3x"), listOf(setting.values.first(), setting.values.last()).map(setting.label))
        assertEquals("1.25x", setting.label(5))
        for (point in listOf(PlaySpeed.pressSpeed, PlaySpeed.kmpPressSpeed)) assertEquals(Outcome.Return(3f), decide(longPressSpeed, point, null))
    }

    @Test
    fun everyGroupMovesToOneWith3xAndKeepsItsLongPressSpeed() {
        val expected = mapOf(
            LongPressSpeedExperiment.TripleSpeed to (LongPressSpeedExperiment.Speed2And3x to 3f),
            LongPressSpeedExperiment.Speed1_5 to (LongPressSpeedExperiment.Speed2And3x to 1.5f),
            LongPressSpeedExperiment.Speed2 to (LongPressSpeedExperiment.Speed2And3x to NATIVE),
            LongPressSpeedExperiment.SmartLongPress to (LongPressSpeedExperiment.SmartLongPressAnd3x to NATIVE),
        )
        for ((group, result) in expected) {
            // Bilibili builds the config inside the first long press.
            val press = decide(tripleSpeed, PlaySpeed.pressSpeed, null) as Outcome.Transform
            assertEquals(Outcome.Rewrite(listOf(result.first)), decide(tripleSpeed, PlaySpeed.group, group))
            assertEquals(result.second, press.result(NATIVE))
        }
        for (group in LongPressSpeedExperiment.entries - expected.keys) assertEquals(Outcome.Proceed, decide(tripleSpeed, PlaySpeed.kmpGroup, group))
    }

    @Test
    fun theKmpPlayerNamesThe1_5GroupDifferently() {
        assertEquals(
            Outcome.Rewrite(listOf(KmpLongPressSpeedExperiment.Speed2And3x)),
            decide(tripleSpeed, PlaySpeed.kmpGroup, KmpLongPressSpeedExperiment.Speed1Point5),
        )
        assertEquals(1.5f, (decide(tripleSpeed, PlaySpeed.kmpPressSpeed, null) as Outcome.Transform).result(NATIVE))
    }

    @Test
    fun eachPlayerKeepsItsOwnLongPressSpeed() {
        decide(tripleSpeed, PlaySpeed.group, LongPressSpeedExperiment.TripleSpeed)
        decide(tripleSpeed, PlaySpeed.kmpGroup, KmpLongPressSpeedExperiment.Speed2)
        assertEquals(3f, (decide(tripleSpeed, PlaySpeed.pressSpeed, null) as Outcome.Transform).result(NATIVE))
        assertEquals(NATIVE, (decide(tripleSpeed, PlaySpeed.kmpPressSpeed, null) as Outcome.Transform).result(NATIVE))
    }

    @Test
    fun anUnknownFrameRateAllows3xAndAHighOneDoesNot() {
        for (point in listOf(PlaySpeed.frameRate, PlaySpeed.kmpFrameRate)) {
            assertEquals(Outcome.Return(true), decide(tripleSpeed, point, 0f))
            for (fps in listOf(30f, 60f)) assertEquals(Outcome.Proceed, decide(tripleSpeed, point, fps))
        }
    }
}
