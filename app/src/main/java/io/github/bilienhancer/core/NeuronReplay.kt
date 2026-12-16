package io.github.bilienhancer.core

internal val NEURONS_REPORT = MethodRef(
    "com.bilibili.lib.neuron.api.Neurons", "report", listOf("boolean", "int", "java.lang.String", "java.util.Map"),
)

private const val EVENT_MODEL = "com.bilibili.lib.neuron.core.model.EventModel"

/**
 * The legacy Neurons event, rebuilt from its queue row on every replay: (logId, event, …, fields, extra, biz). Rows saved
 * before a feature was on are sent through it without passing the public reporting APIs.
 */
internal val NEURON_EVENT_CTOR = MethodRef(
    EVENT_MODEL, "<init>",
    listOf("java.lang.String", "java.lang.String", "int", "int", "java.util.Map", "java.util.Map", "com.bilibili.lib.neuron.core.model.BizModel"),
)

/** The second queue reads InfoRawProto records in the push process and builds NeuronEvent subclasses. */
internal val STORED_EVENT_CTOR = MethodRef(
    "com.bilibili.lib.neuron.internal.model.NeuronEvent", "<init>",
    listOf("int", "java.lang.String", "java.lang.String", "java.util.Map", "long", "int",
        "com.bilibili.lib.neuron.model.material.PublicHeader", "java.util.Map", "int"),
)

internal fun replayRule(
    target: MethodRef,
    strip: (String, Any?) -> Map<*, *>?,
): Rule.Method {
    val legacy = target == NEURON_EVENT_CTOR
    val eventIndex = if (legacy) 1 else 2
    val fieldsIndex = if (legacy) 4 else 3
    val extraIndex = if (legacy) 5 else 7
    return Rule.Method(target, optional = true) { call ->
        val args = call.args
        val event = args[eventIndex] as? String ?: return@Method Outcome.Proceed
        val fields = strip(event, args[fieldsIndex])
        val extra = strip(event, args[extraIndex])
        if (fields == null && extra == null) return@Method Outcome.Proceed
        Outcome.Rewrite(args.toMutableList().apply {
            if (fields != null) this[fieldsIndex] = fields
            if (extra != null) this[extraIndex] = extra
        })
    }
}
