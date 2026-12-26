package com.amin.racing3d.net

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** org.json's optString is a platform type on Android; never null here */
private fun JSONObject.str(k: String, d: String): String = (optString(k, d) as String?) ?: d

/** an online room in the server's public list */
class OnlineRoom(
    val code: String, val name: String, val host: String, val players: Int, val max: Int, val mode: Int,
    val inGame: Boolean, val hasPassword: Boolean, val versionCode: Int
)

/** server answer that is not a success: [code] like ROOM_NOT_FOUND / ROOM_FULL / KICKED / BUSY / BANNED / NETWORK */
class OnlineError(val code: String, val status: Int, val fa: String?, val en: String?) : Exception(code)

/**
 * Online multiplayer API of the game server (amin-racing-gift-codes, /v1/mp/…). Every call blocks:
 * use it from a worker thread. [base] is the https server URL, [auth] the player's "id.token".
 */
class MpOnline(private val base: String, private val auth: String, private val versionCode: Int) {
    companion object {
        /** 6 letters / digits without the look-alikes 0 O 1 I; Persian digits and spaces are accepted */
        fun normalizeCode(raw: String): String {
            val sb = StringBuilder()
            for (ch in raw) {
                val c = when (ch) {
                    in '۰'..'۹' -> '0' + (ch - '۰')
                    in '٠'..'٩' -> '0' + (ch - '٠')
                    else -> ch.uppercaseChar()
                }
                if (c in 'A'..'Z' || c in '0'..'9') sb.append(c)
            }
            return sb.toString().take(6)
        }
        fun validCode(c: String) = Regex("^[A-HJ-NP-Z2-9]{6}$").matches(c)
    }

    fun rooms(): Pair<List<OnlineRoom>, Int> {
        val o = call("GET", "/v1/mp/rooms?vc=$versionCode", null)
        val a = o.optJSONArray("rooms") ?: JSONArray()
        val out = ArrayList<OnlineRoom>()
        for (i in 0 until a.length()) {
            val r = a.optJSONObject(i) ?: continue
            val code = r.str("code", "")
            if (!validCode(code)) continue
            out.add(OnlineRoom(code, r.str("name", "Room").take(24), r.str("host", "").take(16), r.optInt("players", 1),
                r.optInt("max", 4).coerceIn(2, MpProto.MAX_PLAYERS), r.optInt("mode", 0).coerceIn(0, MpProto.NUM_MODES - 1),
                r.optBoolean("inGame", false), r.optBoolean("pw", false), r.optInt("vc", 0)))
        }
        return out to o.optInt("online", 0)
    }

    /** reserves a new room code for this player */
    fun create(s: RoomSettings, hostName: String, hasPassword: Boolean, public: Boolean): String {
        val b = JSONObject().put("name", s.name).put("host", hostName).put("players", 1).put("max", s.maxPlayers).put("mode", s.mode)
            .put("pw", hasPassword).put("pub", public).put("vc", versionCode)
        val o = call("POST", "/v1/mp/create", b.toString())
        val c = o.str("code", "")
        if (!validCode(c)) throw OnlineError("SERVER", 200, null, null)
        return c
    }

    /** an open public room of this version (fullest first), or null */
    fun quick(mode: Int = -1): String? {
        val o = call("POST", "/v1/mp/quick", JSONObject().put("vc", versionCode).put("mode", mode).toString())
        return o.str("code", "").takeIf { validCode(it) }
    }

    fun wsUrl(code: String, host: Boolean): String {
        val b = base.trimEnd('/')
        val ws = when {
            b.startsWith("https://") -> "wss://" + b.removePrefix("https://")
            b.startsWith("http://") -> "ws://" + b.removePrefix("http://")
            else -> throw OnlineError("CONFIG", 0, null, null)
        }
        return "$ws/v1/mp/ws?code=${URLEncoder.encode(code, "UTF-8")}&role=${if (host) "host" else "guest"}"
    }

    fun headers(): Map<String, String> = mapOf("Authorization" to "Bearer $auth", "User-Agent" to "AminRacing3D/$versionCode", "X-App-Version" to versionCode.toString())

    /** opens the room's WebSocket and wraps it as a session transport */
    fun connect(code: String, host: Boolean): RelayTransport {
        val url = wsUrl(code, host)
        val h = headers()
        val ws = try { WsClient.connect(url, h) } catch (e: WsClient.Refused) {
            val o = try { JSONObject(e.body) } catch (_: Exception) { JSONObject() }
            throw OnlineError(o.str("error", "HTTP_${e.status}"), e.status, o.str("message_fa", "").ifEmpty { null }, o.str("message_en", "").ifEmpty { null })
        } catch (e: OnlineError) { throw e } catch (e: Exception) { throw OnlineError("NETWORK", 0, null, e.message) }
        return RelayTransport(host, url, h, ws)
    }

    private fun call(method: String, path: String, body: String?): JSONObject {
        val (status, text) = try { http(method, base.trimEnd('/') + path, body) } catch (e: Exception) { throw OnlineError("NETWORK", 0, null, e.message) }
        val o = try { JSONObject(text) } catch (_: Exception) { throw OnlineError(if (status >= 500) "BUSY" else "SERVER", status, null, null) }
        if (status != 200 || !o.optBoolean("ok", false))
            throw OnlineError(o.str("error", "SERVER"), status, o.str("message_fa", "").ifEmpty { null }, o.str("message_en", "").ifEmpty { null })
        return o
    }

    private fun http(method: String, url: String, body: String?): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false
            c.connectTimeout = 10_000
            c.readTimeout = 12_000
            c.useCaches = false
            c.requestMethod = method
            c.setRequestProperty("Accept", "application/json")
            for ((k, v) in headers()) c.setRequestProperty(k, v)
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = c.responseCode
            val stream = if (status >= 400) c.errorStream else c.inputStream
            val out = ByteArrayOutputStream()
            stream?.use { inp ->
                val buf = ByteArray(4096)
                while (true) { val n = inp.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > 256 * 1024) break }
            }
            return status to out.toString("UTF-8")
        } finally { c.disconnect() }
    }
}
