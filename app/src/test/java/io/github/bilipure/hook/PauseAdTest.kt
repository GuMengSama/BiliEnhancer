package io.github.bilipure.hook

import com.bapis.bilibili.app.viewunite.v1.KTabType
import com.bilibili.ad.adview.videodetail.pausedpage.VDPausedPage
import io.github.bilipure.core.Features
import io.github.bilipure.core.HookStatus
import io.github.bilipure.core.Locator
import io.github.bilipure.core.PointStatus
import io.github.bilipure.core.Rule
import kntr.app.ad.base.protocol.biz.vd.pausedpage.IAdPausedPageRequestResult
import kntr.app.ad.base.protocol.biz.vd.pausedpage.IAdPausedPageRequestResult.ResultType
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlin.coroutines.startCoroutine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PauseAdTest {
    private val rig = AdapterRig(registry = Features.all)
    private val points = rig.methodPoints().also { it.scanAll() }
    private val page = VDPausedPage()
    private val request = VDPausedPage::class.java.methods.single { it.name == "requestPausedPage" }
    private val noReport: (Any?, Any?) -> Any? = { _, _ -> null }

    private fun status() = rig.router.featureStatuses(points.statuses()).first { it.key == Features.PAUSE_AD }.status

    private fun call(continuation: Continuation<Any?>): Any? =
        rig.xposed.call(
            request, page, 1L, 2L, KTabType.TAB_INTRODUCTION, "spmid", 3, 4L, 5L, 6, 7, emptyList<Any?>(), 8, "trace", "extra", noReport, continuation,
        )

    private fun result(): IAdPausedPageRequestResult = call(Continuation(EmptyCoroutineContext) {}) as IAdPausedPageRequestResult

    @Test
    fun theFeatureIsOnByDefaultAndHooksTheFifteenParameterSuspendMethodByName() {
        val feature = Features.byKey(Features.PAUSE_AD)!!
        assertTrue(feature.defaultOn)
        val point = (feature.rules.single() as Rule.Method).point
        assertEquals(
            "com.bilibili.ad.adview.videodetail.pausedpage.VDPausedPage.requestPausedPage(long,long,com.bapis.bilibili.app.viewunite.v1.KTabType," +
                "java.lang.String,int,long,long,int,int,java.util.List,int,java.lang.String,java.lang.String,kotlin.jvm.functions.Function2," +
                "kotlin.coroutines.Continuation)",
            point,
        )
        assertEquals(PointStatus.Installed(Locator.NAME), points.single { it.id == point }.status)
    }

    @Test
    fun thePauseRequestAnswersNoAdAndNoRequestGoesOut() {
        val answer = result()
        assertEquals(ResultType.NO_AD, answer.resultType)
        assertEquals("no_ad", answer.resultType.value)
        assertEquals(0, page.requests)
        assertEquals(HookStatus.Active(1), status())
    }

    @Test
    fun everyOtherGetterOfTheAnswerIsNull() {
        val answer = result()
        assertNull(answer.data)
        assertNull(answer.errorCode)
        assertNull(answer.failedReason)
        assertNull(answer.failedType)
        assertNull(answer.stage)
    }

    @Test
    fun theAnswerIsEqualOnlyToItselfAndHasAStableHashCodeAndAReadableText() {
        val answer = result()
        val other = result()
        assertTrue(answer == answer)
        assertEquals(answer.hashCode(), answer.hashCode())
        assertFalse(answer.equals(other))
        assertFalse(answer.equals(null))
        assertFalse(answer.equals("no_ad"))
        assertTrue(answer.toString(), "NO_AD" in answer.toString())
        assertEquals(setOf(answer, other).size, 2)
    }

    private suspend fun suspendingRequest(): Any? = suspendCoroutineUninterceptedOrReturn { continuation -> call(continuation) }

    @Test
    fun theSuspendCallerCompletesAtOnceWithTheAnswerInsteadOfSuspending() {
        var outcome: Result<Any?>? = null
        suspend { suspendingRequest() }.startCoroutine(Continuation(EmptyCoroutineContext) { outcome = it })
        val finished = checkNotNull(outcome)
        assertEquals(ResultType.NO_AD, (finished.getOrThrow() as IAdPausedPageRequestResult).resultType)
        assertEquals(0, page.requests)
    }

    @Test
    fun aDisabledFeatureLetsTheHostRequestRunAndSwitchingItBackOnStopsIt() {
        rig.disable(Features.PAUSE_AD)
        assertEquals(ResultType.AD, result().resultType)
        assertEquals(1, page.requests)
        rig.enable(Features.PAUSE_AD)
        assertEquals(ResultType.NO_AD, result().resultType)
        assertEquals(1, page.requests)
    }

    @Test
    fun theAnswerIsBuiltInTheClassLoaderThatFoundTheMethod() {
        val child = object : ClassLoader(testLoader) {}
        val own = AdapterRig(registry = Features.all)
        own.methodPoints().scanAll(child)
        val answer = own.xposed.call(
            request, page, 1L, 2L, KTabType.TAB_INTRODUCTION, "", 3, 4L, 5L, 6, 7, emptyList<Any?>(), 8, "", "", noReport, Continuation<Any?>(EmptyCoroutineContext) {},
        )
        assertSame(child, answer!!.javaClass.classLoader)
    }

    @Test
    fun aHostWithoutTheResultInterfaceFailsTheFeatureAndTheHostRequestRuns() {
        val blind = AdapterRig(registry = Features.all)
        val blindPoints = blind.methodPoints().also { it.scanAll(HidingLoader(setOf("kntr.app.ad.base.protocol.biz.vd.pausedpage.IAdPausedPageRequestResult"))) }
        val answer = blind.xposed.call(
            request, page, 1L, 2L, KTabType.TAB_INTRODUCTION, "", 3, 4L, 5L, 6, 7, emptyList<Any?>(), 8, "", "", noReport, Continuation<Any?>(EmptyCoroutineContext) {},
        )
        assertEquals(ResultType.AD, (answer as IAdPausedPageRequestResult).resultType)
        assertEquals(1, page.requests)
        val failed = blind.router.featureStatuses(blindPoints.statuses()).first { it.key == Features.PAUSE_AD }.status
        assertTrue(failed.toString(), failed is HookStatus.Failed && "ClassNotFoundException" in failed.error)
    }
}
