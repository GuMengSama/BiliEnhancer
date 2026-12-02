package io.github.bilipure.core

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Built once from the feature list. Three lookup tables keyed by RPC name, REST path and kotlinx serial name.
 * Adapters ask [isActive] first, then call one of the `apply` functions.
 */
class Router(features: List<Feature>, private val config: Config, private val log: Logger) {
    private class Entry<R : Rule>(val feature: Feature, val rule: R)

    private val moss: Map<String, List<Entry<Rule.Moss>>> = index(features) { it.rpc }
    private val rest: Map<String, List<Entry<Rule.Rest>>> = index(features) { it.path }
    private val kx: Map<String, List<Entry<Rule.Kx>>> = index(features) { it.serialName }

    private val featureList = features
    private val hits: Map<String, AtomicInteger> = features.associate { it.key to AtomicInteger() }
    private val failures = ConcurrentHashMap<String, String>()
    private val traced = ConcurrentHashMap.newKeySet<String>()

    @Volatile private var traceOn = false
    @Volatile private var mossActive = false
    @Volatile private var restActive = false
    @Volatile private var kxActive = false

    init {
        refresh()
        config.subscribe(::refresh)
    }

    /** Active = trace is on, or some enabled feature has a rule of that kind. */
    fun isActive(kind: AdapterKind): Boolean = when (kind) {
        AdapterKind.MOSS -> mossActive
        AdapterKind.REST -> restActive
        AdapterKind.KX -> kxActive
    }

    /** True when the reply of [rpc] is worth intercepting: trace is on, or an enabled feature has a rule for it. */
    fun mossWanted(rpc: String): Boolean =
        traceOn || moss[rpc]?.any { config.isEnabled(it.feature.key) } == true

    fun applyMoss(rpc: String, bytes: ByteArray): ByteArray =
        apply(moss[rpc], bytes) { rule, value -> rule.edit(value) }

    fun applyRest(path: String, body: Any): Any =
        apply(rest[path], body) { rule, value -> rule.edit(value) }

    fun applyKx(serialName: String, value: Any): Any =
        apply(kx[serialName], value) { rule, v -> rule.edit(v) }

    /** With trace on, logs [route] the first time it shows up since trace was turned on. */
    fun trace(kind: AdapterKind, route: String, mode: String, bytes: Int? = null, phase: String = "") {
        if (!traceOn) return
        if (!traced.add("${kind.id}|$mode|$phase|$route")) return
        hits[Features.TRACE]?.incrementAndGet()
        val size = if (bytes == null) "" else " bytes=$bytes"
        val where = if (phase.isEmpty()) "" else " $phase"
        log.info("route kind=${kind.id} mode=$mode$where route=$route$size")
    }

    fun featureStatuses(adapter: (AdapterKind) -> AdapterStatus): List<FeatureReport> =
        featureList.map { FeatureReport(it.key, statusOf(it, adapter)) }

    private fun statusOf(feature: Feature, adapter: (AdapterKind) -> AdapterStatus): HookStatus {
        if (!config.isEnabled(feature.key)) return HookStatus.Off
        failures[feature.key]?.let { return HookStatus.Failed(it) }
        for (kind in feature.rules.map { it.kind }.distinct()) {
            when (val status = adapter(kind)) {
                AdapterStatus.Installed -> Unit
                is AdapterStatus.Missing -> return HookStatus.Missing("${kind.id}: ${status.what}")
                is AdapterStatus.Failed -> return HookStatus.Failed("${kind.id}: ${status.error}")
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
    }

    private fun anyEnabled(table: Map<String, List<Entry<*>>>): Boolean =
        table.values.any { entries -> entries.any { config.isEnabled(it.feature.key) } }

    private inline fun <R : Rule, T : Any> apply(entries: List<Entry<R>>?, value: T, edit: (R, T) -> T): T {
        if (entries == null) return value
        var current = value
        for (entry in entries) {
            val key = entry.feature.key
            if (!config.isEnabled(key) || failures.containsKey(key)) continue
            try {
                current = edit(entry.rule, current)
                hits.getValue(key).incrementAndGet()
            } catch (t: Throwable) {
                fail(entry.feature, t)
            }
        }
        return current
    }

    private fun fail(feature: Feature, error: Throwable) {
        val what = "${error.javaClass.simpleName}: ${error.message}"
        if (failures.putIfAbsent(feature.key, what) == null) {
            log.error("feature ${feature.key} failed, original value passed on: $what", error)
        }
    }

    private companion object {
        inline fun <reified R : Rule> index(features: List<Feature>, route: (R) -> String): Map<String, List<Entry<R>>> =
            features
                .flatMap { feature -> feature.rules.filterIsInstance<R>().map { Entry(feature, it) } }
                .groupBy { route(it.rule) }
    }
}
