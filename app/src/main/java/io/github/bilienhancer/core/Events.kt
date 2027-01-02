package io.github.bilienhancer.core

/** The part of the module's work an event is from, in the order they happen. */
enum class Stage(val title: String) {
    START("启动"),
    CONFIG("配置"),
    SCAN("特征扫描"),
    LOCATE("定位"),
    BIND("绑定"),
    INSTALL("安装"),
    CALLBACK("回调"),
    RULE("规则"),
    ACTION("业务动作"),
    DELIVERY("送达"),
}

/** [WARN] is a call the module let through or a part it does without, [ERROR] a feature or a start step that is off now. */
enum class Level { INFO, WARN, ERROR }

/** What can happen, by a name that stays the same while [title] may change. A new one is skipped by older module apps. */
enum class EventCode(val stage: Stage, val level: Level, val title: String) {
    START_STEP_FAILED(Stage.START, Level.ERROR, "启动步骤失败"),
    CONFIG_DEFAULTS(Stage.CONFIG, Level.WARN, "读不到设置，使用默认值"),
    CONFIG_CHANGED(Stage.CONFIG, Level.INFO, "已应用新设置"),
    POINT_NOT_FOUND(Stage.LOCATE, Level.WARN, "定位失败"),
    BIND_FAILED(Stage.BIND, Level.WARN, "绑定失败"),
    HOOK_INSTALL_FAILED(Stage.INSTALL, Level.ERROR, "安装失败"),
    ADAPTER_PASSTHROUGH(Stage.CALLBACK, Level.WARN, "适配器出错，本次放行"),
    RULE_LOCATED_THROWN(Stage.BIND, Level.ERROR, "规则无法使用定位结果，功能停用"),
    RULE_PREPARE_THROWN(Stage.RULE, Level.ERROR, "规则改写请求时抛错，功能停用"),
    RULE_THROWN(Stage.RULE, Level.ERROR, "规则抛错，功能停用"),
    RULE_REJECTED(Stage.RULE, Level.ERROR, "规则结果未通过校验，功能停用"),
    RULE_ACTION_THROWN(Stage.ACTION, Level.ERROR, "规则的后续动作抛错，功能停用"),
    FEATURE_THROWN(Stage.ACTION, Level.ERROR, "功能的界面或后台任务抛错，功能停用"),

    SCAN_NO_LINK(Stage.SCAN, Level.WARN, "框架未连接，扫描结果无处保存"),
    SCAN_NO_APK(Stage.SCAN, Level.WARN, "无法读取哔哩哔哩安装包"),
    SCAN_INTERRUPTED(Stage.SCAN, Level.ERROR, "上次扫描中断，未再自动扫描"),
    SCAN_FAILED(Stage.SCAN, Level.ERROR, "扫描失败"),
    SCAN_DONE(Stage.SCAN, Level.INFO, "扫描完成"),
    SCAN_NO_MATCH(Stage.SCAN, Level.WARN, "扫描没有匹配"),
    SCAN_AMBIGUOUS(Stage.SCAN, Level.WARN, "扫描有多个匹配"),
    SCAN_NOT_STORED(Stage.SCAN, Level.ERROR, "扫描结果未保存"),
    LINK_FAILED(Stage.DELIVERY, Level.WARN, "连接框架出错"),
    REQUEST_NOT_WRITTEN(Stage.DELIVERY, Level.WARN, "请求未发出"),
    CONFIG_NOT_SAVED(Stage.CONFIG, Level.WARN, "设置保存失败"),
    CONFIG_NOT_DELIVERED(Stage.DELIVERY, Level.WARN, "没有收到 BiliEnhancer 的保存确认"),
    MODULE_NOT_OPENED(Stage.DELIVERY, Level.WARN, "哔哩哔哩未能打开 BiliEnhancer"),
    REPORT_REJECTED(Stage.DELIVERY, Level.WARN, "收到无法识别的报告"),
    REPORT_NOT_STORED(Stage.DELIVERY, Level.ERROR, "报告未能写入存储"),
    REPORT_UNDELIVERED(Stage.DELIVERY, Level.WARN, "报告未确认送达"),

