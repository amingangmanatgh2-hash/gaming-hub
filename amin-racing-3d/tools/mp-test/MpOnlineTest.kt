package com.amin.racing3d.net

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * End-to-end test of ONLINE multiplayer: the real game network code (MpSession + RelayTransport +
 * WsClient + MpOnline) against the real server code (amin-racing-gift-codes running in
 * `wrangler dev`, Durable Objects simulated locally). Host + 2 guests over WebSockets:
 * room list, quick match, join by code, password prompt, version check, ready/start, state sync,
 * anti-cheat on the host, results, kick (server bars the account), automatic reconnect after a
 * dropped connection, host leaving.
 *
 * Run: BASE=http://127.0.0.1:8787 tools/mp-test/run-online.sh
 */
private var failures = 0
private var checks = 0
private fun check(ok: Boolean, what: String) {
    checks++
    if (ok) println("  OK   $what") else { failures++; println("  FAIL $what") }
}

private class P(val name: String, val s: MpSession) {
    val q = LinkedBlockingQueue<MpEvent>()
    init { s.listener = { q.add(it) } }
    inline fun <reified T : MpEvent> await(ms: Long = 6000, pred: (T) -> Boolean = { true }): T? {
        val end = System.currentTimeMillis() + ms
        while (true) {
            val left = end - System.currentTimeMillis()
            if (left <= 0) return null
            val e = q.poll(left, TimeUnit.MILLISECONDS) ?: return null
            if (e is T && pred(e)) return e
        }
    }
}

private const val VC = 11
private const val CARS = 35

private fun register(base: String): String {
    val c = URL("$base/v1/register").openConnection() as HttpURLConnection
    c.requestMethod = "POST"; c.doOutput = true
    c.setRequestProperty("Content-Type", "application/json")
    c.outputStream.use { it.write("{\"app\":\"com.amin.racing3d\",\"versionCode\":$VC}".toByteArray()) }
    val o = JSONObject(c.inputStream.bufferedReader().readText())
    return o.getString("playerId") + "." + o.getString("token")
}

