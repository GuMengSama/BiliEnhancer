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

/**
 * A live room opened from a search result has the searched word in its link as [LAUNCH_ID], and sends it with all its events
 * and watch heartbeats. While [isOn] the word leaves the link before the room reads it, and the room uses its default ID.
 */
internal fun guardLiveLinks(xposed: XposedInterface, log: Logger, isOn: () -> Boolean) {
    val create = Instrumentation::class.java.getMethod("callActivityOnCreate", Activity::class.java, Bundle::class.java)
    xposed.hook(create).intercept { chain ->
        try {
            if (isOn()) (chain.getArg(0) as? Activity)?.intent?.dropSearchedWord()
        } catch (t: Throwable) {
            log.warn("live links: could not read a link", t)
        }
        chain.proceed()
    }
}

internal fun Intent.dropSearchedWord() {
    data?.withoutSearchedWord()?.let { setDataAndType(it, type) }
    if (isSearchedWord(getStringExtra(LAUNCH_ID))) removeExtra(LAUNCH_ID)
}

/** This link without its searched word, or null when it has none. */
private fun Uri.withoutSearchedWord(): Uri? {
    if (!isHierarchical || !isSearchedWord(getQueryParameter(LAUNCH_ID))) return null
    val query = encodedQuery.orEmpty().split('&').filterNot { it.substringBefore('=') == LAUNCH_ID }.joinToString("&")
    return buildUpon().encodedQuery(query).build()
}
