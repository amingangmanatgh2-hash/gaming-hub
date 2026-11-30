package com.amin.racing3d.core.update

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import com.amin.racing3d.BuildConfig
import com.amin.racing3d.core.update.ApkUpdateEngine.Companion.E_HASH
import com.amin.racing3d.core.update.ApkUpdateEngine.Companion.E_HTTP
import com.amin.racing3d.core.update.ApkUpdateEngine.Companion.E_IO
import com.amin.racing3d.core.update.ApkUpdateEngine.Companion.E_NETWORK
import com.amin.racing3d.core.update.ApkUpdateEngine.Companion.E_OLDER
import com.amin.racing3d.core.update.ApkUpdateEngine.Companion.E_PACKAGE
import com.amin.racing3d.core.update.ApkUpdateEngine.Companion.E_SIGNATURE
import com.amin.racing3d.core.update.ApkUpdateEngine.Companion.E_SIZE
import com.amin.racing3d.core.update.ApkUpdateEngine.Companion.E_STORAGE
import com.amin.racing3d.core.update.ApkUpdateEngine.Companion.E_TIMEOUT
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest

/**
 * Resumable HTTPS download of the update APK into app-private storage, SHA-256 + package
 * verification, then installation through the system [PackageInstaller] (the player always
 * confirms in the system dialog — nothing is installed silently).
 */
class DirectUpdateEngine private constructor(ctx: Context) : ApkUpdateEngine {
    private val app = ctx.applicationContext
    private val dir = File(app.filesDir, "updates")
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var cancelFlag = false
    @Volatile private var worker: Thread? = null

    override val running: Boolean get() = worker?.isAlive == true

    private fun baseName(o: UpdateOffer): String = "update-${o.versionCode}-${o.asset!!.sha256.take(12)}"
    private fun partFile(o: UpdateOffer) = File(dir, baseName(o) + ".part")
    private fun apkFile(o: UpdateOffer) = File(dir, baseName(o) + ".apk")

    override fun resumableBytes(offer: UpdateOffer): Long {
        if (offer.asset == null) return 0
        val p = partFile(offer)
        return if (p.exists() && p.length() in 1 until offer.asset.size) p.length() else 0
    }

    override fun isReady(offer: UpdateOffer): Boolean {
        val a = offer.asset ?: return false
        val f = apkFile(offer)
        return f.exists() && f.length() == a.size
    }

    override fun start(offer: UpdateOffer, listener: ApkUpdateEngine.Listener) {
        if (running || offer.asset == null) return
        cancelFlag = false
        val t = Thread({ runDownload(offer, listener) }, "update-download")
        worker = t
        t.start()
    }

    override fun cancel() { cancelFlag = true }

    override fun discard() {
        cancelFlag = true
        dir.listFiles()?.forEach { it.delete() }
    }

    // ------------------------------------------------------------------ download
    private fun post(r: () -> Unit) { main.post(r) }

    private fun runDownload(o: UpdateOffer, l: ApkUpdateEngine.Listener) {
        val a = o.asset!!
        dir.mkdirs()
        // keep only files of this exact asset (older partial downloads are dropped)
        dir.listFiles()?.forEach { if (!it.name.startsWith(baseName(o))) it.delete() }
        val part = partFile(o)
        val out = apkFile(o)
        if (out.exists() && out.length() == a.size) { verifyAndFinish(o, out, l, alreadyFinal = true); return }
        var have = if (part.exists()) part.length() else 0L
        if (have > a.size) { part.delete(); have = 0 }
        val free = dir.usableSpace
        if (free < (a.size - have) + 16L * 1024 * 1024) { post { l.onFailed(E_STORAGE, (free / 1048576).toString()) }; return }

        var attempt = 0
        while (true) {
            if (cancelFlag) { post { l.onCancelled() }; return }
            if (have == a.size) break
            val res = downloadOnce(a, part, have, l)
            when {
                res == RESULT_OK -> { have = part.length(); if (have == a.size) break }
                res == RESULT_CANCEL -> { post { l.onCancelled() }; return }
                res == RESULT_RESTART && attempt < 2 -> { part.delete(); have = 0; attempt++ }
                res == RESULT_RETRY && attempt < 3 -> {
                    // dropped connection: short back-off, then resume from what we have
                    attempt++
                    SystemClock.sleep(1500L * attempt)
                    have = if (part.exists()) part.length() else 0
                }
                else -> { post { l.onFailed(lastError, lastDetail) }; return }
            }
        }
        if (!part.renameTo(out)) { post { l.onFailed(E_IO, "rename") }; return }
        verifyAndFinish(o, out, l, alreadyFinal = false)
    }

