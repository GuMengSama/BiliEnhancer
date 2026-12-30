package io.github.bilienhancer.core

/**
 * One line per fact, tab separated, `%`, tab, CR and LF percent-escaped. The points and features after a `process` line are
 * the [ProcessFaults] of that process. A `thrown` or `event` line names its process, and the `frame` lines after it are its
 * stack trace. What is new since version 3 came out has lines of its own, which older decoders skip, and the lines of version 3
 * keep their fields. [decode] treats its input as untrusted.
 */
object DiagnosticsCodec {
    const val HEADER = "bilienhancer-diag/3"
    const val MAX_LINES = 2048
    const val MAX_LINE_LENGTH = 4096
    const val MAX_FIELD_LENGTH = 1024

    /** A report crosses processes in one Binder call, whose buffer of 1 MB the whole process shares. */
    const val MAX_CHARS = 64 * 1024

    /** As UTF-8, which is how it is stored: Chinese takes three bytes a character there. */
    const val MAX_BYTES = 128 * 1024

    /** The kinds [Diagnostics.omitted] counts by. */
    const val POINT = "point"
    const val FEATURE = "feature"
    const val ERROR = "error"
    const val EVENT = "event"
    const val RULE = "rule"
    const val STAMP = "stamp"
    const val TIMING = "timing"

    /** Fields shortened to fit a line. */
    const val TEXT = "text"

    /** Lines that could not be read back. */
    const val DAMAGED = "damaged"

    /** What an older encoder left out without saying what. */
    const val ANYTHING = "anything"

    private const val CUT = "cut"
    private const val MAX_FACT_LENGTH = 300

    /** Kept free for the `cut` lines. */
    private const val CUT_LINES = 12
    private const val CUT_CHARS = 400

    /** Lines that go together, or not at all. [rank] says how soon it is given up: the highest first. */
    private class Block(val kind: String?, val rank: Int, val lines: List<String>)

    /**
     * What does not fit [MAX_LINES], [MAX_CHARS] and [MAX_BYTES] is left out in whole records: all but the first errors, then
     * timings, settings, points that work, rules and events. The `cut` lines at the end say how many of each, on top of what
     * [diagnostics] was already missing.
     */
    fun encode(diagnostics: Diagnostics): List<String> {
        val omitted = LinkedHashMap(diagnostics.omitted)
        fun omit(kind: String, count: Int = 1) {
            omitted[kind] = if (kind in omitted) omitted[kind]?.plus(count) else count
        }

        val blocks = blocks(diagnostics) { omit(TEXT) }
        val kept = arrayOfNulls<Block>(blocks.size)
        var lines = MAX_LINES - CUT_LINES
        var chars = MAX_CHARS - CUT_CHARS
        var bytes = MAX_BYTES - CUT_CHARS
        val full = HashSet<Pair<String?, Int>>()
        for ((i, block) in blocks.withIndex().sortedBy { it.value.rank }) {
            val blockChars = block.lines.sumOf { it.length + 1 }
            val blockBytes = block.lines.sumOf { it.toByteArray().size + 1 }
            // After the first of a kind that does not fit, the later ones do not either, so that what is there is the start of the list.
            val key = block.kind to block.rank
            if (block.kind != null && (key in full || block.lines.size > lines || blockChars > chars || blockBytes > bytes)) {
                full.add(key)
                omit(block.kind)
                continue
            }
            lines -= block.lines.size
            chars -= blockChars
            bytes -= blockBytes
            kept[i] = block
        }
        return kept.filterNotNull().flatMap { it.lines } + omitted.map { (kind, count) -> Fields.line(CUT, kind, count?.toString().orEmpty()) }
    }

    /** Whether some of [kind] did not fit into the [encode]d [lines]. */
    fun isCut(lines: List<String>, kind: String): Boolean = lines.any { it.startsWith("$CUT\t$kind\t") }

