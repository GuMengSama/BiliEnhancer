package io.github.bilienhancer.core

import java.security.SecureRandom

/**
 * Which snapshot a report is. [run] is made once per process start and [report] once per snapshot, which keeps it when it is
 * sent again. [seq] counts the snapshots of the run from 1, and [taken] is when it was made, in epoch milliseconds.
 */
data class Origin(val run: String, val report: String, val seq: Long, val taken: Long)

/** Random names for runs, reports and settings revisions. They say nothing about the device or the person. */
object Ids {
    /** Without the letters and digits that look alike, as a person may read one out. */
    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private const val LENGTH = 12
    private val random = SecureRandom()

    fun next(length: Int = LENGTH): String = buildString { repeat(length) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }

    /** [text] when it can be an id, as one from another process may be anything. */
    fun parse(text: String?): String? = text?.takeIf { it.length in 4..36 && it.all { c -> c in ALPHABET } }
}

/** What became of a report that was handed over. */
enum class Receipt(val wire: String) {
    /** It is on disk, so the sender may forget what it holds. */
    STORED("stored"),

    /** It could not be written. It is gone when the receiver's process ends. */
    MEMORY_ONLY("memory_only"),

    /** Sending it again changes nothing. */
    REJECTED("rejected"),

    /** No answer, or one that is not about this report, as from a module app from before receipts. */
    UNCONFIRMED("");

    companion object {
        /** What the reply to report [sent] says. */
        fun of(sent: String?, answered: String?, outcome: String?): Receipt =
            if (sent == null || sent != answered) UNCONFIRMED else entries.firstOrNull { it.wire.isNotEmpty() && it.wire == outcome } ?: UNCONFIRMED
    }
}

/** Why the system says a process ended, as [ActivityManager](https://developer.android.com/reference/android/app/ApplicationExitInfo#getReason()) names it. */
enum class ExitReason(val title: String, val isCrash: Boolean = false) {
    CRASH("崩溃（Java 异常）", isCrash = true),
    CRASH_NATIVE("崩溃（原生代码）", isCrash = true),
    ANR("无响应（ANR）", isCrash = true),
    INITIALIZATION_FAILURE("启动失败", isCrash = true),
    LOW_MEMORY("内存不足被回收"),
    EXCESSIVE_RESOURCE_USAGE("占用资源过多被结束"),
    USER_REQUESTED("用户结束"),
    USER_STOPPED("用户停用"),
    PERMISSION_CHANGE("权限变更"),
    DEPENDENCY_DIED("依赖的进程退出"),
    EXIT_SELF("自行退出"),
    SIGNALED("收到信号退出，原因未知"),
    PACKAGE_UPDATED("应用更新"),
    PACKAGE_STATE_CHANGE("应用状态变更"),
    FREEZER("冻结期间被结束"),
    OTHER("系统结束"),
    UNKNOWN("系统未说明原因"),
}

/** One entry of the system's exit history. [pid] never leaves the device. */
data class ExitRecord(val process: String, val pid: Int, val at: Long, val reason: ExitReason)

/** How a past run ended. */
sealed interface RunExit {
    data class Known(val reason: ExitReason, val at: Long) : RunExit

    data class Unknown(val why: Why) : RunExit

    enum class Why(val title: String) {
        UNSUPPORTED("Android 10 不提供退出记录"),
        UNREADABLE("无法读取系统退出记录"),
        NONE("系统没有对应的退出记录"),
        AMBIGUOUS("有多条可能的退出记录，无法关联"),
    }

    companion object {
        /** A process is recorded as gone a moment after it is, and the clocks of the two entries are read apart. */
        private const val SLACK_MS = 2_000L

        /**
         * How the run of [process] with [pid] ended, that started at [started] and was followed by one that started at [next]. A pid
         * is given out again, so only a record between the two counts, and only when it is the single one.
         */
        fun match(process: String, pid: Int, started: Long, next: Long, records: List<ExitRecord>): RunExit {
            val fitting = records.filter { it.process == process && it.pid == pid && it.at >= started && it.at <= next + SLACK_MS }
            return when (fitting.size) {
                0 -> Unknown(Why.NONE)
                1 -> Known(fitting.single().reason, fitting.single().at)
                else -> Unknown(Why.AMBIGUOUS)
            }
        }
    }
}
