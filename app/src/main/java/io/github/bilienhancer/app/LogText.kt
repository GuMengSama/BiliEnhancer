package io.github.bilienhancer.app

import android.os.Build
import io.github.bilienhancer.BuildConfig
import io.github.bilienhancer.core.Cause
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.DiagnosticsCodec
import io.github.bilienhancer.core.EventRecord
import io.github.bilienhancer.core.FeatureHealth
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Findings
import io.github.bilienhancer.core.Health
import io.github.bilienhancer.core.Level
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.Origin
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.ProcessFaults
import io.github.bilienhancer.core.ProcessWork
import io.github.bilienhancer.core.Program
import io.github.bilienhancer.core.RunExit
import io.github.bilienhancer.core.Thrown
import io.github.bilienhancer.core.broken
import io.github.bilienhancer.core.configCheck
import io.github.bilienhancer.core.health
import io.github.bilienhancer.core.inUse
import io.github.bilienhancer.core.isInstalled
import io.github.bilienhancer.core.waitsForRestart
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What came of asking Bilibili for a snapshot for this very log. Only [ANSWERED] makes the snapshot in it one of now. */
internal enum class Asked { ANSWERED, REPLACED, NO_ANSWER, NOT_SENT, OFFLINE }

/** Everything the one log is made of. [current] is the newest snapshot of the run that went on last, [past] the runs that are over. */
internal class LogSource(
    val at: Long,
    val link: Link,
    val asked: Asked,
    val current: StoredReport?,
    val past: List<StoredReport> = emptyList(),
    val app: List<AppLog.Run> = emptyList(),
)

/** Compact English diagnostics. Dynamic text is restricted by [LogFields] at the point of use. */
internal object LogText {
    const val MAX_BYTES = 256 * 1024

    /** For the faults of one run, so that those of a run before are always there as well. */
    private const val MAX_RUN_FAULTS_BYTES = 12 * 1024
    private const val MAX_MOMENTS = 200

    /** One run of one process. [now] is false once it is over. */
    private class Run(val label: String, val report: Diagnostics, val now: Boolean)

    private class Told(val source: LogSource) {
        val at = source.at
        val current = source.current?.diagnostics?.redacted()
        val past = source.past.map { it.diagnostics.redacted() }
        val lastRun = past.filter { it.process == Contract.HOST_PACKAGE }.maxByOrNull { it.started ?: 0 }
        val check = (source.link as? Link.Connected)?.let { current?.configCheck(it.flags()) }

        /** This run first, then the last one of the main process, then the rest from new to old. A run told by two records comes once. */
        val runs: List<Run> = buildList {
            val over = past.mapNotNullTo(HashSet()) { it.origin?.run }
            current?.let { main ->
                add(Run("latest", main, now = true))
                for (other in main.elsewhere) if (other.run !in over) add(Run("latest", other.asRun(main), now = true))
            }
            for (run in past.sortedWith(compareByDescending<Diagnostics> { it === lastRun }.thenByDescending { it.started ?: 0 })) {
                add(Run(if (run === lastRun) "previous" else "history", run, now = false))
            }
            val known = mapNotNullTo(HashSet()) { it.report.origin?.run }
            for (run in past) for (other in run.elsewhere) if (other.run == null || known.add(other.run)) add(Run(if (run === lastRun) "previous" else "history", other.asRun(run), now = false))
        }

        /** Another process as a report of its own, which has all but what only the main process knows. */
        private fun ProcessFaults.asRun(main: Diagnostics) = Diagnostics(
            process, main.host, null, config.orEmpty(), null, points, features, started, module = module, rules = rules, thrown = thrown,
            origin = run?.let { Origin(it, it, 0, main.origin?.taken ?: 0) }, revision = revision, events = events, branches = branches, moments = moments,
        )
    }

