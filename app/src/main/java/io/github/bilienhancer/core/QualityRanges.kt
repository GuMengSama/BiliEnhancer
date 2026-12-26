package io.github.bilienhancer.core

import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

internal object QualityRanges {
    private const val THESEUS = "com.bilibili.ship.theseus.united"
    private const val UNITED = "com.bilibili.ship.theseus2.united"
    private const val FLOW = "kotlinx.coroutines.flow.MutableStateFlow"
    private const val STATE = "androidx.compose.runtime.MutableState"

    /** 4K. Everything above it is HDR or 8K. */
    private const val BEST_WITHOUT_HDR = 120
    val strategy = MethodRef("$UNITED.page.videoquality.QualityStrategyService", "a")
    val initial = MethodRef(strategy.className, "n", listOf("iz13"))
    // f(boolean) and h(boolean) share the (boolean)->void shape on QualityStrategyService; logical names force DexKit fingerprint lookup.
    val switching = MethodRef(strategy.className, "setSwitching", listOf("boolean"))
    val trialing = MethodRef(strategy.className, "setTrialing", listOf("boolean"))
    /** The quality the new page's menu marks: the best one up to the person's saved choice, which need not be playing. */
    val marked = MethodRef("h392", "a", listOf("kntr.common.dionysus.vod.common.d"))
    val legacy = MethodRef("qj72", "c", listOf(
        "boolean", FLOW, FLOW, "kotlin.jvm.internal.Ref\$BooleanRef", "kotlin.jvm.internal.Ref\$ObjectRef",
        "$THESEUS.player.mediaplay.b", "$THESEUS.page.playingarea.a", "$THESEUS.page.screenstate.b",
        "float", "boolean", "boolean",
    ))

    /** Services whose user picked a quality by hand, with the screen mode they picked it in. */
    private val manual = Collections.synchronizedMap(WeakHashMap<Any, Boolean>())

    /** Services currently in Bilibili's own VIP quality trial (set via QualityStrategyService's trial setter). */
    private val trialingServices = Collections.synchronizedMap(WeakHashMap<Any, Boolean>())

    /** Services that play what we chose, whatever the saved quality is. */
    private val steered = Collections.newSetFromMap(WeakHashMap<Any, Boolean>()).let(Collections::synchronizedSet)

    /** Legacy flows pinned by us: flow -> (unpinned host range, pinned range we wrote). */
    private val pinnedFlows = Collections.synchronizedMap(WeakHashMap<Any, Pair<Any, Any>>())

    val rules = listOf(
        Rule.Method(strategy, optional = true) { call ->
            val service = call.receiver
            if (!VideoQuality.steering || service == null || call.returnType.name != "kotlin.ranges.ClosedRange") Outcome.Proceed
            else Outcome.Transform { original ->
                runCatching { range(service, original, call.returnType) }.getOrElse { original }.also {
                    if (it === original) steered.remove(service) else steered.add(service)
                }
            }
        },
        Rule.Method(initial, optional = true) { call ->
            val service = call.receiver
            if (!VideoQuality.steering || service == null || call.returnType != Int::class.javaPrimitiveType) Outcome.Proceed
            else Outcome.Transform { original ->
                runCatching { fullscreen(service)?.let { selected(service, it) } }.getOrNull() ?: original
            }
        },
        Rule.Method(switching, optional = true) { call ->
            val service = call.receiver
            val fullscreen = if (service == null || call.args.singleOrNull() != true) null else runCatching { fullscreen(service) }.getOrNull()
            if (fullscreen == null) Outcome.Proceed
            else {
                manual[service] = fullscreen
                steered.remove(service)
                Outcome.Watched
            }
        },
        Rule.Method(trialing, optional = true) { call ->
            val service = call.receiver
            val active = call.args.singleOrNull() as? Boolean
            if (service == null || active == null) Outcome.Proceed
            else {
                if (active) trialingServices[service] = true else trialingServices.remove(service)
                Outcome.Watched
            }
        },
        Rule.Method(marked, optional = true) { call ->
            val player = call.args.singleOrNull()
            if (!VideoQuality.steering || player == null) Outcome.Proceed
            else Outcome.Transform { original ->
                runCatching { if (isSteered(player)) playing(player, call.returnType) else null }.getOrNull() ?: original
            }
        },
        Rule.Method(legacy, optional = true) { call ->
            val args = call.args
            if (args.size != 11 || args[0] == true && args[9] == true) return@Method Outcome.Proceed
            if (!VideoQuality.steering && pinnedFlows.isEmpty()) return@Method Outcome.Proceed
            val fullscreen = legacyFullscreen(args) ?: return@Method Outcome.Proceed
            val flows = if (args[1] === args[2]) listOfNotNull(args[2]) else listOfNotNull(args[1], args[2])
            val qn = legacyTarget(fullscreen)
            val clampHdr = qn == 0 && VideoQuality.avoidHdr.value
            if (qn == 0) {
                unpinFlows(flows)
                if (!clampHdr) return@Method Outcome.Proceed
            }
            Outcome.After {
                val _ = runCatching {
                    if (qn > 0) pinFlows(flows, qn) else edit(flows) { it.cappedAt(BEST_WITHOUT_HDR) }
                }
            }
        },
    )

