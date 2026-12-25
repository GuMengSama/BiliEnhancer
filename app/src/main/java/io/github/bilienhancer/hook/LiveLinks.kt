package io.github.bilienhancer.hook

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import io.github.bilienhancer.core.LAUNCH_ID
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.isSearchedWord
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method

/**
 * A live room opened from a search result has the searched word in its link as [LAUNCH_ID], and sends it with all its events
 * and watch heartbeats. While [isOn] the word leaves the link before the room reads it, and the room uses its default ID.
 * An open room gets the next link as a new Intent.
 */
internal fun guardLiveLinks(xposed: XposedInterface, log: Logger, isOn: () -> Boolean) {
    fun guard(target: Method, link: (List<Any?>) -> Intent?) = xposed.hook(target).intercept { chain ->
        try {
            if (isOn()) link(chain.args)?.dropSearchedWord((chain.getArg(0) as Activity).javaClass)
        } catch (t: Throwable) {
            log.warn("live links: could not read a link", t)
        }
        chain.proceed()
    }
    val calls = Instrumentation::class.java
    guard(calls.getMethod("callActivityOnCreate", Activity::class.java, Bundle::class.java)) { (it[0] as Activity).intent }
    // The one the system calls differs by Android version and may have the public one built in.
    for (next in calls.methods.filter { it.name == "callActivityOnNewIntent" }) guard(next) { it[1] as Intent? }
}

/**
 * Only a live [page]'s extras are read. Reading any unpacks them all, which up to Android 12 loses them when a page
 * that takes another app's extras has not set their class loader yet.
 */
private fun Intent.dropSearchedWord(page: Class<*>) {
    val live = data?.host.orEmpty().contains("live", ignoreCase = true) || page.name.contains("live", ignoreCase = true)
    if (!live) return
    data?.withoutSearchedWord()?.let { setDataAndType(it, type) }
    if (isSearchedWord(getStringExtra(LAUNCH_ID))) removeExtra(LAUNCH_ID)
}

/** This link without its searched word, or null when it has none. */
private fun Uri.withoutSearchedWord(): Uri? {
    if (!isHierarchical || !isSearchedWord(getQueryParameter(LAUNCH_ID))) return null
    val query = encodedQuery.orEmpty().split('&').filterNot { it.substringBefore('=') == LAUNCH_ID }.joinToString("&")
    return buildUpon().encodedQuery(query).build()
}