    @Volatile private var lastError = E_NETWORK
    @Volatile private var lastDetail: String? = null

    private fun fail(err: Int, detail: String?, result: Int): Int { lastError = err; lastDetail = detail; return result }

    /** one HTTP request (following up to 5 HTTPS redirects), appending to [part] */
    private fun downloadOnce(a: UpdateManifest.Asset, part: File, haveIn: Long, l: ApkUpdateEngine.Listener): Int {
        var have = haveIn
        var url = a.url
        var conn: HttpURLConnection? = null
        try {
            var code = 0
            for (i in 0..5) {
                val c = URL(url).openConnection() as HttpURLConnection
                c.instanceFollowRedirects = false
                c.connectTimeout = 15000
                c.readTimeout = 20000
                c.useCaches = false
                c.setRequestProperty("User-Agent", "AminRacing3D/${BuildConfig.VERSION_CODE}")
                c.setRequestProperty("Accept-Encoding", "identity")
                if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
                code = c.responseCode
                if (code in 300..399) {
                    val loc = c.getHeaderField("Location")
                    c.disconnect()
                    if (loc == null) return fail(E_HTTP, code.toString(), RESULT_FAIL)
                    val next = URL(URL(url), loc).toString()
                    if (!next.startsWith("https://")) return fail(E_HTTP, "insecure redirect", RESULT_FAIL)
                    url = next
                    continue
                }
                conn = c
                break
            }
            val c = conn ?: return fail(E_HTTP, "redirects", RESULT_FAIL)
            when (code) {
                206 -> {
                    val cr = c.getHeaderField("Content-Range") ?: ""
                    val start = Regex("bytes (\\d+)-").find(cr)?.groupValues?.get(1)?.toLongOrNull()
                    if (start != have) return RESULT_RESTART
                }
                200 -> {
                    if (have > 0) { have = 0; part.delete() }   // server ignored the range: start over
                    val len = c.contentLengthLong
                    if (len > 0 && len != a.size) return fail(E_SIZE, "$len/${a.size}", RESULT_FAIL)
                }
                416 -> return RESULT_RESTART
                else -> return fail(E_HTTP, code.toString(), if (code >= 500) RESULT_RETRY else RESULT_FAIL)
            }
            val buf = ByteArray(64 * 1024)
            var lastUi = 0L
            var winStart = SystemClock.elapsedRealtime()
            var winBytes = 0L
            var speed = 0L
            FileOutputStream(part, have > 0).use { fos ->
                c.inputStream.use { inp ->
                    while (true) {
                        if (cancelFlag) return RESULT_CANCEL
                        val n = inp.read(buf)
                        if (n < 0) break
                        fos.write(buf, 0, n)
                        have += n
                        winBytes += n
                        if (have > a.size) return fail(E_SIZE, "> ${a.size}", RESULT_RESTART)
                        val now = SystemClock.elapsedRealtime()
                        if (now - winStart >= 1000) {
                            speed = winBytes * 1000 / (now - winStart)
                            winStart = now; winBytes = 0
                        }
                        if (now - lastUi >= 120) {
                            lastUi = now
                            val d = have; val s = speed
                            post { l.onProgress(d, a.size, s) }
                        }
                    }
                    fos.fd.sync()
                }
            }
            val d = have
            post { l.onProgress(d, a.size, speed) }
            return if (have == a.size) RESULT_OK else fail(E_NETWORK, "eof", RESULT_RETRY)
        } catch (e: SocketTimeoutException) {
            return fail(E_TIMEOUT, null, RESULT_RETRY)
        } catch (e: UnknownHostException) {
            return fail(E_NETWORK, "dns", RESULT_FAIL)
        } catch (e: IOException) {
            if (dir.usableSpace < 1024 * 1024) return fail(E_STORAGE, "0", RESULT_FAIL)
            return fail(E_NETWORK, e.javaClass.simpleName, RESULT_RETRY)
        } catch (e: Exception) {
            return fail(E_IO, e.javaClass.simpleName, RESULT_FAIL)
        } finally {
            conn?.disconnect()
        }
    }

