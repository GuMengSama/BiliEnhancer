package io.github.bilienhancer.app

import android.content.SharedPreferences

enum class StatusStyle {
    GLOW,
    BENTO;

    companion object {
        const val PREFS = "ui"
        private const val KEY = "status_style"

        fun read(prefs: SharedPreferences): StatusStyle = entries.firstOrNull { it.name == prefs.getString(KEY, null) } ?: GLOW

        fun write(prefs: SharedPreferences, style: StatusStyle) {
            prefs.edit().putString(KEY, style.name).apply()
        }
    }
}
