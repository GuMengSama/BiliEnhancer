package io.github.bilienhancer.core

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

private const val SERVICE_GENERATOR = "com.bilibili.okretro.ServiceGenerator"
private const val GENERAL_RESPONSE = "com.bilibili.okretro.GeneralResponse"
private const val PARSER = "com.bilibili.okretro.converter.IParser"
private const val CONVERTER = "retrofit2.Converter"
private const val QUERY = "retrofit2.http.Query"
private const val FEED_CONFIG = "com.bilibili.pegasus.PegasusDDConfigKt"
private const val HOLDER_DATA = "com.bilibili.pegasus.PegasusHolderData"

/** R8 renames the feed's API interface. This class keeps its name and its constructor takes one. */
private const val PRELOAD_JOB = "com.bilibili.pegasus.request.ApiManagerKt\$cacheIndexFeed\$job\$1"
private const val SUPPLEMENT = "getSupplementIndexList"
private const val SUPPLEMENT_ACTION = "supplement_action"
private const val FEED_PATH = "/x/v2/feed/index"
private const val MAX_REQUESTS = 3
private const val MAX_ASK = 20

/** As many cards as a page has. The details of more do not arrive in time, and a card without them passes the filter. */
private const val MAX_ASK_WITH_LOOKUPS = 10

/** The page at start-up has its own cap: Bilibili may throw it away and load it again, which waits twice. */
private const val FIRST_PAGE_BUDGET_MS = 800L

/** How often a wait looks whether Bilibili still wants the page. */
private val CHECK_NANOS = TimeUnit.MILLISECONDS.toNanos(50)

/** The columns of the wide layouts by `window_size_type`. Every other one has two at most. */
private val wideColumns = mapOf("2" to 3, "3" to 4)

/** Every request Bilibili makes through its API client runs here, and its reply is parsed here. */
internal val BILI_CALL_EXECUTE = MethodRef("com.bilibili.okretro.call.BiliCall", "execute")

/** Wall-clock time that the supplement requests for one page share. A test shortens it. */
@Volatile internal var refillBudgetMs = 2_000L

/**
 * What the feed rules did on this thread since [start]. Bilibili parses a reply on the thread that runs its request.
 * Nothing is kept on a thread that was not started.
 */
internal object FilterPass {
    /** [looksUp] is set when a video waits for its details, which come a few at a time and only for a while. */
    class Result(var dropped: Int = 0, var looksUp: Boolean = false)

    private val current = ThreadLocal<Result?>()

    fun start() = current.set(Result())

    fun drop(cards: Int) {
        current.get()?.let { it.dropped += cards }
    }

    fun looksUp() {
        current.get()?.looksUp = true
    }

    fun take(): Result? = current.get().also { current.remove() }
}

/** What a feed rule answers with when it keeps [kept] of [items], so that [feedRefill] learns how many it dropped. */
internal fun rewritePegasusItems(call: Call, items: List<*>, kept: List<*>): Outcome.Rewrite {
    FilterPass.drop(items.size - kept.size)
    return Outcome.Rewrite(listOf(kept, call.args[1], call.args[2]))
}

/** How many cards to ask for, [most] at most, to end up with [missing], when [passed] of [seen] have got through the filters. */
private fun refillSize(missing: Int, passed: Int, seen: Int, most: Int): Int =
    if (passed <= 0) most else ((missing * seen + passed - 1) / passed).coerceIn(1, most)

/** How many cards the last row of [run] small ones lacks. */
private fun rowGap(run: Int, columns: Int): Int = (columns - run % columns) % columns

/**
 * How many cards to add for [missing] ones. Bilibili throws away the small cards of a row that is not full, before a full
 * width card and at the end, so this is the least that covers [missing] and leaves every row full.
 */
