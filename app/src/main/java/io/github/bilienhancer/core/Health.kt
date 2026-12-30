package io.github.bilienhancer.core

/** What one run shows of a feature, the most pressing first. */
enum class Health(val title: String) {
    /** Nothing of it can work. */
    FAILED("失败"),

    /** A part of it, or one process, cannot work while the rest can. */
    PARTIAL("部分异常"),

    /** Ready, and no rule of it has run yet. */
    IDLE("待触发"),

    /** A rule of it ran. That alone does not mean that anything on the screen changed. */
    RAN("已执行"),

    /** The report does not say, or not all of it is there. */
    UNKNOWN("证据不足"),
    NOT_APPLICABLE("不适用"),
    OFF("未启用");

    val isFault: Boolean get() = this == FAILED || this == PARTIAL
}

/** What the rules of a feature did in one [process] of one run. What is null was not reported. */
data class ProcessWork(
    val process: String,
    /** The points its rules need, optional ones left out, that are installed and in all. */
    val installed: Int?,
    val required: Int?,
    /** How often the points it uses were called, for whatever feature. */
    val calls: Long?,
    val rules: List<RuleReport>?,
    /** What failed there and did not work again since. Counts, normal misses and what recovered are no failures. */
    val errors: List<EventRecord>,
) {
    val runs: Long? get() = rules?.sumOf { it.runs }
    val counted: Long? get() = rules?.sumOf { it.counted }

    /** Null when no rule says whether it changed anything. */
    val hits: Long? get() = rules?.mapNotNull { it.hits }?.takeIf { it.isNotEmpty() }?.sum()
}

data class FeatureHealth(val feature: Feature, val health: Health, val faults: List<Fault>, val work: List<ProcessWork>) {
    /** Whether something its rules rely on is off, so that none can run. */
    val waitsFor: String?
        get() = work.flatMap { it.rules.orEmpty() }.takeIf { rules -> rules.isNotEmpty() && rules.all { it.idle.startsWith(NEEDS) } }?.first()?.idle?.removePrefix(NEEDS)

    private companion object {
        const val NEEDS = "needs "
    }
}

/**
 * The health of every feature by this report alone, the most pressing first. Counts from before this run, in
 * [HookStatus.Active], do not take part.
 */
fun Diagnostics.health(): List<FeatureHealth> {
    val broken = broken().associateBy { it.feature.key }
    val statuses = features.associate { it.key to it.status }
    return Features.all.map { feature ->
        val faults = broken[feature.key]?.faults.orEmpty()
        val work = listOf(work(feature, process, points, rules.takeUnless { rulesMissing(this, feature) }, events)) +
            elsewhere.filter { it.process in feature.subprocesses || it.rules.any { rule -> rule.feature == feature.key } }
                .map { other -> work(feature, other.process, other.points, other.rules.takeIf { it.isNotEmpty() }, other.events, partial = true) }
        FeatureHealth(feature, healthOf(statuses[feature.key], faults, work), faults, work)
    }.sortedBy { it.health }
}

private fun rulesMissing(report: Diagnostics, feature: Feature): Boolean =
    report.rules.none { it.feature == feature.key } &&
        (report.origin == null || DiagnosticsCodec.RULE in report.omitted || DiagnosticsCodec.ANYTHING in report.omitted || DiagnosticsCodec.DAMAGED in report.omitted)

private fun healthOf(status: HookStatus?, faults: List<Fault>, work: List<ProcessWork>): Health = when {
    status == HookStatus.Off -> Health.OFF
    status == HookStatus.NotApplicable -> Health.NOT_APPLICABLE
    faults.isNotEmpty() -> if (faults.any { it.process == null } && !worksSomewhere(faults, work)) Health.FAILED else Health.PARTIAL
    status == null -> Health.UNKNOWN
    work.any { (it.runs ?: 0) > 0 || (it.counted ?: 0) > 0 } -> Health.RAN
    work.first().rules.isNullOrEmpty() -> Health.UNKNOWN
    else -> Health.IDLE
}

/** Whether some rule can still run: another process without a fault, or, where only points are missing, one whose point is there. */
private fun worksSomewhere(faults: List<Fault>, work: List<ProcessWork>): Boolean {
    val own = faults.first { it.process == null }.cause
    val here = own is Cause.Unhooked && work.first().rules.orEmpty().any { it.idle.isEmpty() }
    return here || work.drop(1).any { other -> faults.none { it.process == other.process } && other.rules.orEmpty().any { it.idle.isEmpty() } }
}

private fun work(
    feature: Feature, process: String, points: List<PointReport>, rules: List<RuleReport>?, events: List<EventRecord>, partial: Boolean = false,
): ProcessWork {
    val byId = points.associateBy { it.id }
    val idle = rules.orEmpty().filter { it.feature == feature.key }.associate { it.number to it.idle }
    val applicable = feature.rules.filterIndexed { i, _ -> idle[i] != "version" }
    val required = applicable.filterNot { it.optional }.mapTo(LinkedHashSet()) { it.point }
    val used = applicable.mapTo(LinkedHashSet()) { it.point }
    // Another process, and a shared report, list only some of their points.
    val known = !partial && required.isNotEmpty() && required.all { it in byId }
    return ProcessWork(
        process,
        installed = if (known) required.count { byId.getValue(it).status.isInstalled } else null,
        required = if (known) required.size else null,
        calls = used.mapNotNull { byId[it]?.calls }.takeIf { it.size == used.size && it.isNotEmpty() }?.sum(),
        rules = rules?.filter { it.feature == feature.key },
        errors = events.filter { it.code.level != Level.INFO && it.recovered == null && (it.source.feature == feature.key || it.source.feature == null && it.source.point in used) },
    )
}

/** How the settings that are saved compare with those Bilibili works with. */
enum class ConfigCheck {
    /** Bilibili has read this very save. */
    APPLIED,

    /** Bilibili has read these values, but some wait for its restart. */
    NEEDS_RESTART,

    /** Bilibili works with an older save. */
    OUTDATED,

    /** Bilibili cannot read the settings and works with the defaults. */
    DEFAULTS,

    /** What can be compared agrees, but a writer or a Bilibili of an older module leaves the rest open. */
    UNCONFIRMED,
}

/** Compares the report with what is [stored] now. */
fun Diagnostics.configCheck(stored: FlagSource): ConfigCheck {
    if (config.startsWith("defaults")) return ConfigCheck.DEFAULTS
    val saved = Ids.parse(stored.getString(Contract.KEY_CONFIG_REVISION, null))
    val statuses = features.associate { it.key to it.status }
    val differs = Features.all.any { feature ->
        !feature.alwaysOn && statuses[feature.key]?.let { (it != HookStatus.Off) != stored.getBoolean(feature.key, feature.defaultOn) } == true
    }
    return when {
        differs || (saved != null && revision != null && saved != revision) -> ConfigCheck.OUTDATED
        startedWith?.let { waitsForRestart(it, stored).isNotEmpty() } == true -> ConfigCheck.NEEDS_RESTART
        saved != null && saved == revision -> ConfigCheck.APPLIED
        else -> ConfigCheck.UNCONFIRMED
    }
}

/** The features that need a restart of Bilibili and are set to something else than it started [with]. */
fun waitsForRestart(with: Map<String, String>, stored: FlagSource): Set<String> =
    restartStamps(Features.all, stored).filter { (key, stamp) -> with[key]?.let { it != stamp } == true }.keys