    fun of(source: LogSource): String {
        val data = Told(source)
        val lines = buildList {
            add("BiliEnhancer diagnostics v1")
            overview(data)
            section("Faults") { faults(data) }
            section("Timeline | ms relative to export") { timeline(data) }
            for ((index, run) in data.runs.withIndex()) {
                section("R${index + 1} ${run.label} ${process(run.report.process)}") { details(run, data) }
            }
            section("Settings") { settings(data) }
        }
        return cut(lines, MAX_BYTES).joinToString("\n", postfix = "\n")
    }

    // Only printable ASCII reaches the file. A field containing a control character cannot inject a new record.
    private fun cut(lines: List<String>, bytes: Int): List<String> {
        var left = bytes - 64
        val kept = lines.asSequence().map { line ->
            if (line.all { it in ' '..'~' }) line else "[redacted]"
        }.takeWhile { line ->
            left -= line.length + 1
            left >= 0
        }.toList()
        return if (kept.size == lines.size) kept else kept + "[truncated lines=${lines.size - kept.size}]"
    }

    private inline fun MutableList<String>.section(title: String, content: MutableList<String>.() -> Unit) {
        val lines = ArrayList<String>().apply(content)
        if (lines.isEmpty()) return
        add("")
        add("[$title]")
        addAll(lines)
    }

    private fun MutableList<String>.overview(data: Told) {
        val d = data.current
        val source = data.source
        val snapshot = when {
            d == null -> "NONE"
            source.asked == Asked.ANSWERED -> "LIVE"
            else -> "CACHED"
        }
        val age = (d?.origin?.taken ?: source.current?.receivedAt)?.let { " age=${(data.at - it) / 1000}s" }.orEmpty()
        add("snapshot=$snapshot request=${source.asked}$age state=${state(d)} config=${data.check ?: "UNKNOWN"}")
        val previous = data.lastRun
        add(if (previous == null) "previous=NONE" else "previous=${exit(previous)}" + firstFault(previous)?.let { " first=$it" }.orEmpty())
        val loaded = LogFields.build(d?.module)
        val match = when {
            loaded == "?" -> "UNKNOWN"
            loaded != INSTALLED -> "MISMATCH"
            loaded.endsWith(" local") -> "UNVERIFIED"
            else -> "MATCH"
        }
        add("module=${LogFields.build(INSTALLED)} ${BuildConfig.BUILD_TYPE} loaded=$loaded build=$match")
        val framework = when (val link = source.link) {
            is Link.Connected -> "${LogFields.framework(link.info.name)} ${LogFields.version(link.info.version)} api=${link.info.api}"
            Link.Disconnected -> "OFFLINE"
        }
        add("android=${LogFields.version(Build.VERSION.RELEASE)} sdk=${Build.VERSION.SDK_INT} host=${LogFields.host(d?.host)} framework=$framework")
        val findings = Findings.of(d, data.check).map { it.code }.filterNot { it.startsWith("CONFIG_") }.distinct()
        if (findings.isNotEmpty()) add("flags=${findings.joinToString(",")}")
        if (d != null) {
            if (d.origin == null) add("report=LEGACY")
            val silent = Contract.SUPPORTED_SUBPROCESSES - d.elsewhere.mapTo(HashSet()) { it.process }
            if (silent.isNotEmpty()) add("unreported=${silent.joinToString(",", transform = ::process)}")
        }
    }

    private fun state(d: Diagnostics?): String = when {
        d == null -> "UNKNOWN"
        d.failedStarts.isNotEmpty() -> "START_FAILED"
        d.broken().isNotEmpty() -> "DEGRADED"
        d.step != null && d.step != Diagnostics.READY -> "START_INCOMPLETE"
        d.thrown.isNotEmpty() || failures(d).isNotEmpty() ||
            d.elsewhere.any { it.thrown.isNotEmpty() || it.events.any(::unresolved) } -> "WARN"
        d.features.isEmpty() || d.omitted.isNotEmpty() -> "INCOMPLETE"
        else -> "OK"
    }

