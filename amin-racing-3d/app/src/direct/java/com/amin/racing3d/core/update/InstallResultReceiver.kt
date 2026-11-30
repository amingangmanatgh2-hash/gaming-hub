package com.amin.racing3d.core.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Handler
import android.os.Looper

/** Hands PackageInstaller results back to the update UI (main thread). */
object InstallEvents {
    @Volatile var callback: ((Int, String?) -> Unit)? = null
    fun deliver(status: Int, message: String?) {
        Handler(Looper.getMainLooper()).post { callback?.invoke(status, message) }
    }
}

/**
 * Receives the status of the PackageInstaller session. STATUS_PENDING_USER_ACTION carries the
 * system confirmation screen, which is started here (the player confirms or cancels there).
 */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33)
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    try {
                        context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        InstallEvents.deliver(ApkUpdateEngine.I_USER_ACTION, null)
                    } catch (e: Exception) {
                        InstallEvents.deliver(ApkUpdateEngine.I_FAILED, e.message)
                    }
                } else InstallEvents.deliver(ApkUpdateEngine.I_FAILED, msg)
            }
            PackageInstaller.STATUS_SUCCESS -> InstallEvents.deliver(ApkUpdateEngine.I_SUCCESS, msg)
            PackageInstaller.STATUS_FAILURE_ABORTED -> InstallEvents.deliver(ApkUpdateEngine.I_ABORTED, msg)
            PackageInstaller.STATUS_FAILURE_CONFLICT -> InstallEvents.deliver(ApkUpdateEngine.I_CONFLICT, msg)
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> InstallEvents.deliver(ApkUpdateEngine.I_INCOMPATIBLE, msg)
            PackageInstaller.STATUS_FAILURE_STORAGE -> InstallEvents.deliver(ApkUpdateEngine.I_STORAGE, msg)
            PackageInstaller.STATUS_FAILURE_INVALID -> InstallEvents.deliver(ApkUpdateEngine.I_INVALID, msg)
            PackageInstaller.STATUS_FAILURE_BLOCKED -> InstallEvents.deliver(ApkUpdateEngine.I_BLOCKED, msg)
            else -> InstallEvents.deliver(ApkUpdateEngine.I_FAILED, msg)
        }
    }

    companion object {
        const val ACTION = "com.amin.racing3d.UPDATE_INSTALL_STATUS"
    }
}
