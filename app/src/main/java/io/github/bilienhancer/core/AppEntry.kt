package io.github.bilienhancer.core

/** The page the module app opens on, sent in [Contract.EXTRA_ENTRY] by [name]. */
enum class AppEntry {
    HOME,
    SETTINGS,
    STATUS,
    MINE_EDITOR;

    companion object {
        /** [HOME] for a missing or unknown [name]. */
        fun of(name: String?): AppEntry = entries.firstOrNull { it.name == name } ?: HOME
    }
}
