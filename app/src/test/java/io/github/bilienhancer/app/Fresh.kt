package io.github.bilienhancer.app

/** [ReportStore] reads its files once per process. This makes it read again, as after a restart of the module app. */
fun restartReportStore() {
    ReportStore::class.java.getDeclaredField("loaded").apply { isAccessible = true }.setBoolean(ReportStore, false)
}
