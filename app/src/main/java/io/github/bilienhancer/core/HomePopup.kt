package io.github.bilienhancer.core

private const val MANAGER = "com.bilibili.app.dialogmanager.MainDialogManager"

private val BLOCKED_KEYS = setOf(
    "op_biz_dialog", "main_rating", "app_review_guide", "push_guide", "fission_act", "bottom_game_reminder", "ad_apk_open",
)

private fun keyOf(info: Any): String? = info.javaClass.getMethod("getKey").invoke(info) as? String

internal val homePopup = Feature(
    key = Features.HOME_POPUP,
    tally = Tally.BLOCKS,
    title = "屏蔽首页运营弹窗",
    summary = "拦截首页活动、评分、推送、游戏预约等运营弹窗。",
    category = Category.HOME,
    defaultOn = false,
    rules = listOf(
        Rule.Method(MethodRef(MANAGER, "addDialog", listOf("$MANAGER\$DialogManagerInfo", "android.content.Context"))) { call ->
            val info = call.args[0]
            if (info != null && keyOf(info) in BLOCKED_KEYS) {
                Blocked.add(1)
                Outcome.Return(false)
            } else {
                Outcome.Proceed
            }
        },
    ),
)
