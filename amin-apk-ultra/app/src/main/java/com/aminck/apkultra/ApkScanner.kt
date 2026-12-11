package com.aminck.apkultra

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.StatFs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Read-only inspection: never extracts files or changes the input. */
object ApkScanner {
    private const val MAX_TOTAL = 1024L * 1024 * 1024
    private const val MAX_ENTRIES = 20000
    fun scan(context: Context, file: File): JSONObject {
        val findings = JSONArray()
        fun finding(severity: String, message: String) { findings.put(JSONObject().put("severity", severity).put("message", message)) }
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input -> val b = ByteArray(65536); while (true) { val n = input.read(b); if (n < 0) break; digest.update(b, 0, n) } }
        val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        val abis = mutableSetOf<String>()
        var complete = true
        var manifest = false
        var dex = false
        var count = 0
        var total = 0L
        try {
            ZipFile(file).use { zip ->
                val names = HashSet<String>()
                val entries = zip.entries()
                val buffer = ByteArray(65536)
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement(); count++
                    if (count > MAX_ENTRIES) { complete = false; finding("warning", "تعداد فایل‌ها از حد بررسی امن بیشتر است."); break }
                    if (!names.add(entry.name)) finding("error", "ورودی تکراری: ${entry.name.take(200)}")
                    if (entry.name == "AndroidManifest.xml") manifest = true
                    if (entry.name.matches(Regex("classes([0-9]+)?\\.dex"))) dex = true
                    val parts = entry.name.split('/')
                    if (parts.size >= 3 && parts[0] == "lib" && entry.name.endsWith(".so")) abis.add(parts[1])
                    if (!entry.isDirectory) {
                        val crc = java.util.zip.CRC32()
                        zip.getInputStream(entry).use { input ->
                            while (true) { val n = input.read(buffer); if (n < 0) break; total += n; if (total > MAX_TOTAL) { complete = false; break }; crc.update(buffer, 0, n) }
                        }
                        if (!complete) { finding("warning", "حجم بازشده از حد بررسی امن بیشتر است؛ بررسی ناقص است."); break }
                        if (entry.crc != -1L && crc.value != entry.crc) finding("error", "CRC نامعتبر: ${entry.name.take(200)}")
                    }
                }
            }
        } catch (e: Exception) { complete = false; finding("error", "خواندن ZIP ناموفق بود: ${e.javaClass.simpleName}") }
        if (!manifest) finding("error", "AndroidManifest.xml پیدا نشد یا بررسی ناقص بود.")
        if (!dex) finding("warning", "فایل DEX اصلی پیدا نشد یا بررسی ناقص بود.")
        if (abis.isNotEmpty() && abis.intersect(Build.SUPPORTED_ABIS.toSet()).isEmpty()) finding("error", "کتابخانه‌های بومی با ABI دستگاه سازگار نیستند.")
        @Suppress("DEPRECATION")
        val pkg = try { context.packageManager.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES) } catch (_: Exception) { null }
        if (pkg == null) finding("warning", "اندروید نتوانست اطلاعات بسته را بخواند؛ امضا و نصب‌پذیری تأیید نشده‌اند.")
        val app = pkg?.applicationInfo
        if (app != null && app.minSdkVersion > Build.VERSION.SDK_INT) finding("error", "حداقل SDK بسته از نسخه دستگاه بالاتر است.")
        finding("info", "اعتبار رمزنگاری امضا، splitها و امکان نصب در این نسخه تأیید نمی‌شوند.")
        return JSONObject().put("sha256", hash).put("bytes", file.length()).put("entries", count).put("inspection_complete", complete)
            .put("package", pkg?.packageName ?: JSONObject.NULL).put("min_sdk", app?.minSdkVersion ?: JSONObject.NULL)
            .put("apk_abis", JSONArray(abis.toList())).put("device_abis", JSONArray(Build.SUPPORTED_ABIS.toList()))
            .put("device_sdk", Build.VERSION.SDK_INT).put("device_free_bytes", StatFs(context.filesDir.path).availableBytes).put("findings", findings)
    }
}
