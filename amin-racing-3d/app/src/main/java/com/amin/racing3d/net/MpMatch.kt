package com.amin.racing3d.net

import android.os.SystemClock
import com.amin.racing3d.game.City
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Start grid and checkpoint course of a match in the open city. Built from the match seed, so
 * host and clients get exactly the same course without sending it.
 */
class MpCourse(seed: Int, s: RoomSettings) {
    companion object {
        const val NUM_STARTS = 4
        const val CP_RADIUS = 15f
    }
    val startX = FloatArray(MpProto.MAX_PLAYERS)
    val startZ = FloatArray(MpProto.MAX_PLAYERS)
    val startYaw: Float
    val count: Int
    val x: FloatArray
    val z: FloatArray

    init {
        // start line: a road line, heading (fx, fz); slots two abreast, 9 m apart
        val line: Int; val bx: Float; val bz: Float; val fx: Float; val fz: Float
        when (s.startPoint.coerceIn(0, NUM_STARTS - 1)) {
            1 -> { line = 0; bx = City.lineCoord(0); bz = City.lineCoord(8) - 24f; fx = 0f; fz = -1f }            // west ring, north
            2 -> { line = City.N; bx = City.lineCoord(City.N); bz = City.lineCoord(2) + 24f; fx = 0f; fz = 1f }   // east ring, south
            3 -> { line = City.AVENUE; bx = City.lineCoord(2) + 24f; bz = City.lineCoord(City.AVENUE); fx = 1f; fz = 0f } // avenue, east
            else -> { line = City.AVENUE; bx = City.lineCoord(City.AVENUE); bz = City.lineCoord(7) - 24f; fx = 0f; fz = -1f } // Central Boulevard
        }
        val rx = -fz; val rz = fx   // right-hand side
        for (k in 0 until MpProto.MAX_PLAYERS) {
            val lane = City.laneOffset(line, k % 2)
            val back = (k / 2) * 9f + (k % 2) * 2.5f
            startX[k] = bx + rx * lane - fx * back
            startZ[k] = bz + rz * lane - fz * back
        }
        startYaw = atan2(-fx, -fz)

        val racing = s.mode == MpProto.M_RACE || s.mode == MpProto.M_TRIAL
        count = if (racing) s.checkpoints.coerceIn(2, 20) else 0
        x = FloatArray(count); z = FloatArray(count)
        if (count > 0) {
            val r = java.util.Random(seed.toLong() * 31 + s.startPoint)
            val n1 = City.N + 1
            var prev = City.nearestNode(bx + fx * 40f, bz + fz * 40f)
            val recent = ArrayList<Int>()
            recent.add(prev)
            val route = IntArray(48)
            for (k in 0 until count) {
                var pick = -1
                for (attempt in 0 until 80) {
                    val i = r.nextInt(n1); val j = r.nextInt(n1)
                    val node = i + j * n1
                    val d = abs(i - prev % n1) + abs(j - prev / n1)
                    val okDist = if (attempt < 60) d in 2..4 else d >= 1
                    if (!okDist || recent.contains(node)) continue
                    val nx = City.nodeX(node); val nz = City.nodeZ(node)
                    if (!City.onRoad(nx, nz)) continue
                    if (City.route(City.nodeX(prev), City.nodeZ(prev), nx, nz, route) <= 0 && d > 1) continue
                    pick = node; break
                }
                if (pick < 0) pick = (prev + 1) % (n1 * n1)
                x[k] = City.nodeX(pick); z[k] = City.nodeZ(pick)
                recent.add(pick); if (recent.size > 3) recent.removeAt(0)
                prev = pick
            }
        }
    }
}

/**
 * The running match, shared between the network threads (snapshots in), the GL thread
 * (local car out, interpolated remote cars in) and the HUD (standings, timer).
 */
class MpMatch(val session: MpSession, val cfg: MatchConfig, val localId: Int, private val goAtElapsed: Long) {
    val mode = cfg.settings.mode
    val course = MpCourse(cfg.seed, cfg.settings)
    @Volatile var ended = false
    @Volatile var stateSeq = 0

    /** this player's start slot (0..3) */
    val slot = cfg.slots.getOrElse(localId) { 0 }.coerceIn(0, MpProto.MAX_PLAYERS - 1)

