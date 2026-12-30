package io.github.bilienhancer.core

/** Made-up reports for the cases a person writes in about, besides having no report at all. */
object Samples {
    const val STARTED = 1_798_000_000_000
    const val MODULE = "1.2.0 (5) abc1234"
    const val WEB = "${Contract.HOST_PACKAGE}:web"
    val feedAd = Features.byKey(Features.FEED_AD)!!

    fun statuses(vararg on: Pair<String, HookStatus>) = on.toMap().let { set -> Features.all.map { FeatureReport(it.key, set[it.key] ?: if (it.alwaysOn) HookStatus.Active(0) else HookStatus.Off) } }

    private fun points(calls: Long) = feedAd.rules.map { it.point }.distinct().map { PointReport(it, PointStatus.Installed(Locator.NAME), calls) }

    fun normal(run: String = "RUNAAA", seq: Long = 1, revision: String? = "REVAAA", hits: Long = 2) = Diagnostics(
        Contract.HOST_PACKAGE, "9.25.0 (9250300)", "/data/app/x/base.apk", "remote", "nonce", points(20), statuses(Features.FEED_AD to HookStatus.Active(12)),
        started = STARTED, module = MODULE, rules = feedAd.rules.mapIndexed { i, rule -> RuleReport(Features.FEED_AD, i, "NAME", 14, hits, if (hits > 0) 3 else 0) },
        origin = Origin(run, "RPT$run${"ABCDEFGHJK"[seq.toInt()]}", seq, STARTED + 60_000), revision = revision, step = Diagnostics.READY,
    )

    fun ruleThrew() = normal().copy(
        features = statuses(Features.FEED_AD to HookStatus.Failed("ClassCastException: java.lang.String")),
        thrown = listOf(Thrown("feature ${Features.FEED_AD}", "ClassCastException: java.lang.String", listOf("at a.b.c(BiliEnhancerHost:41)"), STARTED + 5_000)),
        events = listOf(EventRecord(EventCode.RULE_THROWN, EventSource(Features.FEED_AD, 0, feedAd.rules[0].point), 1, 5_000, 5_000)),
    )

    fun onlyASubprocess() = normal().copy(
        features = statuses(Features.FEED_AD to HookStatus.Active(12), Features.REWARD_AD to HookStatus.Active(0)),
        elsewhere = listOf(
            ProcessFaults(
                WEB, emptyList(), listOf(FeatureReport(Features.REWARD_AD, HookStatus.Failed("IllegalStateException: boom"))),
                listOf(Thrown("feature ${Features.REWARD_AD}", "IllegalStateException: boom", listOf("at a.b.d(BiliEnhancerHost:7)"), STARTED + 9_000)), run = "RUNWEB",
            ),
        ),
    )

    /** As a module from before run ids, rules and events wrote it. */
    val OLD_LINES = listOf(
        "bilienhancer-diag/3", "info\tprocess\t${Contract.HOST_PACKAGE}", "info\thost\t9.25.0 (9250300)", "info\tconfig\tremote",
        "point\t${feedAd.rules[0].point}\tinstalled\t\t5\tNAME", "feature\t${Features.FEED_AD}\tactive\t12",
    )
}
