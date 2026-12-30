package io.github.bilienhancer.core

data class PointReport(val id: String, val status: PointStatus, val calls: Long)

data class FeatureReport(val key: String, val status: HookStatus)

/**
 * What rule [number] of [feature], counted from 0 as the feature lists them, did in this process: how often it ran, how
 * often it changed or answered the call, and what it counted through [Blocked]. [hits] is null for a rule that edits data,
 * which does not say whether it changed any. [idle] says why the rule cannot run now, empty when it can.
 */
data class RuleReport(val feature: String, val number: Int, val route: String, val runs: Long, val hits: Long?, val counted: Long, val idle: String = "")

/**
 * What another [process] of the host than the one that reports has to say: the broken features, the points they miss, what
 * threw, and what its rules did. [run] is its [Origin.run]. That, when it [started], and the [module], [config] and settings [revision]
 * it runs with are null when the report does not say.
 */
data class ProcessFaults(
    val process: String,
    val points: List<PointReport>,
    val features: List<FeatureReport>,
    val thrown: List<Thrown> = emptyList(),
    val rules: List<RuleReport> = emptyList(),
    val events: List<EventRecord> = emptyList(),
    val run: String? = null,
    val branches: List<Branch> = emptyList(),
    val moments: List<Moment> = emptyList(),
    val started: Long? = null,
    val module: String? = null,
    val config: String? = null,
    val revision: String? = null,
)

/**
 * [started] is when the host process started, in epoch milliseconds, and [startedWith] the [restartStamps] it started with.
 * [module] is the module's version and commit that Bilibili runs, which is older than the module app's until Bilibili
 * restarts after an update. [thrown] holds the errors that switched something off in this run.
 *
 * What is null was not reported, as by an older module, and never stands for zero: [origin], the [revision] of the settings
 * the host has read, the start [step] it finished last, how the run ended ([exit], for a past run), and whether it answered without
 * scanning ([readOnly]). [branches] and [moments] are what a [BranchLog] kept.
 *
 * [omitted] counts what did not fit, by [DiagnosticsCodec] kind, null when only that something is missing is known.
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
    val module: String? = null,
    val rules: List<RuleReport> = emptyList(),
    val thrown: List<Thrown> = emptyList(),
    val origin: Origin? = null,
    val revision: String? = null,
    val step: String? = null,
    val exit: RunExit? = null,
    val readOnly: Boolean = false,
    val events: List<EventRecord> = emptyList(),
    val timings: List<Timing> = emptyList(),
    val branches: List<Branch> = emptyList(),
    val moments: List<Moment> = emptyList(),
    val omitted: Map<String, Int?> = emptyMap(),
) {
    /** Errors that kept a part of the module from starting in this run. */
    val failedStarts: List<Thrown> get() = thrown.filter { it.isStart && it.at >= (started ?: 0) }

    /** Whether something in this run went wrong that a later run without it must not cover up. */
    val hasFault: Boolean
        get() = thrown.isNotEmpty() || (exit as? RunExit.Known)?.reason?.isCrash == true || elsewhere.any { it.thrown.isNotEmpty() } ||
            (features + elsewhere.flatMap { it.features }).any { it.status is HookStatus.Failed || it.status is HookStatus.Unhooked } ||
            events.any { it.code.level == Level.ERROR && it.recovered == null }

    /** The same with nothing in its texts that may identify someone, as a report of an older module can still hold. */
    fun redacted(): Diagnostics = copy(
        process = Redact.name(process),
        host = host?.let(::plain),
        apk = null,
        config = Redact.shared(config),
        answers = null,
        points = points.map { it.redacted() },
        features = features.map { it.redacted() },
        elsewhere = elsewhere.map { it.redacted() },
        module = module?.let(::plain),
        rules = rules.map { it.redacted() },
        thrown = thrown.map { it.checked(Redact::shared) },
        origin = origin?.let { it.copy(run = Redact.name(it.run), report = Redact.name(it.report)) },
        revision = revision?.let(Redact::name),
        step = step?.let(Redact::shared),
        events = events.map { it.redacted() },
        timings = timings.map { it.copy(point = it.point?.let(Redact::name)) },
        branches = branches.map { it.redacted() },
        moments = moments.map { it.redacted() },
        omitted = omitted.mapKeys { Redact.name(it.key) },
    )

    private fun ProcessFaults.redacted() = copy(
        process = Redact.name(process),
        points = points.map { it.redacted() },
        features = features.map { it.redacted() },
        thrown = thrown.map { it.checked(Redact::shared) },
        rules = rules.map { it.redacted() },
        events = events.map { it.redacted() },
        run = run?.let(Redact::name),
        branches = branches.map { it.redacted() },
        moments = moments.map { it.redacted() },
        module = module?.let(::plain),
        config = config?.let(Redact::shared),
        revision = revision?.let(Redact::name),
    )

    /** A version is letters, digits and a few signs. Anything else did not come from a package. */
    private fun plain(version: String) = version.takeIf { VERSION.matches(it) } ?: "***"

    private fun RuleReport.redacted() = copy(feature = Redact.name(feature), route = Redact.shared(route), idle = Redact.shared(idle))

    private fun Branch.redacted() = copy(feature = Redact.name(feature))

    private fun Moment.redacted() = copy(feature = Redact.name(feature))

    private fun PointReport.redacted() = PointReport(
        Redact.name(id),
        when (status) {
            is PointStatus.NotFound -> status.copy(reason = Redact.shared(status.reason))
            is PointStatus.InstallFailed -> status.copy(reason = Redact.shared(status.reason))
            is PointStatus.Installed, PointStatus.Pending -> status
        },
        calls,
    )

    private fun FeatureReport.redacted() = FeatureReport(
        Redact.name(key),
        when (status) {
            is HookStatus.Failed -> HookStatus.Failed(Redact.shared(status.error))
            is HookStatus.Unhooked -> HookStatus.Unhooked(status.points.map(Redact::name))
            else -> status
        },
    )

    companion object {
        /** The [step] of a run whose start is over and had no fault. */
        const val READY = "ready"

        private val VERSION = Regex("[\\w.() +-]{1,60}")
    }
}

/** The same with nothing in its texts that may identify someone. */
internal fun EventRecord.redacted() = copy(source = source.copy(feature = source.feature?.let(Redact::name), point = source.point?.let(Redact::name)), error = error?.checked(Redact::shared))
