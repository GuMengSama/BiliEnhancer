package io.github.bilienhancer.core

import java.util.concurrent.atomic.AtomicInteger

/**
 * Where a rule or a helper says which branch it took. It costs a lock and an addition, so a caller on a hot path adds up first and
 * notes a list or a lookup, never a frame. Only counts: no title, link or id of anything.
 */
object Trail {
    fun interface Recorder {
        /** [operation] ties the notes of one request, its answer and what came of it together, 0 for none. */
        fun note(feature: String, code: EventCode, count: Int, operation: Int)
    }

    @Volatile var recorder: Recorder? = null

    private val operations = AtomicInteger()

    /** A number for one request and what comes of it, only good in this process. */
    fun operation(): Int = operations.incrementAndGet()

    fun note(feature: String, code: EventCode, count: Int = 1, operation: Int = 0) {
        if (count <= 0) return
        try {
            recorder?.note(feature, code, count, operation)
        } catch (_: Throwable) {
            // The log may miss something, the feature must not.
        }
    }
}

/** How often [feature] took the branch [code] in one run. [first] and [last] are milliseconds since the process started. */
data class Branch(val feature: String, val code: EventCode, val count: Long, val first: Long, val last: Long)

/** One of the latest notes, [at] milliseconds since the process started. The same code of the same [operation] within a second is one. */
data class Moment(val at: Long, val feature: String, val code: EventCode, val count: Long, val operation: Int = 0)

/**
 * The [branches] a run took, with their totals, and the [limit] latest [moments] in order. Both stay small however long the run is.
 * [clock] gives the milliseconds since the process started, and [onNote] is told after each note, on the thread it came from.
 */
class BranchLog(private val clock: () -> Long, private val limit: Int = MAX_MOMENTS, private val onNote: () -> Unit = {}) : Trail.Recorder {
    private class Total(val first: Long) {
        var count = 0L
        var last = first
    }

    private val totals = LinkedHashMap<Pair<String, EventCode>, Total>()
    private val latest = ArrayDeque<Moment>()

    override fun note(feature: String, code: EventCode, count: Int, operation: Int) {
        synchronized(this) {
            val now = clock()
            totals.getOrPut(feature to code) { Total(now) }.let {
                it.count += count
                it.last = now
            }
            val same = latest.indexOfLast { it.code == code && it.operation == operation && it.feature == feature }
            if (same >= 0 && now - latest[same].at < MERGE_MS) {
                latest[same] = latest[same].let { it.copy(count = it.count + count) }
            } else {
                if (latest.size >= limit) latest.removeFirst()
                latest.addLast(Moment(now, feature, code, count.toLong(), operation))
            }
        }
        onNote()
    }

    @Synchronized
    fun branches(): List<Branch> = totals.map { (of, total) -> Branch(of.first, of.second, total.count, total.first, total.last) }

    @Synchronized
    fun moments(): List<Moment> = latest.toList()

    companion object {
        const val MAX_MOMENTS = 48
        private const val MERGE_MS = 1_000L
    }
}
