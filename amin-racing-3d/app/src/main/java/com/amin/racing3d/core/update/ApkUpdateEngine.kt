package com.amin.racing3d.core.update

import android.app.Activity

/**
 * Download + install pipeline of the direct (GitHub) build. The Myket build has no engine
 * ([StoreChannel.engine] returns null) because Myket forbids in-app APK downloads.
 * All callbacks arrive on the main thread.
 */
interface ApkUpdateEngine {
    interface Listener {
        /** [speedBps] = bytes per second over the last ~second */
        fun onProgress(done: Long, total: Long, speedBps: Long)
        fun onVerifying()
        /** download finished and the SHA-256 / package checks passed; ready to install */
        fun onReady()
        fun onFailed(error: Int, detail: String?)
        fun onCancelled()
    }

    /** bytes of a partial download of exactly this asset that can be resumed (0 = none) */
    fun resumableBytes(offer: UpdateOffer): Long

    /** a fully downloaded and verified file of this offer already exists */
    fun isReady(offer: UpdateOffer): Boolean

    fun start(offer: UpdateOffer, listener: Listener)
    fun cancel()
    fun discard()
    val running: Boolean

    /** Android "install unknown apps" permission for this app */
    fun canInstall(activity: Activity): Boolean
    /** opens the system screen where the player can allow installs from this app */
    fun openInstallPermissionSettings(activity: Activity): Boolean

    /** Hands the verified APK to the system PackageInstaller; result comes through [InstallEvents]. */
    fun install(activity: Activity, offer: UpdateOffer, result: (status: Int, message: String?) -> Unit)

    companion object {
        const val E_NETWORK = 1
        const val E_TIMEOUT = 2
        const val E_HTTP = 3
        const val E_STORAGE = 4
        const val E_SIZE = 5
        const val E_HASH = 6
        const val E_PACKAGE = 7
        const val E_SIGNATURE = 8
        const val E_IO = 9
        const val E_OLDER = 10

        // install results (subset of PackageInstaller statuses, mapped)
        const val I_SUCCESS = 0
        const val I_USER_ACTION = 1
        const val I_ABORTED = 2
        const val I_CONFLICT = 3
        const val I_INCOMPATIBLE = 4
        const val I_STORAGE = 5
        const val I_INVALID = 6
        const val I_BLOCKED = 7
        const val I_FAILED = 8
    }
}
