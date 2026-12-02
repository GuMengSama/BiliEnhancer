package io.github.bilipure.hook

import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam

class BiliPureModule : XposedModule() {
    private var processName = ""

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processName = param.processName
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName != HOST_PACKAGE || processName != HOST_PACKAGE) return
    }

    companion object {
        const val HOST_PACKAGE = "tv.danmaku.bili"
    }
}
