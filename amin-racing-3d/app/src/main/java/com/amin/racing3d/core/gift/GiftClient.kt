package com.amin.racing3d.core.gift

import android.os.Handler
import android.os.Looper
import com.amin.racing3d.BuildConfig
import com.amin.racing3d.core.SaveManager
import com.amin.racing3d.core.update.UpdateService
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.Executors
import javax.net.ssl.SSLException

/**
 * Talks to the gift-code Worker (amin-racing-gift-codes). HTTPS only, off the main thread,
 * callbacks on the main thread. No code list and no secret is in the APK: the server validates
 * every code and returns the grants; the app only holds its own anonymous player token.
 *
 * Retries are safe: a redemption uses an Idempotency-Key that is stored BEFORE the request and
 * reused when the same code is retried after a network failure, so the server returns the stored
 * result instead of redeeming twice.
 */
class GiftClient(private val save: SaveManager) {

    sealed class Outcome {
        class Success(val code: String, val lines: List<GiftRewards.Line>, val replayed: Boolean) : Outcome()
        /** server refused the code: [error] = INVALID, EXPIRED, ALREADY_REDEEMED, … */
        class Refused(val error: String, val messageFa: String?, val messageEn: String?) : Outcome()
        class NetworkError(val kind: Int) : Outcome()
        object NotConfigured : Outcome()
    }

    class RemoteHistory(val ok: Boolean, val items: List<GiftRewards.HistoryItem>, val recovered: Int)

    private val main = Handler(Looper.getMainLooper())

    /** the API base URL: update manifest override, else the build-time URL (written by the deploy workflow) */
    fun baseUrl(): String? {
        testBaseUrl?.let { return it }
        val m = UpdateService.lastManifest?.giftApi
        val u = (m ?: BuildConfig.GIFT_API_URL).trim().trimEnd('/')
        return if (u.startsWith("https://") && u.length in 12..200) u else null
    }

    val configured: Boolean get() = baseUrl() != null

    /**
     * The server URL may be published after this APK was built (update manifest "services.giftApi"),
     * so when it is still unknown, read the manifest once before giving up. [done] runs on the main thread.
     */
    fun resolve(ctx: android.content.Context, done: (Boolean) -> Unit) {
        if (configured) { done(true); return }
        val app = ctx.applicationContext
        EXEC.execute {
            try { UpdateService.refreshManifestBlocking(app) } catch (_: Exception) {}
            main.post { done(configured) }
        }
    }

    fun redeem(rawCode: String, done: (Outcome) -> Unit) {
        val code = normalize(rawCode)
        EXEC.execute {
            if (baseUrl() == null && appCtx != null) try { UpdateService.refreshManifestBlocking(appCtx!!) } catch (_: Exception) {}
            val base = baseUrl()
            val r = if (base == null) Outcome.NotConfigured
                else try { redeemBlocking(base, code) } catch (e: Exception) { Outcome.NetworkError(classify(e)) }
            main.post { done(r) }
        }
    }

    /** set by the gift screen so a redeem can look up a server URL published after the build */
    var appCtx: android.content.Context? = null

    /** Server history + recovery: applies any confirmed redemption that never reached the save. */
    fun syncHistory(done: (RemoteHistory) -> Unit) {
        val base = baseUrl()
        val pid = save.raw.getString(K_PID, null)
        val tok = save.raw.getString(K_TOKEN, null)
        if (base == null || pid == null || tok == null) { main.post { done(RemoteHistory(false, GiftRewards.history(save), 0)) }; return }
        EXEC.execute {
            var recovered = 0
            val ok = try {
                val (status, body) = http("GET", "$base/v1/history", null, "$pid.$tok", null)
                val o = JSONObject(body)
                if (status == 200 && o.optBoolean("ok")) {
                    val items = o.optJSONArray("items") ?: JSONArray()
                    for (i in 0 until items.length()) {
                        val it = items.optJSONObject(i) ?: continue
                        val id = "r" + it.optLong("id")
                        if (!GiftRewards.isApplied(save, id)) {
                            GiftRewards.apply(save, id, it.optString("code"), it.optLong("at"), it.optJSONArray("grants") ?: JSONArray())
                            recovered++
                        }
                    }
                    true
                } else false
            } catch (_: Exception) { false }
            val h = GiftRewards.history(save)
            main.post { done(RemoteHistory(ok, h, recovered)) }
        }
    }

    /** this phone's anonymous gift-code player id (null until registered) */
    val playerId: String? get() = save.raw.getString(K_PID, null)

    /** registers this phone with the gift server if needed (for codes issued to one player). Main-thread callback. */
    fun obtainPlayerId(done: (String?) -> Unit) {
        EXEC.execute {
            if (baseUrl() == null && appCtx != null) try { UpdateService.refreshManifestBlocking(appCtx!!) } catch (_: Exception) {}
            val base = baseUrl()
            val id = if (base == null) null else try { ensurePlayer(base).substringBefore('.') } catch (_: Exception) { null }
            main.post { done(id) }
        }
    }