fun main() {
    val base = System.getenv("BASE") ?: "http://127.0.0.1:8787"
    println("== online rooms on $base")
    val apiH = MpOnline(base, register(base), VC)
    val apiA = MpOnline(base, register(base), VC)
    val apiB = MpOnline(base, register(base), VC)
    val apiOld = MpOnline(base, register(base), VC - 1)

    val settings = RoomSettings("Online race", maxPlayers = 4, mode = MpProto.M_RACE, timeLimit = 600, checkpoints = 3, startPoint = 0, collisions = true, traffic = 0)
    val code = apiH.create(settings, "Amin", hasPassword = false, public = true)
    check(MpOnline.validCode(code), "room code reserved: $code")
    val ht = apiH.connect(code, true)
    val host = P("host", MpSession.hostOnline(VC, "Amin", 3, 0xFF2266FF.toInt(), CARS, settings, "", ht, code, true))
    check(host.s.online && host.s.roomCode == code, "host session is online with code $code")
    Thread.sleep(2500)  // first meta goes out after ~1 s, list throttle 1.5 s
    val (rooms, _) = apiA.rooms()
    val listed = rooms.firstOrNull { it.code == code }
    check(listed != null && listed.name == "Online race" && listed.host == "Amin" && listed.max == 4 && listed.mode == MpProto.M_RACE && !listed.hasPassword && listed.players == 1,
        "room appears in the online list with name/host/max/mode/players")
    check(apiA.quick() == code, "quick match finds it")
    check(MpOnline.normalizeCode(code.lowercase().chunked(3).joinToString(" ")) == code, "typed code normalized (lower case, spaces)")

    println("== join")
    try { apiA.connect("ZZZZZZ", false); check(false, "unknown code rejected") } catch (e: OnlineError) { check(e.code == "ROOM_NOT_FOUND", "unknown code → ${e.code}") }
    val old = P("old", MpSession.joinOnline(VC - 1, "Old", 1, 0, CARS, apiOld.connect(code, false), code, ""))
    check(old.await<MpEvent.JoinFailed>()?.reason == MpProto.J_VERSION, "older game version told to update")
    val a = P("A", MpSession.joinOnline(VC, "Sara", 5, 0xFFFF0000.toInt(), CARS, apiA.connect(code, false), code, ""))
    check(a.await<MpEvent.Lobby> { it.state.players.size == 2 } != null && a.s.localId == 1, "guest A joined over the internet relay (id ${a.s.localId})")
    check(a.s.onlineRoom?.name == "Online race", "A learned the room from the host's beacon")
    val b = P("B", MpSession.joinOnline(VC, "Reza", 7, 0xFF00FF00.toInt(), CARS, apiB.connect(code, false), code, ""))
    check(b.await<MpEvent.Lobby> { it.state.players.size == 3 } != null, "guest B joined, 3 players")
    Thread.sleep(1600)
    check(apiA.rooms().first.firstOrNull { it.code == code }?.players == 3, "room list shows 3 players")

    println("== quick chat through the relay")
    a.s.sendChat(5)
    check(host.await<MpEvent.Chat>(4000) { it.fromId == a.s.localId && it.msg == 5 } != null && b.await<MpEvent.Chat>(4000) { it.msg == 5 && it.name == "Sara" } != null, "A's chat reached host + B over the internet relay")

    println("== password room")
    val ps = RoomSettings("Secret", maxPlayers = 2)
    val pcode = apiB.create(ps, "Reza", hasPassword = true, public = false)
    val ph = P("ph", MpSession.hostOnline(VC, "Reza", 0, 0, CARS, ps, "1234", apiB.connect(pcode, true), pcode, false))
    Thread.sleep(1500)
    check(apiA.rooms().first.none { it.code == pcode }, "private room not in the list")
    val np = P("np", MpSession.joinOnline(VC, "X", 0, 0, CARS, apiA.connect(pcode, false), pcode, ""))
    check(np.await<MpEvent.JoinFailed>()?.reason == MpProto.J_NEED_PASS, "no password typed → asked for it")
    val wp = P("wp", MpSession.joinOnline(VC, "X", 0, 0, CARS, apiA.connect(pcode, false), pcode, "9999"))
    check(wp.await<MpEvent.JoinFailed>()?.reason == MpProto.J_BAD_PASS, "wrong password rejected by the host")
    val okp = P("okp", MpSession.joinOnline(VC, "X", 0, 0, CARS, apiA.connect(pcode, false), pcode, "1234"))
    check(okp.await<MpEvent.Lobby>() != null, "right password → in the lobby")
    okp.s.close(); ph.s.close()

    println("== match")
    a.s.setReady(true); b.s.setReady(true)
    check(host.await<MpEvent.Lobby>(4000) { st -> st.state.players.size == 3 && st.state.players.all { it.ready || it.isHost } } != null, "everyone ready")
    check(host.s.startMatch(), "host started the match")
    val mh = host.await<MpEvent.Started>()?.match
    val ma = a.await<MpEvent.Started>()?.match
    val mb = b.await<MpEvent.Started>()?.match
    check(mh != null && ma != null && mb != null, "START reached both guests through the relay")
    mh!!; ma!!; mb!!
    check(ma.course.count == 3 && (0 until 3).all { ma.course.x[it] == mh.course.x[it] && mb.course.z[it] == mh.course.z[it] }, "identical course everywhere")
    check(kotlin.math.abs(ma.elapsedMs() - mh.elapsedMs()) < 250, "countdown in sync (Δ ${kotlin.math.abs(ma.elapsedMs() - mh.elapsedMs())} ms)")
    while (mh.waiting() || ma.waiting()) Thread.sleep(20)
    Thread.sleep(150)

    val tick = 0.066f
    var ax = ma.course.startX[ma.slot]; var az = ma.course.startZ[ma.slot]
    var bx = mb.course.startX[mb.slot]; var bz = mb.course.startZ[mb.slot]
    fun step(m: MpMatch, x: Float, z: Float, tx: Float, tz: Float, v: Float): Pair<Float, Float> {
        val dx = tx - x; val dz = tz - z; val d = sqrt(dx * dx + dz * dz)
        val k = if (d < v * tick) 1f else v * tick / d
        val nx = x + dx * k; val nz = z + dz * k
        m.updateLocal(nx, nz, kotlin.math.atan2(-dx, -dz), v, 0f, 0, 0, sqrt((nx - x) * (nx - x) + (nz - z) * (nz - z)), tick)
        return nx to nz
    }
    var guard = 0
    var dropped = false
    while (ma.lprogress < ma.course.count && guard++ < 3000) {
        val (nx, nz) = step(ma, ax, az, ma.course.x[ma.lprogress], ma.course.z[ma.lprogress], 110f); ax = nx; az = nz
        if (mb.lprogress < 1) { val (qx, qz) = step(mb, bx, bz, mb.course.x[0], mb.course.z[0], 50f); bx = qx; bz = qz }
        else mb.updateLocal(bx, bz, 0f, 0f, 0f, 0, 0, 0f, tick)
        mh.updateLocal(mh.lx, mh.lz, mh.lyaw, 0f, 0f, 0, 0, 0f, tick)
        // halfway: B's mobile connection drops; the transport reconnects on its own
        if (!dropped && ma.lprogress >= 1) { dropped = true; (bTransport(b.s))?.simulateDrop() }
        Thread.sleep(66)
        mb.updateRemotes(tick)
    }
    check(ma.lfinishMs > 0, "A drove all checkpoints (${ma.lfinishMs} ms)")
    Thread.sleep(1500)
    mb.updateRemotes(tick)
    val ra = mb.remotes[a.s.localId]
    val err = sqrt((ra.x - ax) * (ra.x - ax) + (ra.z - az) * (ra.z - az))
    check(err < 4f, "B sees A at the right place (error %.2f m)".format(err))
    check(ra.finished && ra.progress == 3, "host validated A's checkpoints + finish")
    check((bTransport(b.s)?.reconnects ?: 0) >= 1 && !b.s.closed, "B's dropped connection came back by itself (${bTransport(b.s)?.reconnects} reconnect)")

    // cheat attempt from B: teleport + fake progress
    ma.updateRemotes(tick)
    val before = ma.remotes[b.s.localId].let { it.x to it.z }
    repeat(6) { mb.updateLocal(bx + 2000f, bz, 0f, 10f, 0f, 0, 0, 0f, tick); mb.lprogress = 3; Thread.sleep(70) }
    Thread.sleep(400); ma.updateRemotes(tick)
    val rb = ma.remotes[b.s.localId]
    check(rb.x < 1000f && sqrt((rb.x - before.first) * (rb.x - before.first) + (rb.z - before.second) * (rb.z - before.second)) < 40f, "teleport rejected by the host")
    check(!rb.finished && rb.progress <= 1, "fake checkpoints rejected")
    mb.lprogress = 1; mb.updateLocal(bx, bz, 0f, 0f, 0f, 0, 0, 0f, tick)

    println("== results")
    host.s.endMatchNow()
    val rA = a.await<MpEvent.Results>()?.results
    val rB = b.await<MpEvent.Results>()?.results
    check(rA != null && rB != null, "results reached both guests")
    check(rA?.entries?.first()?.id == a.s.localId, "A ranked first")

    println("== kick")
    host.s.kick(b.s.localId)
    check(b.await<MpEvent.Closed>()?.reason == MpProto.CLOSE_KICKED, "B kicked")
    try { apiB.connect(code, false); check(false, "kicked account barred") } catch (e: OnlineError) { check(e.code == "KICKED", "server bars the kicked account (${e.code})") }

    println("== host leaves")
    host.s.close()
    check(a.await<MpEvent.Closed>()?.reason == MpProto.CLOSE_HOST_LEFT, "A told the host left")
    Thread.sleep(500)
    check(apiA.rooms().first.none { it.code == code }, "room gone from the list")
    try { apiA.connect(code, false); check(false, "closed room") } catch (e: OnlineError) { check(e.code == "ROOM_CLOSED" || e.code == "ROOM_NOT_FOUND", "closed room cannot be joined (${e.code})") }

    println("\n$checks checks, $failures failed")
    kotlin.system.exitProcess(if (failures == 0) 0 else 1)
}

private fun bTransport(s: MpSession): RelayTransport? = try {
    val f = MpSession::class.java.getDeclaredField("tr"); f.isAccessible = true; f.get(s) as? RelayTransport
} catch (_: Exception) { null }
