package io.github.bilipure.hook

import io.github.bilipure.core.AdapterStatus
import io.github.bilipure.core.Features
import io.github.bilipure.core.Rule
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.json.internal.StreamingJsonDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class KxAdapterTest {
    private val rig = AdapterRig(listOf(AdapterRig.feature("splash", Rule.Kx("kntr.splash.List") { (it as String) + "!" })))
    private val adapter = KxAdapter(rig.xposed, rig.router, rig.log)
    private val decoder = StreamingJsonDecoder()
    private val decode = StreamingJsonDecoder::class.java.getDeclaredMethod("decodeSerializableValue", DeserializationStrategy::class.java)

    private fun strategy(serialName: String) = object : DeserializationStrategy<Any> {
        override fun getDescriptor() = object : SerialDescriptor {
            override fun getSerialName() = serialName
        }
    }

    private fun decode(serialName: String, value: Any?): Any? {
        decoder.next = { value }
        return rig.xposed.call(decode, decoder, strategy(serialName))
    }

    @Test
    fun hooksDecodeSerializableValueOfTheStreamingDecoder() {
        adapter.install(testLoader)
        assertEquals(AdapterStatus.Installed, adapter.status)
        assertEquals(decode, rig.xposed.hooks.single().target)
    }

    @Test
    fun countsEveryCallEvenWhenInactiveAndLeavesTheResultAlone() {
        adapter.install(testLoader)
        val value = "v"
        repeat(3) { assertSame(value, decode("kntr.splash.List", value)) }
        assertEquals(3, adapter.calls)
    }

    @Test
    fun routesTheDecodedValueBySerialName() {
        adapter.install(testLoader)
        rig.enable("splash")
        assertEquals("v!", decode("kntr.splash.List", "v"))
        assertEquals("v", decode("kntr.other", "v"))
        assertNull(decode("kntr.splash.List", null))
    }

    @Test
    fun traceLogsEachSerialNameOnce() {
        adapter.install(testLoader)
        rig.enable(Features.TRACE)
        decode("a.B", "x")
        decode("a.B", "x")
        decode("a.C", "x")
        assertEquals(listOf("route kind=kotlinx mode=kotlinx route=a.B", "route kind=kotlinx mode=kotlinx route=a.C"), rig.log.infos)
    }

    @Test
    fun missingDecoderIsMissing() {
        adapter.install(HidingLoader(setOf("kotlinx.serialization.json.internal.StreamingJsonDecoder")))
        assertEquals(
            AdapterStatus.Missing("class kotlinx.serialization.json.internal.StreamingJsonDecoder"),
            adapter.status,
        )
    }
}
