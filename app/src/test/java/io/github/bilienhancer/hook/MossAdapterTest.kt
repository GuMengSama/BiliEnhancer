package io.github.bilienhancer.hook

import io.github.bilienhancer.core.CallbackProxy
import io.github.bilienhancer.core.Exchange
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Locations
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.ProtoMessage
import io.github.bilienhancer.core.Rule
import io.github.bilienhancer.core.foundAt
import io.github.bilienhancer.core.proto
import io.github.bilienhancer.fakehost.Ctx
import io.github.bilienhancer.fakehost.Descriptor
import io.github.bilienhancer.fakehost.MossCallback
import io.github.bilienhancer.fakehost.RecordingCallback
import io.github.bilienhancer.fakehost.RestSpec
import kntr.base.moss.ignet.impl.grpc.GrpcEngine
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MossAdapterTest {
    private val dynAll = "bilibili.app.dynamic.v2.Dynamic/DynAll"
    private val rig = AdapterRig(
        listOf(
            AdapterRig.feature("dyn", Rule.Moss(dynAll) { it + 1 }),
            AdapterRig.feature("other", Rule.Moss("bilibili.app.show.v1.Popular/Index") { it + 2 }),
        ),
    )
    private val adapter = MossAdapter(rig.xposed, rig.router, rig.log)
    private val engine = GrpcEngine()
    private val publicA = GrpcEngine::class.java.getMethod(
        "a", Ctx::class.java, Descriptor::class.java, ByteArray::class.java, MossCallback::class.java, RestSpec::class.java,
    )

    private fun installed() = adapter.also { it.scan(testLoader) }

    private fun call(
        callback: MossCallback?,
        service: String = "Dynamic",
        method: String = "DynAll",
        pkg: String = "bilibili.app.dynamic.v2",
        rest: RestSpec? = null,
    ) = rig.xposed.call(publicA, engine, Ctx(), Descriptor(pkg, service, method), byteArrayOf(1, 2, 3), callback, rest)

    @Test
    fun qualityBindsRequestAndReplyPerCallWithoutSuppressingOtherRules() {
        val rpc = "bilibili.app.playerunite.v1.Player/PlayViewUnite"
        val playback = AdapterRig(listOf(Features.byKey(Features.VIDEO_QUALITY)!!,
            AdapterRig.feature("other", Rule.Moss(rpc) { bytes -> ProtoMessage.edit(bytes) { it.setVarint(99, 1) } })))
        MossAdapter(playback.xposed, playback.router, playback.log).scan(testLoader)
        val descriptor = Descriptor("bilibili.app.playerunite.v1", "Player", "PlayViewUnite")
        val detail = proto { message(1) { varint(3, 32) } }
        val reply = proto { message(1) { varint(1, 32); message(5) { message(1) { varint(1, 120) }; message(2) { string(1, "url") } } } }
        fun send(request: ByteArray, callback: MossCallback) {
            playback.xposed.call(publicA, engine, Ctx(), descriptor, request, callback, null)
        }
        playback.enable("other")
        send(detail, RecordingCallback())
        assertSame(detail, engine.seenRequest)
        playback.enable(Features.VIDEO_QUALITY)
        val ordinary = RecordingCallback()
        send(detail, ordinary)
        val rewritten = engine.seenRequest!!
        assertEquals(127L, ProtoMessage.parse(rewritten).message(1)!!.varint(3))
        val wrapped = engine.seenCallback!!
        send(rewritten, wrapped)
        assertSame(rewritten, engine.seenRequest)
        assertSame(wrapped, engine.seenCallback)
        for (excluded in listOf(proto { message(1) { varint(6, 1) } }, proto { message(1) {}; string(2, "StoryActivity") })) {
            val callback = RecordingCallback()
            send(excluded, callback)
            assertSame(excluded, engine.seenRequest)
            engine.seenCallback!!.onNext(reply)
            val result = ProtoMessage.parse(callback.replies.single())
            assertEquals(32L, result.message(1)!!.varint(1))
            assertEquals(1L, result.varint(99))
        }
        wrapped.onNext(reply)
        assertEquals(120L, ProtoMessage.parse(ordinary.replies.single()).message(1)!!.varint(1))
    }

    @Test
    fun rewritesTheReplyOfARoutedRpcAndForwardsEverythingElse() {
        installed()
        rig.enable("dyn")
        val callback = RecordingCallback()
        call(callback)
        val wrapped = engine.seenCallback!!
        assertNotSame(callback, wrapped)
        wrapped.onNext(byteArrayOf(5))
        val error = IllegalStateException("e")
        wrapped.onError(error)
        wrapped.onCompleted()
        assertEquals(0L, wrapped.a(byteArrayOf()))
        assertArrayEquals(byteArrayOf(5, 1), callback.replies.single())
        assertEquals(listOf<Exception>(error), callback.errors)
        assertEquals(1, callback.completed)
        assertArrayEquals(byteArrayOf(1, 2, 3), engine.seenRequest)
    }

    /** Like the host's `KBusinessException`. */
    class Refusal(@Suppress("unused") val code: Int) : Exception()

    @Test
    fun aRuleMayAnswerForACallBilibiliRefusedAndTheOtherRulesEditItsReply() {
        val codes = ArrayList<Int>()
        val refused = AdapterRig(
            listOf(
                AdapterRig.feature("recovers", Rule.Moss(dynAll, prepare = { Exchange(it, recover = { code, _ -> codes.add(code); if (code == -404) byteArrayOf(7) else null }) }) { it }),
                AdapterRig.feature("dyn", Rule.Moss(dynAll) { it + 1 }),
            ),
        )
        MossAdapter(refused.xposed, refused.router, refused.log).scan(testLoader)
        fun fail(error: Exception) = RecordingCallback().also {
            refused.xposed.call(publicA, engine, Ctx(), Descriptor("bilibili.app.dynamic.v2", "Dynamic", "DynAll"), byteArrayOf(1), it, null)
            engine.seenCallback!!.onError(error)
        }
        refused.enable("recovers", "dyn")

        val answered = fail(Refusal(-404))
        assertArrayEquals(byteArrayOf(7, 1), answered.replies.single())
        assertEquals(1, answered.completed)
        assertEquals(1, fail(Refusal(-403)).errors.size)
        assertEquals("a network error has no code", 1, fail(IllegalStateException("offline")).errors.size)
        assertEquals(listOf(-404, -403), codes)
    }

    /** Answers the call for [again] with [answer], and leaves the others to the test. */
    private fun sendingAgain(again: ByteArray, answer: (MossCallback) -> Unit): RecordingCallback {
        val sends = AdapterRig(listOf(AdapterRig.feature("dyn", Rule.Moss(dynAll, prepare = { Exchange(it, recover = { _, send -> send(again) }) }) { it + 1 })))
        MossAdapter(sends.xposed, sends.router, sends.log).scan(testLoader)
        sends.enable("dyn")
        val callback = RecordingCallback()
        sends.xposed.call(publicA, engine, Ctx(), Descriptor("bilibili.app.dynamic.v2", "Dynamic", "DynAll"), byteArrayOf(1), callback, null)
        val first = engine.seenCallback!!
        engine.onCall = { request, waiting ->
            assertArrayEquals(again, request)
            assertTrue("the hook leaves it alone", CallbackProxy.isWrapped(waiting))
            answer(waiting)
        }
        first.onError(Refusal(6002003))
        first.onCompleted()
        return callback
    }

    @Test
    fun aRuleMaySendAnotherRequestForARefusedCall() {
        val callback = sendingAgain(byteArrayOf(9)) { it.onNext(byteArrayOf(5)); it.onCompleted() }

        assertArrayEquals("edited once", byteArrayOf(5, 1), callback.replies.single())
        assertEquals(1, callback.completed)
        assertTrue(callback.errors.isEmpty())
    }

    @Test
    fun theFirstRefusalStandsWhenTheOtherRequestFailsToo() {
        val callback = sendingAgain(byteArrayOf(9)) { it.onError(Refusal(-404)); it.onCompleted() }

        assertEquals(6002003, (callback.errors.single() as Refusal).code)
        assertEquals(1, callback.completed)
        assertTrue(callback.replies.isEmpty())
    }

    @Test
    fun aRetryWithTheAlreadyWrappedCallbackDoesNotRewriteTwice() {
        installed()
        rig.enable("dyn")
        val callback = RecordingCallback()
        call(callback)
        val wrapped = engine.seenCallback!!
        // The engine retries by calling the same method again with the same handler.
        call(wrapped)
        assertSame(wrapped, engine.seenCallback)
        wrapped.onNext(byteArrayOf(5))
        assertArrayEquals(byteArrayOf(5, 1), callback.replies.single())
    }

    @Test
    fun restModeIsTracedAndNeverFiltered() {
        installed()
        rig.enable(Features.TRACE, "dyn")
        val callback = RecordingCallback()
        call(callback, rest = RestSpec())
        assertSame(callback, engine.seenCallback)
        assertTrue(rig.routeLog.single().contains("mode=REST") && rig.routeLog.single().contains(dynAll))
    }

    @Test
    fun failedCalibrationIsNotFoundWithAClearReasonAndNoHook() {
        adapter.scan(HidingLoader(setOf("com.bapis.bilibili.app.dynamic.v2.KDynamicMoss")))
        val status = adapter.status
        assertTrue(status.toString(), status is PointStatus.NotFound && "RPC name calibration failed" in status.reason)
        assertTrue(rig.xposed.hooks.isEmpty())
        assertEquals(1, rig.log.warns.size)
    }

    private fun engineLocations(member: String) = Locations(
        "/host/base.apk", "/module/base.apk",
        mapOf("moss" to foundAt("Lkntr/base/moss/ignet/impl/grpc/GrpcEngine;->$member")),
    )

    @Test
    fun aRenamedEngineMethodTheScanFoundIsHookedAndRewritesRepliesLikeTheNamedOne() {
        adapter.scan(testLoader, engineLocations(shape("a")), simulateRename = true)
        assertEquals(PointStatus.Installed(Locator.FINGERPRINT), adapter.status)
        assertEquals(publicA, rig.xposed.hooks.single().target)
        rig.enable("dyn")
        val callback = RecordingCallback()
        call(callback)
        engine.seenCallback!!.onNext(byteArrayOf(5))
        assertArrayEquals(byteArrayOf(5, 1), callback.replies.single())
    }

    @Test
    fun aScanThatFoundAMethodOfTheWrongShapeIsNotFoundAndNothingIsHooked() {
        adapter.scan(MissesOnce("kntr.base.moss.ignet.impl.grpc.GrpcEngine"), engineLocations(shape("b")))
        assertEquals(
            PointStatus.NotFound("kntr.base.moss.ignet.impl.grpc.GrpcEngine.b(io.github.bilienhancer.fakehost.Ctx,io.github.bilienhancer.fakehost.Descriptor,[B,io.github.bilienhancer.fakehost.MossCallback,io.github.bilienhancer.fakehost.RestSpec) is not a public non-static method with 5 parameters and byte[] third", scanned = true),
            adapter.status,
        )
        assertTrue(rig.xposed.hooks.isEmpty())
    }

    private fun shape(name: String) =
        "$name(Lio/github/bilienhancer/fakehost/Ctx;Lio/github/bilienhancer/fakehost/Descriptor;[BLio/github/bilienhancer/fakehost/MossCallback;Lio/github/bilienhancer/fakehost/RestSpec;)V"

    private fun dumping(rig: AdapterRig, dump: (String, ByteArray) -> Unit) =
        MossAdapter(rig.xposed, rig.router, rig.log, dump).also { it.scan(testLoader) }

    @Test
    fun traceHandsEachRawReplyToTheDumpBeforeAnyRuleRuns() {
        val events = ArrayList<String>()
        val ordered = AdapterRig(listOf(AdapterRig.feature("dyn", Rule.Moss(dynAll) { events.add("rule"); it + 1 })))
        dumping(ordered) { rpc, reply -> events.add("dump $rpc ${reply.toList()}") }
        ordered.enable(Features.TRACE, "dyn")
        val callback = RecordingCallback()
        ordered.xposed.call(publicA, engine, Ctx(), Descriptor("bilibili.app.dynamic.v2", "Dynamic", "DynAll"), byteArrayOf(), callback, null)
        engine.seenCallback!!.onNext(byteArrayOf(5))
        assertEquals(listOf("dump $dynAll [5]", "rule"), events)
        assertArrayEquals(byteArrayOf(5, 1), callback.replies.single())
    }
}
