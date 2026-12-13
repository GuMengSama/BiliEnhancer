package io.github.bilienhancer.core

internal object QualityRanges {
    private const val THESEUS = "com.bilibili.ship.theseus.united"
    private const val UNITED = "com.bilibili.ship.theseus2.united"
    private const val FLOW = "kotlinx.coroutines.flow.MutableStateFlow"
    val strategy = MethodRef("$UNITED.page.videoquality.QualityStrategyService", "a")
    val initial = MethodRef(strategy.className, "n", listOf("iz13"))
    val legacy = MethodRef("qj72", "c", listOf(
        "boolean", FLOW, FLOW, "kotlin.jvm.internal.Ref\$BooleanRef", "kotlin.jvm.internal.Ref\$ObjectRef",
        "$THESEUS.player.mediaplay.b", "$THESEUS.page.playingarea.a", "$THESEUS.page.screenstate.b",
        "float", "boolean", "boolean",
    ))

    val rules = listOf(
        Rule.Method(strategy, optional = true) { call ->
            val service = call.receiver
            if (service == null || call.returnType.name != "kotlin.ranges.ClosedRange") Outcome.Proceed
            else Outcome.Transform { original ->
                if (original == null) null else runCatching {
                    selected(service)?.let { fixedRange(original, it) }
                }.getOrNull() ?: original
            }
        },
        Rule.Method(initial, optional = true) { call ->
            val service = call.receiver
            if (service == null || call.returnType != Int::class.javaPrimitiveType) Outcome.Proceed
            else Outcome.Transform { original ->
                runCatching { selected(service) }.getOrNull() ?: original
            }
        },
        Rule.Method(legacy, optional = true) { call ->
            val args = call.args
            if (args.size != 11 || args[0] == true && args[9] == true) return@Method Outcome.Proceed
            val state = args[3] ?: return@Method Outcome.Proceed
            val fullscreen = state.javaClass.getField("element").getBoolean(state)
            val qn = VideoQuality.target(fullscreen)
            if (qn == 0) return@Method Outcome.Proceed
            Outcome.After {
                val flows = if (fullscreen || args[1] === args[2]) listOfNotNull(args[2]) else listOfNotNull(args[1], args[2])
                val _ = runCatching { fixFlows(flows, qn) }
            }
        },
    )

    private fun Any.read(method: String): Any? = javaClass.getMethod(method).apply { isAccessible = true }.invoke(this)

    private fun selected(service: Any): Int? {
        if (!VideoQuality.highest.value && !VideoQuality.avoidHdr.value &&
            VideoQuality.half.value == 0 && VideoQuality.full.value == 0) return null
        val fields = service.javaClass.declaredFields
        val screen = fields.singleOrNull { it.type.name.startsWith("$UNITED.page.screenstate.") }
            ?.apply { isAccessible = true }?.get(service)?.read("f") ?: return null
        val mode = screen.javaClass.declaredFields.singleOrNull { it.type.name.endsWith(".screenstate.PlayerMode") }
            ?.apply { isAccessible = true }?.get(screen) as? Enum<*> ?: return null
        val fullscreen = when (mode.name) {
            "Fullscreen" -> true
            "HalfScreen" -> false
            else -> return null
        }
        val target = VideoQuality.target(fullscreen)
        if (target == 0 && !VideoQuality.highest.value && !VideoQuality.avoidHdr.value) return null
        val vod = fields.singleOrNull { it.type.name.endsWith(".KPlayViewUniteReply") }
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
            if (info.read("getErrCode")?.read("getValue") != 0) return@mapNotNull null
            info.read("getQuality") as? Int
        }
        val current = vod.read("getQuality") as? Int ?: 0
        return VideoQuality.select(available, target, current)
    }

    private fun Any.hasUrl() = !(read("getBaseUrl") as? String).isNullOrBlank() ||
        (read("getBackupUrl") as? List<*>)?.any { it is String && it.isNotBlank() } == true

    internal fun fixedRange(original: Any, qn: Int): Any? {
        val start = original.read("getStart") ?: return null
        val end = original.read("getEndInclusive") ?: return null
        if (start.javaClass != end.javaClass) return null
        val quality = start.javaClass.getDeclaredConstructor(Int::class.javaPrimitiveType).apply { isAccessible = true }.newInstance(qn)
        val constructor = original.javaClass.declaredConstructors.singleOrNull { ctor ->
            ctor.parameterCount == 2 && ctor.parameterTypes.all { it.isInstance(quality) }
        } ?: return null
        constructor.isAccessible = true
        return constructor.newInstance(quality, quality)
    }

    internal fun fixFlows(flows: List<Any>, qn: Int) {
        val changes = flows.map { flow ->
            val old = flow.read("getValue") ?: return
            val range = fixedRange(old, qn) ?: return
            val setter = flow.javaClass.getMethod("setValue", Any::class.java).apply { isAccessible = true }
            Triple(flow, setter, old to range)
        }
        try {
            for ((flow, setter, values) in changes) {
                if (values.first != values.second) setter.invoke(flow, values.second)
            }
        } catch (failure: Throwable) {
            for ((flow, setter, values) in changes) {
                val _ = runCatching { setter.invoke(flow, values.first) }
            }
            throw failure
        }
    }
}
