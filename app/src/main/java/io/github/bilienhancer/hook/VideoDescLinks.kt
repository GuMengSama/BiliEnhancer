package io.github.bilienhancer.hook

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import io.github.bilienhancer.core.Logger
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** One clickable inline link appended to the video detail description TextView. */
internal class DescLinkEntry(
    val label: String,
    val isEnabled: () -> Boolean,
    val onClick: (Activity) -> Unit,
)

/**
 * Appends clickable inline links (such as 「视频数据」「下载视频」「AI 总结」「空降助手」) to the video description
 * TextView inside video detail activities through a single shared hook and touch listener.
 *
 * Uses a non-invasive touch listener that only consumes taps landing inside an appended link span, leaving
 * Bilibili's own expand/collapse, click listeners, and long-press text selection untouched. Installed lazily on
 * Android's `TextView.setText(CharSequence, BufferType)` only once at least one entry is enabled.
 */
internal class VideoDescLinks(
    private val xposed: XposedInterface,
    private val log: Logger,
    private val entries: List<DescLinkEntry>,
) {
    private val attempted = AtomicBoolean(false)
    private val descIdCache = ConcurrentHashMap<Int, Boolean>()
    private val detailClassCache = WeakHashMap<Class<*>, Boolean>()
    private val decoratedPerActivity = WeakHashMap<Activity, WeakReference<TextView>>()

    private fun anyEnabled(): Boolean = entries.any { it.isEnabled() }

    fun ensureInstalled() {
        if (!anyEnabled()) return
        // One-shot install attempt: do not retry and spam warnings on every config change if hooking fails.
        if (!attempted.compareAndSet(false, true)) return
        try {
            val method = TextView::class.java.getMethod(
                "setText",
                CharSequence::class.java,
                TextView.BufferType::class.java,
            )
            xposed.hook(method).intercept { chain ->
                if (!anyEnabled()) return@intercept chain.proceed()
                val rewritten = tryRewrite(chain.thisObject as? TextView, chain.args.firstOrNull() as? CharSequence)
                if (rewritten != null) {
                    chain.proceed(arrayOf(rewritten, chain.args[1]))
                } else {
                    chain.proceed()
                }
            }
            log.info("video desc: description link hook installed")
        } catch (t: Throwable) {
            log.warn("video desc: failed to install description link hook", t)
        }
    }

    private fun tryRewrite(tv: TextView?, text: CharSequence?): CharSequence? {
        if (tv == null || text == null || tv.id == View.NO_ID) return null
        val active = entries.filter { it.isEnabled() }
        if (active.isEmpty()) return null
        val activity = unwrapActivity(tv.context) ?: return null
        if (!isVideoDetailActivity(activity)) return null
        if (!isDescriptionView(tv)) return null
        if (!claimForActivity(activity, tv)) return null
        val raw = text.toString()
        if (raw.isBlank()) return null
        if ((text as? Spanned)?.getSpans(0, text.length, LinkMarkerSpan::class.java)?.isNotEmpty() == true) return null
        if (raw.contains(SENTINEL)) return null

        installSpanTouchListener(tv)
        val builder = SpannableStringBuilder(text).append("\n\n").append(SENTINEL).append(" ")
        active.forEachIndexed { index, entry ->
            if (index > 0) builder.append("  |  ")
            val link = SpannableString(entry.label).apply {
                setSpan(LinkMarkerSpan(entry), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(LINK_COLOR), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            builder.append(link)
        }
        builder.append(" ")
        return builder
    }

    /** At most one decorated description view per detail activity to guard against unrelated rows sharing an id. */
    private fun claimForActivity(activity: Activity, tv: TextView): Boolean = synchronized(decoratedPerActivity) {
        val current = decoratedPerActivity[activity]?.get()
        when {
            current == null || !current.isAttachedToWindow -> {
                decoratedPerActivity[activity] = WeakReference(tv)
                true
            }
            current === tv -> true
            else -> false
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun installSpanTouchListener(tv: TextView) {
        if (tv.getTag(TAG_KEY) === TOUCH_TAG) return
        tv.setTag(TAG_KEY, TOUCH_TAG)
        var downSpan: LinkMarkerSpan? = null
        tv.setOnTouchListener { view, event ->
            if (!anyEnabled()) return@setOnTouchListener false
            val textView = view as? TextView ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downSpan = spanAtTouch(textView, event)
                    downSpan != null
                }
                MotionEvent.ACTION_UP -> {
                    val pressed = downSpan
                    downSpan = null
                    val hit = if (pressed != null) spanAtTouch(textView, event) else null
                    if (pressed != null && hit === pressed && pressed.entry.isEnabled()) {
                        unwrapActivity(textView.context)?.let(pressed.entry.onClick)
                        true
                    } else {
                        false
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    downSpan = null
                    false
                }
                else -> downSpan != null
            }
        }
    }

    private fun spanAtTouch(tv: TextView, event: MotionEvent): LinkMarkerSpan? {
        val spanned = tv.text as? Spanned ?: return null
        val layout = tv.layout ?: return null
        val x = (event.x - tv.totalPaddingLeft + tv.scrollX).toInt()
        val y = (event.y - tv.totalPaddingTop + tv.scrollY).toInt()
        if (x < 0 || y < 0 || y > layout.height) return null
        val line = layout.getLineForVertical(y)
        if (x > layout.getLineRight(line)) return null
        val offset = layout.getOffsetForHorizontal(line, x.toFloat())
        return spanned.getSpans(offset, offset, LinkMarkerSpan::class.java).firstOrNull()
    }

    private fun isDescriptionView(tv: TextView): Boolean {
        val id = tv.id
        descIdCache[id]?.let { return it }
        val resName = runCatching { tv.resources.getResourceEntryName(id).lowercase() }.getOrNull() ?: return false
        val matched = resName in ALLOWED_DESC_RES_NAMES
        descIdCache[id] = matched
        return matched
    }

    private fun isVideoDetailActivity(activity: Activity): Boolean = synchronized(detailClassCache) {
        detailClassCache.getOrPut(activity.javaClass) {
            val name = activity.javaClass.name
            name.contains("VideoDetail", ignoreCase = true) ||
                name.contains("UnitedBizDetailsActivity", ignoreCase = true)
        }
    }

    private class LinkMarkerSpan(val entry: DescLinkEntry)

    private companion object {
        const val TAG_KEY = 0x5342_454E
        const val SENTINEL = "\u200B"
        val TOUCH_TAG = Any()
        val LINK_COLOR = Color.parseColor("#FB7299")

        private val ALLOWED_DESC_RES_NAMES = setOf(
            "desc",
            "tv_desc",
            "expandable_desc",
            "video_desc",
            "tv_description",
            "intro_desc",
            "ugc_desc",
            "archive_desc",
            "detail_desc",
            "desc_text",
            "desc_content",
            "video_detail_desc",
        )
    }
}