private fun refillTarget(kept: List<Any?>, missing: Int, columns: Int, isSmall: (Any?) -> Boolean): Int {
    var run = 0
    var holes = 0
    for (item in kept) {
        if (isSmall(item)) {
            run++
        } else {
            holes += rowGap(run, columns)
            run = 0
        }
    }
    val tail = maxOf(missing - holes, 0)
    return holes + tail + rowGap(run + tail, columns)
}

/** [kept] with [extra] at the end, after filling the rows that end before a full width card. */
private fun mergeRefill(kept: List<Any?>, extra: List<Any>, columns: Int, isSmall: (Any?) -> Boolean): List<Any?> {
    val spare = ArrayDeque(extra)
    val merged = ArrayList<Any?>(kept.size + extra.size)
    var run = 0
    for (item in kept) {
        if (isSmall(item)) {
            run++
        } else {
            repeat(rowGap(run, columns)) { spare.removeFirstOrNull()?.let(merged::add) }
            run = 0
        }
        merged.add(item)
    }
    merged.addAll(spare)
    return merged
}

private fun note(code: EventCode, count: Int = 1) = Trail.note(Features.FEED_REFILL, code, count)

private fun Method.call(receiver: Any?, vararg args: Any?): Any? =
    try {
        invoke(receiver, *args)
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }

/** The result of [task], or null once [deadline] is over or gives none. */
private fun <T : Any> await(task: FutureTask<T>, deadline: () -> Long?): T? {
    while (true) {
        val left = (deadline() ?: return null) - System.nanoTime()
        if (left <= 0) return null
        try {
            return task.get(minOf(left, CHECK_NANOS), TimeUnit.NANOSECONDS)
        } catch (_: TimeoutException) {
            continue
        }
    }
}

/** What refilling needs from Bilibili, looked up once per class loader. A lookup that fails throws. */
private class RefillHost(private val loader: ClassLoader, callType: Class<*>) {
    private fun load(name: String) = Class.forName(name, false, loader)

    private val kinds = FeedKindHost(loader)
    private val holder = load(HOLDER_DATA)
    private val holderStyle = holder.getMethod("getHolderStyle")
    private val smallCard = holderStyle.returnType.getMethod("isSmallCard")
    private val doubleColumnCard = holderStyle.returnType.getMethod("isDoubleColumnCard")
    private val extra = holder.getMethod("getExtra")
    private val setIndex = extra.returnType.getMethod("setIndexInResponse", Int::class.javaPrimitiveType)

    private val request = callType.getMethod("request")
    private val requestUrl = request.returnType.getMethod("url")
    private val encodedPath = requestUrl.returnType.getMethod("encodedPath")
    private val queryParameter = requestUrl.returnType.getMethod("queryParameter", String::class.java)
    private val parserType = load(PARSER)
    private val setParser = callType.getMethod("setParser", parserType)
    private val execute = callType.getMethod("execute")
    private val cancel = callType.getMethod("cancel")
    private val isCanceled = callType.getMethod("isCanceled")

    /** Its name is R8's; it is the only field of its type. */
    private val converter = generateSequence<Class<*>>(callType) { it.superclass }
        .flatMap { it.declaredFields.asSequence() }
        .single { it.type.name == CONVERTER }
        .apply { isAccessible = true }

    private val isSuccessful = execute.returnType.getMethod("isSuccessful")
    private val body = execute.returnType.getMethod("body")
    private val code = load(GENERAL_RESPONSE).getField("code")
    private val data = load(GENERAL_RESPONSE).getField("data")

    private val api = load(PRELOAD_JOB).declaredConstructors.flatMap { it.parameterTypes.asList() }
        .first { type -> type.isInterface && type.methods.any { it.name == SUPPLEMENT } }
    private val supplement = api.methods.single { it.name == SUPPLEMENT }
    private val queryNames = supplement.parameterAnnotations.map { notes ->
        val note = notes.first { it.annotationClass.java.name == QUERY }
        note.annotationClass.java.getMethod("value").call(note) as String
    }

