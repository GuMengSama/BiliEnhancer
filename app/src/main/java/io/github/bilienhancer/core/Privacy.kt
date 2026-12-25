package io.github.bilienhancer.core

import java.lang.reflect.Field
import java.lang.reflect.Modifier

private const val NEURONS = "com.bilibili.lib.neuron.api.Neurons"
private const val CLIPBOARD_TEXT_EVENT = "main.active.clipboard.get.click"
private const val BLOG = "tv.danmaku.android.log.BLog"
private const val APP_LIST_HELPER = "com.bilibili.ad.comm.applist.AppListHelper"
private const val LOCATION_UTIL = "com.bilibili.ad.comm.utils.LocationUtil"
internal const val FEE_FILES = "com.bilibili.ad.core.report.fee_mma.FilePersistence"
private const val SHARED_PREFERENCES = "android.content.SharedPreferences"
private val CACHED_LOCATION_KEYS = listOf("ad_location_longitude", "ad_location_latitude", "ad_location_time")
private val RECORD_LOCATION_FIELDS = listOf("lng", "lat", "lbsTs")

/** The KMP ad reports' field writer, the one implementation of `kntr.common.ad.capability.report.IReportExtraHandler`. */
internal const val KMP_REPORT_FIELDS = "xo72"

/** The keys of a KMP report's coordinates in its `base_info`. */
private val KMP_LOCATION_KEYS = setOf("lng", "lat", "lbs_ts")

private val STRINGS = listOf("java.lang.String", "java.lang.String")

/** BLog lines, by tag, that carry the clipboard text after one of these prefixes. BLog keeps them in files it can upload. */
private val CLIPBOARD_LOG_LINES = mapOf(
    "privacy" to listOf("getPrimaryClip: clipdata = "),
    "ClipboardChecker" to listOf("Clipboard start check,content:", "not match report rules, content = ", "recognize result "),
)

private fun dropClipboardLogLine(call: Call): Outcome {
    val prefixes = CLIPBOARD_LOG_LINES[call.args[0]] ?: return Outcome.Proceed
    val line = call.args[1] as? String ?: return Outcome.Proceed
    return if (prefixes.any(line::startsWith)) Outcome.Return(null) else Outcome.Proceed
}

/** The extras of a [CLIPBOARD_TEXT_EVENT] without the clipboard text. Null when there is nothing to take out. */
internal fun withoutClipboardText(event: Any?, extras: Any?): Map<*, *>? {
    if (event != CLIPBOARD_TEXT_EVENT || extras !is Map<*, *> || "text" !in extras) return null
    return LinkedHashMap(extras).apply { remove("text") }
}

/**
 * `ClipboardChecker` sends the whole clipboard text under [CLIPBOARD_TEXT_EVENT] once it matches a remote regex, and
 * every clipboard read writes the text to BLog first ([CLIPBOARD_LOG_LINES]). Events queued before the feature was on
 * are replayed through [NEURON_EVENT_CTOR], which loses the text; the row on disk is left for the host to retire.
 */
internal val clipboardReport = Feature(
    key = Features.CLIPBOARD_REPORT,
    tally = Tally.BLOCKS,
    title = "阻止上报剪贴板内容",
    summary = "BV 号和分享口令识别照常",
    category = Category.PRIVACY,
    topic = Topic.PRIVACY_SHARE,
    subprocesses = Contract.SUBPROCESSES,
    rules = listOf(
        Rule.Method(MethodRef(NEURONS, "reportClick", listOf("boolean", "java.lang.String", "java.util.Map"))) { call ->
            if (call.args[1] == CLIPBOARD_TEXT_EVENT) {
                Blocked.add(1)
                Outcome.Return(null)
            } else {
                Outcome.Proceed
            }
        },
        replayRule(NEURON_EVENT_CTOR, ::withoutClipboardText),
        replayRule(STORED_EVENT_CTOR, ::withoutClipboardText),
        replayRule(KMP_STORED_EVENT_CTOR, ::withoutClipboardText),
        Rule.Method(MethodRef(BLOG, "d", STRINGS), optional = true, decide = ::dropClipboardLogLine),
        Rule.Method(MethodRef(BLOG, "i", STRINGS), optional = true, decide = ::dropClipboardLogLine),
    ),
)

