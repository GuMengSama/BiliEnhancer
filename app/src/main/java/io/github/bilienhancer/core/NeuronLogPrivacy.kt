package io.github.bilienhancer.core

/** Neuron's one Logger, which hands each line to Bilibili's GLog file log. `drg1` in 9.21, `kii1` in 9.23. */
internal val NEURON_LOGGER_INFO = MethodRef("kii1", "i", listOf("java.lang.String", "java.lang.String"))

internal const val NEURON_POST_TAG = "neuron.RemoteConsumer"

/** How `RemotePoster` starts the line it logs before each upload: the buvid, then one line per event with its fields. */
internal const val NEURON_POST_PREFIX = "Post packages, buvid="

/** Whether a Neuron info line is the per-upload dump of the buvid and every event's fields. */
internal fun isNeuronPostDump(tag: Any?, message: Any?): Boolean =
    tag == NEURON_POST_TAG && (message as? String)?.startsWith(NEURON_POST_PREFIX) == true

/**
 * Before each upload, `RemotePoster` logs `Post packages, buvid=<buvid>` and then every event in the batch: log ID,
 * sequence, event ID and its whole field map. The line goes through Neuron's Logger into GLog, Bilibili's app log, so
 * the device ID and everything the events carry land in a second store outside the Neuron queue.
 *
 * Only that line is dropped, at the Logger, so nothing about the upload itself changes. `Post result, code: …` and
 * `Post package error.` still reach the log, as does every other Neuron tag and level.
 */
internal val neuronLogPrivacy = Feature(
    key = Features.NEURON_LOG_PRIVACY,
    title = "不在本地日志中记录埋点上报内容",
    summary = "埋点上报前不再把 buvid 和每条事件的字段写入哔哩哔哩的本地日志。上报结果和错误日志照常记录。",
    category = Category.PRIVACY,
    rules = listOf(
        Rule.Method(NEURON_LOGGER_INFO) { call ->
            if (isNeuronPostDump(call.args[0], call.args[1])) Outcome.Return(null) else Outcome.Proceed
        },
    ),
)