    private fun firstFault(d: Diagnostics): String? {
        val thrown = d.thrown.minByOrNull { it.at }
        val failures = failures(d)
        val event = failures.filter { it.code.level == Level.ERROR }.minByOrNull { it.first }
            ?: failures.minByOrNull { it.first }
        val earlier = event != null && event.code.level == Level.ERROR && d.started != null && thrown != null && event.first < thrown.at - d.started
        return when {
            thrown != null && !earlier -> "${LogFields.location(thrown)}/${LogFields.type(thrown.error)}"
            event != null -> event.code.name
            else -> d.broken().firstOrNull()?.feature?.key
        }
    }

    private fun unresolved(e: EventRecord) = e.code.level != Level.INFO && e.recovered == null
    private fun failures(d: Diagnostics) = d.events.filter(::unresolved)
    private fun exit(d: Diagnostics) = when (val exit = d.exit) {
        is RunExit.Known -> exit.reason.name
        is RunExit.Unknown -> "UNKNOWN(${exit.why.name})"
        null -> "UNKNOWN"
    }

    private fun MutableList<String>.faults(data: Told) {
        val traces = HashMap<Pair<List<String>, String>, String>()
        // A truncated trace must never become the target of a reference in another run.
        fun appendFaults(lines: List<String>) {
            val kept = cut(lines, MAX_RUN_FAULTS_BYTES)
            addAll(kept)
            if (kept.lastOrNull()?.startsWith("[truncated") == true) {
                val visible = filter { it.startsWith("  trace=") && " build=" in it }
                    .mapTo(HashSet()) { it.substringAfter("trace=").substringBefore(' ') }
                traces.entries.removeAll { it.value !in visible }
            }
        }
        for ((index, run) in data.runs.withIndex()) {
            val d = run.report
            val lines = ArrayList<String>()
            for (same in d.thrown.sortedBy { it.at }.groupBy { Triple(LogFields.location(it), LogFields.type(it.error), LogFields.frames(it)) }.values) {
                val first = same.first()
                val repeat = if (same.size > 1) " count=${same.size} last=${offset(same.last().at, d.started)}" else ""
                lines.add("${offset(first.at, d.started)} ${LogFields.location(first)} ${LogFields.type(first.error)}$repeat")
                lines.trace(first, d.module, traces)
            }
            for (event in failures(d).sortedBy { it.first }) lines.event(event, traces, d.module)
            for (broken in d.broken()) for (fault in broken.faults) if (fault.process == null) {
                val key = broken.feature.key
                when (val cause = fault.cause) {
                    is Cause.Error -> if (d.thrown.none { LogFields.location(it) == key }) lines.add("$key failed=${LogFields.type(cause.message)}")
                    is Cause.Unhooked -> lines.add("$key missing=${cause.points.joinToString(",") { LogFields.point(it.id) }}")
                }
            }
            if (lines.isEmpty()) continue
            add("R${index + 1} ${run.label} ${process(d.process)}")
            appendFaults(lines)
        }
        for ((index, run) in data.source.app.withIndex()) {
            val lines = ArrayList<String>()
            for (event in run.events.filter(::unresolved)) lines.event(event, traces, INSTALLED)
            if (lines.isNotEmpty()) {
                add("A${index + 1} module")
                appendFaults(lines)
            }
        }
    }

    private fun offset(at: Long, start: Long?) = if (start == null || at < start) "?" else "+${at - start}ms"

    private fun MutableList<String>.event(e: EventRecord, traces: MutableMap<Pair<List<String>, String>, String>, build: String?) {
        val repeat = if (e.count > 1) " count=${e.count} last=+${e.last}ms" else ""
        add("+${e.first}ms ${e.code.level} ${e.code.name}${where(e)}$repeat${e.error?.let { " " + LogFields.type(it.error) }.orEmpty()}")
        e.error?.let { trace(it, build, traces) }
    }

    private fun MutableList<String>.trace(error: Thrown, build: String?, traces: MutableMap<Pair<List<String>, String>, String>) {
        val frames = LogFields.frames(error)
        if (frames.isEmpty()) return
        val version = LogFields.build(if (error.program == Program.UI) INSTALLED else build)
        val key = frames to version
        traces[key]?.let {
            add("  trace=$it")
            return
        }
        val name = "S${traces.size + 1}"
        traces[key] = name
        add("  trace=$name build=$version mapping=${error.program?.mapping ?: "?"}")
        frames.forEach { add("    $it") }
    }

