package io.github.bilienhancer.hook

import android.app.AlertDialog
import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import io.github.bilienhancer.core.CdnReport
import io.github.bilienhancer.core.ChoiceOption
import io.github.bilienhancer.core.NodeSpeed
import io.github.bilienhancer.core.Spacing

/** A status line over one row per CDN node: its name, and its speed at the end. */
internal class SpeedDialog(private val context: Context, title: String, onClose: () -> Unit, onPick: (ChoiceOption) -> Unit) : SpeedList {
    private val density = context.resources.displayMetrics.density
    private var speeds: List<NodeSpeed> = emptyList()
    private val status = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        alpha = 0.6f
        setPadding(dp(Spacing.SURFACE), dp(Spacing.RELATED), dp(Spacing.SURFACE), dp(Spacing.RELATED))
    }
    private val rows = object : BaseAdapter() {
        override fun getCount() = speeds.size

        override fun getItem(position: Int) = speeds[position]

        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = convertView as? LinearLayout ?: row()
            (row.getChildAt(0) as TextView).text = speeds[position].node.label
            (row.getChildAt(1) as TextView).text = speeds[position].label
            return row
        }
    }
    private val dialog: AlertDialog

    init {
        val list = ListView(context).apply {
            divider = null
            adapter = rows
            setOnItemClickListener { _, _, position, _ -> speeds.getOrNull(position)?.let { onPick(it.node) } }
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(status)
            addView(list)
        }
        dialog = AlertDialog.Builder(context)
            .setTitle(title)
            .setView(box)
            .setPositiveButton(AlertPrompts.CLOSE, null)
            .setOnDismissListener { onClose() }
            .show()
    }

    override fun show(report: CdnReport) {
        status.text = report.status
        speeds = report.speeds
        rows.notifyDataSetChanged()
    }

    override fun close() = dialog.dismiss()

    private fun row() = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(ROW_MIN_HEIGHT_DP)
        setPadding(dp(Spacing.SURFACE), 0, dp(Spacing.SURFACE), 0)
        addView(TextView(context).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(TextView(context).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f) })
    }

    private fun dp(value: Int) = (value * density).toInt()

    private companion object {
        const val ROW_MIN_HEIGHT_DP = 48
    }
}
