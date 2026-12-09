package io.github.bilienhancer.core

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONException
import org.json.JSONObject

/** [host] is the running Bilibili's versionCode, null when unknown, and then every rule applies. */
class Router(features: List<Feature>, private val config: Config, private val log: Logger, host: Long? = null) {
    private class Entry<R : Rule>(val feature: Feature, val rule: R)

    private val applicable: Map<String, List<Rule>> =
        features.associate { feature -> feature.key to feature.rules.filter { host == null || host in it.versions } }

    private val moss: Map<String, List<Entry<Rule.Moss>>> = index(features, applicable) { it.rpc }
    private val rest: Map<String, List<Entry<Rule.Rest>>> = index(features, applicable) { it.path }
    private val kx: Map<String, List<Entry<Rule.Kx>>> = index(features, applicable) { it.serialName }
    private val method: Map<MethodRef, List<Entry<Rule.Method>>> = index(features, applicable) { it.target }

    val tracing: Boolean get() = traceOn

    /** Every host method some feature that applies to this Bilibili wants to hook, enabled or not. */
    val methodTargets: Set<MethodRef> get() = method.keys

    private val featureList = features
    private val hits: Map<String, AtomicInteger> = features.associate { it.key to AtomicInteger() }
    private val failures = ConcurrentHashMap<String, String>()
    private val traced = ConcurrentHashMap.newKeySet<String>()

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

    /** True when the reply of [rpc] is worth intercepting: trace is on, or an enabled feature has a rule for it. */
    fun mossWanted(rpc: String): Boolean =
        traceOn || moss[rpc]?.any { config.isEnabled(it.feature.key) } == true

    fun applyMoss(rpc: String, bytes: ByteArray): ByteArray =
        apply(moss[rpc], bytes) { rule, value -> rule.edit(value) }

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
        for (entry in entries) {
            try {
                entry.rule.edit(target)
            } catch (t: Throwable) {
                fail(entry.feature.key, t)
                broken = true
            }
        }
        if (broken) return text
        entries.forEach(::hit)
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
     * Besides the rules that watched or rewrote, only the rule that wins counts as a hit.
     */
    fun decide(ref: MethodRef, call: Call): Outcome {
        val entries = method[ref] ?: return Outcome.Proceed
        var current = call
        var rewritten = false
        for (entry in entries) {
            if (!usable(entry)) continue
            try {
                when (val outcome = entry.rule.decide(current)) {
                    Outcome.Proceed -> continue
                    Outcome.Watched -> {
                        hit(entry)
                        continue
                    }
                    is Outcome.Return -> {
                        check(!ref.isConstructor) { "answered a constructor, which would leave the object unbuilt" }
                        check(fits(outcome.value, current.returnType)) { "answered ${outcome.value?.javaClass?.name} for ${current.returnType.name}" }
                        hit(entry)
                        return outcome
                    }
                    is Outcome.Rewrite -> {
                        checkRewrite(outcome.args, current.params)
                        hit(entry)
                        current = Call(outcome.args, current.returnType, current.params, current.loader, current.owner, current.receiver)
                        rewritten = true
                    }
                    is Outcome.After -> {
                        check(!rewritten) { "cannot mix Outcome.After after Outcome.Rewrite" }
                        hit(entry)
                        val key = entry.feature.key
                        return Outcome.After {
                            try {
                                outcome.action()
                            } catch (t: Throwable) {
                                fail(key, t)
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                fail(entry.feature.key, t)
            }
        }
        return if (rewritten) Outcome.Rewrite(current.args) else Outcome.Proceed
    }

    /** With trace on, logs [route] the first time it shows up since trace was turned on. */
    fun trace(kind: AdapterKind, route: String, mode: String, bytes: Int? = null, phase: String = "") {
        if (!traceOn) return
        if (!traced.add("${kind.id}|$mode|$phase|$route")) return
        hits[Features.TRACE]?.incrementAndGet()
        val size = if (bytes == null) "" else " bytes=$bytes"
        val where = if (phase.isEmpty()) "" else " $phase"
        log.info("route kind=${kind.id} mode=$mode$where route=$route$size")
    }

    fun featureStatuses(points: Map<String, PointStatus>): List<FeatureReport> =
        featureList.map { FeatureReport(it.key, statusOf(it, points)) }

    private fun statusOf(feature: Feature, points: Map<String, PointStatus>): HookStatus {
        if (!config.isEnabled(feature.key)) return HookStatus.Off
        failures[feature.key]?.let { return HookStatus.Failed(it) }
        val rules = applicable.getValue(feature.key)
        if (rules.isEmpty() && feature.rules.isNotEmpty()) return HookStatus.NotApplicable
        val all = rules.map { it.point }.distinct()
        val missing = all.filter { points[it]?.isInstalled != true }
        val required = rules.filterNot { it.optional }.mapTo(HashSet()) { it.point }
        val unhooked = if (missing.size == all.size) missing else missing.filter { it in required }
        if (unhooked.isNotEmpty()) return HookStatus.Unhooked(unhooked)
        return HookStatus.Active(hits.getValue(feature.key).get())
    }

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

    private inline fun <R : Rule, T : Any> apply(entries: List<Entry<R>>?, value: T, edit: (R, T) -> T): T {
        if (entries == null) return value
        var current = value
        for (entry in entries) {
            if (!usable(entry)) continue
            try {
                current = edit(entry.rule, current)
                hit(entry)
            } catch (t: Throwable) {
                fail(entry.feature.key, t)
            }
        }
        return current
    }

    /** True while the feature is switched on and none of its rules or host-side work has failed. */
    fun live(key: String): Boolean = config.isEnabled(key) && !failures.containsKey(key)

    /** For host-side work outside a hook call, such as a tick or a draw: fails [key] once, logs it, and turns it off in place. */
    fun fail(key: String, error: Throwable) {
        val what = "${error.javaClass.simpleName}: ${error.message}"
        if (failures.putIfAbsent(key, what) == null) {
            log.error("feature $key failed, original value passed on: $what", error)
        }
    }

    private fun usable(entry: Entry<*>): Boolean = live(entry.feature.key)

    private fun hit(entry: Entry<*>) {
        val key = entry.feature.key
        if (hits.getValue(key).incrementAndGet() == 1) log.info("hit feature=$key route=${entry.rule.route}")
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
        inline fun <reified R : Rule, K> index(
            features: List<Feature>,
            applicable: Map<String, List<Rule>>,
            route: (R) -> K,
        ): Map<K, List<Entry<R>>> =
            features
                .flatMap { feature -> applicable.getValue(feature.key).filterIsInstance<R>().map { Entry(feature, it) } }
                .groupBy { route(it.rule) }
    }
}
