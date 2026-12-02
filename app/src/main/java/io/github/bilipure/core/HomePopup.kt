package io.github.bilipure.core

private const val MANAGER = "com.bilibili.app.dialogmanager.MainDialogManager"

/** `MainDialogManager.PRIORITY_KEY_*`: operations, rating, review, push opt-in, fission, game reminder and ad app guidance. */
private val BLOCKED_KEYS = setOf(
    "op_biz_dialog", "main_rating", "app_review_guide", "push_guide", "fission_act", "bottom_game_reminder", "ad_apk_open",
)

private fun keyOf(info: Any): String? = info.javaClass.getMethod("getKey").invoke(info) as? String

internal val homePopup = Feature(
    key = Features.HOME_POPUP,
    title = "屏蔽首页运营弹窗",
    summary = "拦截首页的运营活动、应用评分邀请、推送开启引导、裂变活动、游戏预约和应用跳转引导弹窗，其他弹窗照常显示。",
    category = Category.POPUP,
    defaultOn = true,
    rules = listOf(
        Rule.Method(MethodRef(MANAGER, "addDialog", listOf("$MANAGER\$DialogManagerInfo", "android.content.Context"))) { call ->
            val info = call.args[0]
            if (info != null && keyOf(info) in BLOCKED_KEYS) Outcome.Return(false) else Outcome.Proceed
        },
    ),
)
