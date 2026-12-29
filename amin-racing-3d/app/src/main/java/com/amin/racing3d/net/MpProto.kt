package com.amin.racing3d.net

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer

/**
 * Local multiplayer wire format (UDP, same Wi-Fi / hotspot, no internet).
 *
 * Every packet: 'A' 'R' version type roomId(int32) payload… (big endian), at most [MAX_PACKET]
 * bytes so it never fragments. Packets with a wrong magic / version / room / size are dropped.
 */
object MpProto {
    const val VERSION = 1
    /** host game socket (tries the next few ports when busy) */
    const val GAME_PORT = 47820
    /** room beacons are broadcast to this port */
    const val DISCOVERY_PORT = 47821
    const val MAX_PACKET = 1200
    const val HEADER = 8
    const val MAX_PLAYERS = 4

    // packet types
    const val T_BEACON = 1
    const val T_JOIN = 2
    const val T_JOIN_ACK = 3
    const val T_LOBBY = 4
    const val T_READY = 5
    const val T_START = 6
    const val T_STATE = 7
    const val T_SNAP = 8
    const val T_LEAVE = 9
    const val T_KICK = 10
    const val T_CLOSED = 11
    const val T_RESULTS = 12
    const val T_PING = 13
    const val T_PONG = 14
    /** v3 quick chat: guest → host [id][key][msg], host → all [fromId][msg] */
    const val T_CHAT = 15
    /** number of predefined quick-chat messages (see MpChat) */
    const val CHAT_COUNT = 8

    // join answers
    const val J_OK = 0
    const val J_BAD_PASS = 1
    const val J_FULL = 2
    const val J_STARTED = 3
    const val J_VERSION = 4
    const val J_KICKED = 5
    /** online: the room has a password and none was typed (the UI asks, then joins again) */
    const val J_NEED_PASS = 6
    /** client side: the host did not answer */
    const val J_TIMEOUT = 100
    const val J_NETWORK = 101

    // modes the host can pick (all run in the open city Golrokh)
    const val M_FREE = 0
    const val M_CRUISE = 1
    const val M_RACE = 2
    const val M_TRIAL = 3
    const val M_DRIFT = 4
    const val M_TAXI = 5
    const val NUM_MODES = 6

    // player state flags
    const val F_NITRO = 1
    const val F_BRAKE = 2
    const val F_FOOT = 4
    const val F_FINISHED = 8
    const val F_REVERSE = 16
    const val F_DISCONNECTED = 32
    /** v3.2: the horn is pressed (other players hear it, louder the closer they are) */
    const val F_HORN = 64

    // why a session ended
    const val CLOSE_HOST_LEFT = 1
    const val CLOSE_LOST = 2
    const val CLOSE_KICKED = 3
    const val CLOSE_LOCAL = 4
    const val CLOSE_SOCKET = 5

    /** world bounds a reported position must be inside (city is 0..840 m, ring roads a bit outside) */
    const val WORLD_MIN = -80f
    const val WORLD_MAX = 920f
    const val MAX_SPEED = 160f
}

class MpBadPacket(msg: String) : Exception(msg)

class PacketWriter {
    private val buf: ByteBuffer = ByteBuffer.allocate(MpProto.MAX_PACKET)
    fun header(type: Int, roomId: Int): PacketWriter {
        buf.clear()
        buf.put('A'.code.toByte()); buf.put('R'.code.toByte()); buf.put(MpProto.VERSION.toByte()); buf.put(type.toByte())
        buf.putInt(roomId)
        return this
    }
    fun b(v: Int) = apply { buf.put(v.toByte()) }
    fun bool(v: Boolean) = apply { buf.put(if (v) 1 else 0) }
    fun s(v: Int) = apply { buf.putShort(v.coerceIn(-32768, 32767).toShort()) }
    fun i(v: Int) = apply { buf.putInt(v) }
    fun l(v: Long) = apply { buf.putLong(v) }
    fun f(v: Float) = apply { buf.putFloat(if (v.isFinite()) v else 0f) }
    /** short UTF-8 string: at most [maxChars] characters, length-prefixed (1 byte) */
    fun str(v: String, maxChars: Int = 24) = apply {
        val bytes = v.take(maxChars).toByteArray(Charsets.UTF_8)
        val n = minOf(bytes.size, 120)
        buf.put(n.toByte()); buf.put(bytes, 0, n)
    }
    fun bytes(v: ByteArray) = apply { buf.put(minOf(v.size, 64).toByte()); buf.put(v, 0, minOf(v.size, 64)) }
    val size: Int get() = buf.position()
    val array: ByteArray get() = buf.array()
}

