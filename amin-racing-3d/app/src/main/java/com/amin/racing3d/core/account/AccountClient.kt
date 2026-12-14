package com.amin.racing3d.core.account

import android.os.Handler
import android.os.Looper
import com.amin.racing3d.core.SaveManager
import com.amin.racing3d.core.gift.GiftClient
import com.amin.racing3d.core.gift.GiftRewards
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Player account (username + name + e-mail + password) on the AMIN RACING 3D server, so progress
 * survives a reinstall, a new phone or a big update.
 *
 *  - The password is only sent over HTTPS to the server, which stores a PBKDF2 hash. The app
 *    never stores it: after login it keeps a revocable login token (like the gift-code identity).
 *  - Cloud save = [CloudSave.export] uploaded with a version number; a stale upload is refused
 *    by the server (SAVE_CONFLICT) so two phones can never silently overwrite each other.
 *  - Inbox = gifts / messages / edits sent from the admin panel; each item is applied once
 *    (ids kept in "acc_inbox_done") before it is acknowledged.
 * All network work is on one background thread; callbacks run on the main thread.
 */
class AccountClient(private val save: SaveManager) {
    private val gift = GiftClient(save)
    private val main = Handler(Looper.getMainLooper())
    private val p get() = save.raw

    class Result(val ok: Boolean, val error: String? = null, val fa: String? = null, val en: String? = null, val data: JSONObject? = null) {
        fun message(isFa: Boolean): String = (if (isFa) fa else en) ?: when (error) {
            "OFFLINE" -> if (isFa) "اتصال به اینترنت برقرار نشد." else "No internet connection."
            "NOT_CONFIGURED" -> if (isFa) "سرور بازی هنوز در دسترس نیست." else "The game server is not available yet."
            else -> if (isFa) "خطا: $error" else "Error: $error"
        }
    }

    class Message(val id: Long, val title: String, val body: String, val at: Long)

    val loggedIn: Boolean get() = p.getString(K_USER, null) != null
    val username: String? get() = p.getString(K_USER, null)
    val displayName: String get() = p.getString(K_NAME, "") ?: ""
    val emailVerified: Boolean get() = p.getBoolean(K_VERIFIED, false)
    val lastSync: Long get() = p.getLong(K_LAST_SYNC, 0L)
    val saveVersion: Int get() = p.getInt(K_SAVE_VER, 0)
    /** the server holds a newer save than this phone (another phone uploaded): the user must choose */
    val conflict: Boolean get() = p.getBoolean(K_CONFLICT, false)
    val banned: Boolean get() = p.getBoolean(K_BANNED, false)
    val banReason: String get() = p.getString(K_BAN_REASON, "") ?: ""
    val banUntil: Long get() = p.getLong(K_BAN_UNTIL, 0L)
    val playerId: String? get() = p.getString(GiftClient.K_PID, null)

    // ------------------------------------------------------------------ public API (async)
    fun register(username: String, name: String, email: String, phone: String, password: String, done: (Result) -> Unit) = run(done) { base ->
        val auth = gift.ensurePlayer(base)
        val body = JSONObject().put("username", username).put("name", name).put("email", email).put("phone", phone).put("password", password)
        val r = call(base, "POST", "/v1/account/register", body, auth)
        if (r.ok) {
            storeProfile(r.data!!.optJSONObject("profile"))
            // first upload of this phone's progress
            upload(base, auth, force = true)
        }
        r
    }

