package io.github.bilienhancer.core

import java.io.IOException
import org.json.JSONArray
import org.json.JSONException

/** How one request to a server ended. */
sealed interface Reply {
    /** A reply with segment data: a non-empty JSON array. */
    data class Found(val body: String) : Reply

    /** A bucket containing the requested video, without usable marks for the requested page. */
    data class NoMatch(val body: String) : Reply

    /** The server answered that nothing is marked: HTTP 404, or an empty JSON array. */
    data object Empty : Reply

    /** No usable answer: an I/O error, an unexpected HTTP code, or a body that is not a JSON array. */
    data class Failed(val error: Exception) : Reply

    companion object {
        /** Classifies HTTP [code]. [body] is read only for 200, and may throw [IOException]. */
        fun of(code: Int, body: () -> String): Reply =
            of(code, { videos, text -> if (videos.length() == 0) Empty else Found(text) }, body)

        internal fun of(code: Int, classify: (JSONArray, String) -> Reply, body: () -> String): Reply = when (code) {
            200 -> try {
                val text = body()
                classify(JSONArray(text), text)
            } catch (e: IOException) {
                Failed(e)
            } catch (e: JSONException) {
                Failed(IOException("reply is not a JSON array", e))
            }
            404 -> Empty
            else -> Failed(IOException("HTTP $code"))
        }
    }
}

/** What the driver of a [Hedge] does next. */
sealed interface HedgeAction {
    /** Send a request to [server], and restart the hedge timer. */
    data class Launch(val server: String) : HedgeAction

    /** Nothing to do until the next reply or the hedge timer. */
    data object Wait : HedgeAction

    /** The result: [body] from [server]. [found] is true when [body] holds segment data rather than an empty reply. */
    data class Done(val server: String, val body: String, val found: Boolean = body != "[]") : HedgeAction

    /** Every request failed: throw [error], the last one. */
    data class Fail(val error: Exception) : HedgeAction
}

/**
 * Decides which of [candidates] to ask, and when, for one lookup, keeping at most [maxInFlight] concurrent requests.
 * Asks the first; asks the next when the hedge timer fires with no decision since the last launch (and a slot is free),
 * or at once when a request fails, so a dead or slow server costs one hedge delay instead of a timeout while normally
 * only one request is sent. A [Reply.Found] wins at once. A [Reply.Empty] or [Reply.NoMatch] is held, and ends the launching: the held one
 * is the result when every launched request has finished, unless a Found comes first. Pure and thread-free: the driver
 * owns the threads and the clock, and feeds every event to one instance from one thread. Events after the decision are
 * ignored and answer [HedgeAction.Wait].
 */
class Hedge(
    private val candidates: List<String>,
    private val maxInFlight: Int = candidates.size,
) {
    init {
        require(candidates.isNotEmpty() && candidates.distinct().size == candidates.size) { "candidates $candidates" }
        require(maxInFlight >= 1) { "maxInFlight $maxInFlight" }
    }

    private var launched = 0
    private var inFlight = 0
    private var held: HedgeAction.Done? = null
    private var lastError: Exception? = null
    private var decided = false

    fun start(): HedgeAction {
        check(launched == 0) { "started twice" }
        return launch()
    }

    /** The hedge delay passed since the last launch. */
    fun hedgeTimer(): HedgeAction =
        if (decided || held != null || inFlight >= maxInFlight) HedgeAction.Wait else launchNext()

    /** The request to [server], one of those launched, ended with [reply]. */
    fun replied(server: String, reply: Reply): HedgeAction {
        if (decided) return HedgeAction.Wait
        require(server in candidates.take(launched)) { "$server was not launched" }
        inFlight--
        when (reply) {
            is Reply.Found -> return decide(HedgeAction.Done(server, reply.body))
            Reply.Empty -> if (held == null) held = HedgeAction.Done(server, "[]", found = false)
            is Reply.NoMatch -> if (held == null || held?.body == "[]") {
                held = HedgeAction.Done(server, reply.body, found = false)
            }
            is Reply.Failed -> lastError = reply.error
        }
        val empty = held
        return when {
            empty != null -> if (inFlight == 0) decide(empty) else HedgeAction.Wait
            launched < candidates.size && inFlight < maxInFlight -> launch()
            inFlight == 0 -> decide(HedgeAction.Fail(checkNotNull(lastError)))
            else -> HedgeAction.Wait
        }
    }

    private fun launchNext(): HedgeAction = if (launched < candidates.size) launch() else HedgeAction.Wait

    private fun launch(): HedgeAction {
        inFlight++
        return HedgeAction.Launch(candidates[launched++])
    }

    private fun decide(action: HedgeAction): HedgeAction {
        decided = true
        return action
    }
}
