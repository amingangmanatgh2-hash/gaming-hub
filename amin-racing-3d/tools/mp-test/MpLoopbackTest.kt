package com.amin.racing3d.net

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * Real UDP test of the multiplayer protocol on one machine (127.0.0.1): host + 3 clients, room
 * discovery by IP probe, password, full room, ready/start, identical course on every device,
 * state sync + interpolation, anti-teleport validation, checkpoint/finish validation, results,
 * kick, malformed packets, host close and host crash (timeout).
 *
 * Run: tools/mp-test/run.sh   (uses the local Kotlin toolchain from tools/local-kc)
 */
private var failures = 0
private var checks = 0
private fun check(ok: Boolean, what: String) {
    checks++
    if (ok) println("  OK   $what") else { failures++; println("  FAIL $what") }
}

private class Probe(val name: String, val s: MpSession) {
    val q = LinkedBlockingQueue<MpEvent>()
    init { s.listener = { q.add(it) } }
    inline fun <reified T : MpEvent> await(ms: Long = 4000, pred: (T) -> Boolean = { true }): T? {
        val end = System.currentTimeMillis() + ms
        while (true) {
            val left = end - System.currentTimeMillis()
            if (left <= 0) return null
            val e = q.poll(left, TimeUnit.MILLISECONDS) ?: return null
            if (e is T && pred(e)) return e
        }
    }
}

private const val VC = 4
private const val CARS = 29