    // ---- local car (GL thread writes, network thread reads)
    @Volatile var lx = course.startX[slot]
    @Volatile var lz = course.startZ[slot]
    @Volatile var lyaw = course.startYaw
    @Volatile var lspeed = 0f
    @Volatile var lsteer = 0f
    @Volatile var lflags = 0
    @Volatile var lscore = 0L
    @Volatile var lprogress = 0
    @Volatile var lfinishMs = 0
    /** increments when the local car passes a checkpoint (HUD / audio) */
    @Volatile var cpSeq = 0
    private var convoy = 0.0

    val collisions: Boolean get() = cfg.settings.collisions && mode != MpProto.M_TRIAL
    val trafficMul: Float get() = when (cfg.settings.traffic) { 0 -> 0f; 1 -> 0.5f; else -> 1f }
    val timeLimitMs: Int get() = cfg.settings.timeLimit * 1000

    fun elapsedMs(): Long = SystemClock.elapsedRealtime() - goAtElapsed
    fun waiting(): Boolean = elapsedMs() < 0
    /** remaining ms, or -1 without a time limit */
    fun timeLeftMs(): Long = if (timeLimitMs > 0) (timeLimitMs - elapsedMs()).coerceAtLeast(0) else -1

    /** max. score growth per second the host accepts (anti-cheat plausibility) */
    fun scoreRateCap(): Float = when (mode) {
        MpProto.M_DRIFT -> 40000f
        MpProto.M_TAXI -> 4000f
        MpProto.M_FREE, MpProto.M_CRUISE -> MpProto.MAX_SPEED
        else -> 0f
    }

    // ================================================================== remote players
    class NetState(val id: Int, val x: Float, val z: Float, val yaw: Float, val speed: Float, val steer: Float, val flags: Int,
                   val score: Long, val progress: Int, val finishMs: Int, val ping: Int)

    class Remote(val id: Int) {
        var present = false
        var name = ""
        var car = 0
        var paint = 0
        @Volatile var connected = true
        @Volatile var finished = false
        @Volatile var score = 0L
        @Volatile var progress = 0
        @Volatile var finishMs = 0
        @Volatile var ping = 0
        @Volatile var flags = 0
        // snapshot buffer (local receive time)
        val bt = LongArray(10); val bx = FloatArray(10); val bz = FloatArray(10); val byaw = FloatArray(10)
        val bsp = FloatArray(10); val bst = FloatArray(10)
        var bn = 0
        var lastServerT = Int.MIN_VALUE
        var lastHeard = 0L
        // interpolated, GL thread
        var x = 0f; var z = 0f; var yaw = 0f; var speed = 0f; var steer = 0f; var wheel = 0f
        var visible = false
        // name tag, written by the renderer (0..1 screen space, y down)
        @Volatile var tagX = 0f
        @Volatile var tagY = 0f
        @Volatile var tagOn = false
        @Volatile var tagDist = 0f
    }

    val remotes = Array(MpProto.MAX_PLAYERS) { Remote(it) }
    private val lock = Object()
    /** this player's values as accepted by the host */
    @Volatile var myPing = 0
    @Volatile var myAcceptedProgress = 0

    init {
        for (i in 0 until MpProto.MAX_PLAYERS) {
            val r = remotes[i]
            r.present = i != localId && cfg.names[i].isNotEmpty()
            r.name = cfg.names[i]; r.car = cfg.cars[i]; r.paint = cfg.paints[i]
            val s = cfg.slots[i].coerceIn(0, MpProto.MAX_PLAYERS - 1)
            r.x = course.startX[s]; r.z = course.startZ[s]; r.yaw = course.startYaw
            r.visible = r.present
            r.lastHeard = SystemClock.elapsedRealtime()
        }
    }