    private fun blocks(d: Diagnostics, onShortened: () -> Unit): List<Block> = buildList {
        fun line(vararg fields: String): String = fit(fields, onShortened)
        fun fact(type: String, name: String, value: Any?) {
            if (value != null) add(Block(null, 0, listOf(line(type, name, value.toString().take(if (name == "apk") MAX_FIELD_LENGTH else MAX_FACT_LENGTH)))))
        }
        add(Block(null, 0, listOf(HEADER)))
        fact("info", "process", d.process)
        fact("info", "host", d.host)
        fact("info", "module", d.module)
        fact("info", "apk", d.apk)
        fact("info", "config", d.config)
        fact("info", "answers", d.answers)
        fact("info", "started", d.started)
        d.origin?.let { add(Block(null, 0, listOf(line("origin", it.run, it.report, it.seq.toString(), it.taken.toString())))) }
        fact("meta", "revision", d.revision)
        fact("meta", "step", d.step)
        if (d.readOnly) fact("meta", "readonly", "1")
        when (val exit = d.exit) {
            is RunExit.Known -> add(Block(null, 0, listOf(line("exit", exit.reason.name, exit.at.toString()))))
            is RunExit.Unknown -> add(Block(null, 0, listOf(line("exit", exit.why.name, ""))))
            null -> Unit
        }
        for ((key, stamp) in d.startedWith.orEmpty()) add(Block(STAMP, 6, listOf(line("startedwith", key, stamp))))
        addPointsAndFeatures(d.points, d.features, ::line)
        for (other in d.elsewhere) {
            add(Block(null, 0, listOf(line("process", other.process))))
            for ((name, value) in listOf("run" to other.run, "started" to other.started, "module" to other.module, "config" to other.config, "revision" to other.revision)) {
                if (value != null) add(Block(null, 0, listOf(line("about", other.process, name, value.toString().take(MAX_FACT_LENGTH)))))
            }
            addPointsAndFeatures(other.points, other.features, ::line)
        }
        val all = listOf(ProcessFaults(d.process, d.points, d.features, d.thrown, d.rules, d.events, branches = d.branches, moments = d.moments)) + d.elsewhere
        for (one in all) one.thrown.forEachIndexed { i, t ->
            add(Block(ERROR, if (i == 0) 2 else 8, listOf(line("thrown", one.process, t.where, t.at.toString(), t.error)) + t.frames.map { line("frame", it) }))
        }
        for (one in all) for (e in one.events) {
            val source = e.source
            add(
                Block(
                    EVENT, 3,
                    listOf(
                        line(
                            "event", one.process, e.code.name, source.feature.orEmpty(), source.rule?.toString().orEmpty(), source.point.orEmpty(), e.count.toString(),
                            e.first.toString(), e.last.toString(), e.recovered?.toString().orEmpty(), e.error?.at?.toString().orEmpty(), e.error?.where.orEmpty(), e.error?.error.orEmpty(),
                        ),
                    ) + e.error?.frames.orEmpty().map { line("frame", it) },
                ),
            )
        }
        for (one in all) {
            for (b in one.branches) add(Block(EVENT, 3, listOf(line("branch", one.process, b.feature, b.code.name, b.count.toString(), b.first.toString(), b.last.toString()))))
            for (m in one.moments) add(Block(EVENT, 6, listOf(line("moment", one.process, m.at.toString(), m.feature, m.code.name, m.count.toString(), m.operation.toString()))))
        }
        for (r in d.rules) add(Block(RULE, 4, listOf(line("rule", *r.fields()))))
        for (other in d.elsewhere) for (r in other.rules) add(Block(RULE, 4, listOf(line("rulein", other.process, *r.fields()))))
        for (t in d.timings) add(Block(TIMING, 7, listOf(line("timing", t.pass.name, t.point.orEmpty(), t.micros.toString()))))
    }

    private fun RuleReport.fields() = arrayOf(feature, number.toString(), route, runs.toString(), hits?.toString() ?: "-", counted.toString(), idle)

    private fun MutableList<Block>.addPointsAndFeatures(points: List<PointReport>, features: List<FeatureReport>, line: (Array<out String>) -> String) {
        for (p in points) {
            val (state, reason, by) = when (val s = p.status) {
                PointStatus.Pending -> Triple("pending", "", "")
                is PointStatus.NotFound -> Triple("notfound", s.reason, if (s.scanned) Locator.FINGERPRINT.name else "")
                is PointStatus.InstallFailed -> Triple("installfailed", s.reason, s.by.name)
                is PointStatus.Installed -> Triple("installed", "", s.by.name)
            }
            add(Block(POINT, if (p.status.isInstalled) 5 else 1, listOf(line(arrayOf("point", p.id, state, reason, p.calls.toString(), by)))))
        }
        for (f in features) {
            val (state, detail) = when (val s = f.status) {
                HookStatus.Off -> "off" to ""
                is HookStatus.Active -> "active" to s.blocked.toString()
                is HookStatus.Unhooked -> "unhooked" to s.points.joinToString(" ")
                is HookStatus.Failed -> "failed" to s.error
                HookStatus.NotApplicable -> "notapplicable" to ""
            }
            add(Block(FEATURE, 1, listOf(line(arrayOf("feature", f.key, state, detail)))))
        }
    }

    /** The line of [fields], shortened where [decode] would shorten a field or refuse the line. */
    private fun fit(fields: Array<out String>, onShortened: () -> Unit): String {
        val whole = Fields.line(*fields)
        if (whole.length <= MAX_LINE_LENGTH && fields.none { it.length > MAX_FIELD_LENGTH }) return whole
        onShortened()
        var max = MAX_FIELD_LENGTH
        while (true) {
            val line = Fields.line(*Array(fields.size) { shorten(fields[it], max) })
            if (line.length <= MAX_LINE_LENGTH) return line
            max /= 2
        }
    }

