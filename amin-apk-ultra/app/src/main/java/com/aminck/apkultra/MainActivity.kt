package com.aminck.apkultra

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
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Offline-only APK diagnostics. The selected APK is never modified or uploaded. */
class MainActivity : ComponentActivity() {
    private lateinit var status: TextView
    private lateinit var reportView: TextView
    private lateinit var errorDetails: TextView
    private lateinit var errorChooser: Spinner
    private lateinit var progress: ProgressBar
    private lateinit var export: MaterialButton
    private lateinit var select: MaterialButton
    private lateinit var languageButton: MaterialButton
    private var selectedErrorCode = InstallErrorCatalog.entries.first().code
    private var report: String? = null
    private var scanned: JSONObject? = null
    private var originalUri: Uri? = null
    private var english = false

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) scan(uri) }
    private val saver = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null && report != null) try {
            val original = originalUri
            require(original == null || !sameDocument(uri, original)) { "نام گزارش با فایل ورودی یکسان است." }
            val stream = contentResolver.openOutputStream(uri) ?: error("مسیر ذخیره‌سازی در دسترس نیست")
            stream.bufferedWriter().use { it.write(report!!) }
            status.text = msg("گزارش در محل انتخاب‌شده ذخیره شد.", "Report saved to the selected location.")
        } catch (e: Exception) {
            status.text = msg("ذخیرهٔ گزارش انجام نشد: ${e.message}", "Report was not saved: ${e.message}")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(20))
            setBackgroundColor(0xff080d18.toInt())
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        val titleStack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        titleStack.addView(text("AMIN APK ULTRA", 24f, 0xfff1f6ff.toInt(), true))
        titleStack.addView(text("اسکن آفلاین و ایمن APK  •  AMIN CK", 13f, 0xff9bb2c8.toInt()))
        languageButton = button("English") { toggleLanguage() }
        header.addView(titleStack, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(languageButton)
        root.addView(header)

        root.addView(card().apply {
            addView(text("داشبورد تشخیص محلی", 18f, 0xfff1f6ff.toInt(), true))
            status = text("فایل APK را انتخاب کنید؛ پردازش کاملاً روی دستگاه انجام می‌شود و فایل اصلی تغییر نمی‌کند.", 14f, 0xffb8c8d9.toInt())
            addView(status)
            select = button("انتخاب APK") { picker.launch(arrayOf("application/vnd.android.package-archive", "application/zip", "application/octet-stream")) }
            addView(select, matchWrap())
            progress = ProgressBar(this@MainActivity).apply { visibility = View.GONE; isIndeterminate = true }
            addView(progress)
            reportView = text("گزارش اسکن پس از انتخاب APK اینجا نمایش داده می‌شود.", 14f, 0xffcbd8e6.toInt())
            addView(reportView)
        })

        root.addView(card().apply {
            addView(text("راهنمای خطاهای نصب Android", 18f, 0xfff1f6ff.toInt(), true))
            addView(text("انتخاب خطا فقط راهنمای مرجع است. تشخیص واقعی به شواهد اسکن و گزارش نصب نیاز دارد.", 13f, 0xff9bb2c8.toInt()))
            errorChooser = Spinner(this@MainActivity)
            errorChooser.adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, InstallErrorCatalog.entries.map { it.code })
            errorDetails = text("", 13f, 0xffcbd8e6.toInt())
            errorChooser.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    selectedErrorCode = InstallErrorCatalog.entries[position].code
                    renderErrorDetails()
                }
            }
            addView(errorChooser, matchWrap())
            addView(errorDetails)
        })

        root.addView(card().apply {
            addView(text("گزارش و محدودیت‌ها", 17f, 0xfff1f6ff.toInt(), true))
            export = button("ذخیرهٔ گزارش JSON") { saver.launch("amin-apk-report.json") }
            export.isEnabled = false
            addView(export, matchWrap())
            addView(text("این نسخه فقط تشخیص محلی انجام می‌دهد؛ APK را تعمیر، بازامضا یا نصب نمی‌کند. وضعیت نامشخص به معنی موفقیت نیست و قابلیت نصب تضمین نمی‌شود.", 13f, 0xffffcb8a.toInt()))
        })

        setContentView(ScrollView(this).apply { isFillViewport = true; addView(root) })
    }

    private fun scan(uri: Uri) {
        originalUri = uri
        select.isEnabled = false
        export.isEnabled = false
        scanned = null
        report = null
        reportView.text = msg("در حال کپی موقت و اسکن آفلاین…", "Copying temporarily and scanning offline…")
        progress.visibility = View.VISIBLE
        status.text = msg("در حال بررسی APK…", "Inspecting APK…")
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                var temp: File? = null
                try {
                    val copy = File.createTempFile("apk-scan-", ".apk", cacheDir)
                    temp = copy
                    val input = contentResolver.openInputStream(uri) ?: error("خواندن فایل ممکن نیست")
                    input.use { source -> copy.outputStream().use { output ->
                        val buffer = ByteArray(65_536)
                        var total = 0L
                        while (true) {
                            val n = source.read(buffer)
                            if (n < 0) break
                            total += n
                            require(total <= MAX_APK_BYTES) { "حجم فایل بیش از ۱ گیگابایت است." }
                            require(copy.usableSpace >= n) { "فضای cache برای کپی امن کافی نیست." }
                            output.write(buffer, 0, n)
                        }
                    } }
                    Result.success(ApkScanner.scan(this@MainActivity, copy).toString(2))
                } catch (e: Exception) {
                    Result.failure<String>(IllegalStateException(e.message ?: e.javaClass.simpleName))
                } finally { temp?.delete() }
            }
            progress.visibility = View.GONE
            select.isEnabled = true
            result.onSuccess { raw ->
                scanned = JSONObject(raw)
                report = raw
                reportView.text = formatReport(scanned!!)
                export.isEnabled = true
                renderErrorDetails()
                status.text = msg("اسکن محلی تمام شد؛ نتیجه تأیید نصب‌پذیری نیست.", "Local scan complete; this is not an installability certification.")
            }.onFailure {
                reportView.text = ""
                status.text = msg("اسکن ناموفق بود: ${it.message}", "Scan failed: ${it.message}")
            }
        }
    }

    private fun formatReport(json: JSONObject): String = buildString {
        if (english) {
            append("SHA-256: ").append(json.optString("sha256")).append("\n")
            append("Package: ").append(json.opt("package").takeUnless { it == JSONObject.NULL } ?: "unknown").append("\n")
            append("Minimum SDK: ").append(json.opt("min_sdk").takeUnless { it == JSONObject.NULL } ?: "unknown").append("\n")
            append("Device: Android ").append(json.optString("android_release")).append(" / SDK ").append(json.optInt("device_sdk")).append("\n")
            append("CPU: ").append(json.optString("cpu_arch")).append(" • Free RAM: ").append(formatBytes(json.optLong("device_available_ram"))).append("\n")
            append("APK ABIs: ").append(jsonArrayText(json.optJSONArray("apk_abis")).ifEmpty { "none/unknown" }).append("\n")
            val signatureStatus = json.optJSONObject("signature")?.optString("status") ?: "unknown"
            append("Signature: ").append(signatureStatus).append("\n\nFindings:\n")
            val items = json.optJSONArray("findings")
            if (items == null || items.length() == 0) append("No findings recorded; installability is not guaranteed.\n")
            else for (i in 0 until items.length()) {
                val item = items.getJSONObject(i)
                append("• ").append(item.optString("severity").uppercase()).append(" — ").append(item.optString("code")).append("\n")
            }
            return@buildString
        }
        append("SHA-256: ").append(json.optString("sha256")).append("\n")
        append("بسته: ").append(json.opt("package").takeUnless { it == JSONObject.NULL } ?: "نامشخص").append("\n")
        append("SDK حداقل: ").append(json.opt("min_sdk").takeUnless { it == JSONObject.NULL } ?: "نامشخص").append("\n")
        append("دستگاه: Android ").append(json.optString("android_release")).append(" / SDK ").append(json.optInt("device_sdk")).append("\n")
        append("پردازنده: ").append(json.optString("cpu_arch")).append(" • RAM آزاد: ").append(formatBytes(json.optLong("device_available_ram"))).append("\n")
        append("ABIهای APK: ").append(jsonArrayText(json.optJSONArray("apk_abis")).ifEmpty { "ندارد/نامشخص" }).append("\n")
        append("ABIهای دستگاه: ").append(jsonArrayText(json.optJSONArray("device_abis")).ifEmpty { "نامشخص" }).append("\n")
        append("ZIP کامل: ").append(if (json.optBoolean("inspection_complete")) "بله" else "خیر/محدود")
            .append(" • امضا: ").append(when (json.optJSONObject("signature")?.optString("status")) {
                "verified_for_device_sdk" -> "برای SDK دستگاه تأیید شد"
                "invalid_for_device_sdk" -> "تأیید ناموفق"
                else -> "نامشخص"
            }).append("\n\nیافته‌ها:\n")
        val findings = json.optJSONArray("findings")
        if (findings == null || findings.length() == 0) append("یافته‌ای ثبت نشد؛ این به معنی تضمین نصب‌پذیری نیست.\n")
        else for (i in 0 until findings.length()) {
            val item = findings.getJSONObject(i)
            append("• ").append(item.optString("severity")).append(" — ").append(item.optString("message")).append("\n")
        }
    }

    private fun toggleLanguage() {
        english = !english
        languageButton.text = if (english) "فارسی" else "English"
        select.text = if (english) "Select APK" else "انتخاب APK"
        export.text = if (english) "Save JSON report" else "ذخیرهٔ گزارش JSON"
        scanned?.let { reportView.text = formatReport(it) }
        if (::errorDetails.isInitialized) renderErrorDetails()
    }

    private fun renderErrorDetails() {
        val entry = InstallErrorCatalog.find(selectedErrorCode) ?: return
        val englishHelp = when (entry.code) {
            "INSTALL_PARSE_FAILED_NO_CERTIFICATES" -> Triple("No acceptable signing certificate was found or signature data is invalid.", "Cannot be repaired safely in-place; a new key does not restore the original publisher identity.", "Obtain the publisher-signed original or use the authorized original key.")
            "INSTALL_PARSE_FAILED_BAD_MANIFEST" -> Triple("Android could not parse the manifest or APK structure.", "Automatic manifest rewriting is not performed because it invalidates signatures.", "Download a valid publisher release again.")
            "INSTALL_FAILED_INVALID_APK" -> Triple("The APK may be invalid, incomplete, or incompatible with the installer.", "No arbitrary executable or archive rewriting is attempted.", "Download again from a trusted source and review scan findings.")
            "INSTALL_FAILED_OLDER_SDK" -> Triple("The app requires an Android SDK newer than this device.", "Lowering minSdk is not a safe repair.", "Use an official compatible older release or a supported device.")
            "INSTALL_FAILED_NO_MATCHING_ABIS" -> Triple("The APK has no native library for this device ABI.", "Removing or replacing native libraries is not performed.", "Get the correct ABI variant from the publisher.")
            "INSTALL_FAILED_UPDATE_INCOMPATIBLE" -> Triple("The installed app and update have different signing identities.", "A new signing key cannot preserve the prior identity.", "Install an update signed by the same publisher; back up data before any uninstall.")
            "INSTALL_FAILED_VERSION_DOWNGRADE" -> Triple("The APK version is older than the installed version.", "Version changes or security bypasses are not performed.", "Use the current official release.")
            else -> Triple("One or more required split APKs may be missing.", "A standalone split cannot be safely reconstructed.", "Obtain all splits for the same release and install as a set.")
        }
        errorDetails.text = if (english) {
            "${entry.code}\nCause: ${englishHelp.first}\n\nSafe repair: ${englishHelp.second}\n\nSolution: ${englishHelp.third}\n\nCurrent-scan evidence: ${errorEvidence(entry.code, scanned)}"
        } else {
            "${entry.severity} — ${entry.causeFa}\n\nترمیم: ${entry.repairFa}\n\nراهکار: ${entry.solutionFa}\n\nشواهد در اسکن جاری: ${errorEvidence(entry.code, scanned)}"
        }
    }

    private fun errorEvidence(code: String, scan: JSONObject?): String {
        if (scan == null) return msg("اسکن هنوز انجام نشده است؛ این خطا تأیید نشده.", "No scan yet; this error is unverified.")
        val findings = scan.optJSONArray("findings")
        val codes = if (findings == null) emptySet() else (0 until findings.length()).map { findings.getJSONObject(it).optString("code") }.toSet()
        val evidence = when (code) {
            "INSTALL_PARSE_FAILED_NO_CERTIFICATES" -> if (scan.optJSONObject("signature")?.optString("status") == "invalid_for_device_sdk") "SIGNATURE" else null
            "INSTALL_PARSE_FAILED_BAD_MANIFEST" -> if ("PACKAGE_UNKNOWN" in codes || "NO_MANIFEST" in codes) "Manifest/package parsing issue" else null
            "INSTALL_FAILED_INVALID_APK" -> (codes intersect setOf("CRC", "SIZE", "ZIP_READ", "DUPLICATE", "NO_MANIFEST")).firstOrNull()
            "INSTALL_FAILED_OLDER_SDK" -> if ("SDK" in codes) "SDK" else null
            "INSTALL_FAILED_NO_MATCHING_ABIS" -> if ("ABI" in codes) "ABI" else null
            "INSTALL_FAILED_MISSING_SPLIT" -> if ("SPLIT_APK" in codes) "SPLIT_APK" else null
            "INSTALL_FAILED_UPDATE_INCOMPATIBLE", "INSTALL_FAILED_VERSION_DOWNGRADE" -> null
            else -> null
        }
        return if (evidence != null) msg("نشانهٔ مرتبط یافت شد: $evidence؛ علت دقیق خطای نصب هنوز اثبات نشده.", "Related evidence found: $evidence; installer error is not confirmed.")
        else msg("از اسکن APK به‌تنهایی قابل تأیید نیست؛ وضعیت نصب یا گزارش نصب بررسی نشده.", "Not verifiable from this APK alone; installed-app state or installer logs were not checked.")
    }

    private fun jsonArrayText(array: JSONArray?): String = if (array == null) "" else
        (0 until array.length()).map { array.optString(it) }.joinToString()

    private fun sameDocument(a: Uri, b: Uri): Boolean = try {
        a == b || (a.authority == b.authority && DocumentsContract.getDocumentId(a) == DocumentsContract.getDocumentId(b))
    } catch (_: Exception) { false }

    private fun msg(fa: String, en: String) = if (english) en else fa
    private fun formatBytes(value: Long): String = if (value <= 0) "نامشخص" else "%.1f GB".format(value / (1024.0 * 1024 * 1024))
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        gravity = Gravity.RIGHT
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(5), 0, dp(7))
        layoutDirection = View.LAYOUT_DIRECTION_RTL
    }
    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setPadding(dp(16), dp(12), dp(16), dp(14))
        setBackgroundColor(0xff111d2d.toInt())
        val params = LinearLayout.LayoutParams(-1, -2)
        params.setMargins(0, dp(12), 0, 0)
        layoutParams = params
    }
    private fun button(label: String, action: () -> Unit) = MaterialButton(this).apply {
        text = label
        setOnClickListener { action() }
        isAllCaps = false
    }
    private fun matchWrap() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }

    companion object { private const val MAX_APK_BYTES = 1024L * 1024 * 1024 }
}