    fun applySnapshot(list: List<NetState>, serverT: Int) {
        val now = SystemClock.elapsedRealtime()
        synchronized(lock) {
            for (s in list) {
                if (s.id !in 0 until MpProto.MAX_PLAYERS) continue
                if (s.id == localId) { myPing = s.ping; myAcceptedProgress = s.progress; continue }
                val r = remotes[s.id]
                if (!r.present) continue
                r.connected = (s.flags and MpProto.F_DISCONNECTED) == 0
                r.finished = (s.flags and MpProto.F_FINISHED) != 0
                r.score = s.score; r.progress = s.progress; r.finishMs = s.finishMs; r.ping = s.ping; r.flags = s.flags
                if (serverT <= r.lastServerT && r.lastServerT - serverT < 1_000_000) continue
                r.lastServerT = serverT
                // the host repeats the last known state of a silent player: don't feed duplicates
                if (r.bn > 0) {
                    val li = (r.bn - 1) % r.bt.size
                    if (r.bx[li] == s.x && r.bz[li] == s.z && r.byaw[li] == s.yaw) { r.bt[li] = now; continue }
                }
                val i = r.bn % r.bt.size
                r.bt[i] = now; r.bx[i] = s.x; r.bz[i] = s.z; r.byaw[i] = s.yaw; r.bsp[i] = s.speed; r.bst[i] = s.steer
                r.bn++
                r.lastHeard = now
            }
        }
    }

    /** GL thread: interpolates every remote car ~100 ms in the past (smooth with 20 Hz updates and packet loss) */
    fun updateRemotes(dt: Float) {
        val renderT = SystemClock.elapsedRealtime() - 110
        synchronized(lock) {
            for (r in remotes) {
                if (!r.present || r.bn == 0) continue
                val n = minOf(r.bn, r.bt.size)
                val newest = (r.bn - 1) % r.bt.size
                var a = -1; var b = -1
                for (k in 0 until n - 1) {
                    val i0 = (r.bn - 2 - k).mod(r.bt.size); val i1 = (r.bn - 1 - k).mod(r.bt.size)
                    if (r.bt[i0] <= renderT && renderT <= r.bt[i1]) { a = i0; b = i1; break }
                }
                if (a >= 0) {
                    val span = (r.bt[b] - r.bt[a]).coerceAtLeast(1)
                    val t = ((renderT - r.bt[a]).toFloat() / span).coerceIn(0f, 1f)
                    r.x = r.bx[a] + (r.bx[b] - r.bx[a]) * t
                    r.z = r.bz[a] + (r.bz[b] - r.bz[a]) * t
                    r.yaw = lerpAngle(r.byaw[a], r.byaw[b], t)
                    r.speed = r.bsp[a] + (r.bsp[b] - r.bsp[a]) * t
                    r.steer = r.bst[a] + (r.bst[b] - r.bst[a]) * t
                } else if (renderT > r.bt[newest]) {
                    // newer than the newest packet: extrapolate at most 300 ms, then hold
                    val ex = ((renderT - r.bt[newest]).coerceAtMost(300)) / 1000f
                    val yw = r.byaw[newest]
                    r.x = r.bx[newest] - sin(yw) * r.bsp[newest] * ex
                    r.z = r.bz[newest] - cos(yw) * r.bsp[newest] * ex
                    r.yaw = yw; r.speed = r.bsp[newest]; r.steer = r.bst[newest]
                } else {
                    val oldest = if (r.bn >= r.bt.size) r.bn % r.bt.size else 0
                    r.x = r.bx[oldest]; r.z = r.bz[oldest]; r.yaw = r.byaw[oldest]; r.speed = r.bsp[oldest]
                }
                r.wheel += r.speed * dt / 0.34f
                r.visible = true
            }
        }
    }

    private fun lerpAngle(a: Float, b: Float, t: Float): Float {
        var d = (b - a) % (2f * PI.toFloat())
        if (d > PI) d -= 2f * PI.toFloat()
        if (d < -PI) d += 2f * PI.toFloat()
        return a + d * t
    }

