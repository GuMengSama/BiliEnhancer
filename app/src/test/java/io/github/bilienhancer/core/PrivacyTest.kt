package io.github.bilienhancer.core

import android.content.SharedPreferences
import com.bilibili.ad.comm.utils.AdLocation
import com.bilibili.ad.comm.utils.LocationUtil
import java.lang.reflect.Proxy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrivacyTest {
    private fun Feature.rule(name: String) = rules.filterIsInstance<Rule.Method>().single { it.target.name.startsWith(name) }

    private fun Feature.rule(name: String, params: List<String>) = rules.filterIsInstance<Rule.Method>().single { it.target.name == name && it.target.params == params }

    /** What the rule answers and how many blocks it counted. */
    private fun Rule.Method.run(call: Call): Pair<Outcome, Long> = Blocked.tally { decide(call) }

    @After
    fun forgetSingleton() {
        LocationUtil.instance = null
    }

    @Test
    fun clipboardTextEventIsDroppedAndOtherClicksStillReport() {
        val report = clipboardReport.rule("reportClick")
        fun click(event: String) = report.run(Call(listOf(true, event, mapOf("text" to "我的手机号 13800000000")), Void.TYPE))

        assertEquals(Outcome.Return(null) to 1L, click("main.active.clipboard.get.click"))
        assertEquals(Outcome.Proceed to 0L, click("main.public-community.clipboard-jump.0.click"))
    }

    private fun queued(event: String, fields: Map<String, String>?, extra: Map<String, String>?) =
        Call(listOf("log", event, 0, 1, fields, extra, null), Void.TYPE)

    @Test
    fun queuedClipboardEventsLoseTheTextWhenReplayedWithoutEditingTheStoredMaps() {
        val rule = clipboardReport.rules.filterIsInstance<Rule.Method>().single { it.target == NEURON_EVENT_CTOR }
        val stored = mapOf("text" to "我的手机号 13800000000", "page" to "main")

        val (outcome, blocked) = rule.run(queued("main.active.clipboard.get.click", null, stored))

        val rewritten = (outcome as Outcome.Rewrite).args
        assertEquals(null, rewritten[4])
        assertEquals(mapOf("page" to "main"), rewritten[5])
        assertEquals("我的手机号 13800000000", stored["text"])
        assertEquals(0L, blocked)
        assertEquals(Outcome.Proceed, rule.run(Call(rewritten, Void.TYPE)).first)
        assertEquals(Outcome.Proceed, rule.run(queued("main.public-community.clipboard-jump.0.click", null, stored)).first)
        assertEquals(Outcome.Proceed, rule.run(queued("main.active.clipboard.get.click", null, null)).first)
    }

    @Test
    fun clipboardAndSearchInputShareTheQueueReplayWithoutStealingEachOthersEvents() {
        val config = Config(Features.all).also { it.reload(flags(Features.CLIPBOARD_REPORT to true, Features.SEARCH_INPUT_REPORT to true)) }
        val router = Router(Features.all, config, RecordingLogger())
        val int = Int::class.javaPrimitiveType!!
        val params = listOf(String::class.java, String::class.java, int, int, Map::class.java, Map::class.java, Any::class.java)
        fun replay(event: String, extra: Map<String, String>) =
            router.decide(NEURON_EVENT_CTOR, Call(listOf("log", event, 0, 1, null, extra, null), Void.TYPE, params))

        assertEquals(
            Outcome.Rewrite(listOf("log", "main.active.clipboard.get.click", 0, 1, null, emptyMap<String, String>(), null)),
            replay("main.active.clipboard.get.click", mapOf("text" to "13800000000")),
        )
        assertEquals(
            Outcome.Rewrite(listOf("log", "search.search-sug.search.0.click", 0, 1, null, emptyMap<String, String>(), null)),
            replay("search.search-sug.search.0.click", mapOf("query" to "x")),
        )
        assertEquals(
            Outcome.Rewrite(listOf("log", "search.search-result.search-card.all.click", 0, 1, null, mapOf("text" to "y"), null)),
            replay("search.search-result.search-card.all.click", mapOf("query" to "x", "text" to "y")),
        )
        assertEquals(Outcome.Proceed, replay("search.search-discover.search-hot.all.click", mapOf("query" to "x", "text" to "y")))
    }

    @Test
    fun clipboardTextStaysOutOfBLogAndOtherLinesAreKept() {
        val strings = listOf("java.lang.String", "java.lang.String")
        for (level in listOf("d", "i")) {
            val log = clipboardReport.rule(level, strings)
            fun line(tag: String, text: String) = log.run(Call(listOf(tag, text), Void.TYPE))

            assertEquals(Outcome.Return(null) to 0L, line("privacy", "getPrimaryClip: clipdata = 我的手机号 13800000000"))
            assertEquals(Outcome.Return(null) to 0L, line("ClipboardChecker", "Clipboard start check,content:我的手机号"))
            assertEquals(Outcome.Return(null) to 0L, line("ClipboardChecker", "not match report rules, content = 我的手机号"))
            assertEquals(Outcome.Return(null) to 0L, line("ClipboardChecker", "recognize result 我的手机号 13800000000 , match regex  ^.*$"))
            assertEquals(Outcome.Proceed to 0L, line("ClipboardChecker", "Recognize local rules."))
            assertEquals(Outcome.Proceed to 0L, line("ClipboardChecker", "Clipboard read disable."))
            assertEquals(Outcome.Proceed to 0L, line("privacy", "checkSelfPermission android.permission.ACCESS_FINE_LOCATION"))
            assertEquals(Outcome.Proceed to 0L, line("Player", "Clipboard start check,content:"))
        }
    }

    private val neuronsClick = MethodRef("com.bilibili.lib.neuron.api.Neurons", "reportClick", listOf("boolean", "java.lang.String", "java.util.Map"))

    private fun searchRule(className: String, name: String) =
        searchInputReport.rules.filterIsInstance<Rule.Method>().single { it.target.className == className && it.target.name == name }

    private val suggestion = mapOf("query" to "原神", "searchbox_content" to "原", "module_pos" to "1", "trackid" to "t1")

    @Test
    fun cachedSuggestionEventsAreSanitizedWithoutEditingTheStoredMaps() {
        val rule = searchInputReport.rules.filterIsInstance<Rule.Method>().single { it.target == NEURON_EVENT_CTOR }
        val args = listOf("log", "search.search-sug.sug-word.all.show", 0, 1, suggestion, suggestion, null)
        val rewritten = rule.run(Call(args, Void.TYPE)).first as Outcome.Rewrite
        assertEquals(suggestion - "searchbox_content", rewritten.args[4])
        assertEquals(suggestion - "searchbox_content", rewritten.args[5])
        assertEquals("原", suggestion["searchbox_content"])
        assertEquals(Outcome.Proceed, rule.run(Call(rewritten.args, Void.TYPE)).first)
        val other = args.toMutableList().apply { this[1] = "other" }
        assertEquals(Outcome.Proceed, rule.run(Call(other, Void.TYPE)).first)
    }

    @Test
    fun searchCardLogsWithWordsAreDroppedWithoutSuppressingOtherDiagnostics() {
        val rule = searchInputReport.rule("i")
        fun log(tag: String, line: String) = rule.decide(Call(listOf(tag, line), Void.TYPE))
        val line = "reportSearchCardClick eventId=example params={query=secret}"
        assertEquals(Outcome.Return(null), log("SearchReporter", line))
        assertEquals(Outcome.Proceed, log("Other", line))
        assertEquals(Outcome.Proceed, log("SearchReporter", "reportSearchCardShow eventId=example params={count=1}"))
    }

    @Test
    fun queuedDiscoverAndResultEventsLoseTheSearchedWordInBothQueues() {
        val legacy = searchInputReport.rules.filterIsInstance<Rule.Method>().single { it.target == NEURON_EVENT_CTOR }
        val stored = searchInputReport.rules.filterIsInstance<Rule.Method>().single { it.target == STORED_EVENT_CTOR }
        val extras = mapOf("query" to "我的手机号", "trackid" to "t1")

        val fromLegacy = legacy.run(Call(listOf("log", "search.search-discover.search-history.all.click", 0, 1, null, extras, null), Void.TYPE)).first as Outcome.Rewrite
        val fromStored = stored.run(Call(listOf(0, "log", "search.search-result.search-card.all.show", extras, 0L, 1, null, extras, 0), Void.TYPE)).first as Outcome.Rewrite

        assertEquals(mapOf("trackid" to "t1"), fromLegacy.args[5])
        assertEquals(listOf(mapOf("trackid" to "t1"), mapOf("trackid" to "t1")), listOf(fromStored.args[3], fromStored.args[7]))
        assertEquals("我的手机号", extras["query"])
        val defaultWord = listOf(0, "log", "search.search-discover.default-word.0.click", extras, 0L, 1, null, extras, 0)
        assertEquals(Outcome.Proceed, stored.run(Call(defaultWord, Void.TYPE)).first)
    }

    @Test
    fun suggestionEntriesKeepTheSuggestedWordAndLoseWhatWasTyped() {
        for (event in listOf("search.search-sug.sug-word.all.click", "search.search-sug.sug-user.all.show", "search.search-sug.sug-pgc.all.show")) {
            assertEquals(event, mapOf("query" to "原神", "module_pos" to "1", "trackid" to "t1"), withoutSearchInput(event, suggestion))
        }
    }

    @Test
    fun theSuggestionPageButtonsLoseTheTypedQueryButNotThePlaceholderWord() {
        for (event in listOf("search.search-sug.button-back.0.click", "search.search-sug.search.0.click", "search.search-sug.search-gpt.0.click")) {
            assertEquals(event, emptyMap<String, String>(), withoutSearchInput(event, mapOf("query" to "我的手机号")))
        }
        assertNull(withoutSearchInput("search.search-sug.search.0.click", mapOf("query" to "热搜词", "default_word_type" to "1")))
    }

    @Test
    fun theDiscoverPageLosesTypedAndHistoryWordsButKeepsTheServersWords() {
        for (event in listOf(
            "search.search-discover.search.0.click", "search.search-discover.search-gpt.0.click", "search.search-discover.button-back.0.click",
            "search.search-discover.search-history.all.click", "search.search-discover.search-history.all.show",
        )) {
            assertEquals(event, mapOf("module_pos" to "1"), withoutSearchInput(event, mapOf("query" to "我的手机号", "module_pos" to "1")))
        }
        assertNull(withoutSearchInput("search.search-discover.search.0.click", mapOf("query" to "热搜词", "default_word_type" to "1")))
        assertNull(withoutSearchInput("search.search-discover.default-word.0.click", mapOf("query" to "默认词", "click_query" to "默认词")))
        assertNull(withoutSearchInput("search.search-discover.default-word.0.show", mapOf("query" to "默认词", "click_query" to "默认词")))
        assertNull(withoutSearchInput("search.search-discover.search-hot.all.click", mapOf("query" to "热搜词")))
        assertNull(withoutSearchInput("search.search-discover.search-recommend.all.click", mapOf("query" to "猜你想搜", "show_word" to "猜你想搜")))
        assertNull(withoutSearchInput("search.search-discover.tab.all.click", mapOf("tab_id" to "hot")))
    }

    @Test
    fun theResultPageItsTabsAndAiSearchLoseTheSearchedWord() {
        for (event in listOf(
            "search.search-result.search-card.all.click", "search.search-result.search-card.all.show", "search.search-result.search-card.additional.show",
            "search.search-result.search.0.click", "search.search-result.search-gpt.0.click", "search.search-result.button-back.0.click",
            "search.search-result.gesture-back.0.click", "search.search-result.delete-query.0.click", "search.search-result.0.0.pv",
            "search.ogv-search.search-card.all.click", "search.comic-search.search-card.all.show", "search.user-search.user-search.all.click",
            "pgc.bangumi-search.search-card.all.click", "pgc.cinema-search.search-card.all.show", "read.column-search.search-card.all.click",
            "live.live-search.search-card.all.show", "toy.toy-search.search-card.all.click", "search.ep-search.grid-ep.all.click",
            "search.ep-new.band-ep.all.click", "community.public-community.chat-loading.0.show",
        )) {
            assertEquals(event, mapOf("trackid" to "t1", "gpt_sessionid" to "s1"), withoutSearchInput(event, mapOf("query" to "我的手机号", "trackid" to "t1", "gpt_sessionid" to "s1")))
        }
        assertNull(withoutSearchInput("search.search-result.search-recommend.all.click", mapOf("query" to "相关搜索", "show_word" to "相关搜索")))
        assertNull(withoutSearchInput("search.search-result.search-hot.full-list.click", null))
        assertNull(withoutSearchInput("search.search-result.switch-tab.0.click", mapOf("click_area" to "tab")))
    }

    @Test
    fun theGroupHistoryAndLiveSearchesLoseTheSearchedWord() {
        for ((event, key) in listOf(
            "tribee.search-result.search-card.all.click" to "query", "tribee.search-discover.search-history.all.click" to "query",
            "tribee.comment-search-result.search-card.all.click" to "query", "main.my-history-search-result.search.0.click" to "keyword",
            "main.my-history-search-result.content.all.click" to "keyword", "live.live-search.live-card.0.show" to "launch_id",
            "live.live-search-result.subtab.card.show" to "launch_id",
        )) {
            assertEquals(event, mapOf("page_num" to "1"), withoutSearchInput(event, mapOf(key to "我的手机号", "page_num" to "1")))
        }
        assertNull(withoutSearchInput("search.search-result.search-card.all.click", mapOf("launch_id" to "1", "keyword" to "x")))
        assertNull(withoutSearchInput("main.my-history.all-tab.content.click", mapOf("keyword" to "x")))
    }

    @Test
    fun aLiveRoomOpenedFromASearchResultLosesTheSearchedWordAndKeepsOtherLaunchIds() {
        val room = "live.live-room-detail.player.0.click"
        withoutSearchInput("search.search-result.search-card.all.show", mapOf("query" to "主搜索的词"))
        withoutSearchInput("live.live-search-result.subtab.card.show", mapOf("launch_id" to "直播搜索的词"))

        for (word in listOf("主搜索的词", "直播搜索的词")) {
            assertEquals(mapOf("room_id" to "1"), withoutSearchInput(room, mapOf("launch_id" to word, "room_id" to "1")))
        }
        assertNull(withoutSearchInput(room, mapOf("launch_id" to "1000229", "room_id" to "1")))
        assertNull(withoutSearchInput(room, mapOf("room_id" to "1")))
    }

    @Test
    fun aLiveRoomsLaunchIdIsASearchedWordUnlessItIsANumberNobodySearched() {
        withoutSearchInput("search.search-result.search-card.all.show", mapOf("query" to "13800000000"))

        assertEquals(listOf(true, true), listOf("我搜的词", "13800000000").map(::isSearchedWord))
        assertEquals(listOf(false, false, false, false), listOf("1000230", "-99998", "", null).map(::isSearchedWord))
    }

    @Test
    fun legacyPageViewsLoseTheSearchedWordWithAndWithoutAnActionId() {
        val rules = searchInputReport.rules.filterIsInstance<Rule.Method>().filter { it.target in NEURONS_PAGE_VIEWS }
        assertEquals(listOf(8, 9), rules.map { it.target.params.size })
        for (rule in rules) for (event in listOf("search.search-result.0.0.pv", "live.live-search.0.0.pv")) {
            fun args(extras: Map<String, String>) = listOf(false, event, "0.0.0.0.pv", 0, 0L, extras, 1L, 1L, "action").take(rule.target.params.size)
            val outcome = rule.run(Call(args(mapOf("query" to "我的手机号", "trackid" to "t1")), Void.TYPE))
            assertEquals(Outcome.Rewrite(args(mapOf("trackid" to "t1"))) to 1L, outcome)
        }
    }

    @Test
    fun anEasterEggThatWasNotShownIsReportedWithoutTheSearchedWord() {
        val rule = searchInputReport.rules.filterIsInstance<Rule.Method>().single { it.target == NEURONS_REPORT_FULL }
        fun args(extras: Map<String, String>) = listOf(false, 0, "search.search-result.search-egg.0.other", extras, null, 0, false)

        val outcome = rule.run(Call(args(mapOf("query" to "我的手机号", "reason" to "1")), Void.TYPE))

        assertEquals(Outcome.Rewrite(args(mapOf("reason" to "1"))) to 1L, outcome)
    }

    @Test
    fun theHistorySearchPageViewLosesTheSearchedWord() {
        fun args(extras: Map<String, String>) = listOf(false, "main.my-history-search-result.0.0.pv", "0.0.0.0.pv", 0, 0L, extras, 1L, 1L, "page")

        val outcome = searchRule("kntr.base.neuron.KNeuron", "reportPageView")
            .run(Call(args(mapOf("keyword" to "我的手机号", "business" to "archive")), Void.TYPE))

        assertEquals(Outcome.Rewrite(args(mapOf("business" to "archive"))) to 1L, outcome)
    }

    @Test
    fun otherEventsAndSuggestionEventsWithNothingTypedAreLeftAlone() {
        assertNull(withoutSearchInput("main.search.0.0.click", mapOf("query" to "原神")))
        assertNull(withoutSearchInput("dt.topic-search.legend-list.topic-card.click", mapOf("query" to "原神")))
        assertNull(withoutSearchInput("community.public-community.chat.0.click", mapOf("query" to "原神")))
        assertNull(withoutSearchInput("search.search-sug.sug-word.all.show", mapOf("query" to "原神")))
        assertNull(withoutSearchInput("search.search-sug.feedback.0.click", null))
        assertNull(withoutSearchInput("search.search-sug.cancel-search.0.click", mapOf("searchpage" to "search-sug", "moduletype" to "cancel-search")))
        assertNull(withoutSearchInput("search.search-sug.feedback.reason.click", mapOf("feedback_query" to "[\"原神\"]", "reason_detail" to "不相关")))
        assertNull(withoutSearchInput(null, suggestion))
    }

    @Test
    fun legacyAndKmpReportsAreRewrittenWithoutTheTypedTextAndCounted() {
        val legacy = searchRule("com.bilibili.lib.neuron.api.Neurons", "reportExposure")
            .run(Call(listOf(false, "search.search-sug.sug-word.all.show", HashMap(suggestion), null), Void.TYPE))
        val kmp = searchRule("kntr.base.neuron.KNeuron", "reportClick")
            .run(Call(listOf(false, "search.search-sug.button-back.0.click", mapOf("query" to "我的手机号"), "page"), Void.TYPE))

        assertEquals(Outcome.Rewrite(listOf(false, "search.search-sug.sug-word.all.show", mapOf("query" to "原神", "module_pos" to "1", "trackid" to "t1"), null)) to 1L, legacy)
        assertEquals(Outcome.Rewrite(listOf(false, "search.search-sug.button-back.0.click", emptyMap<String, String>(), "page")) to 1L, kmp)
    }

    @Test
    fun clipboardAndSearchInputShareTheClickReportWithoutStealingEachOthersEvents() {
        val config = Config(Features.all).also { it.reload(flags(Features.CLIPBOARD_REPORT to true, Features.SEARCH_INPUT_REPORT to true)) }
        val router = Router(Features.all, config, RecordingLogger())
        val params = listOf(Boolean::class.javaPrimitiveType!!, String::class.java, Map::class.java)
        fun click(event: String, extras: Map<String, String>) = router.decide(neuronsClick, Call(listOf(true, event, extras), Void.TYPE, params))

        assertEquals(Outcome.Return(null), click("main.active.clipboard.get.click", mapOf("text" to "13800000000")))
        assertEquals(Outcome.Rewrite(listOf(true, "search.search-sug.search.0.click", emptyMap<String, String>())), click("search.search-sug.search.0.click", mapOf("query" to "x")))
        assertEquals(Outcome.Rewrite(listOf(true, "search.search-discover.search.0.click", emptyMap<String, String>())), click("search.search-discover.search.0.click", mapOf("query" to "x")))
        assertEquals(Outcome.Proceed, click("search.search-discover.default-word.0.click", mapOf("query" to "x")))
    }

    @Test
    fun appProbeNeverStartsAndAnswersNothingCountingOnlyTheStoppedProbe() {
        assertEquals(Outcome.Return(null) to 1L, adAppList.rule("install").run(Call(listOf(null, null, true), Void.TYPE)))
        assertEquals(Outcome.Return(null) to 0L, adAppList.rule("getRealTimeProbe").run(Call(emptyList(), String::class.java)))
    }

    @Test
    fun privacyProtectionsReachEveryProcessTheyCanLeakFrom() {
        for (process in Contract.SUBPROCESSES) {
            assertEquals(process, listOf(clipboardReport, adMma, adDeviceIds, adLocation, adAppList, storyPrivacy, foregroundPrivacy, deviceFingerprint, crashPrivacy, crashNavigationPrivacy), Features.all.filter { process in it.subprocesses && it.category == Category.PRIVACY })
        }
        assertEquals(listOf(foregroundPrivacy, deviceFingerprint, crashPrivacy, crashNavigationPrivacy), Features.all.filter { Contract.WIDGET_PROCESS in it.subprocesses })
    }

    private fun stored() = mutableMapOf<String, Any?>(
        "ad_location_longitude" to "116.39", "ad_location_latitude" to "39.9", "ad_location_time" to "1765800000000", "last_location" to 1L,
    )

    private fun read(util: Any) =
        adLocation.rule("getCacheLocation").run(Call(emptyList(), AdLocation::class.java, owner = util.javaClass, receiver = util))

    @Test
    fun adLocationAnswersNothingAndForgetsWhatWasKeptCountingOnlyWhenThereWasSomething() {
        val stored = stored()
        val util = LocationUtil(prefsOver(stored), AdLocation("116.39", "39.9", "1765800000000"))

        val (outcome, blocked) = read(util)

        val answer = (outcome as Outcome.Return).value as AdLocation
        assertEquals(listOf(null, null, null), listOf(answer.lng, answer.lat, answer.ts))
        assertNull(util.held)
        assertEquals(mapOf<String, Any?>("last_location" to 1L), stored)
        assertEquals(1L, blocked)
        assertEquals(0L, read(util).second)
    }

    @Test
    fun aFailingCleanupStillAnswersNoLocation() {
        val broken = Proxy.newProxyInstance(SharedPreferences::class.java.classLoader, arrayOf(SharedPreferences::class.java)) { _, _, _ ->
            throw IllegalStateException("disk gone")
        } as SharedPreferences

        val (outcome, blocked) = read(LocationUtil(broken, null))

        assertNull(((outcome as Outcome.Return).value as AdLocation).lat)
        assertEquals(0L, blocked)
    }

    /** A LocationUtil whose fields cannot be listed: [Missing] is hidden from the loader that defines it. */
    class UnlistableLocationUtil {
        @JvmField var missing: Missing? = null

        fun getCacheLocation(): AdLocation = AdLocation("116.39", "39.9", "1765800000000")
    }

    class Missing

    private class HidingLoader(parent: ClassLoader, private val own: String, private val hidden: String) : ClassLoader(parent) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> = synchronized(this) {
            when (name) {
                hidden -> throw ClassNotFoundException(name)
                own -> findLoadedClass(name) ?: parent.getResourceAsStream(name.replace('.', '/') + ".class")!!.use { it.readBytes() }
                    .let { defineClass(name, it, 0, it.size) }
                else -> super.loadClass(name, resolve)
            }
        }
    }

    @Test
    fun aLocationUtilWhoseFieldsCannotBeFoundStillAnswersNoLocation() {
        val util = HidingLoader(javaClass.classLoader!!, UnlistableLocationUtil::class.java.name, Missing::class.java.name)
            .loadClass(UnlistableLocationUtil::class.java.name).getDeclaredConstructor().newInstance()

        val (outcome, blocked) = read(util)

        val answer = (outcome as Outcome.Return).value as AdLocation
        assertEquals(listOf(null, null, null), listOf(answer.lng, answer.lat, answer.ts))
        assertEquals(0L, blocked)
    }

    @Test
    fun adsNeitherAskForNorSaveAFix() {
        assertEquals(Outcome.Return(null), adLocation.rule("requestJitLocation").decide(Call(emptyList(), Void.TYPE)))
        assertEquals(Outcome.Return(null), adLocation.rule("a").decide(Call(listOf(116.39, 1765800000000L, 39.9), Void.TYPE)))
    }

    @Test
    fun whenTheAdModuleStartsSavedCoordinatesAreForgottenAndTheProbeStillNeverStarts() {
        val stored = stored()
        LocationUtil.instance = LocationUtil(prefsOver(stored), AdLocation("116.39", "39.9", "1765800000000"))
        val config = Config(Features.all).also { it.reload(flags(Features.AD_LOCATION to true, Features.AD_APP_LIST to true)) }
        val install = adAppList.rule("install").target

        val outcome = Router(Features.all, config, RecordingLogger()).decide(install, Call(listOf("context", null, true), Void.TYPE))

        assertEquals(Outcome.Return(null), outcome)
        assertNull(LocationUtil.instance!!.held)
        assertEquals(mapOf<String, Any?>("last_location" to 1L), stored)
    }

    class Record {
        @JvmField var lng = "116.39"
        @JvmField var lat = "39.9"
        @JvmField var lbsTs = "1765800000000"
        @JvmField var mid = "42"
    }

    class MMARecord {
        @JvmField var url = "https://monitor.example/?lat=39.9"
    }

    @Test
    fun retriedFeeRecordsLoseTheirCoordinatesAndKeepTheRest() {
        val record = Record()
        val mma = MMARecord()
        val records = listOf(record, mma)

        val transform = adLocation.rule("b").decide(Call(listOf(1), List::class.java)) as Outcome.Transform

        assertEquals(records, transform.result(records))
        assertEquals(listOf("", "", "", "42"), listOf(record.lng, record.lat, record.lbsTs, record.mid))
        assertEquals("https://monitor.example/?lat=39.9", mma.url)
    }

    @Test
    fun kmpReportsWriteEveryFieldButTheCoordinatesWhenSentOrSavedAgain() {
        val put = adLocation.rule("put", listOf("java.lang.String", "java.lang.String"))
        fun field(key: String, value: String?) = put.run(Call(listOf(key, value), Void.TYPE))

        for (key in listOf("lng", "lat", "lbs_ts")) assertEquals(key, Outcome.Return(null) to 0L, field(key, "116.39"))
        assertEquals(Outcome.Proceed to 0L, field("buvid", "b"))
        assertEquals(Outcome.Proceed to 0L, field("network", "WIFI"))
    }

    private fun prefsOver(stored: MutableMap<String, Any?>): SharedPreferences {
        val loader = SharedPreferences::class.java.classLoader
        val editor = Proxy.newProxyInstance(loader, arrayOf(SharedPreferences.Editor::class.java)) { self, method, args ->
            when (method.name) {
                "remove" -> self.also { stored.remove(args[0] as String) }
                else -> null
            }
        }
        return Proxy.newProxyInstance(loader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "contains" -> args[0] in stored
                "edit" -> editor
                else -> null
            }
        } as SharedPreferences
    }
}
