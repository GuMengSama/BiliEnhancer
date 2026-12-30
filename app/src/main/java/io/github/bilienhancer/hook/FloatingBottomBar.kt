package io.github.bilienhancer.hook

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.bilienhancer.core.Call
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Router
import io.github.bilienhancer.core.SettingsPoints
import io.github.bilienhancer.core.Spacing
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

internal fun View.named(name: String, within: View = this): View? {
    val id = resources.hostResourceId(name, "id", context.packageName)
    return if (id == 0) null else within.findViewById(id)
}

internal fun bindFloatingBottomBar(root: View, router: Router) {
    if (!router.live(Features.FLOATING_BOTTOM_BAR)) return
    try {
        val bar = root.named("bottom_navigation") ?: return
        if (bar.javaClass.name != "com.bilibili.lib.homepage.widget.TabHost") return
        val content = checkNotNull(root.named("content"))
        check(content.parent === bar.parent)
        val controller = FloatingBottomBar(
            bar, content, bar.named("container") as LinearLayout,
            checkNotNull(bar.named("bottom_tab_divider")), checkNotNull(bar.named("tab_background")), router,
        )
        bar.addOnAttachStateChangeListener(controller)
        if (bar.isAttachedToWindow) controller.onViewAttachedToWindow(bar)
    } catch (t: Throwable) {
        router.fail(Features.FLOATING_BOTTOM_BAR, t)
    }
}

