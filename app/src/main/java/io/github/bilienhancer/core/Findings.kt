package io.github.bilienhancer.core

/** What the evidence shows, by a [code] that stays the same, and what follows from it for the reader. */
data class Finding(val code: String, val text: String)

/** Reads a report the way a maintainer would: first whether it can be trusted, then what is broken, then what ran. */
object Findings {
    /** About the module as a whole. [check] is null for a run that is over, whose settings are not those of now. */
    fun of(report: Diagnostics?, check: ConfigCheck?): List<Finding> {
        if (report == null) return listOf(Finding("NO_HOST_REPORT", "未取得宿主数据，无法判断模块是否已注入"))
        return buildList {
            when (check) {
                ConfigCheck.DEFAULTS -> add(Finding("CONFIG_DEFAULTS", "宿主读不到设置，正在使用默认值，先检查框架连接"))
                ConfigCheck.OUTDATED -> add(Finding("CONFIG_OUTDATED", "宿主尚未读取最近保存的设置，以下结果来自旧设置"))
                ConfigCheck.NEEDS_RESTART -> add(Finding("CONFIG_NEEDS_RESTART", "部分设置需重启哔哩哔哩后生效"))
                ConfigCheck.UNCONFIRMED -> add(Finding("CONFIG_UNCONFIRMED", "写入方或宿主使用旧版模块，设置是否一致未确认"))
                ConfigCheck.APPLIED, null -> Unit
            }
            when (val exit = report.exit) {
                is RunExit.Known -> add(Finding("EXIT_${exit.reason.name}", "系统记录的退出类别：${exit.reason.title}。${if (exit.reason.isCrash) "类别本身不说明由谁引起" else "不是崩溃"}"))
                is RunExit.Unknown -> add(Finding("EXIT_UNKNOWN", "退出原因未知：${exit.why.title}"))
                null -> Unit
            }
            for (thrown in (listOf(report.thrown) + report.elsewhere.map { it.thrown }).flatten().filter { it.isStart }) {
                add(Finding(EventCode.START_STEP_FAILED.name, "启动时出错（${thrown.where}）：${thrown.error}"))
            }
            if (report.step != null && report.step != Diagnostics.READY) add(Finding("STARTED_PARTLY", "最后保存到启动阶段 ${report.step}，之后的记录可能缺失"))
            val broken = report.broken()
            if (broken.isNotEmpty()) add(Finding("FEATURES_BROKEN", "${broken.size} 项功能异常：${broken.joinToString("、") { it.feature.title }}"))
            if (report.omitted.isNotEmpty()) add(Finding("REPORT_INCOMPLETE", "报告有内容被省略，没有列出的不等于没有发生"))
        }
    }

    /** What the evidence says of one feature. */
    fun of(health: FeatureHealth): Finding {
        val own = health.work.first()
        return when (health.health) {
            Health.OFF -> Finding("FEATURE_OFF", "宿主读到的设置中，此功能未启用")
            Health.NOT_APPLICABLE -> Finding("NOT_APPLICABLE", "此版本哔哩哔哩没有适用的规则")
            Health.UNKNOWN -> Finding("NO_RULE_EVIDENCE", "报告没有此功能的规则记录，无法判断是否执行")
            Health.FAILED, Health.PARTIAL -> Finding("FEATURE_BROKEN", health.faults.joinToString("；") { it.told() })
            Health.IDLE -> when {
                health.waitsFor != null -> Finding("NEEDS_FEATURE", "规则依赖的功能 ${health.waitsFor} 未启用")
                (own.calls ?: 0) > 0 -> Finding("RULE_NOT_RUN", "挂载点被调用过，目标规则没有执行。共享挂载点的调用不代表目标内容出现过")
                own.calls == 0L -> Finding("ENTRY_NOT_CALLED", "本次运行没有走到目标入口")
                else -> Finding("RULE_NOT_RUN", "目标规则没有执行")
            }
            Health.RAN -> ran(health)
        }
    }

    private fun ran(health: FeatureHealth): Finding {
        val counted = health.work.sumOf { it.counted ?: 0 }
        val hits = health.work.mapNotNull { it.hits }.takeIf { it.isNotEmpty() }?.sum()
        return when {
            counted > 0 -> Finding("RULE_COUNTED", "规则执行过，处理 $counted 项")
            (hits ?: 0) > 0 -> Finding("RULE_HIT", "规则执行过，其中 $hits 次作用于调用")
            hits == 0L -> Finding("RULE_NO_EFFECT", "规则执行过，未观察到改写，现有证据无法确定原因")
            else -> Finding("EFFECT_UNKNOWN", "规则执行过，此规则不记录是否改写，效果未知")
        }
    }

