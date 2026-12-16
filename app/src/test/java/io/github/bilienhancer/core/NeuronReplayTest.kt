package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Test

class NeuronReplayTest {
    @Test
    fun pushServiceReplayPreservesFieldsAndOnlyCleansEnabledEvents() {
        val features = listOf(clipboardReport, adAppList, searchInputReport, pushPrivacy)
        val cases = listOf(
            "main.active.clipboard.get.click" to "text",
            "ad.startup.applist.sys" to "applist",
            "search.search-sug.sug-word.all.show" to "searchbox_content",
            "infra.push.event.track" to "device_token",
        )
        val config = Config(features)
        val router = Router(features, config, RecordingLogger())
        val params = listOf(
            Int::class.javaPrimitiveType!!, String::class.java, String::class.java, Map::class.java,
            Long::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!, Any::class.java, Map::class.java, Int::class.javaPrimitiveType!!,
        )
        for (enabled in features.indices) {
            config.reload(flags(*features.mapIndexed { i, feature -> feature.key to (i == enabled) }.toTypedArray()))
            cases.forEachIndexed { i, (event, field) ->
                val original = mapOf(field to "sensitive", "control" to "retained")
                val args = listOf(1, "log", event, original, 2L, 3, null, original, 4)
                val result = router.decide(STORED_EVENT_CTOR, Call(args, Void.TYPE, params))
                if (i != enabled) {
                    assertEquals(Outcome.Proceed, result)
                } else {
                    val kept = original - field
                    assertEquals(Outcome.Rewrite(listOf(1, "log", event, kept, 2L, 3, null, kept, 4)), result)
                    assertEquals("sensitive", original[field])
                }
            }
        }
    }
}
