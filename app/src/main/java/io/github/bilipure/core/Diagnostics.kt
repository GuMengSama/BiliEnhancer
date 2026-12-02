package io.github.bilipure.core

/** [calls] counts every call that reached the point's hook, whether or not a feature acted on it. */
data class PointReport(val id: String, val status: PointStatus, val calls: Long)

data class FeatureReport(val key: String, val status: HookStatus)

/**
 * What the host knows about its hook points at one moment. [host] is `9.21.0 (9210300)`, empty when unknown.
 * [answers] is the report request this report answers, empty when it answers none.
 */
data class Diagnostics(
    val process: String,
    val host: String,
    val config: String,
    val answers: String,
    val points: List<PointReport>,
    val features: List<FeatureReport>,
)

/**
 * Crosses from the host process into the module app as `ArrayList<String>`, in the extras of a provider call.
 * One line per fact, tab separated, `%`, tab, CR and LF percent-escaped. [decode] treats its input as untrusted.
 */
object DiagnosticsCodec {
    const val HEADER = "bilipure-diag/2"
    const val MAX_LINES = 512
    const val MAX_LINE_LENGTH = 4096
    const val MAX_FIELD_LENGTH = 1024

    fun encode(diagnostics: Diagnostics): List<String> = buildList {
        add(HEADER)
        add(line("info", "process", diagnostics.process))
        add(line("info", "host", diagnostics.host))
        add(line("info", "config", diagnostics.config))
        add(line("info", "answers", diagnostics.answers))
        for (p in diagnostics.points) {
            val (state, reason) = when (val s = p.status) {
                PointStatus.Pending -> "pending" to ""
                is PointStatus.NotFound -> "notfound" to s.reason
                is PointStatus.InstallFailed -> "installfailed" to s.reason
                PointStatus.Installed -> "installed" to ""
            }
            add(line("point", p.id, state, reason, p.calls.toString()))
        }
        for (f in diagnostics.features) {
            val (state, detail) = when (val s = f.status) {
                HookStatus.Off -> "off" to ""
                is HookStatus.Active -> "active" to s.hits.toString()
                is HookStatus.Unhooked -> "unhooked" to s.points.joinToString(" ")
                is HookStatus.Failed -> "failed" to s.error
            }
            add(line("feature", f.key, state, detail))
        }
    }

    fun decode(lines: List<String?>?): Diagnostics? {
        if (lines == null || lines.firstOrNull() != HEADER) return null
        var process = ""
        var host = ""
        var config = ""
        var answers = ""
        val points = ArrayList<PointReport>()
        val features = ArrayList<FeatureReport>()
        for (raw in lines.asSequence().drop(1).take(MAX_LINES)) {
            if (raw == null || raw.length > MAX_LINE_LENGTH) continue
            val p = raw.split('\t').map { unescape(it).take(MAX_FIELD_LENGTH) }
            when (p[0]) {
                "info" -> if (p.size == 3) when (p[1]) {
                    "process" -> process = p[2]
                    "host" -> host = p[2]
                    "config" -> config = p[2]
                    "answers" -> answers = p[2]
                }
                "point" -> if (p.size == 5) {
                    val calls = p[4].toLongOrNull() ?: continue
                    val status = when (p[2]) {
                        "pending" -> PointStatus.Pending
                        "notfound" -> PointStatus.NotFound(p[3])
                        "installfailed" -> PointStatus.InstallFailed(p[3])
                        "installed" -> PointStatus.Installed
                        else -> continue
                    }
                    points.add(PointReport(p[1], status, calls))
                }
                "feature" -> if (p.size == 4) {
                    val status = when (p[2]) {
                        "off" -> HookStatus.Off
                        "active" -> HookStatus.Active(p[3].toIntOrNull() ?: continue)
                        "unhooked" -> HookStatus.Unhooked(p[3].split(' ').filter { it.isNotEmpty() })
                        "failed" -> HookStatus.Failed(p[3])
                        else -> continue
                    }
                    features.add(FeatureReport(p[1], status))
                }
            }
        }
        return Diagnostics(process, host, config, answers, points, features)
    }

    private fun line(vararg fields: String) = fields.joinToString("\t") { escape(it) }

    private fun escape(s: String): String {
        if (s.none { it == '%' || it == '\t' || it == '\n' || it == '\r' }) return s
        return buildString {
            for (c in s) when (c) {
                '%' -> append("%25")
                '\t' -> append("%09")
                '\n' -> append("%0A")
                '\r' -> append("%0D")
                else -> append(c)
            }
        }
    }

    private val ESCAPES = mapOf("%25" to '%', "%09" to '\t', "%0A" to '\n', "%0D" to '\r')

    private fun unescape(s: String): String {
        if ('%' !in s) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val decoded = if (s[i] == '%' && i + 3 <= s.length) ESCAPES[s.substring(i, i + 3)] else null
            if (decoded != null) {
                out.append(decoded)
                i += 3
            } else {
                out.append(s[i])
                i++
            }
        }
        return out.toString()
    }
}