    // ------------------------------------------------------------------ blocking parts (worker thread)
    internal fun ensurePlayer(base: String): String {
        val p = save.raw
        val pid = p.getString(K_PID, null); val tok = p.getString(K_TOKEN, null)
        if (pid != null && tok != null) return "$pid.$tok"
        val body = JSONObject().put("app", BuildConfig.APPLICATION_ID.removeSuffix(".debug")).put("versionCode", BuildConfig.VERSION_CODE)
        val (status, resp) = http("POST", "$base/v1/register", body.toString(), null, null)
        val o = JSONObject(resp)
        if (status != 200 || !o.optBoolean("ok")) throw ServerRefused(o.optString("error", "SERVER"), o.optString("message_fa", null), o.optString("message_en", null))
        val id = o.getString("playerId"); val t = o.getString("token")
        require(Regex("^p_[A-Za-z0-9]{16,40}$").matches(id) && Regex("^[A-Za-z0-9_-]{30,80}$").matches(t))
        p.edit().putString(K_PID, id).putString(K_TOKEN, t).commit()
        return "$id.$t"
    }

    private fun redeemBlocking(base: String, code: String): Outcome {
        val auth = try { ensurePlayer(base) } catch (e: ServerRefused) { return Outcome.Refused(e.error, e.fa, e.en) }
        val p = save.raw
        // reuse the key of an unfinished attempt for the same code (network died after the server accepted it)
        val key = if (p.getString(K_PENDING_CODE, null) == code) p.getString(K_PENDING_KEY, null) else null
        val idem = key ?: UUID.randomUUID().toString().also { p.edit().putString(K_PENDING_CODE, code).putString(K_PENDING_KEY, it).commit() }
        val (status, resp) = http("POST", "$base/v1/redeem", JSONObject().put("code", code).toString(), auth, idem)
        val o = try { JSONObject(resp) } catch (_: Exception) { return Outcome.NetworkError(ERR_SERVER) }
        if (o.optBoolean("ok")) {
            val id = "r" + o.optLong("redemptionId")
            val applied = GiftRewards.apply(save, id, o.optString("code", code), o.optLong("at", System.currentTimeMillis()), o.optJSONArray("grants") ?: JSONArray())
            p.edit().remove(K_PENDING_CODE).remove(K_PENDING_KEY).commit()
            val lines = if (applied.alreadyApplied) GiftRewards.history(save).firstOrNull { it.id == id }?.lines ?: emptyList() else applied.lines
            return Outcome.Success(o.optString("code", code), lines, applied.alreadyApplied || o.optBoolean("replayed"))
        }
        val err = o.optString("error", if (status >= 500) "SERVER" else "INVALID")
        // a definite answer: the attempt is finished, a new try may use a new key
        p.edit().remove(K_PENDING_CODE).remove(K_PENDING_KEY).commit()
        if (err == "AUTH") {
            // the server no longer knows this player (e.g. database reset): register again next time
            p.edit().remove(K_PID).remove(K_TOKEN).commit()
        }
        return Outcome.Refused(err, o.optString("message_fa", null), o.optString("message_en", null))
    }

    private class ServerRefused(val error: String, val fa: String?, val en: String?) : Exception(error)

    internal fun http(method: String, url: String, body: String?, auth: String?, idem: String?): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false
            c.connectTimeout = 10_000
            c.readTimeout = 12_000
            c.useCaches = false
            c.requestMethod = method
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "AminRacing3D/${BuildConfig.VERSION_CODE}")
            c.setRequestProperty("X-App-Version", BuildConfig.VERSION_CODE.toString())
            if (auth != null) c.setRequestProperty("Authorization", "Bearer $auth")
            if (idem != null) c.setRequestProperty("Idempotency-Key", idem)
            if (body != null) {
                val bytes = body.toByteArray(Charsets.UTF_8)
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.outputStream.use { it.write(bytes) }
            }
            val status = c.responseCode
            val stream = if (status >= 400) c.errorStream else c.inputStream
            val out = ByteArrayOutputStream()
            stream?.use { inp ->
                val buf = ByteArray(4096)
                while (true) {
                    val n = inp.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_RESPONSE) throw java.io.IOException("response too large")
                }
            }
            return status to out.toString("UTF-8")
        } finally {
            c.disconnect()
        }
    }

    companion object {
        const val ERR_OFFLINE = 1
        const val ERR_TIMEOUT = 2
        const val ERR_DNS = 3
        const val ERR_TLS = 4
        const val ERR_SERVER = 5
        const val ERR_IO = 6
        private const val MAX_RESPONSE = 768 * 1024
        /** JVM test harness only (tools/account-test); never set in the app */
        @Volatile internal var testBaseUrl: String? = null
        internal const val K_PID = "gift_player_id"
        internal const val K_TOKEN = "gift_player_token"
        private const val K_PENDING_CODE = "gift_pending_code"
        private const val K_PENDING_KEY = "gift_pending_key"
        private val EXEC = Executors.newSingleThreadExecutor { r -> Thread(r, "gift-codes").also { it.isDaemon = true } }

        /** same rules as the server: upper case, only A-Z and 0-9 kept, dashes re-inserted every 4 */
        fun normalize(raw: String): String {
            val sb = StringBuilder()
            for (ch in raw) {
                val c = when (ch) {
                    in '۰'..'۹' -> '0' + (ch - '۰')
                    in '٠'..'٩' -> '0' + (ch - '٠')
                    else -> ch.uppercaseChar()
                }
                if (c in 'A'..'Z' || c in '0'..'9') sb.append(c)
            }
            return sb.toString().take(32)
        }

        fun classify(e: Exception): Int = when (e) {
            is SocketTimeoutException -> ERR_TIMEOUT
            is UnknownHostException -> ERR_DNS
            is SSLException -> ERR_TLS
            is org.json.JSONException -> ERR_SERVER
            else -> ERR_IO
        }
    }
}