class PacketReader(data: ByteArray, len: Int) {
    private val buf: ByteBuffer = ByteBuffer.wrap(data, 0, len)
    val type: Int
    val roomId: Int

    init {
        if (len < MpProto.HEADER || len > MpProto.MAX_PACKET) throw MpBadPacket("size")
        if (buf.get() != 'A'.code.toByte() || buf.get() != 'R'.code.toByte()) throw MpBadPacket("magic")
        if (buf.get().toInt() != MpProto.VERSION) throw MpBadPacket("version")
        type = buf.get().toInt() and 0xFF
        roomId = buf.getInt()
    }

    private inline fun <T> guard(f: () -> T): T = try { f() } catch (e: BufferUnderflowException) { throw MpBadPacket("short") }
    fun b(): Int = guard { buf.get().toInt() and 0xFF }
    fun bool(): Boolean = b() != 0
    fun s(): Int = guard { buf.getShort().toInt() }
    fun i(): Int = guard { buf.getInt() }
    fun l(): Long = guard { buf.getLong() }
    fun f(): Float = guard { buf.getFloat() }.also { if (!it.isFinite()) throw MpBadPacket("nan") }
    fun str(maxChars: Int = 24): String {
        val n = b()
        if (n > 120 || n > buf.remaining()) throw MpBadPacket("str")
        val a = ByteArray(n)
        buf.get(a)
        // strip control characters, keep it short
        return String(a, Charsets.UTF_8).filter { it >= ' ' && it != '\u007F' }.take(maxChars)
    }
    fun bytes(max: Int = 64): ByteArray {
        val n = b()
        if (n > max || n > buf.remaining()) throw MpBadPacket("bytes")
        return ByteArray(n).also { buf.get(it) }
    }
}

/** room as seen in the browser */
class RoomInfo(
    val roomId: Int, val name: String, val host: String, val players: Int, val max: Int, val mode: Int,
    val inGame: Boolean, val hasPassword: Boolean, val address: java.net.InetAddress, val port: Int,
    val versionCode: Int, val lastSeen: Long
)

/** host-chosen settings, shown in the lobby */
data class RoomSettings(
    val name: String,
    val maxPlayers: Int = 4,
    val mode: Int = MpProto.M_FREE,
    /** seconds, 0 = no limit (free roam / cruise) */
    val timeLimit: Int = 0,
    val checkpoints: Int = 6,
    val startPoint: Int = 0,
    val collisions: Boolean = true,
    /** 0 none, 1 light, 2 normal */
    val traffic: Int = 1,
    val tod: Int = 0
)

class PlayerInfo(
    val id: Int, val name: String, val car: Int, val paint: Int, val ready: Boolean, val pingMs: Int,
    val isHost: Boolean, val connected: Boolean
)

class LobbyState(val settings: RoomSettings, val players: List<PlayerInfo>, val localId: Int, val isHost: Boolean, val inGame: Boolean)

class MatchConfig(
    val matchId: Int, val settings: RoomSettings, val seed: Int,
    /** host clock (ms since the host session started) when the countdown reaches GO */
    val startAtHostMs: Int,
    /** player id → start slot */
    val slots: IntArray,
    val names: Array<String>, val cars: IntArray, val paints: IntArray
)

class MpResultEntry(val id: Int, val name: String, val car: Int, val rank: Int, val score: Long, val finishMs: Int, val finished: Boolean, val connected: Boolean)
class MpResults(val matchId: Int, val mode: Int, val entries: List<MpResultEntry>)

sealed class MpEvent {
    class Lobby(val state: LobbyState) : MpEvent()
    class JoinFailed(val reason: Int) : MpEvent()
    class Started(val match: MpMatch) : MpEvent()
    class Results(val results: MpResults) : MpEvent()
    class Closed(val reason: Int) : MpEvent()
    class PlayerJoined(val name: String) : MpEvent()
    class PlayerLeft(val name: String) : MpEvent()
    object Reconnecting : MpEvent()
    object Reconnected : MpEvent()
    class Chat(val fromId: Int, val name: String, val msg: Int) : MpEvent()
}
