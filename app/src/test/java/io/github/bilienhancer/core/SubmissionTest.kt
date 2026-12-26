package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubmissionTest {
    private fun draft(key: String, from: String, to: String = from, action: String? = null) = Draft(0).apply {
        kind = MarkKind.of(key)!!
        while (action != null && this.action != action) switchAction()
        this.from = from
        this.to = to
    }

    private fun prepare(vararg drafts: Draft, lengthSec: Double? = 100.0) = Submission(lengthSec).prepare(drafts.toList())
    private fun problem(vararg drafts: Draft, lengthSec: Double? = 100.0) = prepare(*drafts, lengthSec = lengthSec).exceptionOrNull()?.message

    @Test
    fun goodDraftsBecomeSegments() {
        assertEquals(
            listOf(
                NewSegment(10.0, 11.0, "sponsor", "skip"),
                NewSegment(25.0, 25.0, "poi_highlight", "poi"),
                NewSegment(12.0, 15.0, "jumpscare", "mute"),
                NewSegment(0.0, 0.0, "exclusive_access", "full"),
                NewSegment(0.0, 0.0, "sponsor", "full"),
            ),
            prepare(
                draft("sponsor", "10", "0:11"),
                draft("poi_highlight", "25"),
                draft("jumpscare", "12", "15"),
                draft("exclusive_access", "not looked at"),
                draft("sponsor", "", action = "full"),
            ).getOrThrow(),
        )
    }

    @Test
    fun aBadDraftIsNamedWithWhatIsWrong() {
        assertNotNull(problem())
        val good = draft("intro", "1", "2")
        val bad = mapOf(
            draft("intro", "x", "5") to "看不懂",
            draft("intro", "5", "") to "看不懂",
            draft("intro", "5", "5") to "晚",
            draft("intro", "90", "100.2") to "超出",
            draft("sponsor", "10", "10.5") to "太短",
            draft("poi_highlight", "1.5") to "靠前",
            draft("poi_highlight", "101") to "超出",
        )
        for ((draft, words) in bad) {
            val text = problem(good, draft)!!
            assertTrue(text, text.startsWith("第 2 段") && words in text)
        }
    }

    @Test
    fun withoutTheLengthOfTheVideoOnlyTheDraftsAreChecked() {
        assertNull(problem(draft("intro", "0", "9999"), lengthSec = null))
        assertNotNull(problem(draft("intro", "9", "8"), lengthSec = null))
    }

    @Test
    fun togetherTheyCoverAtMostFourFifthsOfTheVideo() {
        assertNull(problem(draft("intro", "0", "80")))
        assertNotNull(problem(draft("intro", "0", "80.5")))
        assertNotNull(problem(draft("intro", "0", "50"), draft("outro", "60", "95")))
        assertNull("overlaps count once", problem(draft("intro", "0", "60"), draft("outro", "20", "70"), draft("filler", "30", "40")))
        assertNull("black borders do not count", problem(draft("padding", "0", "90"), draft("intro", "0", "20")))
    }

    @Test
    fun anotherKindKeepsTheActionIfItCan() {
        val draft = draft("sponsor", "1", "2", action = "full")
        draft.kind = MarkKind.of("selfpromo")!!
        assertEquals("full", draft.action)
        draft.kind = MarkKind.of("intro")!!
        assertEquals("skip", draft.action)
        draft.switchAction()
        assertEquals("skip", draft.action)
    }

    @Test
    fun mutingIsOnlyOfferedWhereThisModuleActsOnIt() {
        assertEquals(listOf("jumpscare"), MarkKind.all.filter { "mute" in it.offered }.map { it.key })
    }

    @Test
    fun aTwinMarksMostlyTheSame() {
        fun raw(from: Double, to: Double, category: String, action: String) = RawSegment(from, to, "1", "u", category, action, 100.0, 0, 5)
        val known = listOf(raw(10.0, 30.0, "sponsor", "skip"), raw(50.0, 50.0, "poi_highlight", "poi"), raw(0.0, 0.0, "selfpromo", "full"))
        fun hasTwin(from: Double, to: Double, category: String, action: String) =
            Submission.twinOf(NewSegment(from, to, category, action), known) != null

        assertTrue(hasTwin(11.0, 29.0, "sponsor", "skip"))
        assertTrue("0.8 of the shorter one", hasTwin(26.0, 31.0, "sponsor", "skip"))
        assertFalse(hasTwin(26.1, 31.1, "sponsor", "skip"))
        assertFalse(hasTwin(30.0, 50.0, "sponsor", "skip"))
        assertFalse(hasTwin(11.0, 29.0, "intro", "skip"))
        assertTrue(hasTwin(51.0, 51.0, "poi_highlight", "poi"))
        assertFalse(hasTwin(52.0, 52.0, "poi_highlight", "poi"))
        assertTrue(hasTwin(0.0, 0.0, "selfpromo", "full"))
        assertFalse(hasTwin(0.0, 0.0, "sponsor", "full"))
    }

    @Test
    fun aMarkMovesOnlyToKindsWithItsAction() {
        fun others(category: String, action: String) =
            MarkKind.insteadOf(RawSegment(1.0, 2.0, "1", "u", category, action, 0.0, 0, 0)).map { it.key }
        val forSkip = others("sponsor", "skip")
        assertTrue("intro" in forSkip)
        assertTrue(forSkip.none { it in setOf("sponsor", "poi_highlight", "jumpscare", "exclusive_access") })
        assertTrue("jumpscare" in others("sponsor", "mute"))
        for ((category, action) in listOf("sponsor" to "full", "selfpromo" to "full", "poi_highlight" to "poi")) {
            assertEquals(emptyList<String>(), others(category, action))
        }
    }

    @Test
    fun theSpanOfAMarkIsText() {
        fun span(action: String, from: Double, to: Double) = RawSegment(from, to, "1", "u", "sponsor", action, 0.0, 0, 0).span()
        assertEquals("1:23.5 – 2:00.0", span("skip", 83.5, 120.0))
        assertEquals("1:23.5", span("poi", 83.5, 83.5))
        assertEquals("整个视频", span("full", 0.0, 0.0))
    }

    @Test
    fun theEndOfTheVideoMayBeRoundedUp() {
        val lengthMs = 160_363L
        for ((category, from) in listOf("outro" to "150", "poi_highlight" to Timecode.precise(lengthMs))) {
            val segment = prepare(draft(category, from, Timecode.precise(lengthMs)), lengthSec = lengthMs / 1000.0).getOrThrow().single()
            assertEquals(160.363, segment.endSec, 0.0)
        }
    }
}
