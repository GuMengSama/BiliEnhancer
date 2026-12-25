package io.github.bilienhancer.core

/** Neuron's one Logger, which hands each line to Bilibili's GLog file log. `drg1` in 9.21, `kii1` in 9.23. */
internal val NEURON_LOGGER_INFO = MethodRef("kii1", "i", listOf("java.lang.String", "java.lang.String"))

internal const val NEURON_POST_TAG = "neuron.RemoteConsumer"

/** How `RemotePoster` starts the line it logs before each upload: the buvid, then one line per event with its fields. */
internal const val NEURON_POST_PREFIX = "Post packages, buvid="

/** The tag of the line logged for each event as it is queued or filtered: its ID, status and whole field map as JSON. */
private const val NEURON_TRACK_TAG = "neuron.logTrack"

/** Whether a Neuron info line carries event fields: the per-upload dump, which also has the buvid, or one event's JSON. */
internal fun isNeuronEventDump(tag: Any?, message: Any?): Boolean =
    tag == NEURON_TRACK_TAG || tag == NEURON_POST_TAG && (message as? String)?.startsWith(NEURON_POST_PREFIX) == true

/**
 * Before each upload, `RemotePoster` logs `Post packages, buvid=<buvid>` and then every event in the batch: log ID,
 * sequence, event ID and its whole field map. Each event is also logged alone under [NEURON_TRACK_TAG] when it is queued
 * or filtered. The lines go through Neuron's Logger into GLog, Bilibili's app log, so the device ID and everything the
 * events carry land in a second store outside the Neuron queue.
 *
 * Only those lines are dropped, at the Logger, so nothing about the upload itself changes. `Post result, code: …` and
 * `Post package error.` still reach the log, as does every other Neuron tag and level.
 */
internal val neuronLogPrivacy = Feature(
    key = Features.NEURON_LOG_PRIVACY,
    title = "不在本地日志中记录埋点上报内容",
    category = Category.PRIVACY,
    topic = Topic.PRIVACY_LOG,
    rules = listOf(
        Rule.Method(NEURON_LOGGER_INFO) { call ->
            if (isNeuronEventDump(call.args[0], call.args[1])) Outcome.Return(null) else Outcome.Proceed
        },
    ),
)
