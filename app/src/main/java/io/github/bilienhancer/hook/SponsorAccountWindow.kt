package io.github.bilienhancer.hook

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.TextView
import io.github.bilienhancer.core.Contributor
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.PrivateId
import io.github.bilienhancer.core.Sent
import io.github.bilienhancer.core.SponsorApi
import io.github.bilienhancer.net.SponsorHttp

/** Who the person is to the SponsorBlock servers: what they contributed, their name, and the private ID it all hangs on. */
internal class AccountWindow(private val activity: Activity, private val ids: SponsorUserIdStore, private val log: Logger) {
    private var me = ""
    private lateinit var stats: TextView
    private lateinit var publicLine: TextView
    private lateinit var weakNote: TextView
    private lateinit var copyPublic: View
    private var publicId = ""
    private val window: AlertDialog = AlertDialog.Builder(activity)
        .setTitle("我的账号")
        .setView(
            activity.dialogPage {
                stats = words("")
                publicLine = words("", size = 12f)
                publicLine.setTextIsSelectable(true)
                weakNote = words(PrivateId.WEAK_NOTE, size = 12f)
                copyPublic = push("复制公开 ID") { activity.copy(publicId, "公开 ID 已复制") }
                push("设置用户名") { rename() }
                push("查看私人 ID") { reveal() }
                push("更换私人 ID") { change() }
            },
        )
        .setNegativeButton("关闭", null)
        .create()

    fun show() {
        if (activity.isGone) return
        window.show()
        load()
    }

    private fun load() {
        if (!window.isShowing || activity.isGone) return
        val asked = ids.resolve(activity)
        me = asked
        stats.text = "正在查询你的贡献…"
        publicLine.text = ""
        weakNote.visibility = if (PrivateId.isWeak(asked)) View.VISIBLE else View.GONE
        copyPublic.isEnabled = false
        Background.run({ PrivateId.publicId(asked) }) { public ->
            if (me != asked || !window.isShowing || activity.isGone) return@run
            publicId = public
            publicLine.text = "公开 ID：$public"
            copyPublic.isEnabled = true
            Background.run({ SponsorHttp.api.contributor(public) }) { found ->
                if (me != asked || !window.isShowing) return@run
                stats.text = found.fold(Contributor::describe) { "没有查到你的贡献：${SponsorApi.redact(it.message ?: it.javaClass.simpleName, asked)}" }
            }
        }
    }

    private fun rename() {
        val prompt = Prompt("设置用户名", "1 到 64 个字", note = "所有人都能看到它。")
        prompt.show { typed ->
            val name = typed.trim()
            // It may have changed in the module app since this window opened.
            ids.resolve(activity)
            when {
                name.length !in 1..64 -> prompt.refuse("要有 1 到 64 个字")
                PrivateId.isIn(name) -> prompt.refuse(PrivateId.EXPOSED_NOTE)
                else -> {
                    val app = activity.applicationContext
                    val owner = me
                    prompt.busy(true)
                    Background.run({ SponsorHttp.api.rename(name, owner) }) { sent ->
                        log.info("sponsor: rename ${sent.outcome}")
                        prompt.busy(false)
                        app.toast(sent.problem ?: "用户名已发出，过一会儿生效", long = true)
                        if (sent == Sent.Accepted) {
                            prompt.close()
                            load()
                        }
                    }
                }
            }
        }
    }

    private fun reveal() {
        val shown = me
        AlertDialog.Builder(activity)
            .setTitle("你的私人 ID")
            .setMessage("$shown\n\n${PrivateId.SECRET_NOTE}")
            .setNegativeButton("关闭", null)
            .setPositiveButton("复制") { _, _ -> copyPrivate(shown) }
            .show()
    }

    private fun change() {
        val prompt = Prompt("更换私人 ID", "别处的私人 ID", PrivateId.IMPORT_NOTE, secret = true, extra = "随机生成" to { confirmChange(PrivateId.random()) })
        prompt.show { typed ->
            val id = typed.trim()
            val fault = PrivateId.fault(id)
            if (fault != null) return@show prompt.refuse(fault)
            prompt.close()
            if (id != me) confirmChange(id)
        }
    }

    private fun confirmChange(id: String) {
        val notes = listOfNotNull(PrivateId.CHANGE_NOTE, PrivateId.WEAK_NOTE.takeIf { PrivateId.isWeak(id) })
        val app = activity.applicationContext
        val old = me
        val confirm = AlertDialog.Builder(activity)
            .setTitle("确认更换")
            .setMessage(notes.joinToString("\n\n"))
            .setNegativeButton("取消", null)
            .setNeutralButton("复制旧 ID", null)
            .setPositiveButton("更换") { _, _ ->
                ids.save(app, id) { saved, reason ->
                    app.toast(if (saved) "私人 ID 换好了" else "没有换成：${SponsorApi.redact(reason ?: "原因不明", id)}", long = true)
                    if (saved) load()
                }
            }
            .show()
        // Set after show(), so that copying does not close the question.
        confirm.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { copyPrivate(old) }
    }

    private fun copyPrivate(id: String) = activity.copy(id, PrivateId.COPIED_NOTE, secret = true)

    /** Asks for one line of text. [extra] is another way out. */
    private inner class Prompt(title: String, hint: String, note: String, secret: Boolean = false, extra: Pair<String, () -> Unit>? = null) {
        private lateinit var field: EditText
        private val box: AlertDialog = AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(
                activity.dialogBody {
                    words(note, size = 13f)
                    field = EditText(activity)
                    field.hint = hint
                    // Keyboards do not learn what is typed into a password field.
                    field.inputType = InputType.TYPE_CLASS_TEXT or if (secret) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else 0
                    field.isSingleLine = true
                    addView(field)
                },
            )
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", null)
            .apply { if (extra != null) setNeutralButton(extra.first) { _, _ -> extra.second() } }
            .create()

        fun show(onSave: (String) -> Unit) {
            box.show()
            box.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { onSave(field.text.toString()) }
        }

        fun refuse(reason: String) = activity.toast(reason)

        fun busy(on: Boolean) {
            box.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = !on
        }

        fun close() = box.close(activity)
    }
}
