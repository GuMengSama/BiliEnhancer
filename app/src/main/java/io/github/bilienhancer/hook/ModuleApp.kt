package io.github.bilienhancer.hook

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Logger

/** Opens BiliEnhancer's own settings activity from the host. */
open class ModuleApp(private val log: Logger) {
    fun intent(): Intent = Intent().also { it.setClassName(Contract.MODULE_PACKAGE, Contract.SETTINGS_ACTIVITY) }

    /** Some systems hide the module from the host. Then a toast says where to go instead. */
    open fun open(context: Context) {
        try {
            val intent = intent()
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
