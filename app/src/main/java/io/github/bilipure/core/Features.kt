package io.github.bilipure.core

/** The one place a feature is declared. Settings UI, config reads and diagnostics are generated from [all]. */
object Features {
    const val TRACE = "trace"
    const val SPLASH_AD = "splash_ad"
    const val TEEN_POPUP = "teen_popup"
    const val UPDATE_CHECK = "update_check"
    const val HOME_POPUP = "home_popup"

    val all: List<Feature> = listOf(
        Feature(
            key = TRACE,
            title = "记录网络路由",
            summary = "把适配层看到的每条路由（gRPC 调用名、REST 路径、kotlinx 序列化名）首次出现时写入 logcat，标签 BiliPure。",
            category = Category.MISC,
            defaultOn = false,
        ),
        splashAd,
        teenPopup,
        updateCheck,
        homePopup,
    )

    fun byKey(key: String): Feature? = all.firstOrNull { it.key == key }

    /** The features with a rule on the hook point [pointId]. */
    fun using(pointId: String): List<Feature> = all.filter { feature -> feature.rules.any { it.point == pointId } }
}
