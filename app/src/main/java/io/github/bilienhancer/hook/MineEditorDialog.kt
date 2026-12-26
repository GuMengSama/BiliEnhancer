package io.github.bilienhancer.hook

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.doOnAttach
import androidx.core.view.doOnDetach
import androidx.core.view.doOnLayout
import io.github.bilienhancer.core.MineCanvasBlock
import io.github.bilienhancer.core.MineCanvasItem
import io.github.bilienhancer.core.MineLayout
import io.github.bilienhancer.core.MineSectionTitle
import io.github.bilienhancer.core.Spacing
import java.lang.ref.WeakReference

/** The Mine page visual editor as a bottom sheet over the host's settings activity, built from plain views in the host's own context. */
internal object MineEditorDialog {
    fun show(activity: Activity, session: MineEditorSession) {
        if (activity.isFinishing || activity.isDestroyed) return session.close()
        MineEditorSheet(activity, session).show()
    }
}

private class Palette(
    val sheet: Int,
    val surface: Int,
    val text: Int,
    val secondary: Int,
    val pink: Int,
    val divider: Int,
    val chip: Int,
    val avatar: Int,
    val vipBackground: Int,
    val creatorBorder: Int,
    val creatorGlow: Int,
) {
    companion object {
        fun of(dark: Boolean) = if (dark) {
            Palette(
                sheet = 0xFF0E0F10.toInt(), surface = 0xFF17181A.toInt(), text = 0xFFE7E9EB.toInt(), secondary = 0xFF757A81.toInt(),
                pink = 0xFFFF6699.toInt(), divider = 0xFF2F3134.toInt(), chip = 0xFF2B2D30.toInt(), avatar = 0xFF3A3C40.toInt(),
                vipBackground = 0xFF2D1F24.toInt(), creatorBorder = 0xFF4A2A36.toInt(), creatorGlow = 0xFF2A1D22.toInt(),
            )
        } else {
            Palette(
                sheet = 0xFFF4F5F7.toInt(), surface = 0xFFFFFFFF.toInt(), text = 0xFF18191C.toInt(), secondary = 0xFF9499A0.toInt(),
                pink = 0xFFFF6699.toInt(), divider = 0xFFE3E5E7.toInt(), chip = 0xFFF1F2F3.toInt(), avatar = 0xFF8E9096.toInt(),
                vipBackground = 0xFFFDEFF3.toInt(), creatorBorder = 0xFFFFD6E3.toInt(), creatorGlow = 0xFFFFF0F4.toInt(),
            )
        }
    }
}

/** A small drawn arrow, so the editor needs no drawable from the host. */
@SuppressLint("ViewConstructor")
private class Glyph(context: Context, private val up: Boolean, color: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        paint.strokeWidth = w * 0.1f
        path.reset()
        if (up) {
            path.moveTo(w * 0.5f, h * 0.82f)
            path.lineTo(w * 0.5f, h * 0.2f)
            path.moveTo(w * 0.24f, h * 0.45f)
            path.lineTo(w * 0.5f, h * 0.2f)
            path.lineTo(w * 0.76f, h * 0.45f)
        } else {
            path.moveTo(w * 0.38f, h * 0.25f)
            path.lineTo(w * 0.62f, h * 0.5f)
            path.lineTo(w * 0.38f, h * 0.75f)
        }
        canvas.drawPath(path, paint)
    }
}

