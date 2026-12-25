package io.github.bilienhancer.hook

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Parcelable
import io.github.bilienhancer.core.LAUNCH_ID
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.isSearchedWord
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method

/** The package of the pages that show any KMP screen, the new live room among them. */
private const val VERTEX_PAGES = "kntr.common.compose.launcher."

/** The two extras that hold the link of the screen in [VERTEX_PAGES]: as a string, and in a Parcelable made of that string. */
private const val VERTEX_LINK = "blrouter.pureurl"
private const val VERTEX_SOURCE = "kntr:vertex_source"

/** The parameter of the new live room's link that holds the whole link it was redirected from. */
private const val ORIGIN_LINK = "_kntr_live_origin_url"

/**
 * A live room opened from a search result has the searched word in its link as [LAUNCH_ID], and sends it with all its events
 * and watch heartbeats. While [isOn] the word leaves the link before the room reads it, and the room uses its default ID.
 * The new KMP room, off by default in 9.25.0, gets its link in the extras instead ([VERTEX_PAGES]). An open room gets the next link as a new Intent.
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
    if (page.name.startsWith(VERTEX_PAGES)) dropSearchedWordFromExtras(page.classLoader)
    if (data?.isLive != true && !page.name.contains("live", ignoreCase = true)) return
    data?.withoutSearchedWord()?.let { setDataAndType(it, type) }
    if (isSearchedWord(getStringExtra(LAUNCH_ID))) removeExtra(LAUNCH_ID)
}

/** The page has no other sign of being live than the link in its extras, so that is read from a copy, which leaves them packed. */
private fun Intent.dropSearchedWordFromExtras(loader: ClassLoader?) {
    val copy = extras ?: return
    copy.classLoader = loader
    val link = copy.getString(VERTEX_LINK)?.let(Uri::parse)?.takeIf { it.isLive }?.withoutSearchedWord()?.toString() ?: return
    @Suppress("DEPRECATION") val source = copy.getParcelable<Parcelable>(VERTEX_SOURCE)
        ?.let { it.javaClass.getConstructor(String::class.java).newInstance(link) as Parcelable }
    setExtrasClassLoader(loader)
    putExtra(VERTEX_LINK, link)
    if (source != null) putExtra(VERTEX_SOURCE, source)
}

private val Uri.isLive get() = host.orEmpty().contains("live", ignoreCase = true)

/** This link without its searched word, also in its [ORIGIN_LINK], or null when it has none. */
private fun Uri.withoutSearchedWord(): Uri? {
    if (!isHierarchical) return null
    val old = encodedQuery ?: return null
    val query = old.split('&').mapNotNull { part ->
        when (part.substringBefore('=')) {
            LAUNCH_ID -> part.takeUnless { isSearchedWord(getQueryParameter(LAUNCH_ID)) }
            ORIGIN_LINK -> Uri.parse(getQueryParameter(ORIGIN_LINK)).withoutSearchedWord()?.let { "$ORIGIN_LINK=${Uri.encode("$it")}" } ?: part
            else -> part
        }
    }.joinToString("&")
    return if (query == old) null else buildUpon().encodedQuery(query).build()
}