private const val KNEURON = "kntr.base.neuron.KNeuron"
private const val PAGE_TYPE = "kntr.base.neuron.IPlatformNeuron\$PageType"

/** The page view report, whose event is the second argument. The watch history's search page sends its word with it. */
internal val KNEURON_PAGE_VIEW = MethodRef(
    KNEURON, "reportPageView",
    listOf("boolean", "java.lang.String", "java.lang.String", "int", "long", "java.util.Map", "long", "long", PAGE_TYPE),
)

/** The legacy page view reports, which every page's tracker calls, without and with the page's action ID. */
internal val NEURONS_PAGE_VIEWS = listOf("boolean", "java.lang.String", "java.lang.String", "int", "long", "java.util.Map", "long", "long").let {
    listOf(MethodRef(NEURONS, "reportPageView", it), MethodRef(NEURONS, "reportPageView", it + "java.lang.String"))
}

/**
 * The event prefixes of the search pages, whose events carry the user's words as `query`: the suggestion page, the
 * discover page, the result page with its vertical tabs, the AI answer card's loading event on the result page, and the
 * group, watch history and live pages' own searches, some of which use another key ([PAGE_WORD_KEYS]).
 */
private val SEARCH_PAGES = listOf(
    "search.search-sug.", "search.search-discover.", "search.search-result.",
    "search.ogv-search.", "search.comic-search.", "search.user-search.", "search.ep-search.", "search.ep-new.",
    "pgc.bangumi-search.", "pgc.cinema-search.", "read.column-search.", "live.live-search.", "toy.toy-search.",
    "community.public-community.chat-loading.",
    "tribee.search-discover.", "tribee.search-result.", "tribee.comment-search-result.",
    "main.my-history-search-result.", "live.live-search-result.",
)

/** The key beside `query` that carries the user's words on a page: live's room and streamer cards use `launch_id`. */
private val PAGE_WORD_KEYS = mapOf(
    "main.my-history-search-result." to "keyword",
    "live.live-search." to LAUNCH_ID,
    "live.live-search-result." to LAUNCH_ID,
)

/**
 * The modules whose `query` is a word the server offered rather than one the user searched: suggestion entries, the
 * placeholder word, hot words, and the discover page's guesses and the result page's related searches.
 */
private val SERVER_WORD_MODULES = listOf("sug-", "default-word.", "search-hot.", "search-recommend.")

/** The live room's events. One opened from a search result has the searched word as its [LAUNCH_ID], else a number. */
private const val LIVE_PAGES = "live."

internal const val LAUNCH_ID = "launch_id"

/** The words taken out of the search pages' events in this process, which tell a searched number from a real [LAUNCH_ID]. */
private object SearchedWords {
    private const val MAX = 64
    private val words = LinkedHashSet<Any>()

    @Synchronized fun add(word: Any?) {
        if (word == null || word == "") return
        words.remove(word)
        words.add(word)
        if (words.size > MAX) words.remove(words.first())
    }

    @Synchronized operator fun contains(word: Any?): Boolean = word in words
}

/** Whether a live room's [launchId] is a word the user searched. */
internal fun isSearchedWord(launchId: Any?): Boolean =
    launchId is String && launchId != "" && (launchId.toLongOrNull() == null || launchId in SearchedWords)

/** The key the suggestion entries' events carry the search box text under. */
private const val SEARCHBOX_CONTENT = "searchbox_content"

/** Set beside `query` when it is the search box's placeholder word, which the server chose. */
private const val DEFAULT_WORD_TYPE = "default_word_type"

