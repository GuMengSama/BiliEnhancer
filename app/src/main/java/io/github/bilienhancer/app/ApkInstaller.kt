package io.github.bilienhancer.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import androidx.core.app.PendingIntentCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import io.github.bilienhancer.core.Apk
import io.github.bilienhancer.net.ReleaseHttp
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

sealed interface InstallStep {
    data class Downloading(val percent: Int) : InstallStep

    /** The system wants the person's word: [ask] opens its page. */
    data class Confirm(val ask: Intent) : InstallStep
}

/** Installs an update of this app. The flow ends when the system is done or the person declines, and fails with an [IOException] that says why. */
fun interface ApkInstaller {
    fun install(apk: Apk): Flow<InstallStep>
}

/** Downloads straight into an install session, so no APK is left behind. The system refuses one with another package name or key. */
class SessionInstaller(private val context: Context) : ApkInstaller {
    override fun install(apk: Apk): Flow<InstallStep> = flow {
        val installer = context.packageManager.packageInstaller
        // Left by a run whose process died.
        for (session in installer.mySessions) installer.drop(session.sessionId)
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.size)
        }
        val id = installer.createSession(params)
        val action = "${context.packageName}.INSTALL_STATUS.$id"
        val statuses = Channel<Intent>(Channel.UNLIMITED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                statuses.trySend(intent)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("update.apk", 0, apk.size).use { out ->
                    var shown = -1
                    ReleaseHttp.download(apk, out) { bytes ->
                        currentCoroutineContext().ensureActive()
                        val percent = (bytes * 100 / apk.size).toInt()
                        if (percent != shown) {
                            shown = percent
                            emit(InstallStep.Downloading(percent))
                        }
                    }
                    session.fsync(out)
                }
                currentCoroutineContext().ensureActive()
                // Mutable, because the system adds the status to it.
                val answer = checkNotNull(PendingIntentCompat.getBroadcast(context, id, Intent(action).setPackage(context.packageName), 0, true))
                session.commit(answer.intentSender)
            }
            for (status in statuses) {
                when (val code = status.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION ->
                        emit(InstallStep.Confirm(checkNotNull(IntentCompat.getParcelableExtra(status, Intent.EXTRA_INTENT, Intent::class.java))))
                    PackageInstaller.STATUS_SUCCESS -> return@flow
                    PackageInstaller.STATUS_FAILURE_ABORTED -> {
                        if (status.hasExtra(EXTRA_VERIFICATION_FAILURE)) throw IOException(verificationReason(status.getIntExtra(EXTRA_VERIFICATION_FAILURE, 0)))
                        return@flow
                    }
                    else -> throw IOException(reason(code, status.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)))
                }
            }
        } finally {
            context.unregisterReceiver(receiver)
            installer.drop(id)
        }
    }.catch { e ->
        // The package installer refuses with unchecked exceptions, such as SecurityException where installing is restricted.
        throw if (e is RuntimeException && e !is CancellationException) IOException("系统拒绝了安装请求", e) else e
    }.flowOn(Dispatchers.IO)

    private fun PackageInstaller.drop(id: Int) {
        try {
            abandonSession(id)
        } catch (_: SecurityException) {
            // How the system says that the session is already gone.
        }
    }

    private fun verificationReason(code: Int): String = when (code) {
        VERIFICATION_NETWORK_UNAVAILABLE -> "系统无法联网验证开发者"
        VERIFICATION_DEVELOPER_BLOCKED -> "系统未通过开发者验证"
        else -> "系统未能完成开发者验证"
    }

    private fun reason(code: Int, message: String?): String = when (code) {
        PackageInstaller.STATUS_FAILURE_BLOCKED -> "安装被系统拦截"
        PackageInstaller.STATUS_FAILURE_CONFLICT -> "与已安装的版本冲突，可能是签名不同"
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "与此设备不兼容"
        PackageInstaller.STATUS_FAILURE_INVALID -> "安装包无效"
        PackageInstaller.STATUS_FAILURE_STORAGE -> "存储空间不足"
        else -> message ?: "系统未说明原因"
    }

    /** [PackageInstaller]'s own constants, which are only in API 36.1 and later. */
    private companion object {
        const val EXTRA_VERIFICATION_FAILURE = "android.content.pm.extra.DEVELOPER_VERIFICATION_FAILURE_REASON"
        const val VERIFICATION_NETWORK_UNAVAILABLE = 1
        const val VERIFICATION_DEVELOPER_BLOCKED = 2
    }
}
