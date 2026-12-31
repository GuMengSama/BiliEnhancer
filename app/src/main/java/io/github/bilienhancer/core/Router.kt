package io.github.bilienhancer.core

import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONException
import org.json.JSONObject

/**
 * [host] is the running Bilibili's versionCode, null when unknown, and then every rule applies. [counts] collects what the
 * rules count through [Blocked] whenever their result reaches the host. [sink] gets told which rule failed at what.
 */
class Router(
    features: List<Feature>,
    private val config: Config,
    private val log: Logger,
    host: Long? = null,
    private val counts: BlockCounts = BlockCounts(),
    private val sink: DiagnosticSink = DiagnosticSink.NONE,
) {
    /** What one rule did, for its [RuleReport]. */
    private class Tracks {
        val runs = AtomicLong()
        val hits = AtomicLong()
        val counted = AtomicLong()
    }

    /** [number] counts the rules of [feature] from 0. [prepared] marks the copy for one call of a rule whose prepare already counted as its run. */
    private class Entry<out R : Rule>(val feature: Feature, val number: Int, val rule: R, val tracks: Tracks = Tracks(), val prepared: Boolean = false)

    private val applicable: Map<String, List<Entry<Rule>>> =
        features.associate { feature -> feature.key to feature.rules.mapIndexedNotNull { i, rule -> if (host == null || host in rule.versions) Entry(feature, i, rule) else null } }

    private val moss: Map<String, List<Entry<Rule.Moss>>> = index(applicable) { it.rpc }
    private val rest: Map<String, List<Entry<Rule.Rest>>> = index(applicable) { it.path }
    private val kx: Map<String, List<Entry<Rule.Kx>>> = index(applicable) { it.serialName }
    private val method: Map<MethodRef, List<Entry<Rule.Method>>> = index(applicable) { it.target }

    val tracing: Boolean get() = traceOn

    /** Every host method some feature that applies to this Bilibili wants to hook, enabled or not. */
    val methodTargets: Set<MethodRef> get() = method.keys

    /** The host's method for [ref] is [located]. A rule that cannot use it fails its own feature only. */
    fun found(ref: MethodRef, located: Method) {
        for (entry in method[ref].orEmpty()) {
            try {
                entry.rule.found?.invoke(located)
            } catch (t: Throwable) {
                fail(entry, EventCode.RULE_LOCATED_THROWN, t)
            }
        }
    }

    private val featureList = features
    private val seen = ConcurrentHashMap.newKeySet<String>()
    private val failures = ConcurrentHashMap<String, Thrown>()
    private val traced = ConcurrentHashMap.newKeySet<String>()

    /** Called once for each feature that fails, on the thread it failed on. */
    @Volatile var onFail: () -> Unit = {}

    @Volatile private var traceOn = false
    @Volatile private var mossActive = false
    @Volatile private var restActive = false
    @Volatile private var kxActive = false
    @Volatile private var methodActive = false

    init {
        refresh()
        config.subscribe(::refresh)
    }

    /** Active = some enabled feature has a rule of that kind, or, for the data kinds, trace is on. */
    fun isActive(kind: AdapterKind): Boolean = when (kind) {
        AdapterKind.MOSS -> mossActive
        AdapterKind.REST -> restActive
        AdapterKind.KX -> kxActive
        AdapterKind.METHOD -> methodActive
    }

    /** The ids of the hook points some enabled feature, or trace, uses right now. */
    fun wantedPoints(): Set<String> =
        AdapterKind.entries.filter { it != AdapterKind.METHOD && isActive(it) }.mapTo(HashSet()) { it.id }.also { ids ->
            for ((target, entries) in method) if (entries.any { config.isEnabled(it.feature.key) }) ids.add(target.id)
        }

    /** True when the reply of [rpc] is worth intercepting: trace is on, or an enabled feature has a rule for it. */
    fun mossWanted(rpc: String): Boolean =
        traceOn || moss[rpc]?.any { config.isEnabled(it.feature.key) } == true

    fun applyMoss(rpc: String, bytes: ByteArray): ByteArray =
        apply(moss[rpc], bytes) { rule, value -> rule.edit(value) }

    /** [recover] gives the reply to pass on instead of a refusal, or null to pass the refusal on. */
    internal class MossCall(val request: ByteArray, val reply: (ByteArray) -> ByteArray, private val recovery: (Int, Send) -> ByteArray?) {
        fun recover(code: Int, send: Send = { null }): ByteArray? = recovery(code, send)
    }

    internal fun prepareMoss(rpc: String, request: ByteArray): MossCall? {
        val entries = moss[rpc] ?: return null
        if (entries.none { it.rule.prepare != null }) return null
        var outgoing = request
        val recoveries = ArrayList<Pair<Entry<Rule.Moss>, (Int, Send) -> ByteArray?>>()
        val accepted = entries.mapNotNull { entry ->
            val prepare = entry.rule.prepare ?: return@mapNotNull entry
            if (!usable(entry)) return@mapNotNull null
            entry.tracks.runs.incrementAndGet()
            try {
                val exchange = prepare(outgoing) ?: return@mapNotNull null
                outgoing = exchange.request
                exchange.recover?.let { recoveries.add(entry to it) }
                Entry(entry.feature, entry.number, exchange.edit?.let { entry.rule.copy(edit = it) } ?: entry.rule, entry.tracks, prepared = true)
            } catch (failure: Throwable) {
                fail(entry, EventCode.RULE_PREPARE_THROWN, failure)
                null
            }
        }
        val reply = { bytes: ByteArray -> apply(accepted, bytes) { rule, value -> rule.edit(value) } }
        return MossCall(outgoing, reply) { code, send ->
            recoveries.firstNotNullOfOrNull { (entry, recover) -> recovered(entry) { recover(code, send) } }?.let(reply)
        }
    }

    private fun recovered(entry: Entry<Rule.Moss>, recover: () -> ByteArray?): ByteArray? {
        if (!usable(entry)) return null
        return try {
            recover()
        } catch (failure: Throwable) {
            fail(entry, EventCode.RULE_THROWN, failure)
            null
        }
    }

    fun applyRest(path: String, body: Any): Any =
        apply(rest[path], body) { rule, value -> rule.edit(value) }

    /** True when an enabled feature wants the JSON of the decoded type [serialName] edited. */
    fun kxWanted(serialName: String): Boolean = kx[serialName]?.any { usable(it) } == true

    /**
     * Runs the enabled rules of [serialName] on the JSON object in [text], or on its [field] when given, and returns the
     * new text. [text] comes back as it is when no rule runs, when it or the field is not a JSON object, or when a rule throws.
     */
    fun applyKx(serialName: String, text: String, field: String?): String {
        val entries = kx[serialName]?.filter { usable(it) }
        if (entries.isNullOrEmpty()) return text
        val root = try {
            JSONObject(text)
        } catch (_: JSONException) {
            return text
        }
        val target = if (field == null) root else root.optJSONObject(field) ?: return text
        var broken = false
        val counted = LongArray(entries.size)
        entries.forEachIndexed { i, entry ->
            entry.tracks.runs.incrementAndGet()
            try {
                counted[i] = Blocked.tally { entry.rule.edit(target) }.second
            } catch (t: Throwable) {
                fail(entry, EventCode.RULE_THROWN, t)
                broken = true
            }
        }
        if (broken) return text
        entries.forEachIndexed { i, entry -> hit(entry, counted[i]) }
        return root.toString()
    }

    /**
     * Asks the enabled features whether the call to [ref] runs, runs with other arguments or is answered. The first
     * [Outcome.Return] or [Outcome.After] wins; an action of [Outcome.After] that throws fails its feature and stays
     * out of the host. An [Outcome.Rewrite] validates, counts a hit, and chains its rewritten arguments to later
     * rules on [ref]; an [Outcome.After] after a rewrite fails its feature without dropping the earlier rewrite. A
     * rule that answers [Outcome.Watched] counts a hit and leaves the decision to the rules after it. A rule that
     * throws, answers a constructor with [Outcome.Return], answers with a value the method cannot return, or rewrites
     * to arguments it cannot take fails its feature, preserving any earlier rewrite while letting later rules decide.
     * Besides the rules that watched or rewrote, only the rule that wins counts as a hit, and only a hit keeps what its rule
     * counted. What an [Outcome.After] action counts is kept once it ran. [Outcome.Transform]s of several rules chain in
     * order on the result, each counting a hit when it changes the value or counts something itself; once one transformed,
     * later rules may only watch or transform too.
     */
    fun decide(ref: MethodRef, call: Call): Outcome {
        val entries = method[ref] ?: return Outcome.Proceed
        var current = call
        var rewritten = false
        var transforms: MutableList<Pair<Entry<Rule.Method>, Pair<Outcome.Transform, Long>>>? = null
        for (entry in entries) {
            if (!usable(entry)) continue
            entry.tracks.runs.incrementAndGet()
            var stage = EventCode.RULE_THROWN
            try {
                val (outcome, counted) = Blocked.tally { entry.rule.decide(current) }
                stage = EventCode.RULE_REJECTED
                if (transforms != null && outcome !is Outcome.Transform && outcome != Outcome.Watched) continue
                when (outcome) {
                    Outcome.Proceed -> continue
                    Outcome.Watched -> {
                        hit(entry, counted)
                        continue
                    }
                    is Outcome.Return -> {
                        check(!ref.isConstructor) { "answered a constructor, which would leave the object unbuilt" }
                        check(fits(outcome.value, current.returnType)) { "answered ${outcome.value?.javaClass?.name} for ${current.returnType.name}" }
                        hit(entry, counted)
                        return outcome
                    }
                    is Outcome.Rewrite -> {
                        checkRewrite(outcome.args, current.params)
                        hit(entry, counted)
                        current = Call(outcome.args, current.returnType, current.params, current.loader, current.owner, current.receiver)
                        rewritten = true
                    }
                    is Outcome.Transform -> {
                        check(!rewritten && !ref.isConstructor) { "cannot transform a constructor or rewritten call" }
                        if (transforms == null) transforms = ArrayList(2)
                        transforms.add(entry to (outcome to counted))
                    }
                    is Outcome.After -> {
                        check(!rewritten) { "cannot mix Outcome.After after Outcome.Rewrite" }
                        hit(entry, counted)
                        return Outcome.After {
                            try {
                                count(entry, Blocked.tally(outcome.action).second)
                            } catch (t: Throwable) {
                                fail(entry, EventCode.RULE_ACTION_THROWN, t)
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                fail(entry, stage, t)
            }
        }
        if (transforms != null) {
            val returnType = current.returnType
            return Outcome.Transform { original -> transforms.fold(original) { value, (entry, transform) -> transformed(entry, transform, returnType, value) } }
        }
        return if (rewritten) Outcome.Rewrite(current.args) else Outcome.Proceed
    }

    private fun transformed(entry: Entry<Rule.Method>, transform: Pair<Outcome.Transform, Long>, returnType: Class<*>, value: Any?): Any? {
        var stage = EventCode.RULE_THROWN
        return try {
            val (result, counted) = Blocked.tally { transform.first.result(value) }
            stage = EventCode.RULE_REJECTED
            check(fits(result, returnType)) { "invalid transformed return type" }
            if (result !== value) hit(entry, transform.second + counted) else if (counted > 0) hit(entry, counted)
            result
        } catch (failure: Throwable) {
            fail(entry, stage, failure)
            value
        }
    }

    /** With trace on, logs [route] the first time it shows up since trace was turned on. */
    fun trace(kind: AdapterKind, route: String, mode: String, bytes: Int? = null, phase: String = "") {
        if (!traceOn) return
        if (!traced.add("${kind.id}|$mode|$phase|$route")) return
        val size = if (bytes == null) "" else " bytes=$bytes"
        val where = if (phase.isEmpty()) "" else " $phase"
        log.info("route kind=${kind.id} mode=$mode$where route=$route$size")
    }

    /** [elsewhere] holds what other processes of the host counted, added to this one's. */
    fun featureStatuses(points: Map<String, PointStatus>, elsewhere: Map<String, Long> = emptyMap()): List<FeatureReport> =
        featureList.map { FeatureReport(it.key, statusOf(it, points, elsewhere[it.key] ?: 0)) }

    private fun statusOf(feature: Feature, points: Map<String, PointStatus>, elsewhere: Long): HookStatus {
        if (!config.isEnabled(feature.key)) return HookStatus.Off
        failures[feature.key]?.let { return HookStatus.Failed(it.error) }
        val rules = applicable.getValue(feature.key).map { it.rule }
        if (rules.isEmpty() && feature.rules.isNotEmpty()) return HookStatus.NotApplicable
        // Trace has no rules: it logs what the route adapters see, so it works while one of them does.
        val all = if (feature.key == Features.TRACE) ROUTE_ADAPTERS else rules.map { it.point }.distinct()
        val missing = all.filter { points[it]?.isInstalled != true }
        val required = rules.filterNot { it.optional }.mapTo(HashSet()) { it.point }
        val unhooked = if (missing.size == all.size) missing else missing.filter { it in required }
        if (unhooked.isNotEmpty()) return HookStatus.Unhooked(unhooked)
        return HookStatus.Active(counts[feature.key] + elsewhere)
    }

    /** What each rule of the features that are on did in this process, or why it cannot run. */
    fun ruleReports(points: Map<String, PointStatus>): List<RuleReport> = featureList.filter { config.isEnabled(it.key) }.flatMap { feature ->
        val entries = applicable.getValue(feature.key)
        feature.rules.mapIndexed { i, rule ->
            val entry = entries.firstOrNull { it.rule === rule }
            val needs = rule.needs
            val idle = when {
                entry == null -> "version"
                needs != null && !live(needs) -> "needs $needs"
                points[rule.point]?.isInstalled != true -> "unhooked"
                else -> ""
            }
            val tracks = entry?.tracks
            RuleReport(
                feature.key, i, "${rule.kind.id} ${rule.route}", tracks?.runs?.get() ?: 0,
                (tracks?.hits?.get() ?: 0).takeIf { rule is Rule.Method }, tracks?.counted?.get() ?: 0, idle,
            )
        }
    }

    /** What the features that failed in this process threw, oldest first. */
    val thrown: List<Thrown> get() = failures.values.sortedBy { it.at }

    private fun refresh() {
        val trace = config.isEnabled(Features.TRACE)
        if (trace && !traceOn) traced.clear()
        traceOn = trace
        mossActive = trace || anyEnabled(moss)
        restActive = trace || anyEnabled(rest)
        kxActive = trace || anyEnabled(kx)
        methodActive = anyEnabled(method)
    }

    private fun anyEnabled(table: Map<*, List<Entry<*>>>): Boolean =
        table.values.any { entries -> entries.any { config.isEnabled(it.feature.key) } }

    private inline fun <R : Rule, T : Any> apply(entries: List<Entry<R>>?, value: T, crossinline edit: (R, T) -> T): T {
        if (entries == null) return value
        var current = value
        for (entry in entries) {
            if (!usable(entry)) continue
            if (!entry.prepared) entry.tracks.runs.incrementAndGet()
            try {
                val (edited, counted) = Blocked.tally { edit(entry.rule, current) }
                current = edited
                hit(entry, counted)
            } catch (t: Throwable) {
                fail(entry, EventCode.RULE_THROWN, t)
            }
        }
        return current
    }

    /** True while the feature is switched on and none of its rules or host-side work has failed. */
    fun live(key: String): Boolean = config.isEnabled(key) && !failures.containsKey(key)

    /** For host-side work outside a hook call, such as a tick or a draw: counts what [key] kept from the user. */
    fun count(key: String, count: Long = 1) {
        counts.add(key, count)
    }

    /** For host-side work outside a hook call, such as a tick or a draw: fails [key] once, logs it, and turns it off in place. */
    fun fail(key: String, error: Throwable) = fail(EventCode.FEATURE_THROWN, EventSource(key), key, error)

    private fun fail(entry: Entry<*>, code: EventCode, error: Throwable) =
        fail(code, EventSource(entry.feature.key, entry.number, entry.rule.point), entry.feature.key, error)

    private fun fail(code: EventCode, source: EventSource, key: String, error: Throwable) {
        if (failures.containsKey(key)) return
        val thrown = Thrown.feature(key, error, config::redact)
        if (failures.putIfAbsent(key, thrown) == null) {
            sink.emit(code, source, error)
            log.error("feature $key failed, original value passed on: ${thrown.error}", error)
            onFail()
        }
    }

    private fun usable(entry: Entry<*>): Boolean =
        live(entry.feature.key) && entry.rule.needs?.let(::live) != false

    private fun hit(entry: Entry<*>, counted: Long) {
        val key = entry.feature.key
        if (seen.add(key)) log.info("hit feature=$key route=${entry.rule.route}")
        entry.tracks.hits.incrementAndGet()
        count(entry, counted)
    }

    private fun count(entry: Entry<*>, counted: Long) {
        entry.tracks.counted.addAndGet(counted)
        counts.add(entry.feature.key, counted)
    }

    private fun checkRewrite(args: List<Any?>, params: List<Class<*>>) {
        check(args.size == params.size) { "rewrote to ${args.size} arguments, the method takes ${params.size}" }
        args.forEachIndexed { index, value ->
            check(fits(value, params[index])) { "rewrote argument $index to ${value?.javaClass?.name} for ${params[index].name}" }
        }
    }

    // The framework casts the answer to the return type inside host code, where a mismatch is no longer contained.
    private fun fits(value: Any?, type: Class<*>): Boolean = when {
        type == Void.TYPE -> value == null
        value == null -> !type.isPrimitive
        else -> type.kotlin.javaObjectType.isInstance(value)
    }

    private companion object {
        val ROUTE_ADAPTERS = AdapterKind.entries.filter { it != AdapterKind.METHOD }.map { it.id }

        @Suppress("UNCHECKED_CAST")
        inline fun <reified R : Rule, K> index(applicable: Map<String, List<Entry<Rule>>>, route: (R) -> K): Map<K, List<Entry<R>>> =
            applicable.values.flatMap { entries -> entries.filter { it.rule is R } as List<Entry<R>> }.groupBy { route(it.rule) }
    }
}
