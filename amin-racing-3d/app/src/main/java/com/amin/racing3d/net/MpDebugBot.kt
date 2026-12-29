package com.amin.racing3d.net

import java.net.InetAddress
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Debug builds only (automated emulator run): a scripted second player that joins the room on
 * this same phone through the real UDP stack (127.0.0.1), gets ready, and drives during matches –
 * straight along the start road in free roam / cruise, straight at the checkpoints in races.
 * It exercises the same join / lobby / start / state / results path as a real second phone.
 */
class MpDebugBot(versionCode: Int, host: MpSession, numCars: Int) {
    private val s: MpSession = MpSession.join(versionCode, "Bot Ali", 5, 0xFFFFB020.toInt(), numCars,
        RoomInfo(host.roomId, "", "", 1, MpProto.MAX_PLAYERS, 0, false, false, InetAddress.getLoopbackAddress(), host.port, versionCode, 0L), "")
    @Volatile private var running = true
    private var driver: Thread? = null

    init {
        s.listener = { e ->
            when (e) {
                is MpEvent.Lobby -> if (!e.state.inGame && e.state.players.firstOrNull { it.id == s.localId }?.ready == false) s.setReady(true)
                is MpEvent.Started -> drive(e.match)
                is MpEvent.Closed, is MpEvent.JoinFailed -> running = false
                else -> {}
            }
        }
    }

    private fun drive(m: MpMatch) {
        driver?.interrupt()
        driver = Thread({
            var x = m.course.startX[m.slot]; var z = m.course.startZ[m.slot]; var yaw = m.course.startYaw
            var drift = 0L
            val dt = 0.05f
            var t = 0f
            while (running && !m.ended && !Thread.currentThread().isInterrupted) {
                var v = 0f
                if (!m.waiting()) {
                    t += dt
                    if (m.course.count > 0 && m.lprogress < m.course.count) {
                        val dx = m.course.x[m.lprogress] - x; val dz = m.course.z[m.lprogress] - z
                        val d = sqrt(dx * dx + dz * dz)
                        v = 22f
                        yaw = atan2(-dx, -dz)
                        val k = if (d < v * dt) 1f else v * dt / d
                        x += dx * k; z += dz * k
                    } else if (m.course.count == 0 && t < 9f) {
                        v = 9f
                        x -= sin(yaw) * v * dt; z -= cos(yaw) * v * dt
                    }
                    // v3.1: say hi (twice), so the chat bubble above this car shows up in the screenshots
                    if (m.course.count == 0 && ((t >= 5.5f && t - dt < 5.5f) || (t >= 16.5f && t - dt < 16.5f))) s.sendChat(0)
                    if (m.mode == MpProto.M_DRIFT) drift += 1500
                }
                val honk = if (m.course.count == 0 && t in 15.5f..20f) MpProto.F_HORN else 0
                m.updateLocal(x, z, yaw, v, 0f, (if (v == 0f) MpProto.F_BRAKE else 0) or honk, if (m.mode == MpProto.M_TAXI) (t * 3).toLong() else drift, v * dt, dt)
                try { Thread.sleep(50) } catch (_: InterruptedException) { break }
            }
        }, "mp-bot").also { it.isDaemon = true; it.start() }
    }

    fun stop() { running = false; driver?.interrupt(); s.close() }
}