    /**
     * Logs in. When both this phone and the server have progress, [keepLocal] decides:
     * null = do not touch anything and report "CHOOSE" (the UI asks), true = upload this phone's
     * progress over the cloud save, false = replace this phone's progress with the cloud save.
     */
    fun login(login: String, password: String, keepLocal: Boolean?, done: (Result) -> Unit) = run(done) { base ->
        val body = JSONObject().put("login", login).put("password", password).put("device", android.os.Build.MODEL ?: "")
        val r = call(base, "POST", "/v1/account/login", body, null)
        if (!r.ok) return@run r
        val d = r.data!!
        val cloud = d.optJSONObject("save")
        if (cloud != null && keepLocal == null && CloudSave.hasProgress(save)) {
            // nothing stored yet: the login token is thrown away, the user decides first
            return@run Result(false, "CHOOSE", data = d)
        }
        val pid = d.getString("playerId"); val tok = d.getString("token")
        p.edit().putString(GiftClient.K_PID, pid).putString(GiftClient.K_TOKEN, tok).putBoolean(K_CONFLICT, false).commit()
        storeProfile(d.optJSONObject("profile"))
        val auth = "$pid.$tok"
        if (cloud != null && keepLocal != true) download(base, auth) else upload(base, auth, force = true)
        syncInbox(base, auth)
        Result(true, data = d)
    }

    fun logout(done: (Result) -> Unit) = run(done) { base ->
        val auth = auth()
        if (auth != null) {
            upload(base, auth, force = false)
            try { call(base, "POST", "/v1/account/logout", JSONObject(), auth) } catch (_: Exception) {}
        }
        // back to an anonymous identity on this phone; the progress stays on the phone
        val e = p.edit().remove(GiftClient.K_PID).remove(GiftClient.K_TOKEN)
        for (k in p.all.keys) if (k.startsWith("acc_") && k != K_INBOX_DONE && k != K_MESSAGES) e.remove(k)
        e.commit()
        Result(true)
    }

    /** Full sync: profile / ban state, inbox (gifts, messages, admin edits), then save upload. */
    fun sync(done: (Result) -> Unit) = run(done) { base ->
        val auth = gift.ensurePlayer(base)
        val me = call(base, "GET", "/v1/account/me", null, auth)
        if (me.error == "AUTH") { forgetLogin(); return@run me }
        if (me.ok) storeProfile(me.data!!.optJSONObject("profile"))
        val applied = syncInbox(base, auth)
        if (loggedIn && !banned) {
            val up = upload(base, auth, force = false)
            if (!up.ok) return@run Result(up.error == null, up.error, up.fa, up.en, JSONObject().put("applied", applied))
        }
        if (banned) return@run Result(false, "BANNED", "این حساب مسدود شده است" + (if (banReason.isNotBlank()) " — دلیل: $banReason" else ""),
            "This account is blocked" + (if (banReason.isNotBlank()) " — reason: $banReason" else ""), JSONObject().put("applied", applied))
        Result(true, data = JSONObject().put("applied", applied))
    }

    /** Resolves a save conflict: true = this phone wins, false = cloud wins. */
    fun resolveConflict(keepLocal: Boolean, done: (Result) -> Unit) = run(done) { base ->
        val auth = auth() ?: return@run Result(false, "AUTH")
        val r = if (keepLocal) upload(base, auth, force = true) else download(base, auth)
        if (r.ok) p.edit().putBoolean(K_CONFLICT, false).commit()
        r
    }

    fun changePassword(old: String, new: String, done: (Result) -> Unit) = run(done) { base ->
        call(base, "POST", "/v1/account/password", JSONObject().put("old", old).put("password", new), auth())
    }

    fun updateName(name: String, done: (Result) -> Unit) = run(done) { base ->
        val r = call(base, "PUT", "/v1/account/profile", JSONObject().put("name", name), auth())
        if (r.ok) storeProfile(r.data!!.optJSONObject("profile"))
        r
    }

    fun sendVerifyEmail(email: String, done: (Result) -> Unit) = run(done) { base ->
        call(base, "POST", "/v1/account/email/send", JSONObject().put("email", email), auth())
    }

    fun verifyEmail(code: String, done: (Result) -> Unit) = run(done) { base ->
        val r = call(base, "POST", "/v1/account/email/verify", JSONObject().put("code", code), auth())
        if (r.ok) p.edit().putBoolean(K_VERIFIED, true).commit()
        r
    }

