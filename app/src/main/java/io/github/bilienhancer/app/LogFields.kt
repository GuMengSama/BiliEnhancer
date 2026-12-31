package io.github.bilienhancer.app

import io.github.bilienhancer.core.AdapterKind
import io.github.bilienhancer.core.BoolSetting
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.FlagSource
import io.github.bilienhancer.core.IntSetting
import io.github.bilienhancer.core.LinesSetting
import io.github.bilienhancer.core.ModesSetting
import io.github.bilienhancer.core.MultiChoiceSetting
import io.github.bilienhancer.core.PointNames
import io.github.bilienhancer.core.Setting
import io.github.bilienhancer.core.SettingsPoints
import io.github.bilienhancer.core.TextSetting
import io.github.bilienhancer.core.Thrown
import io.github.bilienhancer.core.shared

/** Export schema. Never copy arbitrary messages, URLs, identifiers or setting values from the host. */
internal object LogFields {
    private val points by lazy {
        (Features.all.flatMap { it.rules }.map { it.point } + SettingsPoints.all.map { it.id } + AdapterKind.entries.map { it.id }).associateWith(PointNames::short)
    }
    private val steps = setOf(
        "banner", "faults", "restart", "counts", "config", "sponsor players", "card lists", "live links",
        "region unlock", "hook points", "restart report", "ready",
    )
    private val frameworks = listOf("LSPosed", "Xposed", "Vector", "NPatch", "LSPatch", "EdXposed")
    private const val VERSION = "[0-9]{1,4}(?:\\.[0-9]{1,4}){0,2}"
    private val versionPattern = Regex(VERSION)
    private val hostPattern = Regex("$VERSION(?: \\([0-9]{1,8}\\))?")
    private val buildPattern = Regex("$VERSION \\([0-9]{1,8}\\) (?:[a-fA-F0-9]{7}|local)")

    fun framework(name: String) = frameworks.firstOrNull { it.equals(name, ignoreCase = true) } ?: "other"
    fun version(value: String) = value.takeIf(versionPattern::matches) ?: "?"
    fun host(value: String?) = value?.takeIf(hostPattern::matches) ?: "?"
    fun build(value: String?) = value?.takeIf(buildPattern::matches) ?: "?"
    fun feature(key: String) = Features.byKey(key)?.key ?: "?"
    fun point(id: String) = points[id] ?: "?"
    fun step(name: String?) = name?.takeIf { it in steps }?.replace(' ', '_') ?: "?"

    fun config(source: String?) = when {
        source == "remote" -> "remote"
        source?.startsWith("defaults") == true -> "defaults"
        else -> "?"
    }

    fun idle(value: String) = when {
        value == "version" || value == "unhooked" -> value
        value.startsWith("needs ") -> "needs:" + feature(value.removePrefix("needs "))
        else -> "?"
    }

    fun location(error: Thrown) = when {
        error.where == "start" -> "start"
        error.where.startsWith("start ") -> "start." + step(error.where.removePrefix("start "))
        error.where.startsWith("feature ") -> feature(error.where.removePrefix("feature "))
        else -> "?"
    }

    // A throwable message or a custom class name can contain private data. Keep known exception types only.
    private val types = setOf(
        "Throwable", "Exception", "RuntimeException", "Error", "AssertionError", "IllegalStateException",
        "IllegalArgumentException", "UnsupportedOperationException", "NullPointerException", "ClassCastException",
        "IndexOutOfBoundsException", "ArrayIndexOutOfBoundsException", "StringIndexOutOfBoundsException",
        "ConcurrentModificationException", "NoSuchElementException", "ArithmeticException", "NumberFormatException",
        "ClassNotFoundException", "NoSuchMethodException", "NoSuchFieldException", "IllegalAccessException",
        "InstantiationException", "InvocationTargetException", "ReflectiveOperationException", "SecurityException",
        "NoClassDefFoundError", "NoSuchMethodError", "NoSuchFieldError", "AbstractMethodError", "LinkageError",
        "IncompatibleClassChangeError", "IllegalAccessError", "VerifyError", "UnsatisfiedLinkError",
        "ExceptionInInitializerError", "OutOfMemoryError", "StackOverflowError", "IOException", "EOFException",
        "FileNotFoundException", "InterruptedIOException", "SocketException", "SocketTimeoutException",
        "ConnectException", "UnknownHostException", "SSLException", "SSLHandshakeException", "ProtocolException",
        "JSONException", "TimeoutException", "CancellationException", "InterruptedException", "RemoteException",
        "DeadObjectException", "TransactionTooLargeException", "BadParcelableException", "ResourcesNotFoundException",
        "ActivityNotFoundException",
    )

    fun type(message: String) = message.substringBefore(':').substringAfterLast('.').takeIf { it in types } ?: "unknown"

    // R8 marks both programs with fixed source names. Exclude unrelated app, device and plugin frames.
    private val releaseFrame = Regex("""at [A-Za-z_$][A-Za-z0-9_$.<>-]{1,155}\(BiliEnhancer(?:Host|Ui):[0-9]{1,7}\)""")
    private val debugFrame = Regex("""at io\.github\.bilienhancer\.[A-Za-z0-9_$.<>-]{1,155}\([A-Za-z0-9_]+\.kt:[0-9]{1,7}\)""")
    private val identifier = Regex("""(?i)BV[0-9a-z]{10}|[0-9]{8,}|token|cookie|authorization|sessdata|password|secret""")

    fun frames(error: Thrown): List<String> = error.frames.mapNotNull { line ->
        when {
            line.startsWith("Caused by: ") -> "Caused by: " + type(line.removePrefix("Caused by: "))
            (releaseFrame.matches(line) || debugFrame.matches(line)) && !identifier.containsMatchIn(line) -> line
            else -> null
        }
    }

    private val defaults = FlagSource { _, default -> default }

    /** Only finite options, list sizes and presence. Credentials and account/visual data are never exported. */
    fun option(setting: Setting, flags: FlagSource): String? {
        if (identifier.containsMatchIn(setting.key) || "credential" in setting.key) return null
        val value = when (setting) {
            is BoolSetting, is IntSetting, is MultiChoiceSetting -> setting.shared(flags).takeIf { it != setting.shared(defaults) }
            is ModesSetting -> setting.parse(flags.getString(setting.key, null)).filter { (key, mode) -> mode != setting.defaults[key] }
                .entries.joinToString(",") { (key, mode) -> "$key:$mode" }
            is LinesSetting -> LinesSetting.parse(flags.getString(setting.key, null)).size.takeIf { it > 0 }?.toString()
            is TextSetting -> if (flags.getString(setting.key, null).isNullOrBlank()) null else "set"
            else -> null
        }
        return value?.takeIf { it.isNotEmpty() && it.all { c -> c in '!'..'~' } }?.let { "${setting.key}=$it" }
    }
}
