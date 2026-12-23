package io.github.bilienhancer.core

internal val teenPopup = Feature(
    key = Features.TEEN_POPUP,
    title = "关闭青少年模式提醒",
    category = Category.STARTUP,
    defaultOn = false,
    needsRestart = true,
    rules = listOf(
        Rule.Method(MethodRef("com.bilibili.teenagersmode.TeenagersMode", "showDialogIfNeed", listOf("android.app.Activity"))) {
            Outcome.Return(null)
        },
    ),
)