/** The sheet itself: window, header, switcher and the scrolling canvas drawn from [MineEditorSession.controller]. */
private class MineEditorSheet(private val activity: Activity, private val session: MineEditorSession) {
    private val controller = session.controller
    private val density = activity.resources.displayMetrics.density
    private val dark = (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private val p = Palette.of(dark)

    private var closed = false
    private val sheet by lazy { root() }
    private val dialog: Dialog = object : Dialog(
        activity,
        if (dark) android.R.style.Theme_DeviceDefault_Dialog_NoActionBar else android.R.style.Theme_DeviceDefault_Light_Dialog_NoActionBar,
    ) {
        override fun dismiss() {
            if (closed) return
            close()
            if (activity.isFinishing || activity.isDestroyed || !sheet.isLaidOut || !sheet.isAttachedToWindow) return super.dismiss()
            // The edit is over. The window stays only to show the sheet leave, and what is under it takes the taps.
            window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            sheet.animate().translationY(sheet.height.toFloat()).setDuration(200).setInterpolator(AccelerateInterpolator())
                .withEndAction { super.dismiss() }.start()
        }
    }
    private var canvas = newCanvas()
    private val cells = HashMap<String, FrameLayout>()
    private val editTab = label("编辑", 13f, p.text)
    private val previewTab = label("预览", 13f, p.text)
    private val minimalButton = label("一键极简", 13f, p.text)
    private val restoreButton = label("全部恢复", 13f, p.text)

    private val unsyncedHint = label("未同步，打开一次「我的」页即可", 12f, p.secondary).apply {
        setPadding(dpi(Spacing.SURFACE), dpi(Spacing.TIGHT), dpi(Spacing.SURFACE), dpi(Spacing.TIGHT))
    }

    private val icons = HashMap<String, Bitmap?>()
    private val requested = HashSet<String>()
    private val waiting = HashMap<String, MutableList<(Bitmap?) -> Unit>>()

    fun show() {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(sheet, ViewGroup.LayoutParams(MATCH, MATCH))
        dialog.setCanceledOnTouchOutside(true)
        sheet.doOnLayout {
            it.translationY = it.height.toFloat()
            it.animate().translationY(0f).setDuration(280).setInterpolator(DecelerateInterpolator()).start()
        }
        sheet.doOnAttach {
            it.doOnDetach { view ->
                view.animate().cancel()
                close()
            }
        }
        dialog.window?.apply {
            setWindowAnimations(0)
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            setDimAmount(0.5f)
            setGravity(Gravity.BOTTOM)
            setLayout(MATCH, (activity.resources.displayMetrics.heightPixels * SHEET_HEIGHT).toInt())
        }
        session.redraw = ::render
        render()
        dialog.show()
    }

    private fun close() {
        if (closed) return
        closed = true
        waiting.clear()
        session.close()
    }

    private fun root(): View {
        val sheet = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(p.sheet)
                cornerRadii = floatArrayOf(dp(20f), dp(20f), dp(20f), dp(20f), 0f, 0f, 0f, 0f)
            }
        }
        val header = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(Spacing.SURFACE), dpi(Spacing.SURFACE), dpi(Spacing.SURFACE - Spacing.PART), dpi(Spacing.TIGHT))
        }
        header.addView(label("自定义「我的」页面", 17f, p.text, bold = true).apply { setSingleLine() }, LinearLayout.LayoutParams(0, WRAP, 1f))
        header.addView(
            label("完成", 15f, p.pink, bold = true).apply {
                setPadding(dpi(Spacing.PART), dpi(Spacing.RELATED), dpi(Spacing.PART), dpi(Spacing.RELATED))
                setOnClickListener { dialog.dismiss() }
            },
        )
        sheet.addView(header)

        val controls = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(Spacing.SURFACE), dpi(Spacing.RELATED), dpi(Spacing.SURFACE), dpi(Spacing.RELATED))
        }
        val switcher = LinearLayout(activity).apply { background = pill(p.chip, 12f) }
        switcher.addView(editTab)
        switcher.addView(previewTab)
        editTab.setOnClickListener { setPreview(false) }
        previewTab.setOnClickListener { setPreview(true) }
        controls.addView(switcher)
        controls.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        for (button in listOf(minimalButton, restoreButton)) {
            button.background = pill(p.chip, 12f)
            button.setPadding(dpi(Spacing.PART), dpi(Spacing.RELATED), dpi(Spacing.PART), dpi(Spacing.RELATED))
            controls.addView(button, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dpi(Spacing.RELATED) })
        }
        minimalButton.setOnClickListener { session.minimal(); render() }
        restoreButton.setOnClickListener { session.restoreAll(); render() }
        sheet.addView(controls)

        sheet.addView(unsyncedHint)

        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(Spacing.SURFACE), dpi(Spacing.RELATED), dpi(Spacing.SURFACE), dpi(Spacing.SECTION))
        }
        content.addView(canvas)
        sheet.addView(ScrollView(activity).apply { addView(content) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        return sheet
    }

    private fun newCanvas() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = pill(p.surface, 16f)
        round(this, 16f)
        setPadding(dpi(Spacing.INSET), dpi(Spacing.INSET), dpi(Spacing.INSET), dpi(Spacing.INSET))
    }

    private fun setPreview(on: Boolean) {
        if (controller.preview == on) return
        controller.preview = on
        val old = canvas
        val parent = old.parent as ViewGroup
        parent.overlay.add(old)
        old.doOnDetach { it.animate().cancel() }
        old.animate().alpha(0f).setDuration(150).withEndAction { parent.overlay.remove(old) }.start()
        canvas = newCanvas()
        parent.addView(canvas)
        cells.clear()
        render()
        canvas.fade(0f, 1f)
    }

    private fun render() {
        waiting.clear()
        canvas.removeAllViews()
        for (block in controller.blocks()) canvas.addView(view(block), LinearLayout.LayoutParams(MATCH, WRAP))
        styleControls()
        unsyncedHint.visibility = if (session.unsynced) View.VISIBLE else View.GONE
    }

    private fun styleControls() {
        val preview = controller.preview
        for ((tab, selected) in listOf(editTab to !preview, previewTab to preview)) {
            tab.setPadding(dpi(Spacing.PART), dpi(Spacing.RELATED), dpi(Spacing.PART), dpi(Spacing.RELATED))
            tab.background = if (selected) pill((p.pink and 0x00FFFFFF) or 0x24000000, 12f) else null
            tab.setTextColor(if (selected) p.pink else p.secondary)
            tab.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        minimalButton.alpha = if (preview) 0.4f else 1f
        minimalButton.isEnabled = !preview
        val any = controller.hidden.isNotEmpty()
        restoreButton.alpha = if (any && !preview) 1f else 0.4f
        restoreButton.isEnabled = any && !preview
    }

    private fun view(block: MineCanvasBlock): View = when (block) {
        is MineCanvasBlock.TopBar -> topBar(block)
        MineCanvasBlock.Header -> header()
        is MineCanvasBlock.VipBanner -> vipBanner(block)
        is MineCanvasBlock.LiveTip -> liveTip(block)
        is MineCanvasBlock.CreatorBanner -> creatorBanner(block)
        is MineCanvasBlock.Card -> card(block)
        is MineCanvasBlock.Grid -> grid(block)
        is MineCanvasBlock.Rows -> rows(block)
    }

    private fun topBar(bar: MineCanvasBlock.TopBar): View {
        val row = LinearLayout(activity).apply {
            gravity = Gravity.END
        }
        for (button in bar.buttons) {
            val cell = hideable(icon(button.icon, 24, p.text, button.block.shortTitle, tint = p.text), FrameLayout.LayoutParams(dpi(42), dpi(42), Gravity.CENTER), button.marked, button.token)
            row.addView(cell, LinearLayout.LayoutParams(dpi(42), dpi(42)))
        }
        return row
    }

    /** The signed-in header as a placeholder: the real one holds the account's own data. */
    private fun header(): View {
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val account = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = pill(p.chip, 4f)
            setPadding(dpi(Spacing.PART), dpi(Spacing.TIGHT), dpi(Spacing.RELATED), dpi(Spacing.TIGHT))
        }
        account.addView(label("哔哩哔哩用户", 16f, p.text))
        account.addView(Glyph(activity, false, p.secondary), LinearLayout.LayoutParams(dpi(16), dpi(16)))
        column.addView(account, LinearLayout.LayoutParams(WRAP, WRAP))
        val member = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        member.addView(
            tag("正式会员", 11f, p.pink, Spacing.RELATED).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(3f)
                    setStroke(dpi(1), p.pink)
                }
            },
        )
        member.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        member.addView(label("空间", 14f, p.secondary))
        member.addView(Glyph(activity, false, p.secondary), LinearLayout.LayoutParams(dpi(16), dpi(16)))
        column.addView(member, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dpi(Spacing.RELATED) })
        column.addView(label("B币：-  硬币：-", 12f, p.secondary), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dpi(Spacing.RELATED) })

        val top = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dpi(Spacing.RELATED), 0, dpi(Spacing.RELATED))
        }
        top.addView(View(activity).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.avatar) } }, LinearLayout.LayoutParams(dpi(60), dpi(60)))
        top.addView(column, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dpi(Spacing.PART) })

        val counts = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dpi(Spacing.RELATED), 0, dpi(Spacing.TIGHT))
        }
        listOf("动态", "关注", "粉丝").forEachIndexed { index, text ->
            if (index > 0) counts.addView(View(activity).apply { setBackgroundColor(p.divider) }, LinearLayout.LayoutParams(dpi(1), dpi(24)))
            val cell = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            cell.addView(label("-", 16f, p.text).apply { gravity = Gravity.CENTER_HORIZONTAL })
            cell.addView(label(text, 13f, p.secondary).apply { gravity = Gravity.CENTER_HORIZONTAL })
            counts.addView(cell, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(top)
            addView(counts)
        }
    }

    private fun vipBanner(banner: MineCanvasBlock.VipBanner): View {
        val body = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(p.vipBackground)
            setPadding(dpi(Spacing.PART), 0, dpi(Spacing.PART), 0)
        }
        val left = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val title = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        title.addView(
            label("大", 10f, Color.WHITE, bold = true).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.pink) }
            },
            LinearLayout.LayoutParams(dpi(18), dpi(18)),
        )
        title.addView(
            label("成为大会员", 16f, p.pink, bold = true).apply { strike(banner.marked) },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dpi(Spacing.TIGHT) },
        )
        left.addView(title)
        val sub = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        sub.addView(label("限量装扮免费领", 13f, p.secondary))
        sub.addView(Glyph(activity, false, p.secondary), LinearLayout.LayoutParams(dpi(14), dpi(14)))
        left.addView(sub, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dpi(Spacing.TIGHT) })
        body.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f))
        body.addView(pinkPill("大会员中心", false))
        val cell = hideable(body, FrameLayout.LayoutParams(MATCH, MATCH), banner.marked, banner.token)
        round(cell, 10f)
        return framed(cell, dpi(54))
    }

    private fun liveTip(tip: MineCanvasBlock.LiveTip): View {
        val body = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(p.vipBackground)
            setPadding(dpi(Spacing.PART), dpi(Spacing.PART), dpi(Spacing.PART), dpi(Spacing.PART))
        }
        body.addView(label("直播提醒横幅", 14f, p.text).apply { strike(tip.marked) }, LinearLayout.LayoutParams(0, WRAP, 1f))
        body.addView(Glyph(activity, false, p.secondary), LinearLayout.LayoutParams(dpi(16), dpi(16)))
        val cell = hideable(body, FrameLayout.LayoutParams(MATCH, WRAP), tip.marked, tip.token)
        round(cell, 8f)
        return framed(cell, WRAP)
    }

    private fun creatorBanner(banner: MineCanvasBlock.CreatorBanner): View {
        val body = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(p.surface, p.surface, p.creatorGlow)).apply {
                cornerRadius = dp(8f)
                setStroke(dpi(1), p.creatorBorder)
            }
            setPadding(dpi(Spacing.PART), dpi(Spacing.PART), dpi(Spacing.PART), dpi(Spacing.PART))
        }
        val left = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val title = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        title.addView(
            tag("UP", 9f, Color.WHITE, Spacing.TIGHT, bold = true).apply { background = pill(p.pink, 3f) },
        )
        title.addView(
            label(banner.title, 16f, p.text, bold = true).apply {
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
                strike(banner.marked)
            },
            LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dpi(Spacing.TIGHT) },
        )
        left.addView(title)
        if (banner.subtitle.isNotBlank()) {
            left.addView(
                label(banner.subtitle, 13f, p.secondary).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END },
                LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dpi(Spacing.TIGHT) },
            )
        }
        body.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f))
        body.addView(pinkPill(banner.buttonText, true))
        val cell = hideable(body, FrameLayout.LayoutParams(MATCH, WRAP), banner.marked, banner.token)
        round(cell, 8f)
        return framed(cell, WRAP)
    }

    private fun card(card: MineCanvasBlock.Card): View {
        val title = label(card.title, 15f, p.text, bold = true).apply {
            setBackgroundColor(p.chip)
            setPadding(dpi(Spacing.PART), dpi(Spacing.PART), dpi(Spacing.PART), dpi(Spacing.PART))
            strike(card.marked)
        }
        val cell = hideable(title, FrameLayout.LayoutParams(MATCH, WRAP), card.marked, card.token)
        round(cell, 8f)
        return framed(cell, WRAP)
    }

    private fun grid(grid: MineCanvasBlock.Grid): View {
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            if (grid.title == null) setPadding(0, dpi(Spacing.GUTTER), 0, 0)
        }
        grid.title?.let { column.addView(sectionTitle(it)) }
        for (rowItems in grid.rows) {
            val row = LinearLayout(activity)
            for (item in rowItems) row.addView(tile(item), LinearLayout.LayoutParams(0, dpi(64), 1f))
            repeat(MineLayout.GRID_COLUMNS - rowItems.size) { row.addView(View(activity), LinearLayout.LayoutParams(0, dpi(64), 1f)) }
            column.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        return column
    }

    private fun tile(item: MineCanvasItem): View {
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        content.addView(icon(item.icon, 20, p.pink), LinearLayout.LayoutParams(dpi(24), dpi(24)))
        content.addView(
            label(item.title, 13f, p.text).apply {
                gravity = Gravity.CENTER
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
                setAutoSizeTextTypeUniformWithConfiguration(GRID_LABEL_MIN_SP, 13, 1, TypedValue.COMPLEX_UNIT_SP)
                strike(item.marked)
            },
            LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dpi(Spacing.TIGHT) },
        )
        return hideable(content, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER), item.marked, item.token.takeIf { item.tappable })
    }

    private fun rows(rows: MineCanvasBlock.Rows): View {
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        rows.title?.let { column.addView(sectionTitle(it)) }
        for (item in rows.items) column.addView(listRow(item), LinearLayout.LayoutParams(MATCH, dpi(56)))
        return column
    }

    private fun listRow(item: MineCanvasItem): View {
        val content = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
        }
        content.addView(icon(item.icon, 18, p.text), LinearLayout.LayoutParams(dpi(22), dpi(22)))
        content.addView(
            label(item.title, 15f, p.text).apply {
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
                strike(item.marked)
            },
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dpi(Spacing.PART) },
        )
        content.addView(Glyph(activity, false, p.secondary), LinearLayout.LayoutParams(dpi(18), dpi(18)))
        return hideable(content, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER_VERTICAL), item.marked, item.token.takeIf { item.tappable })
    }

    private fun sectionTitle(title: MineSectionTitle): View {
        val row = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dpi(Spacing.GUTTER), 0, dpi(Spacing.TIGHT))
        }
        row.addView(label(title.text, 16f, p.text, bold = true), LinearLayout.LayoutParams(0, WRAP, 1f))
        if (!controller.preview && title.bulk) {
            row.addView(
                label(if (title.allHidden) "全显" else "全藏", 12f, p.pink).apply {
                    setPadding(dpi(Spacing.PART), dpi(Spacing.RELATED), 0, dpi(Spacing.RELATED))
                    setOnClickListener { session.bulk(title); render() }
                },
            )
        }
        return row
    }

    private fun pinkPill(text: String, upload: Boolean): View {
        val pill = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = pill(p.pink, 15f)
            setPadding(dpi(Spacing.RELATED), 0, dpi(Spacing.RELATED), 0)
        }
        if (upload) pill.addView(Glyph(activity, true, Color.WHITE), LinearLayout.LayoutParams(dpi(16), dpi(16)).apply { marginEnd = dpi(Spacing.TIGHT) })
        pill.addView(label(text, 15f, Color.WHITE, bold = true).apply { setSingleLine() })
        return pill.apply { layoutParams = LinearLayout.LayoutParams(WRAP, dpi(30)) }
    }

    private fun toggle(token: String) {
        if (controller.preview) return
        session.toggle(token)
        render()
    }

    /** Resume from what was on screen, including a tap that reversed a fade or a save that was refused. */
    private fun hideable(content: View, params: FrameLayout.LayoutParams, marked: Boolean, token: String?): FrameLayout {
        val cell = FrameLayout(activity)
        val previous = if (token != null && !controller.preview) {
            cell.setOnClickListener { toggle(token) }
            cells.put(token, cell)
        } else null
        cell.addView(content, params)
        content.fade(previous?.getChildAt(0)?.alpha, if (marked) 0.3f else 1f)
        val tagAlpha = previous?.getChildAt(1)?.alpha ?: 0f
        if (marked || tagAlpha > 0f) {
            val tag = tag("已隐藏", 9f, Color.WHITE, Spacing.TIGHT).apply { background = pill(0xFF999999.toInt(), 6f) }
            cell.addView(tag, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END))
            if (marked) tag.fade(if (previous == null) null else tagAlpha, 1f)
            else tag.fade(tagAlpha, 0f) { cell.removeView(tag) }
        }
        return cell
    }

    private fun View.fade(from: Float?, to: Float, end: Runnable? = null) {
        alpha = from ?: to
        if (alpha == to) return
        doOnAttach {
            it.doOnDetach { view -> view.animate().cancel() }
            animate().alpha(to).setDuration(if (to > alpha) 200 else 150).withEndAction(end).start()
        }
    }

    /** A banner or card on the replica page: [Spacing.GUTTER] below the block above; the canvas inset holds the sides. */
    private fun framed(cell: View, height: Int): View {
        val frame = FrameLayout(activity).apply { setPadding(0, dpi(Spacing.GUTTER), 0, 0) }
        frame.addView(cell, FrameLayout.LayoutParams(MATCH, height))
        return frame
    }

    /**
     * A picture for [key] that fills its cell, with a plain ring of [placeholderDp] until it loads. When there is no picture
     * and [fallback] is given, the cell shows that text instead, so a button the host never drew can still be told apart.
     * A [tint] repaints the picture in that one color, for the single-color line icons of the top bar, which the host drew
     * in its own theme and which could vanish on this sheet's background.
     */
    private fun icon(key: String, placeholderDp: Int, ring: Int, fallback: String? = null, tint: Int? = null): View {
        val image = ImageView(activity)
        fun show(bitmap: Bitmap) {
            image.scaleType = ImageView.ScaleType.FIT_CENTER
            image.setImageBitmap(bitmap)
            if (tint != null) image.colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN)
        }
        val bitmap = icons[key]
        if (bitmap != null) {
            show(bitmap)
            return image
        }
        val missing = key.isEmpty() || (key in icons)
        if (fallback != null && missing) return fallbackLabel(fallback)
        image.scaleType = ImageView.ScaleType.CENTER
        image.setImageDrawable(
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(dpi(2), (ring and 0x00FFFFFF) or 0x66000000)
                setSize(dpi(placeholderDp), dpi(placeholderDp))
            },
        )
        if (missing) return image
        val cell = if (fallback == null) null else FrameLayout(activity)
        cell?.addView(image, FrameLayout.LayoutParams(MATCH, MATCH))
        waiting.getOrPut(key) { ArrayList() }.add { loaded ->
            if (loaded != null) {
                show(loaded)
            } else if (cell != null && fallback != null) {
                cell.removeAllViews()
                cell.addView(fallbackLabel(fallback), FrameLayout.LayoutParams(MATCH, MATCH))
            }
        }
        if (requested.add(key)) {
            val owner = WeakReference(this)
            session.source.icon(key) { loaded ->
                val sheet = owner.get() ?: return@icon
                sheet.icons[key] = loaded
                sheet.waiting.remove(key)?.forEach { it(loaded) }
            }
        }
        return cell ?: image
    }

    private fun fallbackLabel(text: String): TextView =
        label(text, 10f, p.text).apply {
            gravity = Gravity.CENTER
            maxLines = 1
        }

    private fun label(text: String, sp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(activity).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(color)
            includeFontPadding = false
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    /** A tiny tag: [sideInset] each side, [TAG_HEIGHT] tall, text centered. */
    private fun tag(text: String, sp: Float, color: Int, sideInset: Int, bold: Boolean = false): TextView =
        label(text, sp, color, bold).apply {
            gravity = Gravity.CENTER
            minHeight = dpi(TAG_HEIGHT)
            setPadding(dpi(sideInset), 0, dpi(sideInset), 0)
        }

    private fun TextView.strike(on: Boolean) {
        if (on) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
    }

    private fun pill(color: Int, radiusDp: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp)
        }

    private fun round(view: View, radiusDp: Float) {
        val radius = dp(radiusDp)
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        view.clipToOutline = true
    }

    private fun dp(value: Float): Float = value * density

    private fun dpi(value: Int): Int = (value * density + 0.5f).toInt()

    private companion object {
        const val SHEET_HEIGHT = 0.92f
        const val TAG_HEIGHT = 20

        /** Smallest grid label size, so a long name shrinks to fit its column instead of being cut. */
        const val GRID_LABEL_MIN_SP = 10
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
