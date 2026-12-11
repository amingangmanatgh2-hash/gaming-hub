package com.aminck.apkultra

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.StatFs
import com.android.apksig.ApkVerifier
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Inspection only: no mutation, re-signing or assumptions about installability. */
object ApkScanner {
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
    fun scan(context: Context, file: File): JSONObject {
        val findings = JSONArray()
        fun finding(severity: String, code: String, message: String) { findings.put(JSONObject().put("severity", severity).put("code", code).put("message", message)) }
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input -> val b = ByteArray(65536); while (true) { val n = input.read(b); if (n < 0) break; digest.update(b, 0, n) } }
        val archive = ArchiveInspector.inspect(file)
        archive.findings.forEach { finding(it.severity, it.code, it.message) }
        if (archive.abis.isNotEmpty() && archive.abis.intersect(Build.SUPPORTED_ABIS.toSet()).isEmpty()) finding("error", "ABI", "کتابخانه‌های بومی با ABI دستگاه سازگار نیستند.")
        @Suppress("DEPRECATION")
        val pkg = try { context.packageManager.getPackageArchiveInfo(file.path, 0) } catch (_: Exception) { null }
        if (pkg == null) finding("warning", "PACKAGE_UNKNOWN", "اندروید نتوانست اطلاعات بسته را بخواند؛ معتبر بودن manifest نامشخص است.")
        val app = pkg?.applicationInfo
        if (app != null && app.minSdkVersion > Build.VERSION.SDK_INT) finding("error", "SDK", "حداقل SDK بسته از نسخه دستگاه بالاتر است.")
        val signature = JSONObject().put("status", "unknown")
        if (archive.complete) {
            try {
                val result = ApkVerifier.Builder(file).setMinCheckedPlatformVersion(Build.VERSION.SDK_INT).setMaxCheckedPlatformVersion(Build.VERSION.SDK_INT).build().verify()
                signature.put("status", if (result.isVerified) "verified_for_device_sdk" else "invalid_for_device_sdk")
                signature.put("v1", result.isVerifiedUsingV1Scheme).put("v2", result.isVerifiedUsingV2Scheme).put("v3", result.isVerifiedUsingV3Scheme)
                signature.put("certificate_sha256", JSONArray(result.signerCertificates.map { hex(MessageDigest.getInstance("SHA-256").digest(it.encoded)) }))
                signature.put("errors", JSONArray(result.errors.map { it.toString().take(500) }))
                if (!result.isVerified) finding("error", "SIGNATURE", "تأیید امضا برای نسخهٔ Android این دستگاه ناموفق بود؛ جزئیات در گزارش.")
            } catch (e: Exception) { signature.put("error", e.javaClass.simpleName); finding("warning", "SIGNATURE_UNKNOWN", "امضا قابل بررسی نبود و وضعیت آن نامشخص است.") }
            catch (e: LinkageError) { signature.put("error", e.javaClass.simpleName); finding("warning", "SIGNATURE_UNKNOWN", "بررسی‌کنندهٔ امضا روی این دستگاه در دسترس نیست.") }
        }
        finding("info", "LIMITATIONS", "وابستگی split، تعارض با نسخه نصب‌شده و نصب‌پذیری به طور کامل تأیید نمی‌شوند. هیچ تعمیری انجام نشده است.")
        val memory = ActivityManager.MemoryInfo(); (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        return JSONObject().put("sha256", hex(digest.digest())).put("bytes", file.length()).put("entries", archive.entries).put("inspection_complete", archive.complete)
            .put("package", pkg?.packageName ?: JSONObject.NULL).put("min_sdk", app?.minSdkVersion ?: JSONObject.NULL)
            .put("apk_abis", JSONArray(archive.abis.toList())).put("device_abis", JSONArray(Build.SUPPORTED_ABIS.toList()))
            .put("device_sdk", Build.VERSION.SDK_INT).put("device_free_bytes", StatFs(context.filesDir.path).availableBytes)
            .put("device_available_ram", memory.availMem).put("device_low_ram", memory.lowMemory).put("signature", signature).put("findings", findings)
    }
}
