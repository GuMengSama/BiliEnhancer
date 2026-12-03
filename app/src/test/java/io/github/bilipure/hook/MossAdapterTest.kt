package io.github.bilipure.hook

import io.github.bilipure.core.AdapterKind
import io.github.bilipure.core.Features
import io.github.bilipure.core.Locations
import io.github.bilipure.core.Locator
import io.github.bilipure.core.PointStatus
import io.github.bilipure.core.Rule
import io.github.bilipure.core.foundAt
import io.github.bilipure.fakehost.Ctx
import io.github.bilipure.fakehost.Descriptor
import io.github.bilipure.fakehost.MossCallback
import io.github.bilipure.fakehost.RecordingCallback
import io.github.bilipure.fakehost.RestSpec
import kntr.base.moss.ignet.impl.grpc.GrpcEngine
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun hooksTheOnlyPublicNonStaticFiveParameterMethodWithByteArrayThird() {
        installed()
        assertEquals(PointStatus.Installed(Locator.NAME), adapter.status)
        assertEquals(1, rig.xposed.hooks.size)
        assertEquals(publicA, rig.xposed.hooks[0].target)
    }

    @Test
    fun inactiveAdapterLeavesTheCallbackAloneButCountsTheCall() {
        installed()
        val callback = RecordingCallback()
        call(callback)
        assertSame(callback, engine.seenCallback)
        assertEquals(1, adapter.calls)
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
        wrapped.onError("e")
        wrapped.onCompleted()
        assertEquals(0L, wrapped.a(byteArrayOf()))
        assertArrayEquals(byteArrayOf(5, 1), callback.replies.single())
        assertEquals(listOf("e"), callback.errors)
        assertEquals(1, callback.completed)
        assertArrayEquals(byteArrayOf(1, 2, 3), engine.seenRequest)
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
    fun doesNotWrapRpcsNoEnabledFeatureWantsEvenWhenTheAdapterIsActive() {
        installed()
        rig.enable("other")
        val callback = RecordingCallback()
        call(callback)
        assertSame(callback, engine.seenCallback)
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
    fun traceLogsRouteModeAndSizesOnceEach() {
        installed()
        rig.enable(Features.TRACE)
        val callback = RecordingCallback()
        call(callback)
        engine.seenCallback!!.onNext(byteArrayOf(1, 2, 3, 4))
        call(RecordingCallback())
        assertEquals(
            listOf(
                "route kind=moss mode=gRPC req route=$dynAll bytes=3",
                "route kind=moss mode=gRPC resp route=$dynAll bytes=4",
            ),
            rig.routeLog,
        )
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), callback.replies.single())
    }

    @Test
    fun nullCallbackPassesThrough() {
        installed()
        rig.enable("dyn")
        call(null)
        assertEquals(null, engine.seenCallback)
    }

    @Test
    fun aRuleThatThrowsStillDeliversTheOriginalReply() {
        val bad = AdapterRig(listOf(AdapterRig.feature("bad", Rule.Moss(dynAll) { error("boom") })))
        val a = MossAdapter(bad.xposed, bad.router, bad.log).also { it.scan(testLoader) }
        bad.enable("bad")
        val callback = RecordingCallback()
        bad.xposed.call(publicA, engine, Ctx(), Descriptor("bilibili.app.dynamic.v2", "Dynamic", "DynAll"), byteArrayOf(), callback, null)
        engine.seenCallback!!.onNext(byteArrayOf(8))
        assertArrayEquals(byteArrayOf(8), callback.replies.single())
        assertEquals(1, bad.log.errors.size)
        assertEquals(PointStatus.Installed(Locator.NAME), a.status)
    }

    @Test
    fun missingEngineClassIsNotFound() {
        val loader = HidingLoader(setOf("kntr.base.moss.ignet.impl.grpc.GrpcEngine"))
        adapter.scan(loader)
        assertEquals(PointStatus.NotFound("class kntr.base.moss.ignet.impl.grpc.GrpcEngine"), adapter.status)
        assertEquals(listOf("point moss: not found: class kntr.base.moss.ignet.impl.grpc.GrpcEngine"), rig.log.warns)
    }

    @Test
    fun failedCalibrationIsNotFoundWithAClearReasonAndNoHook() {
        adapter.scan(HidingLoader(setOf("com.bapis.bilibili.app.dynamic.v2.KDynamicMoss")))
        val status = adapter.status
        assertTrue(status.toString(), status is PointStatus.NotFound && "RPC name calibration failed" in status.reason)
        assertTrue(rig.xposed.hooks.isEmpty())
        assertEquals(1, rig.log.warns.size)
    }

    @Test
    fun refusedHookIsInstallFailed() {
        rig.xposed.refuseHooks = true
        adapter.scan(testLoader)
        val status = adapter.status
        assertTrue(status.toString(), status is PointStatus.InstallFailed && "hook refused" in status.reason)
        assertEquals(1, rig.log.errors.size)
        assertFalse(rig.router.isActive(AdapterKind.MOSS))
    }

    @Test
    fun scanningAgainAfterTheEngineAppearsInstallsTheHookOnce() {
        adapter.scan(HidingLoader(setOf("kntr.base.moss.ignet.impl.grpc.GrpcEngine")))
        assertTrue(rig.xposed.hooks.isEmpty())
        adapter.scan(testLoader)
        adapter.scan(testLoader)
        assertEquals(PointStatus.Installed(Locator.NAME), adapter.status)
        assertEquals(1, rig.xposed.hooks.size)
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
            PointStatus.NotFound("kntr.base.moss.ignet.impl.grpc.GrpcEngine.b(io.github.bilipure.fakehost.Ctx,io.github.bilipure.fakehost.Descriptor,[B,io.github.bilipure.fakehost.MossCallback,io.github.bilipure.fakehost.RestSpec) is not a public non-static method with 5 parameters and byte[] third"),
            adapter.status,
        )
        assertTrue(rig.xposed.hooks.isEmpty())
    }

    @Test
    fun theDebugRenameCatchesAScanThatFoundAnotherEngineMethodThanTheName() {
        adapter.scan(testLoader, engineLocations(shape("b")), simulateRename = true)
        val status = adapter.status
        assertTrue(status.toString(), status is PointStatus.NotFound && "fingerprint finds " in status.reason && ".b(" in status.reason && "the name finds " in status.reason && ".a(" in status.reason)
    }

    private fun shape(name: String) =
        "$name(Lio/github/bilipure/fakehost/Ctx;Lio/github/bilipure/fakehost/Descriptor;[BLio/github/bilipure/fakehost/MossCallback;Lio/github/bilipure/fakehost/RestSpec;)V"
}
