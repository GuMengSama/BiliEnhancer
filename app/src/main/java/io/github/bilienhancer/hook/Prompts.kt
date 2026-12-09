package io.github.bilienhancer.hook

import android.app.AlertDialog
import android.content.Context
import android.widget.Toast

/** What the settings page asks the person, in one place so a test can answer for them. */
interface Prompts {
    /** Lets the person pick one of [labels], [checked] marked. [onPick] gets its index. */
    fun pick(context: Context, title: String, labels: List<String>, checked: Int, onPick: (Int) -> Unit)

    /**
     * Lets the person add entries to [entries] one at a time and remove any of them. An entry [rejects] is not added.
     * [onSave] gets the list.
     */
    fun editList(context: Context, title: String, hint: String, entries: List<String>, rejects: (String) -> Boolean, onSave: (List<String>) -> Unit)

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

    override fun editList(context: Context, title: String, hint: String, entries: List<String>, rejects: (String) -> Boolean, onSave: (List<String>) -> Unit) {
        ListEditor(context, entries, rejects).show(title, hint, onSave)
    }

    override fun toast(context: Context, text: String) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    private const val SAVE = "保存"
    private const val CANCEL = "取消"
}
