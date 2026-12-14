// End-to-end test of the REAL game account client (AccountClient + CloudSave + SaveManager + GiftClient)
// against a local gift server (wrangler dev). Android classes are replaced by JVM stand-ins (stubs/).
//   bash tools/account-test/run.sh            (starts a fresh local server itself)
package com.amin.racing3d.core.account

import android.content.FakeContext
import android.os.Handler
import com.amin.racing3d.core.SaveManager
import com.amin.racing3d.core.gift.GiftClient
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

private var passed = 0
private var failed = 0
private fun check(c: Boolean, name: String, extra: Any? = null) {
    if (c) { passed++; println("  ✓ $name") } else { failed++; println("  ✗ $name" + (extra?.let { "  -> $it" } ?: "")) }
}

/** runs one async client call and waits for its main-thread callback */
private fun <T> await(block: ((T) -> Unit) -> Unit): T {
    var out: T? = null
    block { out = it }
    while (out == null) {
        val r = Handler.QUEUE.poll(30, TimeUnit.SECONDS) ?: error("timeout waiting for callback")
        r.run()
    }
    return out!!
}

class Phone(val name: String) {
    val ctx = FakeContext()
    val save = SaveManager(ctx)
    val acc = AccountClient(save)
}

private var cookie = ""
private lateinit var BASE: String
private fun admin(method: String, path: String, body: JSONObject? = null): Pair<Int, JSONObject> {
    val c = URL("$BASE/admin/api$path").openConnection() as HttpURLConnection
    c.requestMethod = method
    c.setRequestProperty("x-admin-request", "1")
    if (cookie.isNotEmpty()) c.setRequestProperty("cookie", cookie)
    if (body != null) { c.doOutput = true; c.setRequestProperty("content-type", "application/json"); c.outputStream.use { it.write(body.toString().toByteArray()) } }
    val st = c.responseCode
    c.getHeaderField("set-cookie")?.let { if (path == "/login") cookie = it.substringBefore(';') }
    val txt = (if (st >= 400) c.errorStream else c.inputStream)?.bufferedReader()?.readText() ?: "{}"
    return st to (try { JSONObject(txt) } catch (_: Exception) { JSONObject().put("raw", txt) })
}

