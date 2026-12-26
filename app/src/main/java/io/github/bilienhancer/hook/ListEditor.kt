package io.github.bilienhancer.hook

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ReplacementSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.Editable
import android.text.TextDirectionHeuristics
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.bilienhancer.core.EntriesView
import io.github.bilienhancer.core.LinesSetting
import io.github.bilienhancer.core.Spacing

/**
 * A field and an 添加 button over the entries, each a chip that a tap removes. With the field empty the newest
 * [EntriesView.COLLAPSED_ENTRIES] show, with a toggle for the rest; typing filters all of them. Nothing is saved until 保存.
 */
internal class ListEditor(private val context: Context, entries: List<String>, private val rejects: (String) -> Boolean) {
    private var entries = entries
    private var expanded = false
    private val density = context.resources.displayMetrics.density
    private val refusal = TextView(context).apply {
        text = "正则表达式无效，未添加"
        setTextColor(ERROR)
        setPadding(0, dp(Spacing.RELATED), 0, 0)
        visibility = View.GONE
    }
    private val addButton = Button(context).apply {
        text = ADD
        setOnClickListener { add() }
    }
    private val field = EditText(context).apply {
        hint = "添加一项"
        inputType = InputType.TYPE_CLASS_TEXT
        imeOptions = EditorInfo.IME_ACTION_DONE
        isSingleLine = true
        setOnEditorActionListener { _, action, event ->
            (action == EditorInfo.IME_ACTION_DONE || event?.keyCode == KeyEvent.KEYCODE_ENTER).also { if (it) add() }
        }
        doOnTextChanged {
            refusal.visibility = View.GONE
            redraw()
        }
    }
    private val status = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        alpha = 0.6f
    }
    private val chips = ChipFlow(context)
    private val toggle = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(ACCENT)
        setPadding(0, dp(Spacing.RELATED), 0, dp(Spacing.RELATED))
        setOnClickListener {
            expanded = !expanded
            redraw()
        }
    }

    private fun dp(value: Int) = (value * density).toInt()

    private fun add() {
        val typed = field.text.toString()
        if (rejects(typed)) {
            refusal.visibility = View.VISIBLE
            return
        }
        if (typed.isBlank() || LinesSetting.contains(entries, typed.trim())) return
        entries = LinesSetting.added(entries, typed)
        field.setText("")
    }

    private fun redraw() {
        val view = EntriesView(entries, field.text.toString(), expanded)
        addButton.text = if (view.exists) EXISTS else ADD
        addButton.isEnabled = view.filtering && !view.exists
        status.text = when {
            entries.isEmpty() -> "未添加"
            view.filtering && view.shown.isEmpty() -> "共 ${view.total} 个 · 没有匹配的项"
            view.filtering -> "共 ${view.total} 个 · 匹配 ${view.shown.size} 个"
            else -> "共 ${view.total} 个"
        }
        chips.removeAllViews()
        for (entry in view.shown) chips.addView(chip(entry, view.matchStart(entry), view.query.length))
        toggle.visibility = if (view.toggles) View.VISIBLE else View.GONE
        toggle.text = if (expanded) "收起" else "展开全部 ${view.total} 个"
    }

    private fun chip(entry: String, matchStart: Int, matchLength: Int) = TextView(context).apply {
        text = SpannableString("$entry$CLOSE").apply {
            setSpan(LeadingGap(dp(Spacing.TIGHT), TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(entry, 0, entry.length)), entry.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (matchStart >= 0) {
                setSpan(ForegroundColorSpan(ACCENT), matchStart, matchStart + matchLength, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(StyleSpan(Typeface.BOLD), matchStart, matchStart + matchLength, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        if (rejects(entry)) setTextColor(ERROR)
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(CHIP_MIN_HEIGHT_DP)
        setPaddingRelative(dp(Spacing.PART), 0, dp(Spacing.RELATED), 0)
        background = GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            setColor(CHIP)
        }
        contentDescription = "删除 $entry"
        setOnClickListener {
            entries = entries - entry
            redraw()
        }
    }

    fun show(title: String, hint: String, onSave: (List<String>) -> Unit) {
        val input = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(field, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(addButton)
        }
        val scroll = object : ScrollView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(CHIPS_MAX_HEIGHT_DP), MeasureSpec.AT_MOST))
            }
        }.apply {
            setPadding(0, dp(Spacing.RELATED), 0, 0)
            addView(chips)
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(Spacing.SURFACE), dp(Spacing.RELATED), dp(Spacing.SURFACE), dp(Spacing.PART))
            addView(input)
            addView(refusal)
            addView(status)
            addView(scroll)
            addView(toggle)
        }
        redraw()
        val dialog = AlertDialog.Builder(context)
            .setTitle(title)
            .setMessage(hint)
            .setView(box)
            .setPositiveButton("保存", null)
            .setNegativeButton("取消", null)
            .show()
        // Set after show(): the builder's own listener would close the dialog on a rejected entry.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val typed = field.text.toString()
            if (typed.isNotBlank() && rejects(typed)) {
                refusal.visibility = View.VISIBLE
            } else {
                dialog.dismiss()
                onSave(LinesSetting.added(entries, typed))
            }
        }
    }

    private companion object {
        const val CHIPS_MAX_HEIGHT_DP = 240
        const val CHIP_MIN_HEIGHT_DP = 32
        const val CLOSE = "✕"
        const val ADD = "添加"
        const val EXISTS = "已存在"
        val ERROR = Color.rgb(0xE5, 0x39, 0x35)
        val ACCENT = Color.rgb(0xFB, 0x72, 0x99)
        val CHIP = Color.argb(0x24, 0x80, 0x80, 0x80)
    }
}

/** Lays its children out left to right, starting a new line when one does not fit, [gap] apart both ways. */
private class ChipFlow(context: Context) : ViewGroup(context) {
    private val gap = (Spacing.RELATED * context.resources.displayMetrics.density).toInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        var x = 0
        var y = 0
        var line = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED)
            if (x > 0 && x + child.measuredWidth > width) {
                x = 0
                y += line + gap
                line = 0
            }
            x += child.measuredWidth + gap
            line = maxOf(line, child.measuredHeight)
        }
        setMeasuredDimension(width, y + line)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l
        var x = 0
        var y = 0
        var line = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (x > 0 && x + child.measuredWidth > width) {
                x = 0
                y += line + gap
                line = 0
            }
            child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
            x += child.measuredWidth + gap
            line = maxOf(line, child.measuredHeight)
        }
    }
}

/** Draws the span's text [gap] px after the text before it: to its right, or to its left when the paragraph is [rtl]. */
private class LeadingGap(private val gap: Int, private val rtl: Boolean) : ReplacementSpan() {
    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?) =
        gap + paint.measureText(text, start, end).toInt()

    override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        canvas.drawText(text, start, end, if (rtl) x else x + gap, y.toFloat(), paint)
    }
}

internal fun EditText.doOnTextChanged(action: () -> Unit) {
    addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = action()

        override fun afterTextChanged(s: Editable?) = Unit
    })
}