    private fun where(e: EventRecord) = buildString {
        e.source.feature?.let { append(" feature=${LogFields.feature(it)}") }
        e.source.rule?.let { append(" rule=$it") }
        e.source.point?.let { append(" hook=${LogFields.point(it)}") }
    }

    private fun MutableList<String>.timeline(data: Told) {
        val all = ArrayList<Pair<Long, String>>()
        fun events(who: String, start: Long, events: List<EventRecord>) {
            for (e in events) {
                val what = "$who ${e.code.name}${where(e)}"
                all.add(start + e.first to what)
                if (e.last - e.first >= 1000) all.add(start + e.last to "$what count=${e.count}")
                e.recovered?.let { all.add(start + it to "$what RECOVERED") }
            }
        }
        for ((index, run) in data.runs.withIndex()) {
            val d = run.report
            val who = "R${index + 1}"
            (d.exit as? RunExit.Known)?.let { all.add(it.at to "$who EXIT ${it.reason.name}") }
            val start = d.started ?: continue
            all.add(start to "$who START ${process(d.process)}")
            events(who, start, d.events)
            for (m in d.moments) {
                val op = if (m.operation > 0) " op=${m.operation}" else ""
                val count = if (m.count > 1) " count=${m.count}" else ""
                all.add(start + m.at to "$who ${m.code.name}$op$count")
            }
        }
        for ((index, run) in data.source.app.withIndex()) events("A${index + 1}", run.started, run.events)
        val latest = all.sortedBy { it.first }.takeLast(MAX_MOMENTS)
        if (all.size > latest.size) add("omitted=${all.size - latest.size}")
        for ((at, what) in latest) {
            val delta = (at - data.at).takeIf { at > 0 && it <= 0 }
            add("${(delta?.toString() ?: "?").padStart(9)} $what")
        }
    }

    private fun MutableList<String>.details(run: Run, data: Told) {
        val d = run.report
        val saved = (data.source.link as? Link.Connected)?.revision
        val fields = listOfNotNull(
            d.step?.let { "stage=${LogFields.step(it)}" },
            d.config.takeIf { it.isNotBlank() }?.let { "source=${LogFields.config(it)}" },
            if (d !== data.current && d.module != null) "build=${LogFields.build(d.module)}" else null,
            if (!run.now) "exit=${exit(d)}" else null,
            if (saved == null || d.revision == null) null else if (saved == d.revision) "revision=MATCH" else "revision=DIFFERENT",
        )
        if (fields.isNotEmpty()) add(fields.joinToString(" "))
        if (d.omitted.isNotEmpty()) add("omitted=" + d.omitted.entries.joinToString(",") { (kind, count) ->
            "${kind.takeIf { it in KINDS } ?: "other"}:${count ?: "?"}"
        })
        if (d.points.isNotEmpty()) {
            val installed = d.points.count { it.status.isInstalled }
            val fingerprint = d.points.count { (it.status as? PointStatus.Installed)?.by == Locator.FINGERPRINT }
            add("hooks=$installed/${d.points.size} fingerprint=$fingerprint")
        }
        for (t in d.timings) add("install ${t.pass.name} ${t.micros / 1000}ms${t.point?.let { " " + LogFields.point(it) }.orEmpty()}")
        if (d.process == Contract.HOST_PACKAGE) {
            val reported = d.features.mapTo(HashSet()) { it.key }
            val active = d.health().filter { it.health != Health.NOT_APPLICABLE && it.health != Health.OFF && (it.feature.key in reported || it.health.isFault) }
            for (h in active) {
                val finding = if (h.health == Health.IDLE) " ${Findings.of(h).code}" else ""
                add("${h.feature.key} ${h.health.name} ${counts(h)}$finding")
            }
        }
        val single = if (d.process == Contract.HOST_PACKAGE) {
            val shared = d.elsewhere.flatMap { it.rules }.mapTo(HashSet()) { it.feature }
            d.rules.groupingBy { it.feature }.eachCount().filter { (key, count) ->
                count == 1 && key !in shared && Features.byKey(key)?.rules?.size == 1 && d.features.any { it.key == key }
            }.keys
        } else emptySet()
        for (rule in d.rules) {
            if (rule.idle.isEmpty() && (rule.feature in single || rule.runs == 0L && rule.counted == 0L && (rule.hits ?: 0L) == 0L)) continue
            val key = LogFields.feature(rule.feature)
            val idle = if (rule.idle.isEmpty()) "" else " idle=${LogFields.idle(rule.idle)}"
            add("rule $key#${rule.number} runs=${rule.runs} hits=${rule.hits ?: "?"} items=${rule.counted}$idle")
        }
        for ((feature, branches) in d.branches.groupBy { it.feature }) {
            val counts = branches.groupBy { it.code }.entries.joinToString(" ") { (code, group) -> "${code.name}=${group.sumOf { it.count }}" }
            add("${LogFields.feature(feature)} $counts")
        }
        for (p in d.points.sortedBy { it.status.isInstalled }) {
            val status = when (val s = p.status) {
                is PointStatus.Installed -> {
                    if (p.calls == 0L && s.by == Locator.NAME) continue
                    "${s.by.name} calls=${p.calls}"
                }
                is PointStatus.NotFound -> "NOT_FOUND"
                is PointStatus.InstallFailed -> "INSTALL_FAILED ${LogFields.type(s.reason)}"
                PointStatus.Pending -> "PENDING"
            }
            add("hook ${LogFields.point(p.id)} $status")
        }
    }

