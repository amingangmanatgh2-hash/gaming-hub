package com.aminck.apkultra

import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipFile

/** Bounded, read-only ZIP checks. Does not extract attacker-controlled paths. */
object ArchiveInspector {
    data class Finding(val severity: String, val code: String, val message: String)
    data class Result(val complete: Boolean, val entries: Int, val manifest: Boolean, val dex: Boolean,
                      val abis: Set<String>, val findings: List<Finding>)
    fun inspect(file: File, maxTotal: Long = 1024L * 1024 * 1024, maxEntries: Int = 20000): Result {
        val findings = mutableListOf<Finding>()
        fun add(severity: String, code: String, message: String) { findings.add(Finding(severity, code, message)) }
        val abis = mutableSetOf<String>()
        var complete = true; var manifest = false; var dex = false; var count = 0; var total = 0L
        try {
            ZipFile(file).use { zip ->
                val names = HashSet<String>(); val entries = zip.entries(); val buffer = ByteArray(65536)
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement(); count++
                    if (count > maxEntries) { complete = false; add("warning", "ENTRY_LIMIT", "تعداد ورودی‌ها از حد امن بیشتر است."); break }
                    if (!names.add(entry.name)) add("error", "DUPLICATE", "ورودی تکراری: ${entry.name.take(200)}")
                    if (entry.name == "AndroidManifest.xml") manifest = true
                    val isDex = entry.name.matches(Regex("classes([0-9]+)?\\.dex"))
                    if (isDex) dex = true
                    val parts = entry.name.split('/')
                    if (parts.size >= 3 && parts[0] == "lib" && entry.name.endsWith(".so")) abis.add(parts[1])
                    if (!entry.isDirectory) {
                        val crc = CRC32(); var size = 0L; val magic = ByteArray(8); var magicSize = 0
                        zip.getInputStream(entry).use { input ->
                            while (true) {
                                val n = input.read(buffer); if (n < 0) break
                                size += n; total += n
                                if (total > maxTotal) { complete = false; break }
                                if (isDex && magicSize < magic.size) { val take = minOf(n, magic.size - magicSize); buffer.copyInto(magic, magicSize, 0, take); magicSize += take }
                                crc.update(buffer, 0, n)
                            }
                        }
                        if (!complete) { add("warning", "SIZE_LIMIT", "حجم بازشده از حد امن بیشتر است؛ بررسی ناقص است."); break }
                        if (entry.crc != -1L && crc.value != entry.crc) add("error", "CRC", "CRC نامعتبر: ${entry.name.take(200)}")
                        if (entry.size != -1L && entry.size != size) add("error", "SIZE", "اندازهٔ ورودی نامعتبر: ${entry.name.take(200)}")
                        if (isDex && (magicSize < 8 || magic[0] != 'd'.code.toByte() || magic[1] != 'e'.code.toByte() || magic[2] != 'x'.code.toByte() || magic[3] != 10.toByte() || magic[7] != 0.toByte())) add("error", "DEX_MAGIC", "سربرگ DEX نامعتبر: ${entry.name.take(200)}")
                    }
                }
            }
        } catch (e: Exception) { complete = false; add("error", "ZIP_READ", "خواندن ZIP ناموفق بود: ${e.javaClass.simpleName}") }
        if (complete && !manifest) add("error", "NO_MANIFEST", "AndroidManifest.xml پیدا نشد.")
        if (complete && !dex) add("warning", "NO_DEX", "DEX پیدا نشد؛ برخی بسته‌ها ممکن است فقط منابع داشته باشند.")
        return Result(complete, count, manifest, dex, abis, findings)
    }
}