    private fun legacyFullscreen(args: List<Any?>): Boolean? {
        val repo = args[7] ?: return null
        val getter = repo.javaClass.methods.singleOrNull { method ->
            !Modifier.isStatic(method.modifiers) && !method.isSynthetic && method.parameterCount == 0 && method.returnType.isLegacyScreenState()
        } ?: return null
        val screen = runCatching { getter.apply { isAccessible = true }.invoke(repo) }.getOrNull() ?: return null
        return parseLegacyFullscreen(screen)
    }

    private fun Class<*>.isLegacyScreenState(): Boolean =
        !isPrimitive && !isInterface && !isArray &&
            !name.startsWith("java.") && !name.startsWith("kotlin.") && !name.startsWith("kotlinx.") &&
            declaredFields.any { !Modifier.isStatic(it.modifiers) && it.type == Boolean::class.javaPrimitiveType }

    private fun parseLegacyFullscreen(screen: Any): Boolean? {
        val text = runCatching { screen.toString() }.getOrNull()
        if (text != null) {
            if ("isFullscreen=true" in text) return true
            if ("isFullscreen=false" in text) return false
        }
        val booleans = screen.javaClass.declaredFields.filter {
            !Modifier.isStatic(it.modifiers) && it.type == Boolean::class.javaPrimitiveType
        }
        val field = booleans.singleOrNull { it.name == "isFullscreen" }
            ?: booleans.singleOrNull()
            ?: booleans.singleOrNull { it.name == "b" }
            ?: return null
        return runCatching { field.apply { isAccessible = true }.getBoolean(screen) }.getOrNull()
    }

    // Legacy ranges are contiguous [min..max], so avoidHdr caps at 4K SDR rather than spanning HDR 125/126/129.
    private fun legacyTarget(fullscreen: Boolean): Int {
        val target = VideoQuality.target(fullscreen)
        if (target > 0) return target
        if (!VideoQuality.highest.value) return 0
        return if (VideoQuality.avoidHdr.value) BEST_WITHOUT_HDR else 129
    }

    private fun Any.read(method: String): Any? = javaClass.getMethod(method).apply { isAccessible = true }.invoke(this)

    /**
     * The service answers null after a hand pick, during Bilibili's own trial, and also once it has seen full screen while
     * the saved quality is explicit, which it never undoes. Only the first two are honored, and a hand pick lasts until the
     * screen mode changes.
     */
    private fun range(service: Any, original: Any?, type: Class<*>): Any? {
        if (!VideoQuality.steering) return original
        val fullscreen = fullscreen(service) ?: return original
        val manuallyPicked = synchronized(manual) {
            manual.remove(service, !fullscreen)
            service in manual
        }
        if (manuallyPicked) return original
        if (original == null && !VideoQuality.trial.value && trialingServices[service] == true) {
            return null
        }
        val qn = selected(service, fullscreen)
            ?: return if (VideoQuality.avoidHdr.value && original != null) QualitySpan(original).cappedAt(BEST_WITHOUT_HDR) else original
        return if (original != null) QualitySpan(original).at(qn) else templateRange(service, type, qn)
    }

    private fun isSteered(player: Any): Boolean = synchronized(steered) {
        steered.any { service ->
            service.javaClass.declaredFields.any {
                !Modifier.isStatic(it.modifiers) && it.type == player.javaClass && it.apply { isAccessible = true }.get(service) === player
            }
        }
    }

    /** The quality [player] plays, the only one it answers as [type]. */
    private fun playing(player: Any, type: Class<*>): Any? =
        player.javaClass.declaredMethods.single { it.parameterCount == 0 && it.returnType == type }.apply { isAccessible = true }.invoke(player)

    private fun fullscreen(service: Any): Boolean? {
        val repo = service.javaClass.declaredFields.singleOrNull {
            !Modifier.isStatic(it.modifiers) && it.type.name.startsWith("$UNITED.page.screenstate.")
        }?.apply { isAccessible = true }?.get(service) ?: return null
        val getter = repo.javaClass.methods.singleOrNull { method ->
            !Modifier.isStatic(method.modifiers) && !method.isSynthetic && method.parameterCount == 0 &&
                method.returnType.declaredFields.any { !Modifier.isStatic(it.modifiers) && it.type.name.endsWith(".screenstate.PlayerMode") }
        } ?: return null
        val screen = getter.apply { isAccessible = true }.invoke(repo) ?: return null
        val mode = screen.javaClass.declaredFields.singleOrNull {
            !Modifier.isStatic(it.modifiers) && it.type.name.endsWith(".screenstate.PlayerMode")
        }?.apply { isAccessible = true }?.get(screen) as? Enum<*> ?: return null
        return when (mode.name) {
            "Fullscreen" -> true
            "HalfScreen" -> false
            else -> null
        }
    }

