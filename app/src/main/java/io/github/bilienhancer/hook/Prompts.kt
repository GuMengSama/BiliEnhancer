package io.github.bilienhancer.hook

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast

/** What the settings page asks the person, in one place so a test can answer for them. */
interface Prompts {
    /** Lets the person pick one of [labels], [checked] marked. [onPick] gets its index. */
    fun pick(context: Context, title: String, labels: List<String>, checked: Int, onPick: (Int) -> Unit)

    /** Lets the person type [text] over several lines. [onSave] gets the result. */
    fun edit(context: Context, title: String, hint: String, text: String, onSave: (String) -> Unit)

    fun toast(context: Context, text: String)
}

/** Framework dialogs on the host's activity, which R8 left no androidx dialog for. */
object AlertPrompts : Prompts {
    override fun pick(context: Context, title: String, labels: List<String>, checked: Int, onPick: (Int) -> Unit) {
        AlertDialog.Builder(context)
            .setTitle(title)
            .setSingleChoiceItems(labels.toTypedArray(), checked) { dialog, which ->
                dialog.dismiss()
                onPick(which)
            }
            .setNegativeButton(CANCEL, null)
            .show()
    }

    override fun edit(context: Context, title: String, hint: String, text: String, onSave: (String) -> Unit) {
        val field = EditText(context).apply {
            setText(text)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = EDITOR_LINES
            gravity = Gravity.TOP or Gravity.START
        }
        val margin = (context.resources.displayMetrics.density * EDITOR_MARGIN_DP).toInt()
        val box = FrameLayout(context).apply {
            setPadding(margin, margin / 2, margin, 0)
            addView(field)
        }
        AlertDialog.Builder(context)
            .setTitle(title)
            .setMessage(hint)
            .setView(box)
            .setPositiveButton(SAVE) { _, _ -> onSave(field.text.toString()) }
            .setNegativeButton(CANCEL, null)
            .show()
    }

    override fun toast(context: Context, text: String) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    private const val SAVE = "保存"
    private const val CANCEL = "取消"
    private const val EDITOR_LINES = 5
    private const val EDITOR_MARGIN_DP = 20
}
