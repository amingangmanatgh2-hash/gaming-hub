package com.amin.racing3d.core.update

import org.json.JSONObject

/**
 * The HTTPS update manifest (`update-manifest.json`, published by CI next to every release and
 * mirrored to the fixed `amin-racing-update` release). Example:
 *
 * ```
 * { "schema": 1, "app": "com.amin.racing3d",
 *   "versionCode": 5, "versionName": "1.0.0", "minSdk": 26,
 *   "mandatory": false, "minSupportedVersionCode": 4,
 *   "publishedAt": "2026-11-25T12:00:00Z",
 *   "notes": { "fa": "…", "en": "…" },
 *   "apk":      { "url": "https://…-direct-release.apk", "size": 1234567, "sha256": "64 hex" },
 *   "debugApk": { "url": "https://…-direct-debug.apk",   "size": 2345678, "sha256": "64 hex" },
 *   "myket": { "versionCode": 4, "mandatory": false, "minSupportedVersionCode": 0 },
 *   "services": { "giftApi": "https://….workers.dev" } }
 * ```
 * Everything is validated; a malformed manifest is rejected instead of being half-used.
 */
class UpdateManifest(
    val versionCode: Long,
    val versionName: String,
    val minSdk: Int,
    val mandatory: Boolean,
    val minSupportedVersionCode: Long,
    val publishedAt: String,
    val notesFa: String,
    val notesEn: String,
    val apk: Asset?,
    val debugApk: Asset?,
    val myket: StoreEntry?,
    val giftApi: String?
) {
    class Asset(val url: String, val size: Long, val sha256: String)
    class StoreEntry(val versionCode: Long, val mandatory: Boolean, val minSupportedVersionCode: Long)

    fun notes(fa: Boolean): String = if (fa) notesFa.ifBlank { notesEn } else notesEn.ifBlank { notesFa }

    companion object {
        const val MAX_BYTES = 64 * 1024
        /** larger APKs are refused (protects storage if the manifest were tampered with) */
        const val MAX_APK_BYTES = 300L * 1024 * 1024
        private val SHA = Regex("^[0-9a-f]{64}$")

        /** @throws IllegalArgumentException when anything required is missing or invalid */
        fun parse(text: String, expectedPackage: String): UpdateManifest {
            val o = JSONObject(text)
            val app = o.optString("app", expectedPackage)
            require(app == expectedPackage.removeSuffix(".debug")) { "manifest is for another app" }
            val vc = o.optLong("versionCode", -1)
            require(vc > 0) { "versionCode" }
            val vn = o.optString("versionName", "").trim()
            require(vn.isNotEmpty() && vn.length <= 32) { "versionName" }
            val notes = o.optJSONObject("notes")
            val my = o.optJSONObject("myket")
            val services = o.optJSONObject("services")
            val gift = services?.optString("giftApi", "")?.trim()?.takeIf { it.startsWith("https://") && it.length < 200 }
            return UpdateManifest(
                versionCode = vc,
                versionName = vn,
                minSdk = o.optInt("minSdk", 26),
                mandatory = o.optBoolean("mandatory", false),
                minSupportedVersionCode = o.optLong("minSupportedVersionCode", 0),
                publishedAt = o.optString("publishedAt", ""),
                notesFa = notes?.optString("fa", "")?.take(4000) ?: "",
                notesEn = notes?.optString("en", "")?.take(4000) ?: "",
                apk = asset(o.optJSONObject("apk")),
                debugApk = asset(o.optJSONObject("debugApk")),
                myket = my?.let {
                    val mvc = it.optLong("versionCode", 0)
                    if (mvc > 0) StoreEntry(mvc, it.optBoolean("mandatory", false), it.optLong("minSupportedVersionCode", 0)) else null
                },
                giftApi = gift
            )
        }

        private fun asset(a: JSONObject?): Asset? {
            a ?: return null
            val url = a.optString("url", "")
            val size = a.optLong("size", -1)
            val sha = a.optString("sha256", "").lowercase()
            require(url.startsWith("https://")) { "apk url must be https" }
            require(size in 1..MAX_APK_BYTES) { "apk size" }
            require(SHA.matches(sha)) { "apk sha256" }
            return Asset(url, size, sha)
        }
    }
}

/** What this build can offer the player, derived from the manifest by the store channel. */
class UpdateOffer(
    val versionCode: Long,
    val versionName: String,
    val mandatory: Boolean,
    val notes: String,
    /** null for store builds that only redirect (Myket) */
    val asset: UpdateManifest.Asset?
)
