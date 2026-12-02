package io.github.bilipure.hook

import io.github.bilipure.core.AdapterReport
import io.github.bilipure.core.AdapterStatus
import io.github.bilipure.core.Config
import io.github.bilipure.core.Diagnostics
import io.github.bilipure.core.Features
import io.github.bilipure.core.Router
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
    private val adapters = listOf<Adapter>(
        MossAdapter(module, router, log),
        RestAdapter(module, router, log),
        KxAdapter(module, router, log),
    )

    fun start() {
        log.info("start process=$processName framework=${module.frameworkName} ${module.frameworkVersion}")
        remoteConfig.start()
        log.info("config source=${config.source}")
        for (adapter in adapters) {
            adapter.install(classLoader)
            log.info("adapter ${adapter.kind.id}: ${adapter.status}")
        }
    }

    /** A snapshot for the settings app. */
    fun diagnostics(): Diagnostics {
        val byKind = adapters.associateBy { it.kind }
        return Diagnostics(
            process = processName,
            config = config.source,
            adapters = adapters.map { AdapterReport(it.kind.id, it.status, it.calls) },
            features = router.featureStatuses { byKind.getValue(it).status },
        )
    }
}