    /** Null in a Bilibili that has no such layout. */
    private val wideLayout = try {
        load(FEED_CONFIG).getMethod("getEnableWideScreenAdaptV2")
    } catch (_: ReflectiveOperationException) {
        null
    }
    private val service = load(SERVICE_GENERATOR).getMethod("createService", Class::class.java).call(null, api)

    fun url(biliCall: Any): Any = requestUrl.call(request.call(biliCall))!!

    private fun query(url: Any, name: String) = queryParameter.call(url, name) as String?

    /** The home feed, unless the request is itself a supplement, Bilibili's own or one of these. */
    fun wantsRefill(url: Any): Boolean = encodedPath.call(url) == FEED_PATH && query(url, SUPPLEMENT_ACTION) == null

    /** The `PegasusResponse` of [response] when it succeeded with code 0. */
    fun page(response: Any): Any? {
        if (isSuccessful.call(response) != true) return null
        val reply = body.call(response) ?: return null
        return if (code.getInt(reply) == 0) data.get(reply) else null
    }

    private fun isSmall(item: Any?): Boolean =
        item != null && holder.isInstance(item) && smallCard.call(holderStyle.call(item)) == true

    /** A card made for the single column layout tells it; there every card is a row. */
    private fun columns(url: Any, kept: List<Any?>): Int =
        if (kept.any { holder.isInstance(it) && doubleColumnCard.call(holderStyle.call(it)) == false }) 1
        else wideColumns[query(url, "window_size_type")] ?: 2

    /** What tells one card from another: its param, or its address when that says nothing. */
    private fun identity(item: Any): String? {
        if (!kinds.isData(item)) return null
        val param = pegasusField(item, "param")?.get(item) as? String
        return param?.takeIf { it.isNotBlank() && it != "0" } ?: kinds.uri(item)?.takeIf { it.isNotBlank() }
    }

    /**
     * Up to [missing] cards that [kept] does not have, from at most [MAX_REQUESTS] requests like the one of [original],
     * all within [budgetMs]. Each reply is parsed and filtered as the page was.
     */
    fun replacements(original: Any, url: Any, kept: List<Any?>, pass: FilterPass.Result, missing: Int, budgetMs: Long): List<Any> {
        val parser = converter.get(original)?.takeIf(parserType::isInstance) ?: return emptyList()
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(budgetMs)
        val onPage = kept.mapNotNullTo(HashSet()) { it?.let(::identity) }
        val added = ArrayList<Any>(missing)
        var passed = kept.size
        var seen = kept.size + pass.dropped
        val most = if (pass.looksUp) MAX_ASK_WITH_LOOKUPS else MAX_ASK
        var requests = 0
        while (added.size < missing && requests < MAX_REQUESTS && isCanceled.call(original) != true) {
            if (deadline - System.nanoTime() <= 0) break
            val count = refillSize(missing - added.size, passed, seen, most)
            note(EventCode.FEED_REFILL_ASKED)
            val reply = ask(original, url, parser, count, deadline)
            if (reply == null) {
                note(EventCode.FEED_REFILL_FAILED)
                break
            }
            requests++
            passed += reply.size
            seen += maxOf(count, reply.size)
            val cards = reply.filterNotNull().filter { kinds.isData(it) && kinds.cardType(it) !in PEGASUS_BANNER_CARDS }
            // A feed with small cards takes only those. In a single column none is small, and every card fits.
            val smallOnly = kept.any(::isSmall) || cards.any(::isSmall)
            for (card in cards) {
                if (added.size == missing) break
                if (smallOnly && !isSmall(card)) continue
                val id = identity(card)
                if (id == null || onPage.add(id)) added.add(card)
            }
        }
        return added
    }