fun main() {
    println("== host + discovery")
    val settings = RoomSettings("Test room", maxPlayers = 3, mode = MpProto.M_RACE, timeLimit = 600, checkpoints = 3, startPoint = 0, collisions = true, traffic = 0)
    val host = Probe("host", MpSession.host(VC, "Amin", 3, 0xFF2266FF.toInt(), CARS, settings, "secret"))
    check(host.s.port in MpProto.GAME_PORT..MpProto.GAME_PORT + 3, "host bound to game port ${host.s.port}")
    val found = LinkedBlockingQueue<List<RoomInfo>>()
    val disc = MpDiscovery(VC) { found.add(it) }
    disc.start()
    disc.probeIp(InetAddress.getByName("127.0.0.1"))
    var room: RoomInfo? = null
    val until = System.currentTimeMillis() + 5000
    while (room == null && System.currentTimeMillis() < until) {
        val l = found.poll(500, TimeUnit.MILLISECONDS) ?: continue
        room = l.firstOrNull { it.roomId == host.s.roomId }
    }
    disc.stop()
    check(room != null, "room found by IP probe")
    room!!
    check(room.name == "Test room" && room.host == "Amin" && room.hasPassword && room.max == 3 && room.players == 1 && room.mode == MpProto.M_RACE && !room.inGame,
        "beacon: name/host/password/max/players/mode/status")

    println("== join")
    val bad = Probe("bad", MpSession.join(VC, "Mallory", 1, 0, CARS, room, "wrong"))
    check(bad.await<MpEvent.JoinFailed>()?.reason == MpProto.J_BAD_PASS, "wrong password rejected")
    val oldVer = Probe("old", MpSession.join(VC - 1, "Old", 1, 0, CARS, room, "secret"))
    check(oldVer.await<MpEvent.JoinFailed>()?.reason == MpProto.J_VERSION, "different versionCode rejected")
    val a = Probe("A", MpSession.join(VC, "Sara", 5, 0xFFFF0000.toInt(), CARS, room, "secret"))
    val la = a.await<MpEvent.Lobby> { it.state.players.size == 2 }
    check(la != null && a.s.localId == 1, "client A joined (id ${a.s.localId}) and got the lobby")
    val b = Probe("B", MpSession.join(VC, "Sara", 7, 0xFF00FF00.toInt(), CARS, room, "secret"))
    val lb = b.await<MpEvent.Lobby> { it.state.players.size == 3 }
    check(lb != null, "client B joined, 3 players in the lobby")
    check(lb?.state?.players?.map { it.name }?.toSet() == setOf("Amin", "Sara", "Sara 2"), "duplicate name renamed: ${lb?.state?.players?.map { it.name }}")
    val c = Probe("C", MpSession.join(VC, "Late", 1, 0, CARS, room, "secret"))
    check(c.await<MpEvent.JoinFailed>()?.reason == MpProto.J_FULL, "4th player rejected: room full (max 3)")

    println("== malformed packets")
    DatagramSocket().use { ds ->
        val rnd = java.util.Random(1)
        repeat(300) {
            val n = rnd.nextInt(1400) + 1
            val buf = ByteArray(n).also { rnd.nextBytes(it) }
            if (it % 3 == 0 && n > 8) { buf[0] = 'A'.code.toByte(); buf[1] = 'R'.code.toByte(); buf[2] = 1; buf[3] = (rnd.nextInt(15)).toByte()
                val id = host.s.roomId; buf[4] = (id ushr 24).toByte(); buf[5] = (id ushr 16).toByte(); buf[6] = (id ushr 8).toByte(); buf[7] = id.toByte() }
            ds.send(DatagramPacket(buf, n, InetAddress.getByName("127.0.0.1"), host.s.port))
        }
    }
    Thread.sleep(300)
    check(!host.s.closed && host.s.playerCount() == 3, "300 random / truncated packets ignored, room intact")

    println("== quick chat (v3)")
    a.s.sendChat(1)
    val ch = host.await<MpEvent.Chat>(3000)
    val cb = b.await<MpEvent.Chat>(3000)
    check(ch?.fromId == a.s.localId && ch.msg == 1 && cb?.name == "Sara" && cb.msg == 1, "chat from A reached host + B (${cb?.name})")
    a.s.sendChat(2)
    check(host.await<MpEvent.Chat>(800) == null, "chat flood limited (1 message / 1.2 s)")
    host.s.sendChat(7)
    check(host.await<MpEvent.Chat>(1500) { it.fromId == 0 } != null && a.await<MpEvent.Chat>(3000) { it.fromId == 0 && it.msg == 7 && it.name == "Amin" } != null, "host chat reached A")

    println("== ready + start")
    check(!host.s.canStart() && !host.s.startMatch(), "cannot start before everyone is ready")
    a.s.setReady(true); b.s.setReady(true)
    val allReady = host.await<MpEvent.Lobby>(3000) { st -> st.state.players.size == 3 && st.state.players.all { it.ready || it.isHost } }
    check(allReady != null && host.s.canStart(), "all ready → host can start")
    a.s.setCar(9, 0xFF123456.toInt())
    Thread.sleep(300)
    check(host.s.startMatch(), "match started")
    val mh = host.await<MpEvent.Started>()?.match
    val ma = a.await<MpEvent.Started>()?.match
    val mb = b.await<MpEvent.Started>()?.match
    check(mh != null && ma != null && mb != null, "START reached host + both clients")
    mh!!; ma!!; mb!!
    check(ma.cfg.seed == mh.cfg.seed && mb.cfg.matchId == mh.cfg.matchId, "same seed and match id")
    check(ma.course.count == 3 && (0 until 3).all { ma.course.x[it] == mh.course.x[it] && ma.course.z[it] == mb.course.z[it] }, "identical checkpoint course on all devices: " +
        (0 until ma.course.count).joinToString { "(${ma.course.x[it]},${ma.course.z[it]})" })
    check(setOf(mh.slot, ma.slot, mb.slot).size == 3, "unique grid slots ${mh.slot},${ma.slot},${mb.slot}")
    check(mh.remotes[1].car == 9, "car change in the lobby reached the match config")
    check(ma.waiting() && kotlin.math.abs(ma.elapsedMs() - mh.elapsedMs()) < 150, "countdown in sync (Δ ${kotlin.math.abs(ma.elapsedMs() - mh.elapsedMs())} ms)")
    while (mh.waiting()) Thread.sleep(20)
    Thread.sleep(150)

    println("== driving")
    // A drives through all checkpoints at 120 m/s in straight lines (fast but plausible for the validator)
    val tick = 0.05f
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
    while (ma.lprogress < ma.course.count && guard++ < 2000) {
        val (nx, nz) = step(ma, ax, az, ma.course.x[ma.lprogress], ma.course.z[ma.lprogress], 120f); ax = nx; az = nz
        if (mb.lprogress < 1) { val (qx, qz) = step(mb, bx, bz, mb.course.x[0], mb.course.z[0], 60f); bx = qx; bz = qz }
        mh.updateLocal(mh.lx, mh.lz, mh.lyaw, 0f, 0f, 0, 0, 0f, tick)
        Thread.sleep(50)
        mb.updateRemotes(tick)
    }
    check(ma.lfinishMs > 0, "A passed all checkpoints locally (${ma.lfinishMs} ms)")
    Thread.sleep(400)
    mb.updateRemotes(tick)
    val ra = mb.remotes[a.s.localId]
    val err = sqrt((ra.x - ax) * (ra.x - ax) + (ra.z - az) * (ra.z - az))
    check(err < 3f, "B sees A at the right place after interpolation (error %.2f m)".format(err))
    check(ra.finished && ra.progress == 3, "host accepted A's checkpoints + finish (seen by B: progress ${ra.progress}, finished ${ra.finished})")
    check(mb.remotes[0].present && !mb.remotes[mb.localId].present, "B renders host + A, not itself")

    // B tries to teleport 2 km (cheat / glitch) and to claim a checkpoint it is not at
    ma.updateRemotes(tick)
    val before = ma.remotes[b.s.localId].let { it.x to it.z }
    repeat(6) { mb.updateLocal(bx + 2000f, bz, 0f, 10f, 0f, 0, 0, 0f, tick); mb.lprogress = 3; Thread.sleep(60) }
    Thread.sleep(300); ma.updateRemotes(tick)
    val rb = ma.remotes[b.s.localId]
    check(rb.x < 1000f && sqrt((rb.x - before.first) * (rb.x - before.first) + (rb.z - before.second) * (rb.z - before.second)) < 30f, "teleport rejected by the host")
    check(rb.progress <= 1 && !rb.finished, "fake checkpoint claim rejected (progress ${rb.progress})")
    mb.lprogress = 1; mb.updateLocal(bx, bz, 0f, 0f, 0f, 0, 0, 0f, tick)

    println("== results")
    host.s.endMatchNow()
    val rh = host.await<MpEvent.Results>()?.results
    val rA = a.await<MpEvent.Results>()?.results
    val rB = b.await<MpEvent.Results>()?.results
    check(rh != null && rA != null && rB != null, "results reached everyone")
    check(rA?.entries?.first()?.id == a.s.localId && rA.entries.first().finished, "A ranked 1st (finished)")
    check(rB?.entries?.map { it.rank } == listOf(1, 2, 3), "ranks 1..3")
    check(a.await<MpEvent.Lobby>(2000) { !it.state.inGame } != null, "back in the lobby after the results")

    println("== kick")
    host.s.kick(b.s.localId)
    check(b.await<MpEvent.Closed>()?.reason == MpProto.CLOSE_KICKED, "B was kicked")
    val again = Probe("B2", MpSession.join(VC, "Sara", 7, 0, CARS, room, "secret"))
    check(again.await<MpEvent.JoinFailed>()?.reason == MpProto.J_KICKED, "kicked player cannot rejoin this room")
    a.await<MpEvent.Lobby>(2000) { it.state.players.size == 2 }
    check(host.s.playerCount() == 2, "room has 2 players after the kick")

    println("== host leaves")
    host.s.close()
    check(a.await<MpEvent.Closed>()?.reason == MpProto.CLOSE_HOST_LEFT, "A told that the host left (no host migration)")

    println("== host crash (no goodbye)")
    val h2 = Probe("h2", MpSession.host(VC, "Host2", 0, 0, CARS, RoomSettings("Crash room"), ""))
    val room2 = RoomInfo(h2.s.roomId, "Crash room", "Host2", 1, 4, 0, false, false, InetAddress.getByName("127.0.0.1"), h2.s.port, VC, 0)
    val e = Probe("E", MpSession.join(VC, "Eve", 0, 0, CARS, room2, ""))
    check(e.await<MpEvent.Lobby>() != null, "E joined the second room")
    h2.s.simulateCrash()
    check(e.await<MpEvent.Reconnecting>(4500) != null, "E notices the silence (reconnecting)")
    check(e.await<MpEvent.Closed>(13000)?.reason == MpProto.CLOSE_LOST, "E gives up after the timeout → back to menu")

    println("\n$checks checks, $failures failed")
    kotlin.system.exitProcess(if (failures == 0) 0 else 1)
}
