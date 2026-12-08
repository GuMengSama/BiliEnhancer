package io.github.bilienhancer.hook

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Logger

/** Opens BiliEnhancer's own settings activity from the host. */
open class ModuleApp(
    private val log: Logger,
    private val newIntent: () -> Intent = ::Intent,
) {
    fun intent(openStatus: Boolean = false, openMineEditor: Boolean = false): Intent = newIntent().also {
        it.setClassName(Contract.MODULE_PACKAGE, Contract.SETTINGS_ACTIVITY)
        if (openStatus) it.putExtra(Contract.EXTRA_OPEN_STATUS, true)
        if (openMineEditor) it.putExtra(Contract.EXTRA_OPEN_MINE_EDITOR, true)
    }

    /** Some systems hide the module from the host. Then a toast says where to go instead. */
    open fun open(context: Context) {
        launch(context, openStatus = false)
    }

    /** Opens the module's status detail page directly. */
    open fun openStatus(context: Context) {
        launch(context, openStatus = true)
    }

    /** Opens the module's Mine page visual editor directly. */
    open fun openMineEditor(context: Context) {
        launch(context, openMineEditor = true)
    }

    private fun launch(context: Context, openStatus: Boolean = false, openMineEditor: Boolean = false) {
        try {
            val intent = intent(openStatus, openMineEditor)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (t: Throwable) {
            log.warn("settings entry: could not open ${Contract.SETTINGS_ACTIVITY}", t)
            try {
                Toast.makeText(context, FALLBACK_TOAST, Toast.LENGTH_LONG).show()
            } catch (_: Throwable) {
                // Nothing more to do in the host.
            }
        }
    }

    private companion object {
        const val FALLBACK_TOAST = "无法打开 BiliEnhancer 设置，请从桌面打开 BiliEnhancer"
    }
}