    private fun shorten(field: String, max: Int): String {
        if (field.length <= max) return field
        val cut = field.take(max)
        return if (cut.last().isHighSurrogate()) cut.dropLast(1) else cut
    }

    fun decode(lines: List<String?>?): Diagnostics? {
        if (lines == null || lines.firstOrNull() != HEADER) return null
        return Decoder().apply {
            lines.asSequence().drop(1).take(MAX_LINES).forEach { raw -> if (raw != null) read(raw) }
            if (lines.size - 1 > MAX_LINES) omit(ANYTHING, null)
        }.result()
    }

    private class Decoder {
        private var process = ""
        private var host: String? = null
        private var apk: String? = null
        private var config = ""
        private var answers: String? = null
        private var started: Long? = null
        private var module: String? = null
        private var origin: Origin? = null
        private var revision: String? = null
        private var step: String? = null
        private var readOnly = false
        private var exit: RunExit? = null
        private val startedWith = LinkedHashMap<String, String>()
        private val rules = LinkedHashMap<String?, ArrayList<RuleReport>>()
        private val thrown = LinkedHashMap<String, ArrayList<Thrown>>()
        private val events = LinkedHashMap<String, ArrayList<EventRecord>>()
        private val about = HashMap<String, String>()
        private val branches = LinkedHashMap<String, ArrayList<Branch>>()
        private val moments = LinkedHashMap<String, ArrayList<Moment>>()
        private val timings = ArrayList<Timing>()
        private val omitted = LinkedHashMap<String, Int?>()
        private var frames = ArrayList<String>()
        private val ownPoints = ArrayList<PointReport>()
        private val ownFeatures = ArrayList<FeatureReport>()
        private var points = ownPoints
        private var features = ownFeatures
        private val elsewhere = ArrayList<ProcessFaults>()

        fun omit(kind: String, count: Int?) {
            val before = if (kind in omitted) omitted[kind] else 0
            omitted[kind] = if (before == null || count == null) null else before + count
        }

        fun read(raw: String) {
            if (raw.length > MAX_LINE_LENGTH) return omit(DAMAGED, 1)
            val p = Fields.split(raw, MAX_FIELD_LENGTH)
            val fields = SIZES[p[0]] ?: return
            // A bare `cut` is what an older encoder ends with.
            if (raw == CUT) return omit(ANYTHING, null)
            if (p.size != fields || !accept(p)) omit(DAMAGED, 1)
        }

        /** False for a line that makes no sense. */
        private fun accept(p: List<String>): Boolean {
            when (p[0]) {
                "info" -> when (p[1]) {
                    "process" -> process = p[2]
                    "host" -> host = p[2].ifEmpty { null }
                    "apk" -> apk = p[2].ifEmpty { null }
                    "config" -> config = p[2]
                    "answers" -> answers = p[2].ifEmpty { null }
                    "started" -> started = p[2].toLongOrNull()
                    "module" -> module = p[2].ifEmpty { null }
                }
                "meta" -> when (p[1]) {
                    "revision" -> revision = Ids.parse(p[2])
                    "step" -> step = p[2]
                    "readonly" -> readOnly = p[2] == "1"
                }
                "origin" -> origin = Origin(Ids.parse(p[1]) ?: return false, Ids.parse(p[2]) ?: return false, p[3].toLongOrNull() ?: return false, p[4].toLongOrNull() ?: return false)
                "exit" -> exit = exitOf(p[1], p[2]) ?: return false
                "startedwith" -> startedWith[p[1]] = p[2]
                "process" -> {
                    points = ArrayList()
                    features = ArrayList()
                    elsewhere.add(ProcessFaults(p[1], points, features))
                }
                "about" -> about["${p[1]} ${p[2]}"] = p[3]
                "point" -> points.add(PointReport(p[1], pointStatus(p) ?: return false, p[4].toLongOrNull() ?: return false))
                "feature" -> features.add(FeatureReport(p[1], featureStatus(p) ?: return false))
                "thrown" -> {
                    frames = ArrayList()
                    thrown.getOrPut(p[1]) { ArrayList() }.add(Thrown(p[2], p[4], frames, p[3].toLongOrNull() ?: return false))
                }
                "frame" -> frames.add(p[1])
                "event" -> event(p)?.let { events.getOrPut(p[1]) { ArrayList() }.add(it) } ?: omit(EVENT, 1)
                "branch" -> {
                    val code = codeOf(p[3]) ?: return true.also { omit(EVENT, 1) }
                    branches.getOrPut(p[1]) { ArrayList() }.add(Branch(p[2], code, p[4].toLongOrNull() ?: return false, p[5].toLongOrNull() ?: return false, p[6].toLongOrNull() ?: return false))
                }
                "moment" -> {
                    val code = codeOf(p[4]) ?: return true.also { omit(EVENT, 1) }
                    moments.getOrPut(p[1]) { ArrayList() }.add(Moment(p[2].toLongOrNull() ?: return false, p[3], code, p[5].toLongOrNull() ?: return false, p[6].toIntOrNull() ?: return false))
                }
                "rule" -> rules.getOrPut(null) { ArrayList() }.add(rule(p, 1) ?: return false)
                "rulein" -> rules.getOrPut(p[1]) { ArrayList() }.add(rule(p, 2) ?: return false)
                "timing" -> timings.add(Timing(Timing.Pass.entries.firstOrNull { it.name == p[1] } ?: return false, p[2].ifEmpty { null }, p[3].toLongOrNull() ?: return false))
                CUT -> omit(p[1], if (p[2].isEmpty()) null else p[2].toIntOrNull()?.takeIf { it >= 0 } ?: return false)
            }
            return true
        }

