package io.github.bilienhancer.core

private const val EVENT_MODEL = "com.bilibili.lib.neuron.core.model.EventModel"
private const val MAP = "java.util.Map"

/**
 * The legacy Neurons event, rebuilt from its queue row on every replay: (logId, event, …, fields, extra, biz). Rows saved
 * before a feature was on are sent through it without passing the public reporting APIs.
 */
internal val NEURON_EVENT_CTOR = MethodRef(
    EVENT_MODEL, "<init>",
    listOf("java.lang.String", "java.lang.String", "int", "int", MAP, MAP, "com.bilibili.lib.neuron.core.model.BizModel"),
)

/** The second queue reads InfoRawProto records in the push process and builds NeuronEvent subclasses. */
internal val STORED_EVENT_CTOR = MethodRef(
    "com.bilibili.lib.neuron.internal.model.NeuronEvent", "<init>",
    listOf("int", "java.lang.String", "java.lang.String", MAP, "long", "int",
        "com.bilibili.lib.neuron.model.material.PublicHeader", MAP, "int"),
)

/** The event of the KMP engine, which the main process queues all of its statistics in, rebuilt from its row. */
internal val KMP_STORED_EVENT_CTOR = MethodRef(
    "apt1", "<init>", listOf("int", "java.lang.String", "java.lang.String", MAP, "long", "int", "hv72", "int", MAP),
)

/** The same event when it is new: (category, page type, logId, event, fields). Clicks, page views and the player end here too. */
internal val KMP_EVENT_CTOR = MethodRef("apt1", "<init>", listOf("int", "int", "java.lang.String", "java.lang.String", MAP))

/** Where an event's constructor has its name and its maps. */
private class EventArgs(val event: Int, vararg val maps: Int)

private val EVENT_ARGS = mapOf(
    NEURON_EVENT_CTOR to EventArgs(1, 4, 5),
    STORED_EVENT_CTOR to EventArgs(2, 3, 7),
    KMP_STORED_EVENT_CTOR to EventArgs(2, 3, 8),
    KMP_EVENT_CTOR to EventArgs(3, 4),
)

internal fun replayRule(
    target: MethodRef,
    strip: (String, Any?) -> Map<*, *>?,
): Rule.Method {
    val at = EVENT_ARGS.getValue(target)
    return Rule.Method(target, optional = true) { call ->
        val event = call.args[at.event] as? String ?: return@Method Outcome.Proceed
        var args: MutableList<Any?>? = null
        for (i in at.maps) {
            val kept = strip(event, call.args[i]) ?: continue
            args = (args ?: call.args.toMutableList()).also { it[i] = kept }
        }
        args?.let { Outcome.Rewrite(it) } ?: Outcome.Proceed
    }
}