    FEED_UNREADABLE(Stage.RULE, Level.WARN, "列表参数不可读"),
    FEED_EMPTY(Stage.RULE, Level.INFO, "列表为空"),
    FEED_NO_MATCH(Stage.RULE, Level.INFO, "非空列表，未识别出广告"),
    FEED_CARDS_SEEN(Stage.RULE, Level.INFO, "检查的卡片"),
    FEED_CARDS_REMOVED(Stage.RULE, Level.INFO, "移除整卡"),
    FEED_BANNERS_REMOVED(Stage.RULE, Level.INFO, "移除过子项的轮播卡"),
    FEED_REWRITTEN(Stage.RULE, Level.INFO, "返回改写后的列表"),
    FEED_RESTORED(Stage.RULE, Level.INFO, "还原标题和封面的卡片"),
    FEED_REFILL_ASKED(Stage.RULE, Level.INFO, "请求补充卡片"),
    FEED_REFILL_FAILED(Stage.RULE, Level.WARN, "补充请求没有可用结果"),
    FEED_REFILLED(Stage.RULE, Level.INFO, "补回的卡片"),

    SPONSOR_LOOKUP(Stage.ACTION, Level.INFO, "开始查询片段"),
    SPONSOR_SERVER_FAILED(Stage.ACTION, Level.WARN, "一台服务器请求失败"),
    SPONSOR_RECOVERED(Stage.ACTION, Level.INFO, "重试后查询成功"),
    SPONSOR_LOOKUP_FAILED(Stage.ACTION, Level.WARN, "查询失败"),
    SPONSOR_LOOKUP_DROPPED(Stage.ACTION, Level.INFO, "切换视频，放弃查询"),
    SPONSOR_NO_SEGMENTS(Stage.ACTION, Level.INFO, "没有片段标注"),
    SPONSOR_FOUND(Stage.ACTION, Level.INFO, "查到片段"),
    SPONSOR_DURATION_MATCHED(Stage.ACTION, Level.INFO, "时长匹配的片段"),
    SPONSOR_AUTO(Stage.ACTION, Level.INFO, "设为自动跳过"),
    SPONSOR_MANUAL(Stage.ACTION, Level.INFO, "设为手动跳过"),
    SPONSOR_SKIP_DECIDED(Stage.ACTION, Level.INFO, "决定自动跳过"),
    SPONSOR_PROMPTED(Stage.ACTION, Level.INFO, "显示手动跳过按钮"),
    SPONSOR_PROMPT_HIDDEN(Stage.ACTION, Level.WARN, "没有可显示按钮的页面"),
    SPONSOR_MANUAL_CHOSEN(Stage.ACTION, Level.INFO, "点了跳过按钮"),
    SPONSOR_SEEK_DONE(Stage.ACTION, Level.INFO, "播放器已接受跳转"),
    SPONSOR_SEEK_FAILED(Stage.ACTION, Level.WARN, "已请求跳转，播放器返回失败"),
    SPONSOR_UNDONE(Stage.ACTION, Level.INFO, "撤销跳过"),

    REGION_ASKED(Stage.ACTION, Level.INFO, "向解析服务器请求视频流"),
    REGION_FOUND(Stage.ACTION, Level.INFO, "解析服务器给出视频流"),
    REGION_NOT_FOUND(Stage.ACTION, Level.WARN, "解析服务器都没有可用的视频流"),
    REGION_NO_SERVER(Stage.ACTION, Level.WARN, "这个地区未设置解析服务器"),

    CACHE_PLAYED(Stage.ACTION, Level.INFO, "缓存被拒，改用播放请求取得视频流"),
    CACHE_NOT_PLAYED(Stage.ACTION, Level.WARN, "缓存被拒，播放请求也没有完整视频流"),

    DOWNLOAD_STARTED(Stage.ACTION, Level.INFO, "开始下载视频"),
    DOWNLOAD_DONE(Stage.ACTION, Level.INFO, "视频下载完成"),
    DOWNLOAD_FAILED(Stage.ACTION, Level.WARN, "视频下载失败"),
}

/** Where an event came from. Every part is a name the module's own code has, never one from a request or the person. */
data class EventSource(val feature: String? = null, val rule: Int? = null, val point: String? = null)

/** Gets told what happens where it happens. It must not throw, block or log. */
fun interface DiagnosticSink {
    fun emit(code: EventCode, source: EventSource, error: Throwable?)

    /** What failed at [point] works now. */
    fun recovered(point: String) = Unit

    companion object {
        val NONE = DiagnosticSink { _, _, _ -> }
    }
}

/**
 * One kind of event of one run, which happened [count] times. [first], [last] and [recovered] are milliseconds since the process
 * started, by a clock that only goes forward. [error] is the first one, without frames when the report's [Diagnostics.thrown] has them.
 */