    fun requestReset(email: String, done: (Result) -> Unit) = run(done) { base ->
        call(base, "POST", "/v1/account/recover", JSONObject().put("email", email), null)
    }

    fun resetPassword(email: String, code: String, password: String, done: (Result) -> Unit) = run(done) { base ->
        call(base, "POST", "/v1/account/reset", JSONObject().put("email", email).put("code", code).put("password", password), null)
    }

    /** Public server config (announcement, maintenance, minimum version, whether e-mail codes work). */
    fun config(done: (Result) -> Unit) = run(done) { base -> call(base, "GET", "/v1/config", null, null) }

    /** Admin messages received through the inbox (newest first). */
    fun messages(): List<Message> {
        val a = try { JSONArray(p.getString(K_MESSAGES, "[]")) } catch (_: Exception) { JSONArray() }
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { Message(it.optLong("id"), it.optString("t"), it.optString("b"), it.optLong("at")) }.sortedByDescending { it.at }
    }
    val unreadMessages: Int get() = p.getInt(K_UNREAD, 0)
    fun markMessagesRead() = p.edit().putInt(K_UNREAD, 0).apply()

    /** Announcement shown once per id. */
    fun announcementSeen(id: Long) = p.getLong(K_ANN_SEEN, 0L) == id
    fun markAnnouncementSeen(id: Long) = p.edit().putLong(K_ANN_SEEN, id).apply()

    // ------------------------------------------------------------------ blocking parts
    private fun auth(): String? {
        val pid = p.getString(GiftClient.K_PID, null) ?: return null
        val tok = p.getString(GiftClient.K_TOKEN, null) ?: return null
        return "$pid.$tok"
    }

    private fun run(done: (Result) -> Unit, block: (String) -> Result) {
        EXEC.execute {
            if (gift.baseUrl() == null && appCtx != null) try { com.amin.racing3d.core.update.UpdateService.refreshManifestBlocking(appCtx!!) } catch (_: Exception) {}
            val base = gift.baseUrl()
            val r = if (base == null) Result(false, "NOT_CONFIGURED")
                else try { block(base) } catch (e: Exception) { Result(false, if (e is java.io.IOException || e is org.json.JSONException) "OFFLINE" else (e.message ?: "ERROR")) }
            main.post { done(r) }
        }
    }

    private fun call(base: String, method: String, path: String, body: JSONObject?, auth: String?): Result {
        val (status, resp) = gift.http(method, base + path, body?.toString(), auth, null)
        val o = try { JSONObject(resp) } catch (_: Exception) { return Result(false, "SERVER_$status") }
        if (o.optBoolean("ok")) return Result(true, data = o)
        val err = o.optString("error", "SERVER_$status")
        if (err == "BANNED") o.optJSONObject("ban")?.let { storeBan(it) }
        return Result(false, err, o.optString("message_fa", null), o.optString("message_en", null), o)
    }

    private fun storeProfile(pr: JSONObject?) {
        if (pr == null) return
        val e = p.edit()
        if (pr.optBoolean("hasAccount")) {
            e.putString(K_USER, pr.optString("username")).putString(K_NAME, pr.optString("name")).putBoolean(K_VERIFIED, pr.optBoolean("emailVerified"))
        } else e.remove(K_USER).remove(K_NAME)
        e.apply()
        pr.optJSONObject("ban")?.let { storeBan(it) }
    }

    private fun storeBan(b: JSONObject) {
        p.edit().putBoolean(K_BANNED, b.optBoolean("banned")).putString(K_BAN_REASON, b.optString("reason", ""))
            .putLong(K_BAN_UNTIL, if (b.isNull("until")) 0L else b.optLong("until", 0L)).apply()
    }

