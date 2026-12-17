package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShareContactPrivacyTest {
    private val rules = shareContactPrivacy.rules.filterIsInstance<Rule.Method>()

    private fun rule(name: String) = rules.single { it.target.name == name }

    private fun Rule.Method.run(call: Call): Pair<Outcome, Long> = Blocked.tally { decide(call) }

    private fun shareMap(vararg extra: Pair<String, String>) = hashMapOf(
        "oid" to "BV1xx", "sid" to "1", "share_id" to "main.ugc-video-detail.0.0.pv", "share_origin" to "vinfo_player",
        "spmid" to "main.ugc-video-detail.0.0", "from_spmid" to "tm.recommend.0.0", "scene_type" to "avatar",
        "share_session_id" to "session-1", *extra,
    )

    private fun kept(vararg extra: Pair<String, String>) = shareMap(*extra).apply { keys.removeAll(setOf("upmid", "upmid_list", "share_session_id")) }

    @Test
    fun contactExposureAndSelectionLoseTheMidAndSessionAndKeepTheRest() {
        for (event in listOf("main.public-community.share.im-up-avatar.show", "main.public-community.share.im-up-avatar-btn.click")) {
            val host = shareMap("upmid" to "12345", "order" to "2", "action" to "select")
            val report = rule(if (event.endsWith(".show")) "reportExposure" else "reportClick")
            val args = if (event.endsWith(".show")) listOf(false, event, host, null) else listOf(false, event, host)

            val (outcome, blocked) = report.run(Call(args, Void.TYPE))

            val expected = args.toMutableList().also { it[2] = kept("upmid" to "12345", "order" to "2", "action" to "select") }
            assertEquals(Outcome.Rewrite(expected), outcome)
            assertEquals(1L, blocked)
            assertEquals("12345", host["upmid"])
            assertEquals("session-1", host["share_session_id"])
        }
    }

    @Test
    fun sendLosesTheMidListAndMoreTileLosesTheSession() {
        val send = shareMap("upmid_list" to "[12345]", "order_list" to "[2]")
        val (sent) = rule("reportClick").run(Call(listOf(false, "main.public-community.share.im-up-avatar.click", send), Void.TYPE))
        assertEquals(Outcome.Rewrite(listOf(false, "main.public-community.share.im-up-avatar.click", kept("order_list" to "[2]"))), sent)

        val (more) = rule("reportClick").run(Call(listOf(false, "main.public-community.share.im-up-avatar-more.click", shareMap()), Void.TYPE))
        assertEquals(Outcome.Rewrite(listOf(false, "main.public-community.share.im-up-avatar-more.click", kept())), more)

        val (moreShown) = rule("reportExposure").run(Call(listOf(false, "main.public-community.share.im-up-avatar-more.show", shareMap(), null), Void.TYPE))
        assertEquals(Outcome.Rewrite(listOf(false, "main.public-community.share.im-up-avatar-more.show", kept(), null)), moreShown)
    }

    @Test
    fun otherEventsAndCleanMapsPassUntouched() {
        val click = rule("reportClick")
        assertEquals(Outcome.Proceed to 0L, click.run(Call(listOf(false, "main.public-community.share.panel.click", shareMap("upmid" to "1")), Void.TYPE)))
        assertEquals(Outcome.Proceed to 0L, click.run(Call(listOf(false, "main.public-community.share.im-up-avatar.click", kept()), Void.TYPE)))
        assertEquals(Outcome.Proceed to 0L, click.run(Call(listOf(false, "main.public-community.share.im-up-avatar.click", null), Void.TYPE)))
        assertNull(withoutShareContact("main.im.chat.send.click", mapOf("upmid" to "1")))
    }

    @Test
    fun queuedRowsLoseTheContactInBothQueuesWithoutTouchingTheStoredMap() {
        val stored = mapOf("upmid" to "12345", "share_session_id" to "session-1", "order" to "1")
        val event = "main.public-community.share.im-up-avatar.show"

        val legacyRow = listOf("log", event, 0, 2, null, stored, null)
        val (legacy, blocked) = rules.single { it.target == NEURON_EVENT_CTOR }.run(Call(legacyRow, Void.TYPE))
        val pushRow = listOf(2, "id", event, null, 0L, 0, null, stored, 1)
        val (push) = rules.single { it.target == STORED_EVENT_CTOR }.run(Call(pushRow, Void.TYPE))

        assertEquals(Outcome.Rewrite(legacyRow.toMutableList().apply { this[5] = mapOf("order" to "1") }), legacy)
        assertEquals(Outcome.Rewrite(pushRow.toMutableList().apply { this[7] = mapOf("order" to "1") }), push)
        assertEquals(0L, blocked)
        assertEquals("12345", stored["upmid"])
    }
}