    /** The cards of one supplement request; null when it failed, was not done by [deadline] or was not answered as a supplement. */
    private fun ask(original: Any, url: Any, parser: Any, count: Int, deadline: Long): List<*>? {
        val args = queryNames.mapIndexed<String, Any?> { i, name ->
            val value = if (name == SUPPLEMENT_ACTION) """{"count":$count,"biz":"widescreen"}""" else query(url, name)
            when (supplement.parameterTypes[i]) {
                Long::class.javaPrimitiveType -> value?.toLongOrNull() ?: 0L
                Int::class.javaPrimitiveType -> value?.toIntOrNull() ?: 0
                Boolean::class.javaPrimitiveType -> value.toBoolean()
                else -> value
            }
        }
        val biliCall = supplement.call(service, *args.toTypedArray())!!
        setParser.call(biliCall, parser)
        val task = FutureTask { execute.invoke(biliCall) }
        Thread(task, "BiliEnhancer-refill").apply { isDaemon = true }.start()
        val response = try {
            await(task) { deadline.takeUnless { isCanceled.call(original) == true } } ?: run {
                cancel.call(biliCall)
                return null
            }
        } catch (_: InterruptedException) {
            cancel.call(biliCall)
            Thread.currentThread().interrupt()
            return null
        } catch (e: ExecutionException) {
            // Bilibili's own network and parse failures arrive wrapped by reflection. Anything else is a fault here.
            if (e.cause is InvocationTargetException) return null
            throw e.cause!!
        }
        val page = response?.let(::page) ?: return null
        val config = pegasusSerialized(page, "config").get(page) ?: return null
        if (pegasusSerialized(config, "is_supplement").getInt(config) != 1) return null
        return pegasusSerialized(page, "items").get(page) as? List<*>
    }

    /** Replaces the cards [pass] dropped in the page of [response]. The page is written last, so a failure leaves it as it was. */
    fun refill(original: Any, response: Any, pass: FilterPass.Result) {
        val url = url(original)
        if (!wantsRefill(url)) return
        val page = page(response) ?: return
        val items = pegasusSerialized(page, "items")
        val kept = items.get(page) as List<*>
        val columns = columns(url, kept)
        // There Bilibili fills every group of rows itself, and more cards would only open new groups.
        if (columns > 1 && wideLayout?.call(null) == true) return
        val firstPage = query(url, "pull") == "true" && query(url, "idx") == "0"
        val budget = if (firstPage) minOf(refillBudgetMs, FIRST_PAGE_BUDGET_MS) else refillBudgetMs
        val added = replacements(original, url, kept, pass, refillTarget(kept, pass.dropped, columns, ::isSmall), budget)
        if (added.isEmpty() || isCanceled.call(original) == true) return
        val merged = mergeRefill(kept, added, columns, ::isSmall)
        // Bilibili numbers the cards of each reply from 1 and takes a 1 for the start of a page.
        merged.forEachIndexed { i, card -> if (holder.isInstance(card)) setIndex.call(extra.call(card), i + 1) }
        items.set(page, merged)
        Blocked.add(added.size)
        note(EventCode.FEED_REFILLED, added.size)
    }
}

private val refillHosts = ConcurrentHashMap<ClassLoader, RefillHost>()

/** Runs for every API call Bilibili makes, so it only starts the count; the rest waits for a page that lost cards. */
private fun refillDroppedCards(call: Call): Outcome {
    FilterPass.start()
    return Outcome.Transform { response ->
        val pass = FilterPass.take()
        if (pass != null && pass.dropped > 0 && response != null) {
            refillHosts.computeIfAbsent(call.loader) { RefillHost(it, call.owner) }.refill(call.receiver!!, response, pass)
        }
        response
    }
}

internal val feedRefill = Feature(
    key = Features.FEED_REFILL,
    title = "过滤后自动补足",
    summary = "补回被过滤掉的卡片，每次刷新仍约 10 张。会增加请求，加载可能变慢",
    category = Category.HOME,
    topic = Topic.HOME_FEED,
    defaultOn = false,
    rules = listOf(Rule.Method(BILI_CALL_EXECUTE, decide = ::refillDroppedCards)),
)
