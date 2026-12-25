package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Test

class NeuronLogPrivacyTest {
    private val rule = neuronLogPrivacy.rules.filterIsInstance<Rule.Method>().single()

    private fun log(tag: String?, message: String?) = rule.decide(Call(listOf(tag, message), Void.TYPE))

    @Test
    fun theUploadDumpNeverReachesTheLog() {
        val dump = "Post packages, buvid=XY1A2B3C4D5E6F7A8B9C0D1E2F3A4B5C6D7E8\n" +
            "1f2e3d(42), main.homepage.avatar.click, {mid=208259, query=bilibili}"
        assertEquals(Outcome.Return(null), log("neuron.RemoteConsumer", dump))
        assertEquals(Outcome.Return(null), log("neuron.RemoteConsumer", "Post packages, buvid=\n"))
    }

    @Test
    fun theLineOfEachEventNeverReachesTheLog() {
        val event = """{"eventId":"main.homepage.avatar.click","extend":{"mid":"208259"},"status":"success","net":1}"""
        assertEquals(Outcome.Return(null), log("neuron.logTrack", event))
    }

    @Test
    fun uploadResultsAndErrorsStillReachTheLog() {
        assertEquals(Outcome.Proceed, log("neuron.RemoteConsumer", "Post result, code: 200, length: 1532."))
        assertEquals(Outcome.Proceed, log("neuron.RemoteConsumer", "Post result, code: -1, length: 0."))
        assertEquals(Outcome.Proceed, log("neuron.RemoteConsumer", "Post package error."))
    }

    @Test
    fun otherTagsPassEvenWithTheSamePrefix() {
        assertEquals(Outcome.Proceed, log("neuron.api", "Post packages, buvid=XY1A"))
        assertEquals(Outcome.Proceed, log(null, "Post packages, buvid=XY1A"))
        assertEquals(Outcome.Proceed, log("neuron.RemoteConsumer", null))
    }
}