    // ================================================================== local car (GL thread)
    /**
     * Called every frame with the local car. [modeScore] = drift points / taxi earnings / odometer,
     * depending on the mode.
     */
    fun updateLocal(x: Float, z: Float, yaw: Float, speed: Float, steer: Float, flags: Int, modeScore: Long, odoDelta: Float, dt: Float) {
        lx = x; lz = z; lyaw = yaw; lspeed = speed; lsteer = steer
        val waiting = waiting()
        val over = timeLimitMs > 0 && elapsedMs() >= timeLimitMs
        if (!waiting && !over && !ended) {
            when (mode) {
                MpProto.M_DRIFT, MpProto.M_TAXI -> lscore = maxOf(lscore, modeScore)
                else -> {}
            }
            if (mode == MpProto.M_FREE) { freeMetres += odoDelta; lscore = freeMetres.toLong() }
            if (mode == MpProto.M_CRUISE) {
                // convoy metres: driving with at least one other player within 40 m
                var near = false
                for (r in remotes) if (r.present && r.connected) { val dx = r.x - x; val dz = r.z - z; if (dx * dx + dz * dz < 1600f) { near = true; break } }
                if (near && abs(speed) > 4f) convoy += odoDelta
                lscore = convoy.toLong()
            }
            if (course.count > 0 && lprogress < course.count) {
                val cx = course.x[lprogress]; val cz = course.z[lprogress]
                val dx = x - cx; val dz = z - cz
                if (dx * dx + dz * dz < CP_R2) {
                    lprogress++
                    cpSeq++
                    if (lprogress == course.count) lfinishMs = elapsedMs().toInt().coerceAtLeast(1)
                }
            }
        }
        var f = flags
        if (lfinishMs > 0) f = f or MpProto.F_FINISHED
        lflags = f
    }
    private var freeMetres = 0f
    private val CP_R2 = MpCourse.CP_RADIUS * MpCourse.CP_RADIUS

    /** distance (m) from the local car to the next checkpoint, -1 when none */
    fun nextCpDist(): Float {
        if (course.count == 0 || lprogress >= course.count) return -1f
        val dx = lx - course.x[lprogress]; val dz = lz - course.z[lprogress]
        return sqrt(dx * dx + dz * dz)
    }

    // ================================================================== standings (HUD)
    class Standing(val id: Int, val name: String, val score: Long, val progress: Int, val finishMs: Int, val ping: Int,
                   val connected: Boolean, val local: Boolean, val finished: Boolean)

    /** current order (race: finish time / progress, otherwise score) – UI thread */
    fun standings(): List<Standing> {
        val list = ArrayList<Standing>(MpProto.MAX_PLAYERS)
        list.add(Standing(localId, cfg.names.getOrElse(localId) { "" }, lscore, lprogress, lfinishMs, myPing, true, true, lfinishMs > 0))
        for (r in remotes) if (r.present) list.add(Standing(r.id, r.name, r.score, r.progress, r.finishMs, r.ping, r.connected, false, r.finished))
        return if (course.count > 0) list.sortedWith(compareBy<Standing>({ if (it.finishMs > 0) 0 else 1 }, { if (it.finishMs > 0) it.finishMs else 0 }, { -it.progress }))
        else list.sortedByDescending { it.score }
    }

    // ================================================================== host rules
    private var firstFinishAt = -1

    /** host: is the match over? [elapsedMs] on the host clock since GO */
    fun shouldEnd(elapsedMs: Int, states: List<NetState>): Boolean {
        if (elapsedMs < 0) return false
        val connected = states.filter { (it.flags and MpProto.F_DISCONNECTED) == 0 }
        if (elapsedMs > 3000 && connected.size < 2) return true
        if (timeLimitMs > 0 && elapsedMs >= timeLimitMs) return true
        if (course.count > 0) {
            if (connected.isNotEmpty() && connected.all { it.finishMs > 0 }) return true
            if (firstFinishAt < 0 && states.any { it.finishMs > 0 }) firstFinishAt = elapsedMs
            // after the winner: 45 s for everyone else
            if (firstFinishAt >= 0 && elapsedMs - firstFinishAt > 45_000) return true
        }
        return false
    }

    /** host: final ranking */
    fun rank(states: List<NetState>): MpResults {
        val sorted = if (course.count > 0) {
            states.sortedWith(compareBy<NetState>({ if (it.finishMs > 0) 0 else 1 }, { if (it.finishMs > 0) it.finishMs else 0 }, { -it.progress },
                { s -> if (s.progress < course.count) { val dx = s.x - course.x[s.progress]; val dz = s.z - course.z[s.progress]; dx * dx + dz * dz } else 0f }))
        } else states.sortedByDescending { it.score }
        val entries = sorted.mapIndexed { i, s ->
            MpResultEntry(s.id, cfg.names.getOrElse(s.id) { "?" }, cfg.cars.getOrElse(s.id) { 0 }, i + 1,
                s.score, s.finishMs, if (course.count > 0) s.finishMs > 0 else true, (s.flags and MpProto.F_DISCONNECTED) == 0)
        }
        return MpResults(cfg.matchId, mode, entries)
    }
}
