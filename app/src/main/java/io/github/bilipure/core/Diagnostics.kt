package io.github.bilipure.core

data class AdapterReport(val id: String, val status: AdapterStatus, val calls: Long)

data class FeatureReport(val key: String, val status: HookStatus)

data class Diagnostics(
    val process: String,
    val config: String,
    val adapters: List<AdapterReport>,
    val features: List<FeatureReport>,
)

/**
 * Crosses from the host process into the settings app as `List<String>` in Intent extras.
 * One line per fact, tab separated, `%`, tab, CR and LF percent-escaped. [decode] treats its input as untrusted.
 */
object DiagnosticsCodec {
    const val HEADER = "bilipure-diag/1"
    const val MAX_LINES = 512
    const val MAX_LINE_LENGTH = 4096
    const val MAX_FIELD_LENGTH = 1024

    fun encode(diagnostics: Diagnostics): List<String> = buildList {
        add(HEADER)
        add(line("info", "process", diagnostics.process))
        add(line("info", "config", diagnostics.config))
        for (a in diagnostics.adapters) {
            val (state, detail) = when (val s = a.status) {
                AdapterStatus.Installed -> "installed" to ""
                is AdapterStatus.Missing -> "missing" to s.what
                is AdapterStatus.Failed -> "failed" to s.error
            }
            add(line("adapter", a.id, state, detail, a.calls.toString()))
        }
        for (f in diagnostics.features) {
            val (state, detail) = when (val s = f.status) {
                HookStatus.Off -> "off" to ""
                is HookStatus.Active -> "active" to s.hits.toString()
                is HookStatus.Missing -> "missing" to s.what
                is HookStatus.Failed -> "failed" to s.error
            }
            add(line("feature", f.key, state, detail))
        }
    }

    fun decode(lines: List<String?>?): Diagnostics? {
        if (lines == null || lines.firstOrNull() != HEADER) return null
        var process = ""
        var config = ""
        val adapters = ArrayList<AdapterReport>()
        val features = ArrayList<FeatureReport>()
        for (raw in lines.asSequence().drop(1).take(MAX_LINES)) {
            if (raw == null || raw.length > MAX_LINE_LENGTH) continue
            val p = raw.split('\t').map { unescape(it).take(MAX_FIELD_LENGTH) }
            when (p[0]) {
                "info" -> if (p.size == 3) when (p[1]) {
                    "process" -> process = p[2]
                    "config" -> config = p[2]
                }
                "adapter" -> if (p.size == 5) {
                    val calls = p[4].toLongOrNull() ?: continue
                    val status = when (p[2]) {
                        "installed" -> AdapterStatus.Installed
                        "missing" -> AdapterStatus.Missing(p[3])
                        "failed" -> AdapterStatus.Failed(p[3])
                        else -> continue
                    }
                    adapters.add(AdapterReport(p[1], status, calls))
                }
                "feature" -> if (p.size == 4) {
                    val status = when (p[2]) {
                        "off" -> HookStatus.Off
                        "active" -> HookStatus.Active(p[3].toIntOrNull() ?: continue)
                        "missing" -> HookStatus.Missing(p[3])
                        "failed" -> HookStatus.Failed(p[3])
                        else -> continue
                    }
                    features.add(FeatureReport(p[1], status))
                }
            }
        }
        return Diagnostics(process, config, adapters, features)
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