private class FloatingBottomBar(
    private val bar: View,
    private val content: View,
    private val container: LinearLayout,
    private val divider: View,
    private val skin: View,
    private val router: Router,
) : View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
    private val density = bar.resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).roundToInt()
    private val height = dp(64)
    private val buttonSize = dp(48)
    private val margin = dp(12)
    private val gap = dp(Spacing.RELATED)
    private var active: Layout? = null
    private var dirty = true
    private val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> dirty = true }

    override fun onViewAttachedToWindow(v: View) {
        try {
            bar.viewTreeObserver.addOnPreDrawListener(this)
            container.addOnLayoutChangeListener(layoutListener)
            update()
        } catch (t: Throwable) {
            fail(t)
        }
    }

    override fun onViewDetachedFromWindow(v: View) {
        try {
            bar.viewTreeObserver.removeOnPreDrawListener(this)
            container.removeOnLayoutChangeListener(layoutListener)
            restore()
        } catch (t: Throwable) {
            router.fail(Features.FLOATING_BOTTOM_BAR, t)
        }
    }

    private fun fail(t: Throwable) {
        bar.removeOnAttachStateChangeListener(this)
        onViewDetachedFromWindow(bar)
        router.fail(Features.FLOATING_BOTTOM_BAR, t)
    }

    private fun restore() {
        val layout = active ?: return
        active = null
        layout.restore()
    }

    override fun onPreDraw(): Boolean = try {
        update()
    } catch (t: Throwable) {
        fail(t)
        true
    }

    private fun update(): Boolean {
        if (container.childCount == 0) {
            if (active == null) return true
            restore()
            return false
        }
        val layout = active ?: Layout().also {
            active = it
            it.install()
            router.decide(SettingsPoints.MAIN_FRAME_VIEW_CREATED, Call(emptyList(), Void.TYPE))
        }
        layout.keepBackground()
        if (dirty) {
            dirty = false
            val requested = bar.isLayoutRequested
            layout.arrange()
            // Only for a layout asked for here: waiting for the host's own could hold the frame back for ever.
            if (!requested && bar.isLayoutRequested) return false
        }
        layout.showSelection()
        layout.glass.onPreDraw()
        return true
    }

    private inner class Layout {
        private val params = bar.layoutParams as ViewGroup.MarginLayoutParams
        private val original = ViewGroup.MarginLayoutParams(params)
        private val alpha = bar.alpha
        private var line = divider.visibility
        private var skinned = false
        private val background = bar.background
        private val minHeight = container.minimumHeight
        private var color = container.background

        /** Since 9.26 a skin also fills the gesture area, with the bottom edge of the picture that the glass replaces. */
        private val edge = bar.named("home_garb_navigation_background", bar.rootView)
        private val theme = edge?.let { NightTheme(checkNotNull(bar.javaClass.classLoader)) }
        private val tabs = ArrayList<Tab>()
        private var selected = -1
        private var dropped = false
        private val flickSpeed = 200 * density
        private val swipe = TabSwipe(bar.context, ::follow, ::drop)
        private val selection = SelectionDrawable(dp(Spacing.TIGHT).toFloat())
        val glass = GlassDrawable(content, bar)

        fun install() {
            params.height = height
            params.leftMargin = margin
            params.rightMargin = margin
            params.bottomMargin = gap
            bar.layoutParams = params
            container.minimumHeight = height
            dirty = true
        }

        fun keepBackground() {
            val current = container.background
            // The host sets it with every theme and skin change, together with the divider and the skin's picture.
            if (current !== selection) {
                color = current
                line = divider.visibility
                skinned = skin.visibility == View.VISIBLE
                glass.color = if (skinned) behindLabels() else (current as? ColorDrawable)?.color?.or(Color.BLACK) ?: glass.color
                selection.showOn(glass.color)
                // Covered, not hidden: the window behind it is black, and the host sets its visibility with every inset change.
                edge?.foreground = ColorDrawable(if (theme?.isOn(bar.context) == true) DARK_GLASS else Color.WHITE)
                container.background = selection
            }
            if (bar.alpha != 1f) bar.alpha = 1f
            if (divider.visibility != View.GONE) divider.visibility = View.GONE
            if (skin.visibility != View.GONE) {
                skin.visibility = View.GONE
                // Since 9.26 the host drops the room it kept below the tabs for the picture without asking for their layout.
                container.requestLayout()
            }
            if (bar.background !== glass) bar.background = glass
        }

        /** A skin picks its label color for its own picture, which the glass replaces. */
        private fun behindLabels(): Int {
            for (i in 0 until container.childCount) {
                val tab = container.getChildAt(i)
                val label = tab.named("tab_text") as? TextView ?: continue
                if (label.visibility != View.VISIBLE || tab.isSelected) continue
                return if (Color.luminance(label.currentTextColor) > 0.5f) DARK_GLASS else Color.WHITE
            }
            return Color.WHITE
        }

        private fun follow(x: Float) {
            if (selected >= 0) selection.follow(x.coerceIn(tabs.first().center, tabs.last().center))
        }

        private fun drop(x: Float?, speed: Float) {
            // Also slides the highlight back when the page stays, as it does for the publish button.
            dropped = true
            bar.invalidate()
            if (x == null) return
            val current = tabs.indexOfFirst { !it.isButton && it.view.isSelected }
            val flick = if (abs(speed) < flickSpeed) 0 else speed.sign.toInt()
            val target = swipeTarget(tabs.map { it.center }, current, tabs.indexOfFirst { it.isButton }, x, flick)
            // A click on the open tab would refresh its page.
            if (target != current) tabs[target].open()
        }

        fun showSelection() {
            if (swipe.active) return
            var index = -1
            for (i in tabs.indices) if (!tabs[i].isButton && tabs[i].view.isSelected) index = i
            val tab = if (index < 0) null else tabs[index].view
            selection.moveTo(
                (tab?.left ?: 0).toFloat(), (tab?.right ?: 0).toFloat(),
                slide = selected >= 0 && index >= 0 && (dropped || index != selected),
            )
            dropped = false
            selected = index
        }

        fun arrange() {
            val count = container.childCount
            while (tabs.size > count) tabs.removeAt(tabs.lastIndex).restore()
            for (i in 0 until count) {
                val child = container.getChildAt(i)
                val old = tabs.getOrNull(i)
                if (old == null || old.view !== child || old.changedRole()) {
                    old?.restore()
                    val tab = Tab(child, swipe)
                    if (old == null) tabs.add(tab) else tabs[i] = tab
                    tab.install()
                }
                tabs[i].align()
            }
            // Else a swipe that starts on the first or last tab may be taken for the system's back gesture.
            bar.systemGestureExclusionRects = listOf(Rect(0, 0, bar.width, bar.height))
        }

        fun restore() {
            glass.release()
            if (bar.background === glass) bar.background = background
            selection.stop()
            swipe.reset()
            bar.systemGestureExclusionRects = emptyList()
            if (container.background === selection) container.background = color
            divider.visibility = line
            if (skinned) skin.visibility = View.VISIBLE
            bar.alpha = alpha
            edge?.foreground = null
            container.minimumHeight = minHeight
            params.height = original.height
            params.leftMargin = original.leftMargin
            params.rightMargin = original.rightMargin
            params.bottomMargin = original.bottomMargin
            bar.layoutParams = params
            for (tab in tabs) tab.restore()
        }
    }

    private inner class Tab(val view: View, private val swipe: TabSwipe) {
        val center get() = (view.left + view.right) / 2f
        private val button = checkNotNull(view.named("home_publish_icon"))
        private val buttonArt = button.named("publish_garb_layout")
        val isButton = button.visibility == View.VISIBLE

        /** The host's button listens to itself. */
        private val host = button as? View.OnTouchListener
        private val skinned = buttonArt?.visibility == View.VISIBLE

        fun changedRole() = isButton != (button.visibility == View.VISIBLE) || skinned != (buttonArt?.visibility == View.VISIBLE)

        private val saved = ArrayList<Pair<View, ViewGroup.LayoutParams>>()
        private val outline = button.outlineProvider
        private val clipped = button.clipToOutline
        private val label = view.named("tab_text") as? TextView
        private val labelSize = label?.textSize ?: 0f
        private var ripple: Drawable? = null

        fun open() {
            if (!isButton) {
                view.performClick()
                return
            }
            // It has no click listener: the host opens it from its own touch listener.
            val now = SystemClock.uptimeMillis()
            for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                send(MotionEvent.obtain(now, now, action, button.width / 2f, button.height / 2f, 0), button::dispatchTouchEvent)
            }
        }

        private fun send(event: MotionEvent, to: (MotionEvent) -> Unit) {
            to(event)
            event.recycle()
        }

        private fun swiped(touched: View, event: MotionEvent) = try {
            swipe.onTouch(touched, if (isButton) view.left + button.left else view.left, event) {
                // The button takes no cancel, but an UP this far from the DOWN only ends its press.
                val end = if (isButton) MotionEvent.ACTION_UP else MotionEvent.ACTION_CANCEL
                send(MotionEvent.obtain(it).apply { action = end }) { e -> if (isButton) host?.onTouch(button, e) else view.onTouchEvent(e) }
            }
        } catch (t: Throwable) {
            fail(t)
            false
        }

        @SuppressLint("ClickableViewAccessibility") // Taps still reach the tab and the button.
        fun install() {
            if (isButton) button.setOnTouchListener { v, event -> swiped(v, event) || host?.onTouch(v, event) == true }
            else view.setOnTouchListener(::swiped)
            if (!isButton) {
                view.named("tab_icon")?.let { resize(it, dp(24), dp(24)) }
                view.named("tab_svg")?.let { resize(it, dp(48), dp(36)) }
                label?.setTextSize(TypedValue.COMPLEX_UNIT_PX, labelSize * 1.1f)
            } else if (!skinned) {
                button.outlineProvider = CircleOutline
                button.clipToOutline = true
                resize(button, buttonSize, buttonSize)
                for (name in buttonParts) button.named(name)?.let { resize(it, buttonSize, buttonSize) }
                button.named("publish_plus")?.let { resize(it, dp(20), dp(20)) }
            }
        }

        private fun resize(child: View, width: Int, height: Int) {
            val params = child.layoutParams as FrameLayout.LayoutParams
            saved.add(child to params)
            child.layoutParams = FrameLayout.LayoutParams(params).apply {
                this.width = width
                this.height = height
            }
        }

        fun align() {
            // The host puts its ripple back on a theme change. It would show as a second highlight ahead of the sliding one.
            view.foreground?.let {
                ripple = it
                view.foreground = null
            }
            // It also lifts a skin's icons with a bottom padding, which would leave them off the middle of the capsule. The
            // padding stays: since 9.26 every measure sets it, so clearing it would ask for layouts for ever.
            view.translationY = view.paddingBottom / 2f
        }

        fun restore() {
            if (isButton) button.setOnTouchListener(host) else view.setOnTouchListener(null)
            button.outlineProvider = outline
            button.clipToOutline = clipped
            label?.setTextSize(TypedValue.COMPLEX_UNIT_PX, labelSize)
            if (view.foreground == null) view.foreground = ripple
            view.translationY = 0f
            for ((child, original) in saved) child.layoutParams = original
        }
    }

    private object CircleOutline : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setOval(0, 0, view.width, view.height)
        }
    }

    private companion object {
        const val DARK_GLASS = 0xFF18191C.toInt()
        val buttonParts = listOf("publish_root", "publish_bg", "publish_remote_iv", "night_shadow")
    }
}