    private fun forgetLogin() {
        // the login was revoked (password changed by the admin, logout everywhere): new anonymous identity
        val e = p.edit().remove(GiftClient.K_PID).remove(GiftClient.K_TOKEN).remove(K_USER).remove(K_NAME).remove(K_SAVE_VER).remove(K_CONFLICT)
        e.putBoolean(K_LOGGED_OUT_REMOTE, true).commit()
    }
    val loggedOutRemotely: Boolean get() = p.getBoolean(K_LOGGED_OUT_REMOTE, false)
    fun clearLoggedOutRemotely() = p.edit().remove(K_LOGGED_OUT_REMOTE).apply()

    private fun upload(base: String, auth: String, force: Boolean): Result {
        val body = JSONObject().put("data", CloudSave.export(p)).put("baseVersion", saveVersion).put("summary", CloudSave.summary(save))
        if (force) body.put("force", true)
        val r = call(base, "PUT", "/v1/save", body, auth)
        if (r.ok) p.edit().putInt(K_SAVE_VER, r.data!!.optInt("version")).putLong(K_LAST_SYNC, System.currentTimeMillis()).putBoolean(K_CONFLICT, false).commit()
        else if (r.error == "SAVE_CONFLICT") p.edit().putBoolean(K_CONFLICT, true).commit()
        return r
    }

    private fun download(base: String, auth: String): Result {
        val r = call(base, "GET", "/v1/save", null, auth)
        if (!r.ok) return r
        val s = r.data!!.optJSONObject("save") ?: return Result(true)
        if (!CloudSave.import(p, s.optString("data"))) return Result(false, "BAD_SAVE")
        save.migrate()
        p.edit().putInt(K_SAVE_VER, s.optInt("version")).putLong(K_LAST_SYNC, System.currentTimeMillis()).putBoolean(K_CONFLICT, false).commit()
        reloaded = true
        return Result(true)
    }

    /** set when the save was replaced from the cloud: the UI must rebuild everything */
    @Volatile var reloaded = false

    /** Applies every new inbox item exactly once, then acknowledges. Returns the reward lines. */
    private fun syncInbox(base: String, auth: String): JSONArray {
        val out = JSONArray()
        val r = call(base, "GET", "/v1/inbox", null, auth)
        if (!r.ok) return out
        val items = r.data!!.optJSONArray("items") ?: return out
        val done = HashSet(p.getStringSet(K_INBOX_DONE, emptySet())!!)
        val ack = JSONArray()
        for (i in 0 until items.length()) {
            val it = items.optJSONObject(i) ?: continue
            val id = it.optLong("id"); val key = "i$id"
            ack.put(id)
            if (done.contains(key)) continue
            val title = it.optString("title"); val bodyText = it.optString("body")
            val payload = it.optJSONArray("payload") ?: JSONArray()
            when (it.optString("kind")) {
                "gift" -> {
                    val a = GiftRewards.apply(save, key, title.ifBlank { "🎁" }, it.optLong("at"), payload)
                    for (l in a.lines) out.put(JSONObject().put("i", l.icon).put("fa", l.fa).put("en", l.en))
                    if (title.isNotBlank() || bodyText.isNotBlank()) addMessage(id, title, bodyText, it.optLong("at"))
                }
                "message" -> addMessage(id, title, bodyText, it.optLong("at"))
                "op" -> {
                    for (k in 0 until payload.length()) applyOp(base, auth, payload.optJSONObject(k) ?: continue, out)
                    if (title.isNotBlank() || bodyText.isNotBlank()) addMessage(id, title, bodyText, it.optLong("at"))
                }
            }
            done.add(key)
            // keep the newest 400 ids (server never re-sends acknowledged items)
            val trimmed = if (done.size > 400) done.sortedBy { s -> s.drop(1).toLongOrNull() ?: 0L }.takeLast(400).toHashSet() else done
            p.edit().putStringSet(K_INBOX_DONE, trimmed).commit()
        }
        if (ack.length() > 0) try { call(base, "POST", "/v1/inbox/ack", JSONObject().put("ids", ack), auth) } catch (_: Exception) {}
        return out
    }

