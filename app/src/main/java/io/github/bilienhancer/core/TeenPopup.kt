package io.github.bilienhancer.core

internal val teenPopup = Feature(
    key = Features.TEEN_POPUP,
    title = "关闭青少年模式提醒",
    summary = "不再在启动时弹出青少年模式提醒。服务器下发的强制青少年模式、宵禁和家长控制不受影响。",
    category = Category.POPUP,
    defaultOn = false,
    rules = listOf(
        Rule.Method(MethodRef("com.bilibili.teenagersmode.TeenagersMode", "showDialogIfNeed", listOf("android.app.Activity"))) {
            Outcome.Return(null)
        },
    ),
)
