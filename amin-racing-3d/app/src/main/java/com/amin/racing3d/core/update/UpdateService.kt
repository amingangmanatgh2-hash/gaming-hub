package com.amin.racing3d.core.update

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.amin.racing3d.BuildConfig
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Reads the HTTPS update manifest on a background thread and decides what to offer.
 *
 * The installed build is identified by its **versionCode** (the public versionName stays
 * "1.0.0" for every release). Which part of the manifest applies is decided by [StoreChannel]
 * (direct APK update or a Myket redirect).
 */
object UpdateService {
    const val CHECKING = 0
    const val OFFLINE = 1
    const val UP_TO_DATE = 2
    const val AVAILABLE = 3
    const val FAILED = 4
    /** a newer build exists but needs a newer Android version than this device has */
    const val UNSUPPORTED = 5
    /** no manifest URL configured / this build has no online update check */
    const val NOT_CONFIGURED = 6

    const val ERR_NONE = 0
    const val ERR_TIMEOUT = 1
    const val ERR_DNS = 2
    const val ERR_TLS = 3
    const val ERR_HTTP = 4
    const val ERR_FORMAT = 5
    const val ERR_IO = 6

    /** the update dialog was shown in this app process (survives recreate()) */
    @Volatile var dialogShown = false
    /** last successfully parsed manifest (also used for the gift-code service URL) */
    @Volatile var lastManifest: UpdateManifest? = null
        private set

    class Result(
        val state: Int,
        val installedCode: Long,
        val offer: UpdateOffer? = null,
        val error: Int = ERR_NONE,
        val httpCode: Int = 0,
        val requiredSdk: Int = 0
    )

    fun installedVersionCode(ctx: Context): Long = try {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    } catch (e: Exception) {
        BuildConfig.VERSION_CODE.toLong()
    }

    fun isOnline(ctx: Context): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun manifestUrls(): List<String> =
        BuildConfig.UPDATE_MANIFEST_URL.split('|').map { it.trim() }.filter { it.startsWith("https://") }

    /** Runs the check off the main thread; [done] is called on the main thread. */
    fun check(ctx: Context, done: (Result) -> Unit) {
        val app = ctx.applicationContext
        val main = Handler(Looper.getMainLooper())
        val installed = installedVersionCode(app)
        if (!StoreChannel.usesManifest || manifestUrls().isEmpty()) {
            main.post { done(Result(NOT_CONFIGURED, installed)) }
            return
        }
        if (!isOnline(app)) {
            main.post { done(Result(OFFLINE, installed)) }
            return
        }
        Thread({
            val r = runCheck(app, installed)
            main.post { done(r) }
        }, "update-check").start()
    }

    /**
     * Fetches and parses the manifest only to read its settings (e.g. the gift-code server URL),
     * independent of the "check for updates" setting. Blocking: call off the main thread.
     */
    fun refreshManifestBlocking(ctx: Context): UpdateManifest? {
        lastManifest?.let { return it }
        for (url in manifestUrls()) {
            val (text, _, _) = fetch(url)
            if (text == null) continue
            val m = try { UpdateManifest.parse(text, ctx.packageName) } catch (e: Exception) { continue }
            lastManifest = m
            return m
        }
        return null
    }

    private fun runCheck(ctx: Context, installed: Long): Result {
        var last = Result(FAILED, installed, error = ERR_IO)
        for (url in manifestUrls()) {
            val (text, err, http) = fetch(url)
            if (text == null) { last = Result(FAILED, installed, error = err, httpCode = http); continue }
            val m = try {
                UpdateManifest.parse(text, ctx.packageName)
            } catch (e: Exception) {
                last = Result(FAILED, installed, error = ERR_FORMAT); continue
            }
            lastManifest = m
            val offer = StoreChannel.offer(m, installed, BuildConfig.DEBUG, com.amin.racing3d.core.Lang.isFa)
                ?: return Result(UP_TO_DATE, installed)
            if (offer.versionCode <= installed) return Result(UP_TO_DATE, installed)
            if (m.minSdk > Build.VERSION.SDK_INT) return Result(UNSUPPORTED, installed, offer, requiredSdk = m.minSdk)
            return Result(AVAILABLE, installed, offer)
        }
        return last
    }

    /** GET with timeouts, HTTPS-only redirects and a size cap. Returns (body, error, httpCode). */
    private fun fetch(start: String): Triple<String?, Int, Int> {
        var url = start
        try {
            repeat(5) {
                val c = URL(url).openConnection() as HttpURLConnection
                c.instanceFollowRedirects = false
                c.connectTimeout = 8000
                c.readTimeout = 8000
                c.useCaches = false
                c.setRequestProperty("Accept", "application/json")
                c.setRequestProperty("Cache-Control", "no-cache")
                c.setRequestProperty("User-Agent", "AminRacing3D/${BuildConfig.VERSION_CODE}")
                try {
                    val code = c.responseCode
                    if (code in 300..399) {
                        val loc = c.getHeaderField("Location") ?: return Triple(null, ERR_HTTP, code)
                        val next = URL(URL(url), loc).toString()
                        if (!next.startsWith("https://")) return Triple(null, ERR_TLS, code)
                        url = next
                        return@repeat
                    }
                    if (code != 200) return Triple(null, ERR_HTTP, code)
                    val out = ByteArrayOutputStream()
                    c.inputStream.use { inp ->
                        val buf = ByteArray(8192)
                        while (true) {
                            val n = inp.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            if (out.size() > UpdateManifest.MAX_BYTES) return Triple(null, ERR_FORMAT, code)
                        }
                    }
                    return Triple(out.toString("UTF-8"), ERR_NONE, code)
                } finally {
                    c.disconnect()
                }
            }
            return Triple(null, ERR_HTTP, 310)
        } catch (e: SocketTimeoutException) {
            return Triple(null, ERR_TIMEOUT, 0)
        } catch (e: UnknownHostException) {
            return Triple(null, ERR_DNS, 0)
        } catch (e: SSLException) {
            return Triple(null, ERR_TLS, 0)
        } catch (e: Exception) {
            return Triple(null, ERR_IO, 0)
        }
    }
}
