package io.github.bilienhancer.hook

import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.MineSnapshotCodec
import io.github.bilienhancer.core.RecordingLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MineSnapshotSenderTest {
    private val stored = MineSnapshot.defaultTemplate().copy(capturedAt = 12L, hasVipBanner = false)

    private fun sender(
        log: RecordingLogger = RecordingLogger(),
        app: Boolean = true,
        queue: MutableList<() -> Unit>? = null,
        read: (android.content.Context) -> String?,
    ) = object : MineSnapshotSender(
        log,
        { if (app) android.content.ContextWrapper(null) else null },
        { task -> if (queue != null) queue += task else task() },
    ) {
        override fun readStored(app: android.content.Context): String? = read(app)
    }

    private fun asked(sender: MineSnapshotSender): List<MineSnapshot?> {
        val replies = ArrayList<MineSnapshot?>()
        sender.stored { replies += it }
        return replies
    }

    @Test
    fun theStoredPageIsReadOnTheWorkerAndDecoded() {
        val queue = ArrayList<() -> Unit>()
        val sender = sender(queue = queue) { MineSnapshotCodec.encode(stored) }
        val replies = asked(sender)
        assertTrue("nothing runs on the caller's thread", replies.isEmpty())
        queue.forEach { it() }
        assertEquals(listOf<MineSnapshot?>(stored), replies)
    }

    @Test
    fun noStoredPageNoApplicationOrUnreadableTextAllAnswerNull() {
        assertEquals(listOf<MineSnapshot?>(null), asked(sender { null }))
        assertEquals(listOf<MineSnapshot?>(null), asked(sender(app = false) { MineSnapshotCodec.encode(stored) }))
        assertEquals(listOf<MineSnapshot?>(null), asked(sender { "not json" }))
    }

    @Test
    fun aProviderThatCannotBeReachedAnswersNullAndIsLogged() {
        val log = RecordingLogger()
        assertEquals(listOf<MineSnapshot?>(null), asked(sender(log) { throw SecurityException("hidden") }))
        assertEquals(1, log.warns.size)
    }

    @Test
    fun aWorkerThatCannotStartAnswersNull() {
        val log = RecordingLogger()
        val sender = MineSnapshotSender(log, { null }) { throw IllegalStateException("gone") }
        assertEquals(listOf<MineSnapshot?>(null), asked(sender))
        assertEquals(1, log.warns.size)
    }
}
