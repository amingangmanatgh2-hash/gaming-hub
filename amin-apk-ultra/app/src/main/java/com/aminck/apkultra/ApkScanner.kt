package com.aminck.apkultra

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import com.android.apksig.ApkVerifier
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Read-only analysis: APK bytes are never changed, installed, or sent to the AI backend. */
object ApkScanner {
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }

    fun scan(context: Context, file: File): JSONObject {
        require(file.isFile && file.length() > 0) { "فایل خالی یا غیرقابل‌خواندن است." }
        val findings = JSONArray()
        fun finding(severity: String, code: String, message: String) {
            findings.put(JSONObject().put("severity", severity).put("code", code).put("message", message.take(500)))
        }
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(65536)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        val archive = ArchiveInspector.inspect(file)
        archive.findings.forEach { finding(it.severity, it.code, it.message) }
        val supportedAbis = Build.SUPPORTED_ABIS.toSet()
        if (archive.abis.isNotEmpty() && archive.abis.intersect(supportedAbis).isEmpty()) {
            finding("error", "ABI", "هیچ کتابخانهٔ بومی بسته با ABIهای دستگاه سازگار نیست.")
        }
        @Suppress("DEPRECATION")
        val pkg = try { context.packageManager.getPackageArchiveInfo(file.path, 0) } catch (_: Exception) { null }
        if (pkg == null) finding("warning", "PACKAGE_UNKNOWN", "Android نتوانست اطلاعات بسته را بخواند؛ تفسیر Manifest نامشخص است.")
        val app = pkg?.applicationInfo
        if (app != null && app.minSdkVersion > Build.VERSION.SDK_INT) finding("error", "SDK", "حداقل SDK برنامه از نسخهٔ دستگاه بالاتر است.")
        val signature = JSONObject().put("status", "unknown")
        if (archive.complete) {
            try {
                val result = ApkVerifier.Builder(file)
                    .setMinCheckedPlatformVersion(Build.VERSION.SDK_INT)
                    .setMaxCheckedPlatformVersion(Build.VERSION.SDK_INT)
                    .build().verify()
                signature.put("status", if (result.isVerified) "verified_for_device_sdk" else "invalid_for_device_sdk")
                    .put("v1", result.isVerifiedUsingV1Scheme)
                    .put("v2", result.isVerifiedUsingV2Scheme)
                    .put("v3", result.isVerifiedUsingV3Scheme)
                    .put("v4", "not_detectable_without_idsig")
                    .put("certificate_sha256", JSONArray(result.signerCertificates.map { hex(MessageDigest.getInstance("SHA-256").digest(it.encoded)) }))
                    .put("errors", JSONArray(result.errors.map { it.toString().take(300) }))
                if (!result.isVerified) finding("error", "SIGNATURE", "تأیید امضا برای SDK این دستگاه ناموفق بود؛ جزئیات در گزارش فنی آمده است.")
            } catch (e: Exception) {
                signature.put("error", e.javaClass.simpleName)
                finding("warning", "SIGNATURE_UNKNOWN", "امضا بررسی نشد؛ وضعیت آن نامشخص است.")
            } catch (e: LinkageError) {
                signature.put("error", e.javaClass.simpleName)
                finding("warning", "SIGNATURE_UNKNOWN", "کتابخانهٔ بررسی امضا در دسترس نیست؛ وضعیت نامشخص است.")
            }
        }
        if (!archive.complete) finding("warning", "INSPECTION_INCOMPLETE", "بررسی آرشیو به دلیل خطا یا سقف ایمنی کامل نشد.")
        if (pkg?.splitNames?.isNotEmpty() == true) {
            finding("warning", "SPLIT_APK", "این APK بخشی از مجموعهٔ split است؛ نصب تکی ممکن است به splitهای دیگری نیاز داشته باشد.")
        }
        finding("info", "LIMITATIONS", "تأیید امضا، سلامت ZIP و فراداده به‌تنهایی تضمین نصب‌پذیری نیست؛ وابستگی split و سیاست‌های دستگاه ممکن است نیازمند بررسی جداگانه باشند.")

        val memory = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        val features = context.packageManager.systemAvailableFeatures
            .mapNotNull { it.name?.take(100) }.sorted().take(100)
        return JSONObject()
            .put("sha256", hex(digest.digest())).put("bytes", file.length())
            .put("entries", archive.entries).put("inspection_complete", archive.complete)
            .put("package", pkg?.packageName ?: JSONObject.NULL)
            .put("version_code", pkg?.let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong() } ?: JSONObject.NULL)
            .put("min_sdk", app?.minSdkVersion ?: JSONObject.NULL)
            .put("max_sdk", if (Build.VERSION.SDK_INT >= 24) app?.maxSdkVersion ?: JSONObject.NULL else JSONObject.NULL)
            .put("split_names", JSONArray(pkg?.splitNames?.toList() ?: emptyList<String>()))
            .put("apk_abis", JSONArray(archive.abis.toList().sorted()))
            .put("device_abis", JSONArray(supportedAbis.toList()))
            .put("android_release", Build.VERSION.RELEASE ?: "unknown")
            .put("device_sdk", Build.VERSION.SDK_INT)
            .put("cpu_arch", Build.SUPPORTED_ABIS.firstOrNull() ?: Build.CPU_ABI ?: "unknown")
            .put("device_free_bytes", StatFs(context.filesDir.path).availableBytes)
            .put("device_available_ram", memory.availMem).put("device_low_ram", memory.lowMemory)
            .put("device_features", JSONArray(features))
            .put("install_unknown_sources_allowed_for_app", JSONObject.NULL)
            .put("installation_restriction_check", "not_inspected_without_install_permission")
            .put("other_install_restrictions", "not_inspected")
            .put("signature", signature).put("findings", findings)
    }
}
