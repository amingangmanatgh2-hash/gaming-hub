package com.amin.racing3d.core.update

import android.app.Activity
import android.content.Context

/** Direct (GitHub release) build: full in-app APK updater driven by the HTTPS manifest. */
object StoreChannel {
    const val ID = "direct"
    const val usesManifest = true
    const val canDownload = true

    fun offer(m: UpdateManifest, installed: Long, debug: Boolean, fa: Boolean): UpdateOffer? {
        val asset = (if (debug) m.debugApk else m.apk) ?: return null
        val mandatory = m.mandatory || installed < m.minSupportedVersionCode
        return UpdateOffer(m.versionCode, m.versionName, mandatory, m.notes(fa), asset)
    }

    fun engine(ctx: Context): ApkUpdateEngine = DirectUpdateEngine.get(ctx)

    /** not a store build: nothing to open */
    fun openStore(activity: Activity, checkUpdate: Boolean): Boolean = false
}
