package io.github.bilienhancer.hook

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import io.github.bilienhancer.core.AppEntry
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.DiagnosticSink
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.EventSource
import io.github.bilienhancer.core.Logger

/** Opens BiliEnhancer's own settings activity from the host. */
open class ModuleApp(
    private val log: Logger,
    private val newIntent: () -> Intent = ::Intent,
    private val sink: DiagnosticSink = DiagnosticSink.NONE,
) {
    fun intent(entry: AppEntry): Intent = newIntent().also {
        it.setClassName(Contract.MODULE_PACKAGE, Contract.SETTINGS_ACTIVITY)
        it.putExtra(Contract.EXTRA_ENTRY, entry.name)
    }

    /** Opens the module's settings page. Some systems hide the module from the host. Then a toast says where to go instead, and the result is false. */
    open fun openSettings(context: Context): Boolean = launch(context, AppEntry.SETTINGS)

    fun openHome(context: Context): Boolean = launch(context, AppEntry.HOME)

    fun openStatus(context: Context): Boolean = launch(context, AppEntry.STATUS)

    /** Opens the module's Mine page visual editor directly. */
    open fun openMineEditor(context: Context) {
        launch(context, AppEntry.MINE_EDITOR)
    }

    private fun launch(context: Context, entry: AppEntry): Boolean {
        try {
            val intent = intent(entry)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return true
        } catch (t: Throwable) {
            log.warn("settings entry: could not open ${Contract.SETTINGS_ACTIVITY}", t)
            sink.emit(EventCode.MODULE_NOT_OPENED, EventSource(), t)
            try {
                Toast.makeText(context, FALLBACK_TOAST, Toast.LENGTH_LONG).show()
            } catch (_: Throwable) {
                // Nothing more to do in the host.
            }
            return false
        }
    }

    private companion object {
        const val FALLBACK_TOAST = "无法打开 BiliEnhancer 设置，请从桌面或框架管理器打开 BiliEnhancer"
    }
}