/**
 * The extras of a search page event without the user's words: `searchbox_content` on every one, and `query` and the
 * page's own key unless they hold a word the server offered ([SERVER_WORD_MODULES], [DEFAULT_WORD_TYPE]). A live room's
 * event loses a [LAUNCH_ID] that [isSearchedWord]. Null when there is nothing to take out.
 */
internal fun withoutSearchInput(event: Any?, extras: Any?): Map<*, *>? {
    if (event !is String || extras !is Map<*, *>) return null
    val page = SEARCH_PAGES.firstOrNull(event::startsWith)
    if (page == null) {
        if (!event.startsWith(LIVE_PAGES) || !isSearchedWord(extras[LAUNCH_ID])) return null
        return LinkedHashMap(extras).apply { remove(LAUNCH_ID) }
    }
    val module = event.substring(page.length)
    val userQuery = DEFAULT_WORD_TYPE !in extras && SERVER_WORD_MODULES.none(module::startsWith)
    val dropped = extras.keys.filter { it == SEARCHBOX_CONTENT || (userQuery && (it == "query" || it == PAGE_WORD_KEYS[page])) }
    if (dropped.isEmpty()) return null
    dropped.forEach { SearchedWords.add(extras[it]) }
    return LinkedHashMap(extras).apply { dropped.forEach(::remove) }
}

/** A rule that hands the host [withoutSearchInput]'s extras: the event is the call's first text, the extras its only map. */
private fun searchInputRule(target: MethodRef, optional: Boolean = false): Rule.Method {
    val event = target.params.indexOf("java.lang.String")
    val index = target.params.indexOf("java.util.Map")
    return Rule.Method(target, optional) { call ->
        val extras = withoutSearchInput(call.args[event], call.args[index]) ?: return@Method Outcome.Proceed
        Blocked.add(1)
        Outcome.Rewrite(call.args.toMutableList().also { it[index] = extras })
    }
}

/**
 * The search pages report the user's words ([SEARCH_PAGES]). The suggestion page's exposures and clicks carry the typed
 * text as `searchbox_content`; its back, search and AI buttons send it as `query`, the back button even when nothing was
 * searched, and the discover page's do the same. The discover page's history words go out as `query`, and every card,
 * tab, button and AI answer on the result page carries the searched word as `query`. The legacy pages report through
 * `Neurons`, the KMP pages through `KNeuron`. A live room opened from a result would report the word with everything it
 * sends, so the hook side takes it out of the room's link ([isSearchedWord]). The words still reach the suggestion and search requests, which need them,
 * and the history, which is kept on the device.
 */
internal val searchInputReport = Feature(
    key = Features.SEARCH_INPUT_REPORT,
    tally = Tally.BLOCKS,
    title = "限制搜索词统计",
    category = Category.PRIVACY,
    topic = Topic.PRIVACY_STATISTICS,
    rules = listOf(
        // SearchReporter logs its original map after handing a copy to Neurons.
        Rule.Method(MethodRef(BLOG, "i", STRINGS), optional = true) { call ->
            if (call.args[0] != "SearchReporter") return@Method Outcome.Proceed
            val line = call.args[1] as? String ?: return@Method Outcome.Proceed
            if (" params=" in line && ("query=" in line || "searchbox_content=" in line)) Outcome.Return(null)
            else Outcome.Proceed
        },
        // Legacy queue replays bypass the public reporting APIs. Rewrite the maps in the
        // reconstructed event only, keeping the on-disk row and the host's retry bookkeeping intact.
        replayRule(NEURON_EVENT_CTOR, ::withoutSearchInput),
        replayRule(STORED_EVENT_CTOR, ::withoutSearchInput),
        replayRule(KMP_STORED_EVENT_CTOR, ::withoutSearchInput),
        searchInputRule(MethodRef(NEURONS, "reportClick", listOf("boolean", "java.lang.String", "java.util.Map")), optional = true),
        searchInputRule(MethodRef(NEURONS, "reportExposure", listOf("boolean", "java.lang.String", "java.util.Map", "java.util.List")), optional = true),
        // An easter egg the page did not show is reported as neither.
        searchInputRule(NEURONS_REPORT_FULL, optional = true),
        searchInputRule(MethodRef(KNEURON, "reportClick", listOf("boolean", "java.lang.String", "java.util.Map", PAGE_TYPE))),
        searchInputRule(MethodRef(KNEURON, "reportExposure", listOf("boolean", "java.lang.String", "java.util.Map", "java.util.List", PAGE_TYPE))),
        searchInputRule(KNEURON_PAGE_VIEW),
    ) + NEURONS_PAGE_VIEWS.map { searchInputRule(it, optional = true) },
)