data class EventRecord(
    val code: EventCode,
    val source: EventSource,
    val count: Long,
    val first: Long,
    val last: Long,
    val recovered: Long? = null,
    val error: Thrown? = null,
)

/**
 * The events of one run, the same ones merged, at most [limit] kinds. When full, what recovered gives way first, then what is only
 * information, and never the failures that came first. [clock] gives the milliseconds since the process started.
 */
class EventLog(
    private val clock: () -> Long,
    private val redact: (String) -> String = { Redact.message(it) },
    private val limit: Int = MAX_KINDS,
) : DiagnosticSink {
    private data class Key(val code: EventCode, val source: EventSource, val type: Class<*>?)

    private class Group(val key: Key, val first: Long, val error: Thrown?) {
        var count = 0L
        var last = first
        var recovered: Long? = null
    }

    /** Oldest first. A group that recovered leaves [open], so that the same failure later counts as a new one. */
    private val groups = ArrayList<Group>()
    private val open = HashMap<Key, Group>()

    /** Events with no place in [records]. */
    var dropped = 0L
        @Synchronized get
        private set

    /** Told after an event, on the thread it happened on. `urgent` is the first of a kind that switched something off. */
    @Volatile var onChange: (urgent: Boolean) -> Unit = {}

    override fun emit(code: EventCode, source: EventSource, error: Throwable?) {
        val urgent = try {
            add(code, source, error)
        } catch (_: Throwable) {
            synchronized(this) { dropped++ }
            false
        }
        tell(urgent)
    }

    @Synchronized
    private fun add(code: EventCode, source: EventSource, error: Throwable?): Boolean {
        val key = Key(code, source, error?.javaClass)
        val now = clock()
        // What keeps failing and working again has its first failure and one for all that came after.
        if (key !in open) groups.filter { it.key == key }.takeIf { it.size > 1 }?.last()?.let {
            it.recovered = null
            open[key] = it
        }
        open[key]?.let {
            it.count++
            it.last = now
            return false
        }
        if (groups.size >= limit && !makeRoom()) {
            dropped++
            return false
        }
        val group = Group(key, now, error?.let { thrown(code, source, it) }).also { it.count = 1 }
        groups.add(group)
        open[key] = group
        return code.level == Level.ERROR
    }

    /** What the router and the start steps keep in full elsewhere is kept without its trace here. */
    private fun thrown(code: EventCode, source: EventSource, error: Throwable): Thrown =
        Thrown.of(source.point ?: source.feature ?: code.stage.title, error, redact)
            .let { if (source.feature != null || code == EventCode.START_STEP_FAILED) it.copy(frames = emptyList()) else it }

    private fun makeRoom(): Boolean {
        val gone = groups.firstOrNull { it.recovered != null } ?: groups.firstOrNull { it.key.code.level == Level.INFO } ?: return false
        groups.remove(gone)
        open.remove(gone.key, gone)
        dropped += gone.count
        return true
    }

    override fun recovered(point: String) {
        val any = synchronized(this) {
            val now = clock()
            val fixed = open.values.filter { it.key.source.point == point && it.key.code.level != Level.INFO }
            for (group in fixed) {
                group.recovered = now
                open.remove(group.key)
            }
            fixed.isNotEmpty()
        }
        if (any) tell(false)
    }

    @Synchronized
    fun records(): List<EventRecord> = groups.map { EventRecord(it.key.code, it.key.source, it.count, it.first, it.last, it.recovered, it.error) }

    /** For [Diagnostics.omitted]. */
    fun omitted(): Map<String, Int?> = dropped.let { if (it > 0) mapOf(DiagnosticsCodec.EVENT to it.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) else emptyMap() }

    private fun tell(urgent: Boolean) {
        try {
            onChange(urgent)
        } catch (_: Throwable) {
            synchronized(this) { dropped++ }
        }
    }

    companion object {
        const val MAX_KINDS = 32
    }
}

/** How long a pass over the hook points took. [point] is one of its slowest, null for the whole pass. */
data class Timing(val pass: Pass, val point: String?, val micros: Long) {
    enum class Pass(val title: String) {
        /** Before Bilibili's application exists, on its main thread. */
        FIRST("启动时安装"),

        /** Once startup is over, in the background. */
        LATE("后台补装"),

        /** Asked for, or after new locations. */
        RESCAN("重新扫描"),
    }

    companion object {
        const val SLOW_MICROS = 10_000L
        const val SLOWEST = 3
    }
}
