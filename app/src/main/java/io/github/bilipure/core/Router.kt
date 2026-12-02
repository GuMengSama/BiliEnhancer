package io.github.bilipure.core

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONException
import org.json.JSONObject

/**
 * Built once from the feature list. Four lookup tables keyed by RPC name, REST path, kotlinx serial name and
 * host method. Adapters ask [isActive] first, then call one of the `apply` functions. Method hooks call [decide].
 */
class Router(features: List<Feature>, private val config: Config, private val log: Logger) {
    private class Entry<R : Rule>(val feature: Feature, val rule: R)

    private val moss: Map<String, List<Entry<Rule.Moss>>> = index(features) { it.rpc }
    private val rest: Map<String, List<Entry<Rule.Rest>>> = index(features) { it.path }
    private val kx: Map<String, List<Entry<Rule.Kx>>> = index(features) { it.serialName }
    private val method: Map<MethodRef, List<Entry<Rule.Method>>> = index(features) { it.target }

    /** Every host method some feature wants to hook, enabled or not. Installers hook them all so toggles stay live. */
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

    /** Active = trace is on, or some enabled feature has a rule of that kind. */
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

    /** True when some feature has a rule for [serialName], enabled or not. Adapters cache which fields of an envelope can matter. */
    fun kxRouted(serialName: String): Boolean = kx.containsKey(serialName)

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
                fail(entry.feature, t)
                broken = true
            }
        }
        if (broken) return text
        entries.forEach(::hit)
        return root.toString()
    }

    /**
     * Asks the enabled features whether the call to [ref] runs or is answered. The first [Outcome.Return] wins.
     * A rule that throws fails its feature and the call proceeds. Only a rule that answers counts as a hit.
     */
    fun decide(ref: MethodRef, call: Call): Outcome {
        val entries = method[ref] ?: return Outcome.Proceed
        for (entry in entries) {
            if (!usable(entry)) continue
            try {
                val outcome = entry.rule.decide(call)
                if (outcome is Outcome.Return) {
                    hit(entry)
                    return outcome
                }
            } catch (t: Throwable) {
                fail(entry.feature, t)
            }
        }
        return Outcome.Proceed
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

    /** [install] says how well a rule's hook point got installed: its adapter for data rules, its own target for method rules. */
    fun featureStatuses(install: (Rule) -> AdapterStatus): List<FeatureReport> =
        featureList.map { FeatureReport(it.key, statusOf(it, install)) }

    private fun statusOf(feature: Feature, install: (Rule) -> AdapterStatus): HookStatus {
        if (!config.isEnabled(feature.key)) return HookStatus.Off
        failures[feature.key]?.let { return HookStatus.Failed(it) }
        for (rule in feature.rules) {
            when (val status = install(rule)) {
                AdapterStatus.Installed -> Unit
                is AdapterStatus.Missing -> return HookStatus.Missing("${rule.kind.id}: ${status.what}")
                is AdapterStatus.Failed -> return HookStatus.Failed("${rule.kind.id}: ${status.error}")
            }
        }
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
                fail(entry.feature, t)
            }
        }
        return current
    }

    private fun usable(entry: Entry<*>): Boolean {
        val key = entry.feature.key
        return config.isEnabled(key) && !failures.containsKey(key)
    }

    /** Scripts grep the line, so a feature logs its first hit and no more. */
    private fun hit(entry: Entry<*>) {
        val key = entry.feature.key
        if (hits.getValue(key).incrementAndGet() == 1) log.info("hit feature=$key route=${entry.rule.route}")
    }

    private fun fail(feature: Feature, error: Throwable) {
        val what = "${error.javaClass.simpleName}: ${error.message}"
        if (failures.putIfAbsent(feature.key, what) == null) {
            log.error("feature ${feature.key} failed, original value passed on: $what", error)
        }
    }

    private companion object {
        inline fun <reified R : Rule, K> index(features: List<Feature>, route: (R) -> K): Map<K, List<Entry<R>>> =
            features
                .flatMap { feature -> feature.rules.filterIsInstance<R>().map { Entry(feature, it) } }
                .groupBy { route(it.rule) }
    }
}