private val APP_LIST_INSTALL = MethodRef(APP_LIST_HELPER, "install", listOf("android.content.Context", "com.bilibili.lib.dd.GDeviceDecision", "boolean"))

/**
 * `install` starts the built-in probe behind the ad requests' `user_apps` and, in the main process when the server
 * allows, the daily offline probe that uploads the matched package names. `getRealTimeProbe` answers what the built-in
 * probe found; with `install` stopped it has nothing to hide, so it is not counted. The ad module starts in the web and
 * download processes too.
 */
internal val adAppList = Feature(
    key = Features.AD_APP_LIST,
    tally = Tally.BLOCKS,
    title = "限制已安装应用采集",
    category = Category.PRIVACY,
    topic = Topic.PRIVACY_AD,
    needsRestart = true,
    subprocesses = Contract.SUBPROCESSES,
    rules = listOf(
        Rule.Method(APP_LIST_INSTALL) {
            Blocked.add(1)
            Outcome.Return(null)
        },
        Rule.Method(MethodRef(APP_LIST_HELPER, "getRealTimeProbe")) {
            Outcome.Return(null)
        },
    ) + appListPrivacyRules,
)

/**
 * Ad requests, fee reports and the KMP ad stack all read `getCacheLocation`, which answers a location kept in memory or
 * saved in the ad module's own preferences before it asks `LocationManager`. `requestJitLocation` asks for a fresh fix
 * only to refill those, and `a(double, long, double)` saves one. When the ad module starts, at `AppListHelper.install`,
 * the saved location is forgotten: [adAppList] answers that call, so this feature comes first in [Features.all] for its
 * rule there to still run. A block counts a saved location found and forgotten.
 *
 * Reports that failed are saved with their coordinates and retried for up to a day. `FilePersistence.b` reads the
 * legacy ones back. A KMP report keeps its `base_info` as a function that writes each field through [KMP_REPORT_FIELDS]
 * whenever the report is sent or saved again, whether it was just built, read back from a file, or loaded before this
 * feature was turned on; that writer drops the coordinates. Neither path counts: one report is written several times.
 */
internal val adLocation = Feature(
    key = Features.AD_LOCATION,
    tally = Tally.BLOCKS,
    title = "阻止广告读取位置",
    category = Category.PRIVACY,
    topic = Topic.PRIVACY_AD,
    subprocesses = Contract.SUBPROCESSES,
    rules = listOf(
        Rule.Method(MethodRef(LOCATION_UTIL, "getCacheLocation")) { call ->
            call.receiver?.let { util -> runCatching { if (LocationStore.of(call.owner, call.returnType).forget(util)) Blocked.add(1) } }
            Outcome.Return(noLocation(call.returnType))
        },
        Rule.Method(MethodRef(LOCATION_UTIL, "requestJitLocation\$srcs_legacy_andruid_biz_biliad_comm_comm_base"), optional = true) {
            Outcome.Return(null)
        },
        Rule.Method(MethodRef(LOCATION_UTIL, "a", listOf("double", "long", "double")), optional = true) {
            Outcome.Return(null)
        },
        Rule.Method(APP_LIST_INSTALL, optional = true) { call ->
            runCatching { if (forgetAtStart(call)) Blocked.add(1) }
            Outcome.Watched
        },
        Rule.Method(MethodRef(FEE_FILES, "b", listOf("int")), optional = true) {
            Outcome.Transform { records ->
                (records as? List<*>)?.forEach { record -> record?.let { runCatching { dropCoordinates(it) } } }
                records
            }
        },
        Rule.Method(MethodRef(KMP_REPORT_FIELDS, "put", STRINGS), optional = true) { call ->
            if (call.args[0] in KMP_LOCATION_KEYS) Outcome.Return(null) else Outcome.Proceed
        },
    ),
)