    private fun Fault.told(): String = (process?.let { "$it：" }.orEmpty()) + when (cause) {
        is Cause.Error -> "运行出错已停用（${cause.message}）"
        is Cause.Unhooked -> "挂载点未就绪：${cause.points.joinToString("、") { PointNames.short(it.id) }}"
    }

    /** What came of the work of [feature], as far as the [branches] it took prove it. Empty when it noted none. */
    fun results(feature: String, branches: List<Branch>): List<Finding> {
        val totals = branches.filter { it.feature == feature }.groupBy { it.code }.mapValues { (_, of) -> of.sumOf { it.count } }
        if (totals.isEmpty()) return emptyList()
        fun total(code: EventCode) = totals[code] ?: 0
        return buildList {
            fun say(code: EventCode, text: String) = add(Finding(code.name, text))
            when (feature) {
                Features.FEED_AD -> feed(::total, ::say)
                Features.SPONSOR_SKIP -> sponsor(::total, ::say)
                else -> for ((code, count) in totals) say(code, "${code.title} $count 次")
            }
        }
    }

    private fun feed(total: (EventCode) -> Long, say: (EventCode, String) -> Boolean) {
        total(EventCode.FEED_UNREADABLE).let { if (it > 0) say(EventCode.FEED_UNREADABLE, "$it 次读不出列表参数，需核对客户端版本的参数类型") }
        total(EventCode.FEED_EMPTY).let { if (it > 0) say(EventCode.FEED_EMPTY, "$it 次列表为空，没有可过滤的内容") }
        total(EventCode.FEED_CARDS_SEEN).let { if (it > 0) say(EventCode.FEED_CARDS_SEEN, "共检查 $it 张卡片") }
        total(EventCode.FEED_NO_MATCH).let { if (it > 0) say(EventCode.FEED_NO_MATCH, "$it 次列表非空，未识别出可过滤的广告。没有广告时也是如此，漏判需核对卡片类型") }
        total(EventCode.FEED_REWRITTEN).let {
            if (it > 0) say(EventCode.FEED_REWRITTEN, "$it 次返回改写后的列表，移除整卡 ${total(EventCode.FEED_CARDS_REMOVED)} 张，移除过子项的轮播卡 ${total(EventCode.FEED_BANNERS_REMOVED)} 张")
        }
    }

    private fun sponsor(total: (EventCode) -> Long, say: (EventCode, String) -> Boolean) {
        val lookups = total(EventCode.SPONSOR_LOOKUP)
        if (lookups > 0) say(EventCode.SPONSOR_LOOKUP, "查询 $lookups 次，失败 ${total(EventCode.SPONSOR_LOOKUP_FAILED)} 次，换视频时放弃 ${total(EventCode.SPONSOR_LOOKUP_DROPPED)} 次，没有片段标注 ${total(EventCode.SPONSOR_NO_SEGMENTS)} 次")
        if (total(EventCode.SPONSOR_RECOVERED) > 0) say(EventCode.SPONSOR_RECOVERED, "有服务器请求失败，重试后查询成功")
        val found = total(EventCode.SPONSOR_FOUND)
        val matched = total(EventCode.SPONSOR_DURATION_MATCHED)
        val auto = total(EventCode.SPONSOR_AUTO)
        when {
            found == 0L -> Unit
            matched == 0L -> say(EventCode.SPONSOR_FOUND, "查到 $found 段，时长都不匹配，标注可能来自视频的另一个版本")
            else -> say(EventCode.SPONSOR_DURATION_MATCHED, "查到 $found 段，时长匹配 $matched 段，自动 $auto 段，手动 ${total(EventCode.SPONSOR_MANUAL)} 段" + if (auto == 0L) "。检查片段分类的处理方式" else "")
        }
        val decided = total(EventCode.SPONSOR_SKIP_DECIDED) + total(EventCode.SPONSOR_MANUAL_CHOSEN)
        val done = total(EventCode.SPONSOR_SEEK_DONE)
        val failed = total(EventCode.SPONSOR_SEEK_FAILED)
        when {
            failed > 0 -> say(EventCode.SPONSOR_SEEK_FAILED, "已请求跳转 $decided 次，播放器接受 $done 次，返回失败 $failed 次，需核对播放器适配")
            done > 0 -> say(EventCode.SPONSOR_SEEK_DONE, "已跳转 $done 次，播放器均已接受")
            matched > 0 && total(EventCode.SPONSOR_PROMPTED) > 0 -> say(EventCode.SPONSOR_PROMPTED, "显示过手动跳过按钮，没有点按")
            matched > 0 && total(EventCode.SPONSOR_PROMPT_HIDDEN) > 0 -> say(EventCode.SPONSOR_PROMPT_HIDDEN, "需要手动跳过时没有可显示按钮的页面")
            matched > 0 -> say(EventCode.SPONSOR_DURATION_MATCHED, "没有跳转，播放位置没有进入片段，或缺少播放进度的证据")
        }
    }
}
