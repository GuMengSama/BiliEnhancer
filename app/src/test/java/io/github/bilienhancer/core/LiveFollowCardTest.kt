package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveFollowCardTest {
    private fun run(target: MethodRef, room: Any, vararg args: Any?): Pair<Outcome, Long> {
        val rule = liveFollowCard.rules.filterIsInstance<Rule.Method>().single { it.target == target }
        return Blocked.tally { rule.decide(Call(args.asList(), Void.TYPE, receiver = room)) }
    }

    @Test
    fun everyTriggerIsDroppedAndARoomCountsOnce() {
        for (target in listOf(LiveFollowCard.oldRoom, LiveFollowCard.newRoom)) {
            val room = Any()
            assertEquals(Outcome.Return(null) to 1L, run(target, room, 3))
            assertEquals("a second trigger in the room", Outcome.Return(null) to 0L, run(target, room, 1))
            assertEquals("another room", Outcome.Return(null) to 1L, run(target, Any(), 3))
        }
    }

    @Test
    fun aCardTheServerSendsNeverWaitsToBeShown() {
        val room = Any()
        assertEquals(Outcome.Return(null) to 1L, run(LiveFollowCard.sentCard, room, 0, true))
        assertEquals("what else is on screen stays known", Outcome.Proceed to 0L, run(LiveFollowCard.sentCard, room, 2, true))
    }
}
