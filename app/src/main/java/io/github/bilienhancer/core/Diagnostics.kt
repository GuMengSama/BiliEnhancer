package io.github.bilienhancer.core

data class PointReport(val id: String, val status: PointStatus, val calls: Long)

data class FeatureReport(val key: String, val status: HookStatus)

/** What does not work in another [process] of the host than the one that reports: the broken features, and the points they miss. */
data class ProcessFaults(val process: String, val points: List<PointReport>, val features: List<FeatureReport>)

/**
 * [started] is when the host process started, in epoch milliseconds, and [startedWith] the [restartStamps] it started with.
 * Each is null when the report does not say.
 */
data class Diagnostics(
    val process: String,
    val host: String?,
    val apk: String?,
    val config: String,
    val answers: String?,
    val points: List<PointReport>,
    val features: List<FeatureReport>,
    val started: Long? = null,
    val startedWith: Map<String, String>? = null,
    val elsewhere: List<ProcessFaults> = emptyList(),
)

/**
 * One line per fact, tab separated, `%`, tab, CR and LF percent-escaped. The points and features after a `process` line are
 * the [ProcessFaults] of that process. [decode] treats its input as untrusted.
 */
object DiagnosticsCodec {
    const val HEADER = "bilienhancer-diag/3"
    const val MAX_LINES = 512
    const val MAX_LINE_LENGTH = 4096
    const val MAX_FIELD_LENGTH = 1024

    fun encode(diagnostics: Diagnostics): List<String> = buildList {
        add(HEADER)
        add(Fields.line("info", "process", diagnostics.process))
        add(Fields.line("info", "host", diagnostics.host.orEmpty()))
        add(Fields.line("info", "apk", diagnostics.apk.orEmpty()))
        add(Fields.line("info", "config", diagnostics.config))
        add(Fields.line("info", "answers", diagnostics.answers.orEmpty()))
        add(Fields.line("info", "started", diagnostics.started?.toString().orEmpty()))
        for ((key, stamp) in diagnostics.startedWith.orEmpty()) add(Fields.line("startedwith", key, stamp))
        addPointsAndFeatures(diagnostics.points, diagnostics.features)
        for (other in diagnostics.elsewhere) {
            add(Fields.line("process", other.process))
            addPointsAndFeatures(other.points, other.features)
        }
    }

    private fun MutableList<String>.addPointsAndFeatures(points: List<PointReport>, features: List<FeatureReport>) {
        for (p in points) {
            val (state, reason, by) = when (val s = p.status) {
                PointStatus.Pending -> Triple("pending", "", "")
                is PointStatus.NotFound -> Triple("notfound", s.reason, if (s.scanned) Locator.FINGERPRINT.name else "")
                is PointStatus.InstallFailed -> Triple("installfailed", s.reason, s.by.name)
                is PointStatus.Installed -> Triple("installed", "", s.by.name)
            }
            add(Fields.line("point", p.id, state, reason, p.calls.toString(), by))
        }
        for (f in features) {
            val (state, detail) = when (val s = f.status) {
                HookStatus.Off -> "off" to ""
                is HookStatus.Active -> "active" to s.blocked.toString()
                is HookStatus.Unhooked -> "unhooked" to s.points.joinToString(" ")
                is HookStatus.Failed -> "failed" to s.error
                HookStatus.NotApplicable -> "notapplicable" to ""
            }
            add(Fields.line("feature", f.key, state, detail))
        }
    }

    fun decode(lines: List<String?>?): Diagnostics? {
        if (lines == null || lines.firstOrNull() != HEADER) return null
        var process = ""
        var host: String? = null
        var apk: String? = null
        var config = ""
        var answers: String? = null
        var started: Long? = null
        val startedWith = LinkedHashMap<String, String>()
        val ownPoints = ArrayList<PointReport>()
        val ownFeatures = ArrayList<FeatureReport>()
        var points = ownPoints
        var features = ownFeatures
        val elsewhere = ArrayList<ProcessFaults>()
        for (raw in lines.asSequence().drop(1).take(MAX_LINES)) {
            if (raw == null || raw.length > MAX_LINE_LENGTH) continue
            val p = Fields.split(raw, MAX_FIELD_LENGTH)
            when (p[0]) {
                "info" -> if (p.size == 3) when (p[1]) {
                    "process" -> process = p[2]
                    "host" -> host = p[2].ifEmpty { null }
                    "apk" -> apk = p[2].ifEmpty { null }
                    "config" -> config = p[2]
                    "answers" -> answers = p[2].ifEmpty { null }
                    "started" -> started = p[2].toLongOrNull()
                }
                "startedwith" -> if (p.size == 3) startedWith[p[1]] = p[2]
                "process" -> if (p.size == 2) {
                    points = ArrayList()
                    features = ArrayList()
                    elsewhere.add(ProcessFaults(p[1], points, features))
                }
                "point" -> if (p.size == 6) {
                    val calls = p[4].toLongOrNull() ?: continue
                    val by = Locator.entries.firstOrNull { it.name == p[5] }
                    val status = when (p[2]) {
                        "pending" -> PointStatus.Pending
                        "notfound" -> PointStatus.NotFound(p[3], scanned = by == Locator.FINGERPRINT)
                        "installfailed" -> PointStatus.InstallFailed(p[3], by ?: continue)
                        "installed" -> PointStatus.Installed(by ?: continue)
                        else -> continue
                    }
                    points.add(PointReport(p[1], status, calls))
                }
                "feature" -> if (p.size == 4) {
                    val status = when (p[2]) {
                        "off" -> HookStatus.Off
                        "active" -> HookStatus.Active(p[3].toLongOrNull() ?: continue)
                        "unhooked" -> HookStatus.Unhooked(p[3].split(' ').filter { it.isNotEmpty() })
                        "failed" -> HookStatus.Failed(p[3])
                        "notapplicable" -> HookStatus.NotApplicable
                        else -> continue
                    }
                    features.add(FeatureReport(p[1], status))
                }
            }
        }
        return Diagnostics(process, host, apk, config, answers, ownPoints, ownFeatures, started, startedWith.ifEmpty { null }, elsewhere)
    }
}
