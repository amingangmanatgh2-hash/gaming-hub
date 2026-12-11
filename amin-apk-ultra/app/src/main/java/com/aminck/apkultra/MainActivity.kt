package com.aminck.apkultra

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private lateinit var status: TextView
    private lateinit var reportView: TextView
    private lateinit var progress: ProgressBar
    private lateinit var export: MaterialButton
    private lateinit var select: MaterialButton
    private var report: String? = null
    private var inputUri: Uri? = null
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> if (uri != null) scan(uri) }
    private val saver = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null && report != null) try {
            val original = inputUri ?: error("Original document unavailable")
            if (uri == original || (uri.authority == original.authority && DocumentsContract.getDocumentId(uri) == DocumentsContract.getDocumentId(original))) error("Cannot overwrite original")
            val stream = contentResolver.openOutputStream(uri) ?: error("No output stream"); stream.bufferedWriter().use { it.write(report!!) }; status.text = "گزارش ذخیره شد." } catch (_: Exception) { status.text = "ذخیره گزارش ناموفق بود." }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 42, 32, 32); setBackgroundColor(Color.rgb(8, 13, 24)); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        fun label(text: String, size: Float) = TextView(this).apply { this.text = text; textSize = size; setTextColor(Color.WHITE); gravity = Gravity.RIGHT }
        box.addView(label("AMIN APK ULTRA", 24f)); box.addView(label("بررسی آفلاین و ایمن APK • AMIN CK", 15f))
        status = label("فایل APK را انتخاب کنید. فایل اصلی تغییر نمی‌کند.", 16f); box.addView(status)
        select = MaterialButton(this).apply { text = "انتخاب APK"; setOnClickListener { picker.launch(arrayOf("application/vnd.android.package-archive", "application/zip", "application/octet-stream")) } }; box.addView(select)
        progress = ProgressBar(this).apply { visibility = View.GONE }; box.addView(progress)
        export = MaterialButton(this).apply { text = "ذخیره گزارش JSON"; isEnabled = false; setOnClickListener { saver.launch("amin-apk-report.json") } }; box.addView(export)
        reportView = label("", 14f); box.addView(ScrollView(this).apply { addView(reportView) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(box)
    }
    private fun scan(uri: Uri) {
        inputUri = uri
        select.isEnabled = false; export.isEnabled = false; report = null; reportView.text = ""; progress.visibility = View.VISIBLE; status.text = "در حال بررسی…"
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                var copy: File? = null
                try {
                    val temp = File.createTempFile("apk-scan-", ".apk", cacheDir); copy = temp
                    val input = contentResolver.openInputStream(uri) ?: error("Cannot open file")
                    input.use { source -> temp.outputStream().use { output ->
                        val buffer = ByteArray(65536); var total = 0L
                        while (true) { val n = source.read(buffer); if (n < 0) break; total += n; if (total > 1024L * 1024 * 1024) error("File exceeds 1 GiB limit"); output.write(buffer, 0, n) }
                    } }
                    Result.success(ApkScanner.scan(this@MainActivity, temp).toString(2))
                } catch (e: Exception) { Result.failure<String>(e) } finally { copy?.delete() }
            }
            progress.visibility = View.GONE; select.isEnabled = true
            result.onSuccess { report = it; reportView.text = formatReport(it); export.isEnabled = true; status.text = "بررسی پایان یافت؛ این نتیجه تأیید نصب‌پذیری یا تعمیر نیست." }
                .onFailure { status.text = "بررسی ناموفق بود: ${it.javaMessage()}" }
        }
    }
    private fun formatReport(raw: String): String {
        val json = JSONObject(raw)
        val findings = json.getJSONArray("findings")
        return buildString {
            append("بسته: ").append(json.optString("package", "نامشخص")).append("\n")
            append("SHA-256: ").append(json.getString("sha256")).append("\n")
            append("وضعیت بررسی آرشیو: ").append(if (json.getBoolean("inspection_complete")) "پایان یافته" else "ناقص").append("\n")
            append("وضعیت امضا: ").append(when (json.getJSONObject("signature").optString("status")) {
                "verified_for_device_sdk" -> "برای نسخهٔ این دستگاه تأیید شد"
                "invalid_for_device_sdk" -> "تأیید نشد"
                else -> "نامشخص"
            }).append("\n\nیافته‌ها:\n")
            for (i in 0 until findings.length()) {
                val item = findings.getJSONObject(i)
                val level = when (item.optString("severity")) { "error" -> "خطا"; "warning" -> "هشدار"; else -> "اطلاعات" }
                append("\n• ").append(level).append(": ").append(item.getString("message")).append("\n")
            }
        }
    }
    private fun Throwable.javaMessage(): String = localizedMessage ?: javaClass.simpleName
}
