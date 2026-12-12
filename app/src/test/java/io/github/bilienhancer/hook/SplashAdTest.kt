package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.resourceText
import java.lang.reflect.Method
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tv.danmaku.bili.splash.ad.core.SplashOrderSelectComponentKt
import tv.danmaku.bili.splash.ad.model.SplashListResponse
import tv.danmaku.bili.splash.ad.model.SplashShowResponse
import tv.danmaku.bili.splash.ad.model.SplashSource

class SplashAdTest {
    private val listType = "kntr.srcs.app.splash.model.SplashListResponse"
    private val showType = "kntr.srcs.app.splash.model.SplashShowResponse"
    private val fixture = resourceText("splash_list_fixture.json")

    private val rig = AdapterRig(registry = Features.all).also { it.enable(Features.SPLASH_AD) }
    private val json = Json()
    private val decode = Json::class.java.getMethod("decodeFromString", DeserializationStrategy::class.java, String::class.java)

    @Before
    fun install() {
        KxAdapter(rig.xposed, rig.router, rig.log).scan(testLoader)
        rig.methodPoints().scanAll()
    }

    private fun decode(strategy: DeserializationStrategy<Any>, text: String) = rig.xposed.call(decode, json, strategy, text) as String

    private fun envelope(data: String) = """{"code":0,"message":"0","data":$data}"""

    private fun envelopeOf(type: String) = FakeStrategy(
        FakeDescriptor(
            "com.bilibili.ktor.KApiResponse",
            listOf("code" to FakeDescriptor("kotlin.Int"), "message" to FakeDescriptor("kotlin.String"), "data" to FakeDescriptor("$type?")),
        ),
    )

    private fun assertAdsGone(list: JSONObject) {
        assertEquals(0, list.getJSONArray("list").length())
        assertEquals(0, list.getJSONArray("show").length())
        assertEquals(0, list.getJSONArray("keep_ids").length())
        assertEquals(10, list.getInt("max_time"))
        assertEquals(3600, list.getInt("min_interval"))
        assertEquals(900, list.getInt("pull_interval"))
        assertEquals("fixture-request-id", list.getString("splash_request_id"))
    }

    @Test
    fun emptiesTheOrdersStrategiesAndKeptIdsOfABareSplashList() {
        assertAdsGone(JSONObject(decode(FakeStrategy(FakeDescriptor(listType)), fixture)))
    }

    @Test
    fun emptiesTheSplashListInsideTheApiEnvelopeAndLeavesTheEnvelope() {
        val out = JSONObject(decode(envelopeOf(listType), envelope(fixture)))
        assertEquals(0, out.getInt("code"))
        assertEquals("0", out.getString("message"))
        assertAdsGone(out.getJSONObject("data"))
    }

    @Test
    fun emptiesTheStrategiesOfASplashShowResponseBareOrWrapped() {
        val show = """{"show":[{"id":93566,"stime":1,"etime":2}],"splash_request_id":"r"}"""
        val bare = JSONObject(decode(FakeStrategy(FakeDescriptor(showType)), show))
        assertEquals(0, bare.getJSONArray("show").length())
        assertEquals("r", bare.getString("splash_request_id"))
        val wrapped = JSONObject(decode(envelopeOf(showType), envelope(show))).getJSONObject("data")
        assertEquals(0, wrapped.getJSONArray("show").length())
        assertEquals("r", wrapped.getString("splash_request_id"))
    }

    private val listCall = SplashListResponse(mutableListOf<Any>("ad"), mutableListOf<Any>("strategy"))
    private val getSplashList: Method = SplashListResponse::class.java.getMethod("getSplashList")
    private val getStrategyList: Method = SplashListResponse::class.java.getMethod("getStrategyList")
    private val getShowStrategyList: Method = SplashShowResponse::class.java.getMethod("getStrategyList")

    @Suppress("UNCHECKED_CAST")
    @Test
    fun legacySplashGettersAnswerAnEmptyListTheCallerMayStillChange() {
        val list = rig.xposed.call(getSplashList, listCall) as MutableList<Any?>
        assertTrue(list.isEmpty())
        list.add("x")
        assertTrue((rig.xposed.call(getSplashList, listCall) as List<*>).isEmpty())
        assertTrue((rig.xposed.call(getStrategyList, listCall) as List<*>).isEmpty())
        val show = SplashShowResponse(mutableListOf<Any>("strategy"))
        assertTrue((rig.xposed.call(getShowStrategyList, show) as List<*>).isEmpty())
    }

    private val loadSplashForShow: Method =
        SplashOrderSelectComponentKt::class.java.getMethod("loadSplashForShowInner", Boolean::class.javaPrimitiveType, SplashSource::class.java)

    @Test
    fun noLegacyOrderIsSelectedSoTheDiskCacheIsNotRead() {
        SplashOrderSelectComponentKt.loads = 0
        rig.xposed.call(loadSplashForShow, null, false, SplashSource.COLD)
        rig.xposed.call(loadSplashForShow, null, true, SplashSource.HOT)
        assertEquals(0, SplashOrderSelectComponentKt.loads)
        rig.disable(Features.SPLASH_AD)
        rig.xposed.call(loadSplashForShow, null, false, SplashSource.COLD)
        assertEquals(1, SplashOrderSelectComponentKt.loads)
    }
}
