package com.aminck.apkultra

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.random.Random

/** Sends bounded scanner metadata only. Never uploads APK bytes or contains a bearer secret. */
object WorkerClient {
    fun validateEndpoint(value: String): String {
        val url = URL(value.trim())
        require(url.protocol == "https" && url.host.isNotBlank() && url.userInfo == null && url.ref == null && url.query == null) {
            "نشانی باید HTTPS معتبر و بدون اطلاعات ورود باشد."
        }
        val path = url.path.trimEnd('/')
        require(path.isEmpty() || path == "/" || path == "/diagnose") { "مسیر Worker باید ریشه یا /diagnose باشد." }
        return "https://${url.host}${if (url.port == -1 || url.port == 443) "" else ":${url.port}"}/diagnose"
    }

    fun checkHealth(endpoint: String): JSONObject {
        val connection = URL(validateEndpoint(endpoint).removeSuffix("/diagnose") + "/health").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            val status = connection.responseCode
            val text = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(4_000) }.orEmpty()
            if (status !in 200..299) throw IllegalStateException("Worker HTTP $status")
            val result = JSONObject(text)
            require(result.optString("service") == "amin-apk-ultra-ai") { "پاسخ این endpoint متعلق به Worker مورد انتظار نیست." }
            return result
        } finally { connection.disconnect() }
    }

    fun diagnose(endpoint: String, scan: JSONObject, language: String): JSONObject {
        val payload = JSONObject()
            .put("apk", JSONObject().put("bytes", scan.optLong("bytes")).put("package", scan.opt("package"))
                .put("min_sdk", scan.opt("min_sdk")).put("inspection_complete", scan.optBoolean("inspection_complete"))
                .put("apk_abis", scan.optJSONArray("apk_abis")))
            .put("device", JSONObject().put("sdk", scan.optInt("device_sdk")).put("abis", scan.optJSONArray("device_abis"))
                .put("free_bytes", scan.optLong("device_free_bytes")).put("available_ram", scan.optLong("device_available_ram")))
            .put("findings", scan.optJSONArray("findings") ?: org.json.JSONArray())
            .put("language", if (language == "en") "en" else "fa")
        val body = payload.toString().toByteArray(Charsets.UTF_8)
        var lastError = "اتصال به Worker ناموفق بود."
        for (attempt in 0..2) {
            var connection: HttpURLConnection? = null
            var retryable = true
            try {
                connection = URL(validateEndpoint(endpoint)).openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.connectTimeout = 5_000
                connection.readTimeout = 20_000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("Cache-Control", "no-store")
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(16_384) }.orEmpty()
                if (status in 200..299) {
                    val result = JSONObject(text)
                    require(result.optJSONObject("analysis") != null && result.optString("model").isNotBlank()) {
                        "پاسخ Worker ساختار معتبر ندارد."
                    }
                    return result
                }
                lastError = when (status) {
                    429 -> "سهمیهٔ درخواست Worker پر است؛ دوباره پس از ${connection.getHeaderField("Retry-After") ?: "مدتی"} ثانیه تلاش کنید."
                    503 -> "سرویس هوش مصنوعی یا محدودکنندهٔ نرخ آماده نیست."
                    502 -> "استنباط واقعی هوش مصنوعی ناموفق یا زمان‌بر بود."
                    else -> "Worker پاسخ HTTP $status برگرداند."
                }
                if (status == 429 || status !in listOf(500, 502, 503, 504)) retryable = false
                if (!retryable || attempt == 2) throw IllegalStateException(lastError)
            } catch (e: Exception) {
                lastError = e.message ?: "خطای شبکه."
                if (attempt == 2 || !retryable) throw IllegalStateException(lastError)
            } finally { connection?.disconnect() }
            Thread.sleep((250L shl attempt) + Random.nextLong(0, 150))
        }
        throw IllegalStateException(lastError)
    }
}
