package io.github.bilipure.hook

import android.util.Log
import io.github.bilipure.BuildConfig
import io.github.bilipure.core.AdapterKind
import io.github.bilipure.core.AdapterReport
import io.github.bilipure.core.AdapterStatus
import io.github.bilipure.core.Config
import io.github.bilipure.core.Diagnostics
import io.github.bilipure.core.Features
import io.github.bilipure.core.Router
import io.github.bilipure.core.Rule
import io.github.libxposed.api.XposedModule

/** Everything that lives in the host process. Each part installs on its own and a failure stays in that part. */
class HostRuntime(
    private val module: XposedModule,
    private val processName: String,
    private val classLoader: ClassLoader,
) {
    private val log = AndroidLogger(module)
    private val config = Config(Features.all)
    private val router = Router(Features.all, config, log)
    private val remoteConfig = RemoteConfig(module, config, log)
    private val settingsEntry = SettingsEntry(module, log, ::diagnostics)
    private val adapters = listOf<Adapter>(
        MossAdapter(module, router, log),
        RestAdapter(module, router, log),
        KxAdapter(module, router, log),
    )
    private val methodHooks = MethodHooks(module, router, log)

    fun start() {
        step("banner") {
            log.info("start process=$processName framework=${module.frameworkName} ${module.frameworkVersion} build=${BuildConfig.BUILD_TYPE}")
        }
        if (BuildConfig.EMPTY) return
        step("config") {
            remoteConfig.start()
            log.info("config source=${config.source}")
        }
        for (adapter in adapters) {
            step("adapter ${adapter.kind.id}") {
                adapter.install(classLoader)
                log.info("adapter ${adapter.kind.id}: ${adapter.status}")
            }
        }
        step("method hooks") {
            methodHooks.install(classLoader)
            for (target in router.methodTargets) {
                log.info("method hook ${target.className}.${target.name}: ${methodHooks.status(target)}")
            }
        }
        step("settings entry") {
            for ((fragment, status) in settingsEntry.install(classLoader)) {
                log.info("settings entry $fragment: $status")
            }
        }
    }

    /** Nothing a part does may stop the next part or reach the host. */
    private fun step(name: String, block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            Log.e(AndroidLogger.TAG, "$name failed", t)
        }
    }

    /** A snapshot for the settings app. */
    fun diagnostics(): Diagnostics {
        val byKind = adapters.associateBy { it.kind }
        return Diagnostics(
            process = processName,
            config = config.source,
            adapters = adapters.map { AdapterReport(it.kind.id, it.status, it.calls) } +
                AdapterReport(AdapterKind.METHOD.id, methodHooks.status, methodHooks.calls),
            features = router.featureStatuses { rule ->
                if (rule is Rule.Method) methodHooks.status(rule.target) else byKind.getValue(rule.kind).status
            },
        )
    }
}
