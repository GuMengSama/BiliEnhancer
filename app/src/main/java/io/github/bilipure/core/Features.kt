package io.github.bilipure.core

/** The one place a feature is declared. Settings UI, config reads and diagnostics are generated from [all]. */
object Features {
    const val TRACE = "trace"
    const val SPLASH_AD = "splash_ad"

    val all: List<Feature> = listOf(
        Feature(
            key = TRACE,
            title = "记录网络路由",
            summary = "把适配层看到的每条路由（gRPC 调用名、REST 路径、kotlinx 序列化名）首次出现时写入 logcat，标签 BiliPure。",
            category = Category.MISC,
            defaultOn = false,
        ),
        splashAd,
    )

    fun byKey(key: String): Feature? = all.firstOrNull { it.key == key }
}