        private fun exitOf(name: String, at: String): RunExit? {
            RunExit.Why.entries.firstOrNull { it.name == name }?.let { return RunExit.Unknown(it) }
            return RunExit.Known(ExitReason.entries.firstOrNull { it.name == name } ?: ExitReason.UNKNOWN, at.toLongOrNull() ?: return null)
        }

        private fun pointStatus(p: List<String>): PointStatus? {
            val by = Locator.entries.firstOrNull { it.name == p[5] }
            return when (p[2]) {
                "pending" -> PointStatus.Pending
                "notfound" -> PointStatus.NotFound(p[3], scanned = by == Locator.FINGERPRINT)
                "installfailed" -> by?.let { PointStatus.InstallFailed(p[3], it) }
                "installed" -> by?.let { PointStatus.Installed(it) }
                else -> null
            }
        }

        private fun featureStatus(p: List<String>): HookStatus? = when (p[2]) {
            "off" -> HookStatus.Off
            "active" -> p[3].toLongOrNull()?.let { HookStatus.Active(it) }
            "unhooked" -> HookStatus.Unhooked(p[3].split(' ').filter { it.isNotEmpty() })
            "failed" -> HookStatus.Failed(p[3])
            "notapplicable" -> HookStatus.NotApplicable
            else -> null
        }

        private fun rule(p: List<String>, from: Int): RuleReport? =
            RuleReport(p[from], p[from + 1].toIntOrNull() ?: return null, p[from + 2], p[from + 3].toLongOrNull() ?: return null, p[from + 4].toLongOrNull(), p[from + 5].toLongOrNull() ?: return null, p[from + 6])

        /** Null for one that a newer module has. */
        private fun codeOf(name: String) = EventCode.entries.firstOrNull { it.name == name }

        private fun event(p: List<String>): EventRecord? {
            // The frames that follow belong to this event even when it is one that this version does not know.
            frames = ArrayList()
            val code = codeOf(p[2]) ?: return null
            val error = p[10].toLongOrNull()?.let { Thrown(p[11], p[12], frames, it) }
            return EventRecord(
                code, EventSource(p[3].ifEmpty { null }, p[4].toIntOrNull(), p[5].ifEmpty { null }),
                p[6].toLongOrNull() ?: return null, p[7].toLongOrNull() ?: return null, p[8].toLongOrNull() ?: return null, p[9].toLongOrNull(), error,
            )
        }

        fun result() = Diagnostics(
            process, host, apk, config, answers, ownPoints, ownFeatures, started, startedWith.ifEmpty { null },
            elsewhere.map {
                fun of(name: String) = about["${it.process} $name"]
                it.copy(
                    thrown = thrown[it.process].orEmpty(), rules = rules[it.process].orEmpty(), events = events[it.process].orEmpty(), run = Ids.parse(of("run")),
                    branches = branches[it.process].orEmpty(), moments = moments[it.process].orEmpty(),
                    started = of("started")?.toLongOrNull(), module = of("module"), config = of("config"), revision = Ids.parse(of("revision")),
                )
            },
            module, rules[null].orEmpty(), thrown[process].orEmpty(), origin, revision, step, exit, readOnly, events[process].orEmpty(), timings, branches[process].orEmpty(), moments[process].orEmpty(), omitted,
        )
    }

    /** How many fields each line has, its name included. */
    private val SIZES = mapOf(
        "info" to 3, "meta" to 3, "origin" to 5, "exit" to 3, "startedwith" to 3, "process" to 2, "about" to 4, "point" to 6, "feature" to 4,
        "thrown" to 5, "frame" to 2, "event" to 13, "branch" to 7, "moment" to 7, "rule" to 8, "rulein" to 9, "timing" to 4, CUT to 3,
    )
}