    // ------------------------------------------------------------------ verification
    private fun verifyAndFinish(o: UpdateOffer, f: File, l: ApkUpdateEngine.Listener, alreadyFinal: Boolean) {
        val a = o.asset!!
        post { l.onVerifying() }
        if (f.length() != a.size) { f.delete(); post { l.onFailed(E_SIZE, "${f.length()}/${a.size}") }; return }
        val sha = try { sha256(f) } catch (e: Exception) { post { l.onFailed(E_IO, "read") }; return }
        if (sha != a.sha256) { f.delete(); post { l.onFailed(E_HASH, null) }; return }
        val check = checkPackage(f, o)
        if (check != 0) { if (check != E_SIGNATURE) f.delete(); post { l.onFailed(check, null) }; return }
        if (cancelFlag && !alreadyFinal) { post { l.onCancelled() }; return }
        post { l.onReady() }
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(f).use { inp ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = inp.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** same package, the announced versionCode, newer than installed, same signing certificate */
    private fun checkPackage(f: File, o: UpdateOffer): Int {
        val pm = app.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else 0
        val info: PackageInfo = pm.getPackageArchiveInfo(f.absolutePath, flags) ?: return E_PACKAGE
        if (info.packageName != app.packageName) return E_PACKAGE
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        if (code != o.versionCode) return E_PACKAGE
        if (code <= UpdateService.installedVersionCode(app)) return E_OLDER
        if (Build.VERSION.SDK_INT >= 28) {
            val newCerts = info.signingInfo?.let { si ->
                (if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory)?.map { it.toCharsString() }
            }
            val mine = try {
                pm.getPackageInfo(app.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.let { si ->
                    (if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory)?.map { it.toCharsString() }
                }
            } catch (e: Exception) { null }
            // only judged when both sides could be read; the installer enforces it anyway
            if (!newCerts.isNullOrEmpty() && !mine.isNullOrEmpty() && newCerts.intersect(mine.toSet()).isEmpty()) return E_SIGNATURE
        }
        return 0
    }

    // ------------------------------------------------------------------ installation
    override fun canInstall(activity: Activity): Boolean = activity.packageManager.canRequestPackageInstalls()

    override fun openInstallPermissionSettings(activity: Activity): Boolean = try {
        activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + activity.packageName)))
        true
    } catch (e: Exception) {
        false
    }

    override fun install(activity: Activity, offer: UpdateOffer, result: (status: Int, message: String?) -> Unit) {
        val f = apkFile(offer)
        InstallEvents.callback = result
        Thread({
            try {
                val installer = app.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(app.packageName)
                params.setSize(f.length())
                if (Build.VERSION.SDK_INT >= 26) params.setInstallReason(android.content.pm.PackageManager.INSTALL_REASON_USER)
                val id = installer.createSession(params)
                installer.openSession(id).use { s ->
                    s.openWrite("base.apk", 0, f.length()).use { os ->
                        FileInputStream(f).use { it.copyTo(os, 64 * 1024) }
                        s.fsync(os)
                    }
                    val intent = Intent(app, InstallResultReceiver::class.java).setAction(InstallResultReceiver.ACTION)
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    val pi = PendingIntent.getBroadcast(app, id, intent, flags)
                    s.commit(pi.intentSender)
                }
            } catch (e: Exception) {
                post { InstallEvents.deliver(ApkUpdateEngine.I_FAILED, e.javaClass.simpleName + ": " + (e.message ?: "")) }
            }
        }, "update-install").start()
    }

    companion object {
        private const val RESULT_OK = 0
        private const val RESULT_FAIL = 1
        private const val RESULT_RETRY = 2
        private const val RESULT_RESTART = 3
        private const val RESULT_CANCEL = 4

        @Volatile private var instance: DirectUpdateEngine? = null
        fun get(ctx: Context): DirectUpdateEngine =
            instance ?: synchronized(this) { instance ?: DirectUpdateEngine(ctx).also { instance = it } }
    }
}
