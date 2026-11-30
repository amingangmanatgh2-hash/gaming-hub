package com.amin.racing3d.core.update

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Myket build. Myket's publishing rules forbid downloading/installing a new version from inside
 * the app ("users must be directed to the app's Myket page to update"), so this build:
 *  - never downloads an APK (no engine, no REQUEST_INSTALL_PACKAGES permission),
 *  - only tells the player about a new version once the `myket` section of the manifest says
 *    the version is live on Myket, and
 *  - sends the player to Myket with the official in-app-update intent
 *    `myket://check-update?id=<package>` (Myket client 9.8.9+), falling back to the app page.
 */
object StoreChannel {
    const val ID = "myket"
    const val usesManifest = true
    const val canDownload = false

    private const val PKG = "com.amin.racing3d"

    fun offer(m: UpdateManifest, installed: Long, debug: Boolean, fa: Boolean): UpdateOffer? {
        val e = m.myket ?: return null
        val mandatory = e.mandatory || installed < e.minSupportedVersionCode
        return UpdateOffer(e.versionCode, m.versionName, mandatory, m.notes(fa), null)
    }

    fun engine(ctx: Context): ApkUpdateEngine? = null

    /**
     * Opens Myket: [checkUpdate] = Myket's own update check dialog, otherwise the app page.
     * Returns false when neither Myket nor a browser can be opened.
     */
    fun openStore(activity: Activity, checkUpdate: Boolean): Boolean {
        val tries = ArrayList<String>()
        if (checkUpdate) tries += "myket://check-update?id=$PKG"
        tries += "myket://details?id=$PKG"
        tries += "https://myket.ir/app/$PKG"
        for (u in tries) {
            try {
                val i = Intent(Intent.ACTION_VIEW, Uri.parse(u))
                activity.startActivity(i)
                return true
            } catch (e: ActivityNotFoundException) {
                // try the next form
            } catch (e: SecurityException) {
            }
        }
        return false
    }
}