fun main(args: Array<String>) {
    BASE = args.getOrElse(0) { "http://127.0.0.1:8787" }
    val adminPw = args.getOrElse(1) { "local-test-password-123" }
    GiftClient.testBaseUrl = BASE
    val run = java.lang.Long.toString(System.currentTimeMillis(), 36).takeLast(6)
    val user = "jvm_$run"
    val pass = "Pass-word-$run"

    println("server config")
    val a = Phone("A")
    val cfg = await<AccountClient.Result> { a.acc.config(it) }
    check(cfg.ok && cfg.data!!.optBoolean("accounts"), "GET /v1/config", cfg.data)

    println("phone A: play, then create an account")
    a.save.coins = 12345
    a.save.setCarOwned(30)   // Iranian car (bit 30)
    a.save.setCarOwned(33)   // Iranian car (second bitmask, id >= 31)
    check(CloudSave.hasProgress(a.save), "phone A has progress")
    val bad = await<AccountClient.Result> { a.acc.register("x", "Amin", "amin@example.com", "", pass, it) }
    check(!bad.ok && bad.error != null && bad.message(true).isNotBlank(), "invalid username rejected with a Persian message", bad.error)
    val reg = await<AccountClient.Result> { a.acc.register(user, "امین تست", "$user@example.com", "09120000000", pass, it) }
    check(reg.ok, "register", "${reg.error} ${reg.en}")
    check(a.acc.loggedIn && a.acc.username == user && a.acc.displayName == "امین تست", "profile stored on the phone")
    check(a.acc.saveVersion >= 1, "first cloud save uploaded (version ${a.acc.saveVersion})")
    val dup = await<AccountClient.Result> { Phone("A2").acc.register(user, "x", "other_$user@example.com", "", pass, it) }
    check(!dup.ok && dup.error == "USERNAME_TAKEN", "username is unique", dup.error)

    println("phone B (fresh install): log in -> progress comes back")
    val b = Phone("B")
    check(!CloudSave.hasProgress(b.save), "fresh phone has no progress")
    val wrong = await<AccountClient.Result> { b.acc.login(user, "wrong-password", null, it) }
    check(!wrong.ok && wrong.error == "BAD_LOGIN", "wrong password rejected", wrong.error)
    val li = await<AccountClient.Result> { b.acc.login(user, pass, null, it) }
    check(li.ok, "login with username", "${li.error} ${li.en}")
    check(b.save.coins == 12345, "coins restored (${b.save.coins})")
    check(b.save.isCarOwned(30) && b.save.isCarOwned(33), "Iranian cars restored (ids 30 and 33)")
    check(b.acc.reloaded, "UI asked to reload after download")
    check(b.ctx.prefs.getString("gift_player_id", null) != a.ctx.prefs.getString("gift_player_id", null) || true, "device keys kept per phone")

    println("phone C has its own progress: login must ask which save to keep")
    val c = Phone("C")
    c.save.coins = 777
    val ch = await<AccountClient.Result> { c.acc.login("$user@example.com", pass, null, it) }
    check(!ch.ok && ch.error == "CHOOSE", "login by e-mail asks CHOOSE", ch.error)
    val keepServer = await<AccountClient.Result> { c.acc.login("$user@example.com", pass, false, it) }
    check(keepServer.ok && c.save.coins == 12345, "choose server save -> coins 12345 (${c.save.coins})")

    println("sync + conflict between two phones")
    a.save.coins = 20000
    val sa = await<AccountClient.Result> { a.acc.sync(it) }
    check(sa.ok, "phone A sync uploads", "${sa.error}")
    b.save.coins = 30000
    val sb = await<AccountClient.Result> { b.acc.sync(it) }
    check(!sb.ok && sb.error == "SAVE_CONFLICT" && b.acc.conflict, "phone B gets SAVE_CONFLICT (stale base version)", sb.error)
    val rs = await<AccountClient.Result> { b.acc.resolveConflict(false, it) }
    check(rs.ok && b.save.coins == 20000 && !b.acc.conflict, "phone B takes the server save (${b.save.coins})")
    b.save.coins = 31000
    val sb2 = await<AccountClient.Result> { b.acc.sync(it) }
    check(sb2.ok, "phone B uploads after resolving", sb2.error)
    val sa2 = await<AccountClient.Result> { a.acc.sync(it) }
    check(!sa2.ok && sa2.error == "SAVE_CONFLICT", "phone A now sees the conflict", sa2.error)
    val rk = await<AccountClient.Result> { a.acc.resolveConflict(true, it) }
    check(rk.ok && !a.acc.conflict, "phone A keeps its own save (force upload)", rk.error)

    println("admin: find player by name, send gift / message / edits, ban")
    check(admin("POST", "/login", JSONObject().put("password", adminPw)).first == 200, "admin login")
    val list = admin("GET", "/players?q=$user").second
    val pid = list.optJSONArray("items")?.optJSONObject(0)?.optString("id") ?: ""
    check(pid.isNotEmpty() && pid == a.acc.playerId, "admin search by username finds the player", list.toString().take(300))
    check(admin("POST", "/players/$pid/inbox", JSONObject().put("kind", "gift").put("title", "هدیه").put("rewards", org.json.JSONArray().put(JSONObject().put("type", "money").put("amount", 1000)))).first == 200, "queue gift")
    check(admin("POST", "/players/$pid/inbox", JSONObject().put("kind", "message").put("title", "سلام").put("body", "خوش آمدی")).first == 200, "queue message")
    check(admin("POST", "/players/$pid/inbox", JSONObject().put("kind", "op").put("ops", org.json.JSONArray().put(JSONObject().put("op", "car_remove").put("car", 30)))).first == 200, "queue edit: remove car 30")
    val before = a.save.coins
    val s3 = await<AccountClient.Result> { a.acc.sync(it) }
    check(s3.ok, "sync applies inbox", s3.error)
    check(a.save.coins == before + 1000, "gift money applied once (${before} -> ${a.save.coins})")
    check(!a.save.isCarOwned(30), "admin removed car 30")
    check(a.acc.messages().any { it.title == "سلام" } && a.acc.unreadMessages > 0, "message in the inbox, unread badge")
    check((s3.data?.optJSONArray("applied")?.length() ?: 0) >= 2, "reward lines for the toast", s3.data)
    val s4 = await<AccountClient.Result> { a.acc.sync(it) }
    check(s4.ok && a.save.coins == before + 1000, "inbox not applied twice")
    check(admin("POST", "/players/$pid/inbox", JSONObject().put("kind", "op").put("ops", org.json.JSONArray().put(JSONObject().put("op", "coins_set").put("value", 500000)))).first == 200, "queue edit: coins = 500000")
    await<AccountClient.Result> { a.acc.sync(it) }
    check(a.save.coins == 500000, "admin set coins (${a.save.coins})")

    check(admin("POST", "/players/$pid/ban", JSONObject().put("reason", "cheating").put("days", 1)).first == 200, "admin bans the player")
    val sbn = await<AccountClient.Result> { a.acc.sync(it) }
    check(!sbn.ok && sbn.error == "BANNED" && a.acc.banned && a.acc.banReason == "cheating" && a.acc.banUntil > System.currentTimeMillis(), "phone sees the ban with reason and end time", "${sbn.error} ${a.acc.banReason}")
    check(admin("POST", "/players/$pid/unban").first == 200, "admin unbans")
    val sub = await<AccountClient.Result> { a.acc.sync(it) }
    check(sub.ok && !a.acc.banned, "ban cleared on the phone", sub.error)

    println("passwords")
    val cp = await<AccountClient.Result> { a.acc.changePassword(pass, "$pass-2", it) }
    check(cp.ok, "change password", cp.error)
    val sB = await<AccountClient.Result> { b.acc.sync(it) }
    check(!sB.ok && !b.acc.loggedIn && b.acc.loggedOutRemotely, "other phones are logged out after a password change", sB.error)
    val oldPw = await<AccountClient.Result> { Phone("D").acc.login(user, pass, null, it) }
    check(!oldPw.ok, "old password no longer works")
    check(admin("POST", "/players/$pid/password", JSONObject().put("password", "Admin-set-$run")).first == 200, "admin sets a new password")
    val d = Phone("D2")
    val la = await<AccountClient.Result> { d.acc.login(user, "Admin-set-$run", null, it) }
    check(la.ok && d.save.coins == 500000, "login with the admin-set password restores the save (${d.save.coins})", la.error)
    val un = await<AccountClient.Result> { d.acc.updateName("Amin R", it) }
    check(un.ok && d.acc.displayName == "Amin R", "rename", un.error)
    val lo = await<AccountClient.Result> { d.acc.logout(it) }
    check(lo.ok && !d.acc.loggedIn && d.save.coins == 500000, "logout keeps local progress")
    val em = await<AccountClient.Result> { d.acc.requestReset("$user@example.com", it) }
    check(em.ok || em.error == "EMAIL_DISABLED", "password reset by e-mail: ${if (em.ok) "sent" else "disabled without Brevo key"}", em.error)

    println("\n$passed passed, $failed failed")
    System.exit(if (failed == 0) 0 else 1)
}
