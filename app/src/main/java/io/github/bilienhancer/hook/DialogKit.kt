package io.github.bilienhancer.hook

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.bilienhancer.core.Spacing
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** The slow work of our dialogs. Tests replace [executor]. */
internal object Background {
    @Volatile
    var executor: Executor = Executors.newCachedThreadPool { task -> Thread(task, "BiliEnhancer-dialog").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    /** Does [work] off the main thread, and hands its result to [then] on it. */
    fun <T> run(work: () -> T, then: (T) -> Unit) = executor.execute {
        val result = work()
        main.post { then(result) }
    }
}

/** The pink of Bilibili's own accents. */
internal val ACCENT_COLOR = Color.parseColor("#FB7299")

internal fun Context.px(dp: Int): Int = (dp * resources.displayMetrics.density).roundToInt()

internal val Context.isNight: Boolean
    get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

/** Whether it can no longer show a dialog. */
internal val Activity.isGone: Boolean get() = isFinishing || isDestroyed

/** Closes a window of [activity], which may have left the screen in the meantime. */
internal fun AlertDialog.close(activity: Activity) {
    if (isShowing && !activity.isGone) dismiss()
}

internal fun Context.toast(message: String, long: Boolean = false) =
    Toast.makeText(this, message, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()

/** Copies [text] and says [done]. Android keeps a [secret] out of its clipboard preview. */
internal fun Context.copy(text: String, done: String, secret: Boolean = false) {
    val clip = ClipData.newPlainText("BiliEnhancer", text)
    // ClipDescription.EXTRA_IS_SENSITIVE, which Android only names from 13 on.
    if (secret) clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    toast(done)
}

/** What a dialog scrolls: [fill] stacks views in it, inset like the dialog's title. */
internal fun Context.dialogPage(fill: LinearLayout.() -> Unit): ScrollView = ScrollView(this).also { it.addView(dialogBody(fill)) }

internal fun Context.dialogBody(fill: LinearLayout.() -> Unit): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(px(Spacing.SURFACE), px(Spacing.RELATED), px(Spacing.SURFACE), px(Spacing.PART))
    fill()
}

/** Views side by side, inside a [dialogBody]. */
internal fun LinearLayout.line(fill: LinearLayout.() -> Unit) = addView(
    LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        fill()
    },
)

internal fun LinearLayout.words(text: CharSequence, size: Float = 14f, bold: Boolean = false, above: Int = Spacing.RELATED): TextView =
    TextView(context).also {
        it.text = text
        it.textSize = size
        if (bold) it.setTypeface(it.typeface, Typeface.BOLD)
        it.setPadding(0, context.px(above), 0, context.px(Spacing.TIGHT))
        addView(it)
    }

/** A plain button. A [narrow] one is no wider than its label needs. */
internal fun LinearLayout.push(label: String, narrow: Boolean = false, onClick: (View) -> Unit): Button = Button(context).also {
    it.text = label
    it.isAllCaps = false
    if (narrow) {
        it.minWidth = 0
        it.minimumWidth = 0
    }
    it.setOnClickListener(onClick)
    addView(it)
}

/** Gives [view], which is in this line already, the room the others leave. */
internal fun LinearLayout.stretch(view: View) {
    view.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
}
