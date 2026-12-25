package io.github.bilienhancer.hook

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.text.Layout
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.TextView
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.VideoEntries
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/** One entry of the module in a video page. [icon] names one of Bilibili's own, for the new page's 更多 panel. */
internal class DescLinkEntry(
    val label: String,
    val icon: String,
    val isEnabled: () -> Boolean,
    val onClick: (Activity) -> Unit,
)

/**
 * Appends clickable inline links (such as 「视频数据」「下载视频」「AI 总结」「空降助手」) to the video description
 * TextView inside video detail activities, and to the 更多 panel of the new page. The same hook handles the
 * full-video badge on the title.
 *
 * Uses a non-invasive touch listener that only consumes taps landing inside an appended link span, leaving
 * Bilibili's own expand/collapse, click listeners, and long-press text selection untouched.
 */
internal class VideoDescLinks(
    log: Logger,
    private val entries: List<DescLinkEntry>,
    private val titleBadge: SponsorTitleBadge,
) : VideoEntries {
    private val menu = NewPageMenu(log, entries)
    private val fullMenu = NewPageFullMenu(NewPageReader(log), entries)
    private val viewKinds = ConcurrentHashMap<Int, Kind>()
    private val detailClassCache = WeakHashMap<Class<*>, Boolean>()
    private val decoratedPerActivity = WeakHashMap<Activity, WeakReference<TextView>>()

    override fun addTo(menu: Any) = this.menu.addTo(menu)

    override fun open(click: Any, item: Any): Boolean = menu.open(click, item)

    override fun fullMenu(settings: Any, close: Any) = fullMenu.opened(settings, close)

    override fun fullMenuContent(layout: Class<*>, content: Any): Any? = fullMenu.withEntries(layout, content)

    override fun rewrite(view: Any, text: CharSequence): CharSequence? {
        val tv = view as TextView
        if (tv.id == View.NO_ID) return null
        val kind = viewKind(tv)
        if (kind == Kind.OTHER) return null
        val activity = unwrapActivity(tv.context) ?: return null
        if (!isVideoDetailActivity(activity)) return null
        if (kind == Kind.TITLE) return runCatching { titleBadge.bind(activity, tv, text) }.getOrNull()
        val active = entries.filter { it.isEnabled() }
        if (active.isEmpty()) return null
        val raw = text.toString()
        if (raw.isBlank()) return null
        if ((text as? Spanned)?.getSpans(0, text.length, LinkMarkerSpan::class.java)?.isNotEmpty() == true) return null
        if (raw.contains(SENTINEL)) return null
        if (!claimForActivity(activity, tv)) return null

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
        val previous = runCatching {
            val info = View::class.java.getDeclaredField("mListenerInfo").apply { isAccessible = true }.get(tv)
                ?: return@runCatching null
            info.javaClass.getDeclaredField("mOnTouchListener").apply { isAccessible = true }.get(info) as? View.OnTouchListener
        }.getOrNull()
        tv.setTag(TAG_KEY, TOUCH_TAG)
        val slop = ViewConfiguration.get(tv.context).scaledTouchSlop.toFloat()
        var downSpan: LinkMarkerSpan? = null
        var downX = 0f
        var downY = 0f
        var moved = false
        fun outsideSlop(touchX: Float, touchY: Float): Boolean {
            val deltaX = touchX - downX
            val deltaY = touchY - downY
            return deltaX * deltaX + deltaY * deltaY > slop * slop
        }
        tv.setOnTouchListener { view, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                downSpan = spanAtTouch(tv, event)?.takeIf { it.entry.isEnabled() }
                downX = event.x
                downY = event.y
                moved = false
            }
            val pressed = downSpan ?: return@setOnTouchListener previous?.onTouch(view, event) ?: false
            moved = moved || event.pointerCount != 1 || outsideSlop(event.x, event.y) ||
                (0 until event.historySize).any { outsideSlop(event.getHistoricalX(it), event.getHistoricalY(it)) }
            when (event.actionMasked) {
                MotionEvent.ACTION_UP -> {
                    downSpan = null
                    val elapsed = event.eventTime - event.downTime
                    if (!moved && elapsed in 0L until ViewConfiguration.getLongPressTimeout().toLong() &&
                        pressed.entry.isEnabled() && spanAtTouch(tv, event) === pressed
                    ) {
                        unwrapActivity(tv.context)?.let(pressed.entry.onClick)
                    }
                }
                MotionEvent.ACTION_CANCEL -> downSpan = null
            }
            true
        }
    }

    private fun spanAtTouch(tv: TextView, event: MotionEvent): LinkMarkerSpan? {
        val spanned = tv.text as? Spanned ?: return null
        val layout = tv.layout ?: return null
        val touchX = event.x - tv.totalPaddingLeft + tv.scrollX
        val touchY = event.y - tv.totalPaddingTop + tv.scrollY
        if (touchY < 0 || touchY >= layout.height) return null
        val line = layout.getLineForVertical(touchY.toInt())
        if (touchX < layout.getLineLeft(line) || touchX > layout.getLineRight(line)) return null
        val offset = layout.getOffsetForHorizontal(line, touchX)
        val lineStart = layout.getLineStart(line)
        val lineEnd = layout.getLineEnd(line)
        val hiddenStart = lineStart + layout.getEllipsisStart(line)
        val hiddenEnd = hiddenStart + layout.getEllipsisCount(line)
        return spanned.getSpans(offset, offset, LinkMarkerSpan::class.java).firstOrNull { span ->
            var start = maxOf(lineStart, spanned.getSpanStart(span))
            var end = minOf(lineEnd, spanned.getSpanEnd(span))
            if (hiddenEnd > hiddenStart) {
                when {
                    offset <= hiddenStart -> end = minOf(end, hiddenStart)
                    offset >= hiddenEnd -> start = maxOf(start, hiddenEnd)
                    else -> return@firstOrNull false
                }
            }
            if (start >= end) return@firstOrNull false
            val left = layout.getPrimaryHorizontal(start)
            val right = when {
                layout.getLineForOffset(end) == line -> layout.getPrimaryHorizontal(end)
                layout.getParagraphDirection(line) == Layout.DIR_RIGHT_TO_LEFT -> layout.getLineLeft(line)
                else -> layout.getLineRight(line)
            }
            touchX in minOf(left, right)..maxOf(left, right)
        }
    }

    private enum class Kind { TITLE, DESCRIPTION, OTHER }

    private fun viewKind(tv: TextView): Kind {
        val id = tv.id
        viewKinds[id]?.let { return it }
        val name = runCatching { tv.resources.getResourceEntryName(id).lowercase() }.getOrNull() ?: return Kind.OTHER
        val kind = when (name) {
            "title" -> Kind.TITLE
            in ALLOWED_DESC_RES_NAMES -> Kind.DESCRIPTION
            else -> Kind.OTHER
        }
        viewKinds[id] = kind
        return kind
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
        const val SENTINEL = "\u200B\u2060\u200B"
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