    private fun counts(h: FeatureHealth): String {
        val own = h.work.first()
        fun sum(of: (ProcessWork) -> Long?) = h.work.filterNot { it.rules.isNullOrEmpty() }.mapNotNull(of).takeIf { it.isNotEmpty() }?.sum()
        val errors = h.work.flatMap { it.errors }.sumOf { it.count }
        return listOfNotNull(
            "hooks=${if (own.installed == null) "?" else "${own.installed}/${own.required}"}",
            "calls=${own.calls ?: "?"}", "runs=${sum { it.runs } ?: "?"}",
            sum { it.hits }?.let { "hits=$it" }, sum { it.counted }?.let { "items=$it" },
            if (errors > 0) "errors=$errors" else null,
        ).joinToString(" ")
    }

    private fun MutableList<String>.settings(data: Told) {
        val link = data.source.link as? Link.Connected ?: return
        val flags = link.flags()
        val enabled = Features.all.filter { it.inUse(flags.getBoolean(it.key, it.defaultOn), flags) }
        if (enabled.isNotEmpty()) add("enabled=${enabled.joinToString(",") { it.key }}")
        for (feature in enabled) {
            val values = feature.allSettings.mapNotNull { LogFields.option(it, flags) }
            if (values.isNotEmpty()) add(values.joinToString(" "))
        }
        val waiting = data.current?.startedWith?.let { waitsForRestart(it, flags) }.orEmpty()
        if (waiting.isNotEmpty()) add("restart=${waiting.joinToString(",")}")
    }

    private fun process(name: String): String = when (name) {
        Contract.HOST_PACKAGE -> "main"
        in Contract.SUPPORTED_SUBPROCESSES -> name.removePrefix(Contract.HOST_PACKAGE)
        else -> "unknown"
    }

    fun fileName(at: Long) = "bilienhancer-log-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(at))}.txt"

    const val INSTALLED = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) ${BuildConfig.COMMIT}"
    private val KINDS = setOf(
        DiagnosticsCodec.POINT, DiagnosticsCodec.FEATURE, DiagnosticsCodec.ERROR, DiagnosticsCodec.EVENT, DiagnosticsCodec.RULE,
        DiagnosticsCodec.STAMP, DiagnosticsCodec.TIMING, DiagnosticsCodec.TEXT, DiagnosticsCodec.DAMAGED, DiagnosticsCodec.ANYTHING,
    )
}
