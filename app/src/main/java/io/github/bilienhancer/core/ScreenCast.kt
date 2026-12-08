package io.github.bilienhancer.core

internal fun clearProjIntercept(body: Any): Any {
    val data = body.javaClass.fields.firstOrNull { it.name == "data" }?.get(body) ?: return body
    val setter = data.javaClass.methods.firstOrNull {
        it.name == "setInterceptSearchMachine" && it.parameterCount == 1 && !it.parameterTypes[0].isPrimitive
    } ?: return body
    setter.invoke(data, null)
    return body
}

internal val screenCast = Feature(
    key = Features.SCREEN_CAST,
    title = "解锁投屏",
    summary = "解除版权视频的投屏入口与设备拦截限制。",
    category = Category.PLAYER,
    defaultOn = false,
    rules = listOf(
        Rule.Moss("${Playerunite.SERVICE}/PlayViewUnite", edit = supportArcConf(Playerunite.ConfType.CASTCONF)),
        Rule.Moss("${Playerunite.SERVICE}/PlayHalfChannels", edit = unlockSetting(Playerunite.SettingType.CAST)),
        Rule.Rest("/x/tv/proj_intercept", optional = true, edit = ::clearProjIntercept),
    ),
)