/** Forgets what `LocationUtil` saved, through its singleton, built from the Context `install` gets. Whether it found any. */
private fun forgetAtStart(call: Call): Boolean {
    val context = call.args.firstOrNull() ?: return false
    val util = Class.forName(LOCATION_UTIL, false, call.loader)
    val instance = util.methods.first { Modifier.isStatic(it.modifiers) && it.returnType == util && it.parameterTypes.singleOrNull()?.isInstance(context) == true }
    return LocationStore.of(util, LocationStore.locationOf(util)).forget(instance.invoke(null, context)!!)
}

/** Blanks a saved fee record's coordinates. MMA records have no such fields and stay as they are. */
private fun dropCoordinates(record: Any) {
    for (field in record.javaClass.fields) {
        if (field.name in RECORD_LOCATION_FIELDS && field.type == String::class.java) field.set(record, "")
    }
}

private val THREE_STRINGS = arrayOf(String::class.java, String::class.java, String::class.java)

@Volatile private var knownNone: Pair<Class<*>, Any>? = null

/** The [location] with no coordinates, the value `getCacheLocation` answers when it has nothing. */
private fun noLocation(location: Class<*>): Any =
    knownNone?.takeIf { it.first == location }?.second
        ?: location.getConstructor(*THREE_STRINGS).newInstance(null, null, null).also { knownNone = location to it }

/**
 * Where `LocationUtil` keeps a location: its one instance field of the location type and its one SharedPreferences
 * field. Finding them can fail apart from [noLocation], which answers `getCacheLocation` all the same.
 */
private class LocationStore(val util: Class<*>, val location: Class<*>) {
    private val memory = util.instanceField { it.type == location }
    private val prefs = util.instanceField { it.type.name == SHARED_PREFERENCES }
    private val contains = prefs?.type?.getMethod("contains", String::class.java)
    private val edit = prefs?.type?.getMethod("edit")
    private val remove = edit?.returnType?.getMethod("remove", String::class.java)
    private val apply = edit?.returnType?.getMethod("apply")

    /** Drops the location [util] holds in memory and the coordinates it saved. Whether there was any to drop. */
    fun forget(util: Any): Boolean {
        val held = memory?.get(util)?.also { memory.set(util, null) } != null
        val store = prefs?.get(util) ?: return held
        if (CACHED_LOCATION_KEYS.none { contains!!.invoke(store, it) == true }) return held
        val editor = edit!!.invoke(store)
        for (key in CACHED_LOCATION_KEYS) remove!!.invoke(editor, key)
        apply!!.invoke(editor)
        return true
    }

    companion object {
        @Volatile private var known: LocationStore? = null

        fun of(util: Class<*>, location: Class<*>): LocationStore =
            known?.takeIf { it.util == util && it.location == location } ?: LocationStore(util, location).also { known = it }

        /** What `getCacheLocation` answers: the type of the no-argument instance method whose result has the (String, String, String) constructor. */
        fun locationOf(util: Class<*>): Class<*> = util.declaredMethods.first { method ->
            !Modifier.isStatic(method.modifiers) && method.parameterCount == 0 &&
                runCatching { method.returnType.getConstructor(*THREE_STRINGS) }.isSuccess
        }.returnType

        private fun Class<*>.instanceField(test: (Field) -> Boolean): Field? =
            declaredFields.firstOrNull { !Modifier.isStatic(it.modifiers) && test(it) }?.apply { isAccessible = true }
    }
}