    private fun applyOp(base: String, auth: String, o: JSONObject, out: JSONArray) {
        when (o.optString("op")) {
            "coins_set" -> {
                val v = o.optLong("value").coerceIn(0L, SaveManager.MAX_COINS.toLong()).toInt()
                p.edit().putInt("coins", v).commit()
                out.put(JSONObject().put("i", "💰").put("fa", "سکه‌ها توسط مدیر تنظیم شد: ${fmt(v)}").put("en", "Coins set by the admin: ${fmt(v)}"))
            }
            "coins_add" -> {
                val cur = p.getInt("coins", SaveManager.START_COINS).toLong()
                val v = (cur + o.optLong("value")).coerceIn(0L, SaveManager.MAX_COINS.toLong()).toInt()
                p.edit().putInt("coins", v).commit()
                out.put(JSONObject().put("i", "💰").put("fa", "تغییر سکه توسط مدیر: ${fmt(o.optLong("value"))}").put("en", "Coins changed by the admin: ${fmt(o.optLong("value"))}"))
            }
            "car_remove" -> {
                val c = o.optInt("car", -1)
                if (c > 0) { save.removeCar(c); out.put(JSONObject().put("i", "🚫").put("fa", "ماشین ${GiftRewards.carNameFa(c)} توسط مدیر برداشته شد").put("en", "${GiftRewards.carNameEn(c)} was removed by the admin")) }
            }
            "reset_progress" -> {
                CloudSave.reset(p); save.migrate(); reloaded = true
                out.put(JSONObject().put("i", "♻").put("fa", "پیشرفت بازی توسط مدیر ریست شد").put("en", "Progress was reset by the admin"))
            }
            "reload_save" -> if (download(base, auth).ok) out.put(JSONObject().put("i", "☁").put("fa", "ذخیرهٔ بازی از سرور بازگردانی شد").put("en", "Save restored from the server"))
        }
    }

    private fun addMessage(id: Long, title: String, body: String, at: Long) {
        val a = try { JSONArray(p.getString(K_MESSAGES, "[]")) } catch (_: Exception) { JSONArray() }
        a.put(JSONObject().put("id", id).put("t", title.take(80)).put("b", body.take(1000)).put("at", at))
        val start = maxOf(0, a.length() - 50)
        val trimmed = JSONArray(); for (i in start until a.length()) trimmed.put(a.get(i))
        p.edit().putString(K_MESSAGES, trimmed.toString()).putInt(K_UNREAD, p.getInt(K_UNREAD, 0) + 1).commit()
    }

    private fun fmt(v: Number) = String.format(java.util.Locale.US, "%,d", v.toLong())

    var appCtx: android.content.Context? = null
        set(v) { field = v; gift.appCtx = v }

    companion object {
        private const val K_USER = "acc_username"
        private const val K_NAME = "acc_name"
        private const val K_VERIFIED = "acc_email_verified"
        private const val K_SAVE_VER = "acc_save_version"
        private const val K_LAST_SYNC = "acc_last_sync"
        private const val K_CONFLICT = "acc_conflict"
        private const val K_BANNED = "acc_banned"
        private const val K_BAN_REASON = "acc_ban_reason"
        private const val K_BAN_UNTIL = "acc_ban_until"
        private const val K_INBOX_DONE = "acc_inbox_done"
        private const val K_MESSAGES = "acc_messages"
        private const val K_UNREAD = "acc_unread"
        private const val K_ANN_SEEN = "acc_ann_seen"
        private const val K_LOGGED_OUT_REMOTE = "acc_logged_out_remote"
        private val EXEC = Executors.newSingleThreadExecutor { r -> Thread(r, "account").also { it.isDaemon = true } }
    }
}
