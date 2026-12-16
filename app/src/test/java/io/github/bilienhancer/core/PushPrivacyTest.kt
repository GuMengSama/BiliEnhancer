package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Test

class PushPrivacyTest {
    private fun rule(name: String) = pushPrivacy.rules.filterIsInstance<Rule.Method>().single { it.target.name == name }

    /** What the rule answers and how many blocks it counted. */
    private fun Rule.Method.run(call: Call): Pair<Outcome, Long> = Blocked.tally { decide(call) }

    @Test
    fun localTokenTrackLosesTheTokenWithoutEditingTheSdkMap() {
        val sdkMap = hashMapOf("push_sdk" to "3", "token" to "hms-token", "type" to "0")

        val (outcome, blocked) = rule("trackT").run(Call(listOf(false, "infra.push.local.token", sdkMap), Void.TYPE))

        assertEquals(Outcome.Rewrite(listOf(false, "infra.push.local.token", mapOf("push_sdk" to "3", "type" to "0"))), outcome)
        assertEquals(1L, blocked)
        assertEquals("hms-token", sdkMap["token"])
    }

    @Test
    fun registrationTrackAndDeviceInfoLoseTheirTokens() {
        val track = rule("trackT").run(Call(listOf(false, "infra.push.event.track", mapOf("device_token" to "t", "err_code" to "0")), Void.TYPE))
        assertEquals(Outcome.Rewrite(listOf(false, "infra.push.event.track", mapOf("err_code" to "0"))) to 1L, track)

        val info = rule("report").run(Call(listOf(false, 4, "push.sdk.device-info.sys", mapOf("token" to "t", "switch_type" to "1")), Void.TYPE))
        assertEquals(Outcome.Rewrite(listOf(false, 4, "push.sdk.device-info.sys", mapOf("switch_type" to "1"))) to 1L, info)
    }

    @Test
    fun otherPushStatisticsAndTokenlessOnesPassUntouched() {
        val trackT = rule("trackT")
        assertEquals(Outcome.Proceed to 0L, trackT.run(Call(listOf(false, "infra.push.reddot.number", mapOf("token" to "x")), Void.TYPE)))
        assertEquals(Outcome.Proceed to 0L, trackT.run(Call(listOf(false, "infra.push.event.track", mapOf("err_code" to "0")), Void.TYPE)))
        assertEquals(Outcome.Proceed to 0L, trackT.run(Call(listOf(false, "infra.push.local.token", null), Void.TYPE)))
    }

    @Test
    fun queuedTokenEventsLoseTheTokenWhenReplayedWithoutEditingTheStoredMaps() {
        val ctor = pushPrivacy.rules.filterIsInstance<Rule.Method>().single { it.target == NEURON_EVENT_CTOR }
        val stored = mapOf("token" to "t", "push_sdk" to "2")
        fun queued(event: String, extra: Map<String, String>?) = Call(listOf("log", event, 0, 1, null, extra, null), Void.TYPE)

        val (outcome, blocked) = ctor.run(queued("infra.push.local.token", stored))

        assertEquals(Outcome.Rewrite(listOf("log", "infra.push.local.token", 0, 1, null, mapOf("push_sdk" to "2"), null)), outcome)
        assertEquals(0L, blocked)
        assertEquals("t", stored["token"])
        assertEquals(Outcome.Proceed, ctor.run(queued("main.active.clipboard.get.click", stored)).first)
        assertEquals(Outcome.Proceed, ctor.run(queued("infra.push.local.token", null)).first)
    }

    @Test
    fun pushAndClipboardShareTheQueueReplay() {
        val features = listOf(clipboardReport, pushPrivacy)
        val config = Config(features).also { it.reload(flags(Features.CLIPBOARD_REPORT to true, Features.PUSH_PRIVACY to true)) }
        val router = Router(features, config, RecordingLogger())
        val int = Int::class.javaPrimitiveType!!
        val params = listOf(String::class.java, String::class.java, int, int, Map::class.java, Map::class.java, Any::class.java)
        fun replay(event: String, extra: Map<String, String>) =
            router.decide(NEURON_EVENT_CTOR, Call(listOf("log", event, 0, 1, null, extra, null), Void.TYPE, params))

        assertEquals(
            Outcome.Rewrite(listOf("log", "infra.push.event.track", 0, 1, null, mapOf("type" to "1"), null)),
            replay("infra.push.event.track", mapOf("device_token" to "t", "type" to "1")),
        )
        assertEquals(
            Outcome.Rewrite(listOf("log", "main.active.clipboard.get.click", 0, 1, null, emptyMap<String, String>(), null)),
            replay("main.active.clipboard.get.click", mapOf("text" to "13800000000")),
        )
    }

    @Test
    fun tokenLinesStayOutOfBLogAndOtherPushLinesAreKept() {
        fun line(level: String, tag: String, text: String) = rule(level).run(Call(listOf(tag, text), Void.TYPE)).first

        assertEquals(Outcome.Return(null), line("d", "HonorPushRegistry", "getPushToken onSuccess token :: abc"))
        assertEquals(Outcome.Return(null), line("i", "PushDemoLog", "HmsInstanceId onToken called abc"))
        assertEquals(Outcome.Return(null), line("i", "HuaweiPushRegistry", "HmsInstanceId getToken HCM abc"))
        assertEquals(Outcome.Return(null), line("w", "PushMessageReceiver", "vivo push registerId maybe changed regId:abc"))
        assertEquals(Outcome.Return(null), line("i", "MiMessageReceiver", "onReceiveRegisterResult: command={register}, commandArguments={abc}"))
        assertEquals(Outcome.Return(null), line("e", "BPushReportHelper", "register success, type: huawei, push_sdk: 3, device_token: abc"))
        assertEquals(Outcome.Return(null), line("d", "BPushTrackT", "report event = infra.push.local.token, params =  \npush_sdk = 3 \ntoken = abc"))
        assertEquals(Outcome.Return(null), line("d", "BPushTrackT", "report event = 1, params =  \ndevice_token = abc"))

        assertEquals(Outcome.Proceed, line("i", "BPushReportHelper", "reportLocalToken, pushType: 3"))
        assertEquals(Outcome.Proceed, line("i", "BPushReportHelper", "report /x/push/token eventType=1 pushType=3 deviceTokenPresent=true, yoyoUUID=null"))
        assertEquals(Outcome.Proceed, line("e", "BPushReportHelper", "register failed, type: huawei, push_sdk: 3, err_code: 1"))
        assertEquals(Outcome.Proceed, line("i", "HonorPushService", "onNewToken called"))
        assertEquals(Outcome.Proceed, line("i", "privacy", "HmsInstanceId onToken called abc"))
    }
}
