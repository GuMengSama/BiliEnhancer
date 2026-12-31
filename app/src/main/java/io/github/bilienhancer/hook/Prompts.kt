package io.github.bilienhancer.hook

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import io.github.bilienhancer.core.CdnReport
import io.github.bilienhancer.core.ChoiceOption
import io.github.bilienhancer.core.Spacing
import io.github.bilienhancer.core.TextSetting

/** What the settings page asks the person, in one place so a test can answer for them. */
interface Prompts {
    /** Lets the person pick one of [labels], [checked] marked. [onPick] gets its index. */
    fun pick(context: Context, title: String, labels: List<String>, checked: Int, onPick: (Int) -> Unit)

    /** Lets the person toggle any of [labels], starting from [checked]. [onSave] gets the new selection. */
    fun pickMulti(context: Context, title: String, labels: List<String>, checked: BooleanArray, onSave: (BooleanArray) -> Unit)

    /**
     * Lets the person add entries to [entries] one at a time and remove any of them. An entry [rejects] is not added.
     * [onSave] gets the list.
     */
    fun editList(context: Context, title: String, hint: String, entries: List<String>, rejects: (String) -> Boolean, onSave: (List<String>) -> Unit)

    /**
     * Lets the person edit [current], one line of text. 保存 closes only on text [TextSetting.accept] takes, and [onSave] gets what it
     * returned.
     */
    fun editText(context: Context, setting: TextSetting, current: String, onSave: (String) -> Unit)

    /** Shows [text] until the person closes it. The result replaces the text, and may be called after that. */
    fun report(context: Context, title: String, text: String): (String) -> Unit

    /** Lists CDN nodes with their speeds until it is closed, which [onClose] hears. [onPick] gets the node of a tapped row, and the list stays. */
    fun speeds(context: Context, title: String, onClose: () -> Unit, onPick: (ChoiceOption) -> Unit): SpeedList

    /** Shows [text] with a button named [action] that runs [onAction]. [onClose] hears when it is gone, either way. */
    fun offer(context: Context, title: String, text: String, action: String, onAction: () -> Unit, onClose: () -> Unit)

    fun toast(context: Context, text: String)
}

/** The open list of [Prompts.speeds]. */
interface SpeedList {
    fun show(report: CdnReport)

    fun close()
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

    override fun pickMulti(context: Context, title: String, labels: List<String>, checked: BooleanArray, onSave: (BooleanArray) -> Unit) {
        val copy = checked.copyOf()
        AlertDialog.Builder(context)
            .setTitle(title)
            .setMultiChoiceItems(labels.toTypedArray(), copy) { _, which, isChecked -> copy[which] = isChecked }
            .setPositiveButton(SAVE) { _, _ -> onSave(copy) }
            .setNegativeButton(CANCEL, null)
            .show()
    }

    override fun editList(context: Context, title: String, hint: String, entries: List<String>, rejects: (String) -> Boolean, onSave: (List<String>) -> Unit) {
        ListEditor(context, entries, rejects).show(title, hint, onSave)
    }

    override fun editText(context: Context, setting: TextSetting, current: String, onSave: (String) -> Unit) {
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val refusal = TextView(context).apply {
            text = REFUSED
            setTextColor(Color.rgb(0xE5, 0x39, 0x35))
            visibility = View.GONE
        }
        val field = EditText(context).apply {
            setText(current)
            inputType = when (setting.input) {
                TextSetting.Input.ADDRESS -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                TextSetting.Input.RANGE -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                TextSetting.Input.NUMBER -> InputType.TYPE_CLASS_NUMBER
            }
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    refusal.visibility = View.GONE
                }

                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(Spacing.SURFACE), dp(Spacing.RELATED), dp(Spacing.SURFACE), dp(Spacing.PART))
            addView(field)
            addView(refusal)
        }
        val dialog = AlertDialog.Builder(context)
            .setTitle(setting.title)
            .setMessage(setting.hint)
            .setView(box)
            .setPositiveButton(SAVE, null)
            .setNegativeButton(CANCEL, null)
            .show()
        // Set after show(): the builder's own listener would close the dialog on refused text.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val accepted = setting.accept(field.text.toString())
            if (accepted == null) {
                refusal.visibility = View.VISIBLE
            } else {
                dialog.dismiss()
                onSave(accepted)
            }
        }
    }

    override fun report(context: Context, title: String, text: String): (String) -> Unit {
        val dialog = AlertDialog.Builder(context).setTitle(title).setMessage(text).setPositiveButton(CLOSE, null).show()
        return { dialog.setMessage(it) }
    }

    override fun speeds(context: Context, title: String, onClose: () -> Unit, onPick: (ChoiceOption) -> Unit): SpeedList =
        SpeedDialog(context, title, onClose, onPick)

    override fun offer(context: Context, title: String, text: String, action: String, onAction: () -> Unit, onClose: () -> Unit) {
        AlertDialog.Builder(context)
            .setTitle(title)
            .setMessage(text)
            .setPositiveButton(action) { _, _ -> onAction() }
            .setNegativeButton(CLOSE, null)
            .setOnDismissListener { onClose() }
            .show()
    }

    override fun toast(context: Context, text: String) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    private const val SAVE = "保存"
    private const val CANCEL = "取消"
    internal const val CLOSE = "关闭"
    private const val REFUSED = "输入格式无效"
}
