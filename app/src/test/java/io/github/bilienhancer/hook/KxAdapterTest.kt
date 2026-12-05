package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.Rule
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Like kotlinx, an unknown name is -3 for a class and an exception for a list, a map or a primitive. */
class FakeDescriptor(
    private val name: String,
    private val elements: List<Pair<String, FakeDescriptor>>? = emptyList(),
    val indexReads: AtomicInteger = AtomicInteger(),
) : SerialDescriptor {
    override fun getSerialName() = name
    override fun getElementIndex(name: String): Int {
        indexReads.incrementAndGet()
        val fields = elements ?: throw IllegalArgumentException("$name is not a valid list index")
        return fields.indexOfFirst { it.first == name }.takeIf { it >= 0 } ?: -3
    }
    override fun getElementDescriptor(index: Int): SerialDescriptor = elements!![index].second
}

class FakeStrategy(private val descriptor: () -> SerialDescriptor) : DeserializationStrategy<Any> {
    constructor(descriptor: SerialDescriptor) : this({ descriptor })

    override fun getDescriptor() = descriptor()
}

class KxAdapterTest {
    private val splashList = "kntr.srcs.app.splash.model.SplashListResponse"
    private val envelope = "com.bilibili.ktor.KApiResponse"
    private val rig = AdapterRig(
        listOf(AdapterRig.feature("splash", Rule.Kx(splashList) { it.put("list", JSONArray()) })),
    )
    private val adapter = KxAdapter(rig.xposed, rig.router, rig.log)
    private val json = Json()
    private val decode = Json::class.java.getMethod("decodeFromString", DeserializationStrategy::class.java, String::class.java)
    private val body = """{"max_time":10,"list":[{"id":1}],"splash_request_id":"r"}"""

    private fun decode(strategy: DeserializationStrategy<Any>, text: String) =
        rig.xposed.call(decode, json, strategy, text) as String

    private fun root(serialName: String) = FakeStrategy(FakeDescriptor(serialName))

    private fun wrapped(data: String, reads: AtomicInteger = AtomicInteger()) = FakeStrategy(
        FakeDescriptor(
            envelope,
            listOf("code" to FakeDescriptor("kotlin.Int"), "message" to FakeDescriptor("kotlin.String"), "data" to FakeDescriptor(data)),
            reads,
        ),
    )

    private fun installed() = adapter.also { it.scan(testLoader) }

    @Test
    fun hooksTheJsonDecodeFromStringOfTheStringFormat() {
        installed()
        assertEquals(PointStatus.Installed(Locator.NAME), adapter.status)
        assertEquals(decode, rig.xposed.hooks.single().target)
    }

    @Test
    fun countsEveryCallEvenWhenInactiveAndHandsTheDecoderTheTextUntouched() {
        installed()
        repeat(3) { assertSame(body, decode(root(splashList), body)) }
        assertEquals(3, adapter.calls)
    }

    @Test
    fun editsTheRootWhenItsSerialNameIsWanted() {
        installed()
        rig.enable("splash")
        val seen = JSONObject(decode(root(splashList), body))
        assertEquals(0, seen.getJSONArray("list").length())
        assertEquals(10, seen.getInt("max_time"))
        assertEquals("r", seen.getString("splash_request_id"))
    }

    @Test
    fun nullableRootMatchesLikeTheTypeItself() {
        installed()
        rig.enable("splash")
        assertEquals(0, JSONObject(decode(root("$splashList?"), body)).getJSONArray("list").length())
    }

    @Test
    fun editsTheDataFieldOfAnEnvelopeAndLeavesTheEnvelopeAlone() {
        installed()
        rig.enable("splash")
        val seen = JSONObject(decode(wrapped("$splashList?"), """{"code":0,"message":"0","data":$body}"""))
        assertEquals(0, seen.getInt("code"))
        assertEquals("0", seen.getString("message"))
        assertEquals(0, seen.getJSONObject("data").getJSONArray("list").length())
        assertEquals(10, seen.getJSONObject("data").getInt("max_time"))
    }

    @Test
    fun otherTypesAndOtherEnvelopesPassThroughUntouched() {
        installed()
        rig.enable("splash")
        assertSame(body, decode(root("kntr.other.Thing"), body))
        val text = """{"code":0,"message":"0","data":$body}"""
        assertSame(text, decode(wrapped("kntr.other.Thing"), text))
    }

    @Test
    fun textThatIsNotAnObjectOrWhoseFieldIsNotAnObjectPassesThrough() {
        installed()
        rig.enable("splash")
        assertSame("[1,2]", decode(root(splashList), "[1,2]"))
        val nullData = """{"code":-404,"message":"gone","data":null}"""
        assertSame(nullData, decode(wrapped("$splashList?"), nullData))
        val noData = """{"code":-404,"message":"gone"}"""
        assertSame(noData, decode(wrapped("$splashList?"), noData))
    }

    @Test
    fun togglingTheFeatureTakesEffectOnTheNextDecodeWithoutRelearningTheEnvelope() {
        installed()
        val text = """{"code":0,"message":"0","data":$body}"""
        val strategy = wrapped("$splashList?")
        rig.enable(Features.TRACE)
        assertSame(text, decode(strategy, text))
        rig.enable(Features.TRACE, "splash")
        assertEquals(0, JSONObject(decode(strategy, text)).getJSONObject("data").getJSONArray("list").length())
        rig.disable("splash")
        assertSame(text, decode(strategy, text))
    }

    @Test
    fun looksUpDataOncePerSerialNameAcrossTypeArguments() {
        installed()
        rig.enable("splash")
        val reads = AtomicInteger()
        val text = """{"code":0,"message":"0","data":$body}"""
        repeat(3) {
            decode(wrapped("$splashList?", reads), text)
            assertSame(text, decode(wrapped("kntr.other.Thing", reads), text))
        }
        assertEquals(1, reads.get())
    }

    @Test
    fun aListRootPassesThroughAndIsAskedOnce() {
        installed()
        rig.enable("splash")
        val reads = AtomicInteger()
        repeat(3) { assertSame("[1]", decode(FakeStrategy(FakeDescriptor("kotlin.collections.ArrayList", null, reads)), "[1]")) }
        assertEquals(1, reads.get())
        assertTrue(rig.log.warns.isEmpty())
    }

    @Test
    fun traceLogsEachSerialNameOnce() {
        installed()
        rig.enable(Features.TRACE)
        decode(root("a.B"), "{}")
        decode(root("a.B"), "{}")
        decode(root("a.C?"), "{}")
        assertEquals(listOf("route kind=kotlinx mode=kotlinx route=a.B", "route kind=kotlinx mode=kotlinx route=a.C"), rig.routeLog)
    }

    @Test
    fun aDescriptorThatCannotBeReadPassesTheCallThroughAndWarnsOnce() {
        installed()
        rig.enable("splash")
        val broken = FakeStrategy { error("no descriptor") }
        assertSame(body, decode(broken, body))
        assertSame(body, decode(broken, body))
        assertEquals(1, rig.log.warns.size)
    }

    @Test
    fun missingJsonClassIsNotFound() {
        adapter.scan(HidingLoader(setOf("kotlinx.serialization.json.Json")))
        assertEquals(PointStatus.NotFound("class kotlinx.serialization.json.Json"), adapter.status)
        assertTrue(rig.xposed.hooks.isEmpty())
    }
}
