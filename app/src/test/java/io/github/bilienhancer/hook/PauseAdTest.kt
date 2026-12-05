package io.github.bilienhancer.hook

import com.bapis.bilibili.app.viewunite.v1.KTabType
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.Rule
import kntr.app.ad.base.protocol.biz.vd.pausedpage.IAdPausedPageRequestResult
import kntr.app.ad.base.protocol.biz.vd.pausedpage.IAdPausedPageRequestResult.ResultType
import kntr.app.ad.biz.videodetail.pausedpage.b
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlin.coroutines.startCoroutine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PauseAdTest {
    private val rig = AdapterRig(registry = Features.all).also { it.enable(Features.PAUSE_AD) }
    private val points = rig.methodPoints().also { it.scanAll() }
    private val api = b()
    private val request = b::class.java.methods.single { it.name == "c" }
    private val noReport: (Any?, Any?) -> Any? = { _, _ -> null }

    private fun status() = rig.router.featureStatuses(points.statuses()).first { it.key == Features.PAUSE_AD }.status

    private fun call(continuation: Any? = null, xposed: FakeXposed = rig.xposed): Any? =
        xposed.call(
            request, api, 1L, 2L, KTabType.TAB_INTRODUCTION, "spmid", 3, 4L, 5L, 6, 7, true, emptyList<Any?>(), 8, "trace", "session", noReport, continuation,
        )

    // Both host callers cast the answer to the API's own result class.
    private fun result(): b.C0001b = call() as b.C0001b

    @Test
    fun theFeatureIsOffByDefaultAndHooksTheSixteenParameterSuspendMethodByName() {
        val feature = Features.byKey(Features.PAUSE_AD)!!
        assertFalse(feature.defaultOn)
        val point = (feature.rules.single() as Rule.Method).point
        assertEquals(
            "kntr.app.ad.biz.videodetail.pausedpage.b.c(long,long,com.bapis.bilibili.app.viewunite.v1.KTabType,java.lang.String,int,long,long," +
                "int,int,boolean,java.util.List,int,java.lang.String,java.lang.String,kotlin.jvm.functions.Function2," +
                "kotlin.coroutines.jvm.internal.ContinuationImpl)",
            point,
        )
        assertEquals(PointStatus.Installed(Locator.NAME), points.single { it.id == point }.status)
    }

    @Test
    fun thePauseRequestAnswersNoAdAsTheHostsOwnResultAndNoRequestGoesOut() {
        val answer = result()
        assertEquals(ResultType.NO_AD, answer.resultType)
        assertEquals(0, api.requests)
        assertEquals(HookStatus.Active(1), status())
    }

    @Test
    fun everyOtherFieldOfTheAnswerIsNull() {
        val answer = result()
        assertNull(answer.data)
        assertNull(answer.errorCode)
        assertNull(answer.failedReason)
        assertNull(answer.failedType)
        assertNull(answer.stage)
    }

    private suspend fun suspendingRequest(): Any? = suspendCoroutineUninterceptedOrReturn { continuation -> call(continuation) }

    @Test
    fun theSuspendCallerCompletesAtOnceWithTheAnswerInsteadOfSuspending() {
        var outcome: Result<Any?>? = null
        suspend { suspendingRequest() }.startCoroutine(Continuation(EmptyCoroutineContext) { outcome = it })
        val finished = checkNotNull(outcome)
        assertEquals(ResultType.NO_AD, (finished.getOrThrow() as IAdPausedPageRequestResult).resultType)
        assertEquals(0, api.requests)
    }

    @Test
    fun aDisabledFeatureLetsTheHostRequestRunAndSwitchingItBackOnStopsIt() {
        rig.disable(Features.PAUSE_AD)
        assertEquals(ResultType.AD, result().resultType)
        assertEquals(1, api.requests)
        rig.enable(Features.PAUSE_AD)
        assertEquals(ResultType.NO_AD, result().resultType)
        assertEquals(1, api.requests)
    }

    @Test
    fun aHostWithoutTheResultInterfaceFailsTheFeatureAndTheHostRequestRuns() {
        val blind = AdapterRig(registry = Features.all).also { it.enable(Features.PAUSE_AD) }
        val blindPoints = blind.methodPoints().also { it.scanAll(HidingLoader(setOf("kntr.app.ad.base.protocol.biz.vd.pausedpage.IAdPausedPageRequestResult"))) }
        assertEquals(ResultType.AD, (call(xposed = blind.xposed) as b.C0001b).resultType)
        assertEquals(1, api.requests)
        val failed = blind.router.featureStatuses(blindPoints.statuses()).first { it.key == Features.PAUSE_AD }.status
        assertTrue(failed.toString(), failed is HookStatus.Failed && "ClassNotFoundException" in failed.error)
    }
}