    private fun templateRange(service: Any, type: Class<*>, qn: Int): Any? = service.javaClass.declaredFields.firstNotNullOfOrNull { field ->
        if (Modifier.isStatic(field.modifiers) || field.type.name != STATE) null
        else runCatching {
            field.apply { isAccessible = true }.get(service)?.read("getValue")?.takeIf(type::isInstance)?.let { QualitySpan(it).at(qn) }
        }.getOrNull()
    }

    private fun selected(service: Any, fullscreen: Boolean): Int? {
        val target = VideoQuality.target(fullscreen)
        if (target == 0 && !VideoQuality.highest.value && !VideoQuality.avoidHdr.value) return null
        val vod = service.javaClass.declaredFields.singleOrNull { it.type.name.endsWith(".KPlayViewUniteReply") }
            ?.apply { isAccessible = true }?.get(service)?.read("getVodInfo")
        if (vod == null) return target.takeIf { it > 0 }
        val streams = vod.read("getStreamList") as? List<*> ?: return null
        val available = streams.mapNotNull { stream ->
            val content = stream?.read("getContent")?.read("getValue") ?: return@mapNotNull null
            val playable = when (content.javaClass.simpleName) {
                "KDashVideo" -> content.hasUrl()
                "KMultiDashVideo" -> (content.read("getDashVideos") as? List<*>)?.any { it?.hasUrl() == true } == true
                else -> false
            }
            if (!playable) return@mapNotNull null
            val info = stream.read("getStreamInfo") ?: return@mapNotNull null
            if (((info.read("getErrCode")?.read("getValue") as? Number)?.toInt() ?: 0) != 0) return@mapNotNull null
            info.read("getQuality") as? Int
        }
        val current = vod.read("getQuality") as? Int ?: 0
        return VideoQuality.select(available, target, current)
    }

    private fun Any.hasUrl() = !(read("getBaseUrl") as? String).isNullOrBlank() ||
        (read("getBackupUrl") as? List<*>)?.any { it is String && it.isNotBlank() } == true

    /** A range of the host's from one quality to another. The host has a class of its own around the number of a quality. */
    private class QualitySpan(private val range: Any) {
        private val ends = listOf("getStart", "getEndInclusive").map { checkNotNull(range.read(it)) }
        private val quality = ends.map { it.javaClass }.distinct().single()

        /** The host's range of [qn] alone. */
        fun at(qn: Int): Any = between(qn, qn)

        /** This range without what is over [top]. The largest number is the host's word for no limit, and stays. */
        fun cappedAt(top: Int): Any {
            val number = quality.declaredFields.single { !Modifier.isStatic(it.modifiers) && it.type == Int::class.javaPrimitiveType }
            number.isAccessible = true
            val (from, to) = ends.map(number::getInt)
            return if (to <= top || to == Int.MAX_VALUE) range else between(minOf(from, top), top)
        }

        private fun between(from: Int, to: Int): Any {
            val wrap = quality.getDeclaredConstructor(Int::class.javaPrimitiveType)
            val span = range.javaClass.declaredConstructors.single { made -> made.parameterCount == 2 && made.parameterTypes.all { it.isAssignableFrom(quality) } }
            wrap.isAccessible = true
            span.isAccessible = true
            return span.newInstance(wrap.newInstance(from), wrap.newInstance(to))
        }
    }

    private fun unpinFlows(flows: List<Any>) {
        for (flow in flows) {
            val (host, ours) = pinnedFlows.remove(flow) ?: continue
            val _ = runCatching { if (host != ours && flow.read("getValue") == ours) flow.put(host) }
        }
    }

    /** Has [flows] play [qn] and nothing else, and remembers what the host had in them. */
    private fun pinFlows(flows: List<Any>, qn: Int) {
        for (change in edit(flows) { it.at(qn) }) {
            pinnedFlows.compute(change.flow) { _, pinned -> (if (pinned?.second == change.old) pinned.first else change.old) to change.new }
        }
    }

    private class Change(val flow: Any, val old: Any, val new: Any)

    /** Replaces the range in each of [flows], or in none of them when one refuses. Passes over a flow that holds no range we understand. */
    private fun edit(flows: List<Any>, edit: (QualitySpan) -> Any): List<Change> {
        val changes = flows.mapNotNull { flow ->
            runCatching {
                val old = checkNotNull(flow.read("getValue"))
                Change(flow, old, edit(QualitySpan(old)))
            }.getOrNull()
        }
        if (changes.all { change -> runCatching { if (change.new != change.old) change.flow.put(change.new) }.isSuccess }) return changes
        for (change in changes) {
            val _ = runCatching { change.flow.put(change.old) }
        }
        return emptyList()
    }

    private fun Any.put(value: Any) {
        val _ = javaClass.getMethod("setValue", Any::class.java).apply { isAccessible = true }.invoke(this, value)
    }
}
