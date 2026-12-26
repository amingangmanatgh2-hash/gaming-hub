package com.amin.racing3d.net

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * One local multiplayer session: either the host of a room or a client connected to one.
 *
 * Transport ([MpTransport]): a UDP socket on the same Wi-Fi / hotspot, or (v3) a WebSocket to an
 * online room on the game server that relays the very same packets. Control messages that must
 * arrive (join, lobby, start, results, close) are repeated until acknowledged or superseded, the
 * 20 Hz car states are fire-and-forget (a lost packet is simply replaced by the next one).
 *
 * The host is authoritative: it owns the room settings, the player list, the match clock, the
 * checkpoint / finish validation and the final ranking. Clients only report their own car.
 * Networking runs on two background threads; UI events are posted to the main thread.
 *
 * There is no host migration: when the host leaves, every client gets [MpEvent.Closed].
 */
class MpSession private constructor(
    val isHost: Boolean,
    private val versionCode: Int,
    localName: String,
    localCar: Int,
    localPaint: Int,
    private val numCars: Int,
) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile var listener: ((MpEvent) -> Unit)? = null
    private val rnd = SecureRandom()
    private val lock = Object()
    private val t0 = SystemClock.elapsedRealtime()
    private fun nowMs(): Int = (SystemClock.elapsedRealtime() - t0).toInt()

    private lateinit var tr: MpTransport
    /** true when this session plays over the internet (relay) */
    val online: Boolean get() = tr.online
    /** online room code (6 letters), empty on a local network */
    @Volatile var roomCode: String = ""; private set
    /** online: the room is listed for everyone (false = only people with the code) */
    @Volatile var publicRoom = true; private set
    @Volatile private var running = false
    private var rxThread: Thread? = null
    private var txThread: Thread? = null
    private val writer = PacketWriter()

    /** this device */
    val token: Long = rnd.nextLong()
    private val key: Int get() = (token xor (token ushr 32)).toInt()
    @Volatile var localId = -1; private set
    @Volatile var localName: String = cleanName(localName); private set
    @Volatile var localCar = localCar.coerceIn(0, numCars - 1); private set
    @Volatile var localPaint = localPaint; private set
    @Volatile var localReady = false; private set

    @Volatile var roomId = 0; private set
    @Volatile var port = 0; private set
    @Volatile var settings = RoomSettings("")
        private set
    private var passHash = ByteArray(0)
    @Volatile var closed = false; private set

    // -------------------------------------------------------------- host side
    private class Peer(
        val id: Int, var addr: InetAddress?, var port: Int, var name: String, var car: Int, var paint: Int,
        val token: Long, val key: Int
    ) {
        var ready = false
        var lastChat = -100_000
        var lastHeard = 0
        var pingMs = 0
        var connected = true
        // in-game
        var ackMatch = 0
        var seq = -1
        var x = 0f; var z = 0f; var yaw = 0f; var speed = 0f; var steer = 0f; var flags = 0
        var score = 0L; var progress = 0; var finishMs = 0; var stateAt = 0
        var lastScoreAt = 0
    }
    private val peers = ArrayList<Peer>()
    private val kicked = HashSet<Long>()
    private val kickedAddrs = HashSet<InetAddress>()
    @Volatile private var lobbyDirty = true
    private var lastLobbySent = 0
    private var lastBeacon = 0
    private var lastPing = 0

    // match (both sides)
    @Volatile var match: MpMatch? = null; private set
    private var matchCounter = 0
    private var lastSnap = 0
    private var resultsSentUntil = 0
    @Volatile private var lastResults: MpResults? = null

    // -------------------------------------------------------------- client side
    private var hostAddr: InetAddress? = null
    private var hostPort = 0
    @Volatile var hostLastHeard = 0; private set
    @Volatile var rttMs = 0; private set
    @Volatile var lobby: LobbyState? = null; private set
    private var joinNonceSentAt = 0
    private var joinStartedAt = 0
    private var joinPass = ""
    private var joined = false
    private var reconnecting = false
    private var shownResultsFor = 0
    private var lastStateSent = 0
    private var lastClientPing = 0

    /** milliseconds since the host was last heard (clients) – drives the "connection" indicator */
    val hostSilenceMs: Int get() = if (isHost) 0 else nowMs() - hostLastHeard

    // ================================================================== creation
    companion object {
        private const val TAG = "AminMP"
        const val NAME_MAX = 16

        fun cleanName(s: String): String {
            val t = s.filter { it >= ' ' && it != '\u007F' }.trim().take(NAME_MAX)
            return t.ifEmpty { "Player" }
        }

        /** Opens a room on the local network. Throws on socket errors (shown to the user). */
        fun host(versionCode: Int, name: String, car: Int, paint: Int, numCars: Int, s: RoomSettings, password: String): MpSession {
            val m = MpSession(true, versionCode, name, car, paint, numCars)
            m.tr = UdpTransport(true); m.port = m.tr.localPort
            m.setupHost(s, password)
            return m
        }

        /** Online room: [transport] is already connected to the room [code] as its host. */
        fun hostOnline(versionCode: Int, name: String, car: Int, paint: Int, numCars: Int, s: RoomSettings, password: String,
                       transport: MpTransport, code: String, public: Boolean): MpSession {
            val m = MpSession(true, versionCode, name, car, paint, numCars)
            m.tr = transport; m.port = transport.localPort
            m.roomCode = code; m.publicRoom = public
            m.setupHost(s, password)
            return m
        }

        /** Joins [room] on the local network; the answer arrives as [MpEvent.Lobby] or [MpEvent.JoinFailed]. */
        fun join(versionCode: Int, name: String, car: Int, paint: Int, numCars: Int, room: RoomInfo, password: String): MpSession {
            val m = MpSession(false, versionCode, name, car, paint, numCars)
            m.tr = UdpTransport(false); m.port = m.tr.localPort
            m.roomId = room.roomId
            m.hostAddr = room.address
            m.hostPort = room.port
            m.joinPass = password
            m.joinStartedAt = m.nowMs()
            m.hostLastHeard = m.nowMs()
            m.start()
            return m
        }

        /** Online: [transport] is connected to room [code] as a guest; the room id is learned from the host's beacon. */
        fun joinOnline(versionCode: Int, name: String, car: Int, paint: Int, numCars: Int, transport: MpTransport, code: String, password: String): MpSession {
            val m = MpSession(false, versionCode, name, car, paint, numCars)
            m.tr = transport; m.port = transport.localPort
            m.roomCode = code
            m.roomId = 0
            m.hostAddr = RelayTransport.HOST_ADDR
            m.hostPort = 1
            m.joinPass = password
            m.joinStartedAt = m.nowMs()
            m.hostLastHeard = m.nowMs()
            m.start()
            return m
        }

        fun hashPass(roomId: Int, password: String): ByteArray {
            val md = MessageDigest.getInstance("SHA-256")
            md.update("amin-mp-$roomId:".toByteArray())
            md.update(password.toByteArray(Charsets.UTF_8))
            return md.digest().copyOf(16)
        }
    }

    private fun setupHost(s: RoomSettings, password: String) {
        roomId = rnd.nextInt().let { if (it == 0) 1 else it }
        settings = s.copy(name = s.name.trim().take(24).ifEmpty { localName }, maxPlayers = s.maxPlayers.coerceIn(2, MpProto.MAX_PLAYERS))
        passHash = if (password.isEmpty()) ByteArray(0) else hashPass(roomId, password)
        localId = 0
        localReady = true
        joined = true
        peers.add(Peer(0, null, 0, localName, localCar, localPaint, token, key).also { it.ready = true; it.lastHeard = nowMs() })
        start()
    }

    private fun start() {
        running = true
        rxThread = Thread({ rxLoop() }, "mp-rx").also { it.isDaemon = true; it.start() }
        txThread = Thread({ txLoop() }, "mp-tx").also { it.isDaemon = true; it.start() }
    }

    private fun emit(e: MpEvent) {
        main.post { if (!closedDelivered || e is MpEvent.Closed) listener?.invoke(e) }
    }
    @Volatile private var closedDelivered = false

    // ================================================================== public API (UI thread)
    fun setReady(ready: Boolean) { localReady = ready; if (isHost) synchronized(lock) { peers.firstOrNull { it.id == 0 }?.ready = true; lobbyDirty = true } else sendReady() }

    fun setCar(car: Int, paint: Int) {
        localCar = car.coerceIn(0, numCars - 1); localPaint = paint
        if (isHost) synchronized(lock) { peers.firstOrNull { it.id == 0 }?.let { it.car = localCar; it.paint = paint }; lobbyDirty = true } else sendReady()
    }

    fun setName(name: String) {
        localName = cleanName(name)
        if (isHost) synchronized(lock) { peers.firstOrNull { it.id == 0 }?.name = localName; lobbyDirty = true }
    }

    /** host: change the room settings (lobby only) */
    fun updateSettings(s: RoomSettings) {
        if (!isHost) return
        synchronized(lock) {
            if (match != null) return
            val n = s.maxPlayers.coerceIn(maxOf(2, peers.size), MpProto.MAX_PLAYERS)
            settings = s.copy(name = s.name.trim().take(24).ifEmpty { localName }, maxPlayers = n)
            lobbyDirty = true
        }
    }

    /** host: removes a player; it cannot rejoin this room */
    fun kick(playerId: Int) {
        if (!isHost || playerId == 0) return
        val p = synchronized(lock) { peers.firstOrNull { it.id == playerId }?.also { peers.remove(it); kicked.add(it.token); if (!tr.online) it.addr?.let { a -> kickedAddrs.add(a) }; lobbyDirty = true } } ?: return
        val a = p.addr ?: return
        synchronized(lock) { repeat(3) { send(writer.header(MpProto.T_KICK, roomId), a, p.port) } }
        // online: the server also disconnects the phone and bars its account from this room
        tr.kick(a)
        emit(MpEvent.PlayerLeft(p.name))
    }

    /** host: everyone (except the host) must be ready; at least 2 players */
    fun canStart(): Boolean = synchronized(lock) { match == null && peers.size >= 2 && peers.all { it.ready || it.id == 0 } }

    fun playerCount(): Int = synchronized(lock) { if (isHost) peers.size else lobby?.players?.size ?: 0 }

    /** host: starts a match with the current settings (3 s countdown) */
    fun startMatch(): Boolean {
        if (!isHost) return false
        val m: MpMatch
        synchronized(lock) {
            if (!canStart()) return false
            matchCounter++
            val ids = peers.map { it.id }.sorted()
            val slots = IntArray(MpProto.MAX_PLAYERS) { -1 }
            val order = ids.shuffled(java.util.Random(rnd.nextLong()))
            for ((slot, id) in order.withIndex()) slots[id] = slot
            val names = Array(MpProto.MAX_PLAYERS) { i -> peers.firstOrNull { it.id == i }?.name ?: "" }
            val cars = IntArray(MpProto.MAX_PLAYERS) { i -> peers.firstOrNull { it.id == i }?.car ?: 0 }
            val paints = IntArray(MpProto.MAX_PLAYERS) { i -> peers.firstOrNull { it.id == i }?.paint ?: 0 }
            val goAt = nowMs() + 4200
            val cfg = MatchConfig(matchCounter * 7919 + (roomId and 0xFFFF), settings, rnd.nextInt(), goAt, slots, names, cars, paints)
            for (p in peers) {
                p.ackMatch = if (p.id == 0) cfg.matchId else 0
                p.seq = -1; p.progress = 0; p.finishMs = 0; p.score = 0; p.flags = 0; p.stateAt = nowMs(); p.lastScoreAt = nowMs()
            }
            m = MpMatch(this, cfg, 0, SystemClock.elapsedRealtime() + (goAt - nowMs()))
            match = m
            lastResults = null
            lobbyDirty = true
        }
        emit(MpEvent.Started(m))
        return true
    }

    /** host: ends the running match early (results with the current standings) */
    fun endMatchNow() { if (isHost) synchronized(lock) { match?.let { finishMatch(it) } } }

    /** local player left the match screen but stays in the room (host returns everyone to the lobby) */
    fun leave() = close(MpProto.CLOSE_LOCAL)

    /** test hook: the process dies without saying goodbye (no CLOSED / LEAVE packets) */
    internal fun simulateCrash() {
        closed = true; running = false
        tr.close()
    }

    fun close(reason: Int = MpProto.CLOSE_LOCAL) {
        if (closed) return
        closed = true
        try {
            if (isHost) {
                val targets = synchronized(lock) { peers.filter { it.id != 0 && it.addr != null }.map { it.addr!! to it.port } }
                synchronized(lock) {
                    if (tr.online) repeat(2) { val w = writer.header(MpProto.T_CLOSED, roomId); tr.sendAll(w.array, w.size) }
                    else repeat(3) { for ((a, p) in targets) send(writer.header(MpProto.T_CLOSED, roomId), a, p) }
                }
            } else if (hostAddr != null && localId >= 0) {
                repeat(3) { send(writer.header(MpProto.T_LEAVE, roomId).b(localId).i(key), hostAddr!!, hostPort) }
            }
        } catch (_: Exception) {}
        running = false
        tr.close()
        match?.ended = true
        if (reason != MpProto.CLOSE_LOCAL) emit(MpEvent.Closed(reason))
        main.post { closedDelivered = true }
    }

    // ================================================================== loops
    private fun rxLoop() {
        val buf = ByteArray(MpProto.MAX_PACKET + 1)
        val pk = DatagramPacket(buf, buf.size)
        while (running) {
            try {
                pk.length = buf.size
                tr.receive(pk)
                if (pk.length > MpProto.MAX_PACKET) continue
                val r = try { PacketReader(buf, pk.length) } catch (e: MpBadPacket) { continue }
                if (isHost) hostPacket(r, pk.address, pk.port) else clientPacket(r, pk.address, pk.port)
            } catch (e: SocketTimeoutException) {
            } catch (e: TransportClosed) {
                if (running) close(e.reason)
            } catch (e: MpBadPacket) {
                // malformed: ignore the packet, never the session
            } catch (e: Exception) {
                if (running) { Log.w(TAG, "rx", e); close(MpProto.CLOSE_SOCKET) }
            }
        }
    }

    private fun txLoop() {
        while (running) {
            try {
                if (isHost) hostTick() else clientTick()
                tr.tick()
            } catch (e: Exception) {
                if (running) Log.w(TAG, "tx", e)
            }
            try { Thread.sleep(25) } catch (_: InterruptedException) { break }
        }
    }

    private fun send(w: PacketWriter, addr: InetAddress, port: Int) {
        if (!running && !closed) return
        tr.send(w.array, w.size, addr, port)
    }

    /** same packet to every connected guest: one upload online, one datagram per phone on a LAN */
    private fun sendPeers(w: PacketWriter, onlyConnected: Boolean = false) {
        if (!running && !closed) return
        if (tr.online) { tr.sendAll(w.array, w.size); return }
        for (p in peers) if (p.id != 0 && p.addr != null && (!onlyConnected || p.connected)) send(w, p.addr!!, p.port)
    }

    /** online rooms send 15 updates a second instead of 20 (less mobile data, fewer server requests) */
    private val stateIntervalMs: Int get() = if (tr.online) 66 else 50

    // ================================================================== host
    private fun peerFor(r: PacketReader, addr: InetAddress, port: Int): Peer? {
        val id = r.b(); val k = r.i()
        val p = peers.firstOrNull { it.id == id } ?: return null
        if (p.key != k) return null
        if (p.addr != addr || p.port != port) { p.addr = addr; p.port = port }   // phone changed port (app restart) – same token
        p.lastHeard = nowMs()
        if (!p.connected) { p.connected = true; lobbyDirty = true; emit(MpEvent.PlayerJoined(p.name)) }
        return p
    }

    private fun hostPacket(r: PacketReader, addr: InetAddress, port: Int) {
        if (r.type == MpProto.T_BEACON) {
            // probe from a room browser (roomId 0) – answer directly, helps when broadcasts are filtered
            if (r.roomId == 0) sendBeacon(addr, port)
            return
        }
        if (r.roomId != roomId) return
        synchronized(lock) {
            when (r.type) {
                MpProto.T_JOIN -> handleJoin(r, addr, port)
                MpProto.T_READY -> {
                    val p = peerFor(r, addr, port) ?: return
                    val ready = r.bool(); val car = r.b(); val paint = r.i()
                    p.ready = ready; p.car = car.coerceIn(0, numCars - 1); p.paint = paint or 0xFF000000.toInt()
                    lobbyDirty = true
                }
                MpProto.T_CHAT -> {
                    val p = peerFor(r, addr, port) ?: return
                    val msg = r.b()
                    val now = nowMs()
                    if (msg !in 0 until MpProto.CHAT_COUNT || now - p.lastChat < 1200) return
                    p.lastChat = now
                    sendPeers(writer.header(MpProto.T_CHAT, roomId).b(p.id).b(msg), onlyConnected = true)
                    emit(MpEvent.Chat(p.id, p.name, msg))
                }
                MpProto.T_PING -> {
                    val p = peerFor(r, addr, port) ?: return
                    val t = r.i()
                    send(writer.header(MpProto.T_PONG, roomId).i(t), addr, port)
                    p.lastHeard = nowMs()
                }
                MpProto.T_PONG -> {
                    val p = peerFor(r, addr, port) ?: return
                    val t = r.i()
                    val rtt = nowMs() - t
                    if (rtt in 0..5000) p.pingMs = if (p.pingMs == 0) rtt else (p.pingMs * 3 + rtt) / 4
                }
                MpProto.T_STATE -> {
                    val p = peerFor(r, addr, port) ?: return
                    hostState(p, r)
                }
                MpProto.T_LEAVE -> {
                    val p = peerFor(r, addr, port) ?: return
                    if (match == null) peers.remove(p) else { p.connected = false; p.flags = p.flags or MpProto.F_DISCONNECTED }
                    lobbyDirty = true
                    emit(MpEvent.PlayerLeft(p.name))
                }
                else -> {}
            }
        }
    }

    private fun handleJoin(r: PacketReader, addr: InetAddress, port: Int) {
        val vc = r.i(); val tok = r.l(); val name = cleanName(r.str(NAME_MAX)); val car = r.b(); val paint = r.i(); val ph = r.bytes(32)
        val nonce = r.i()
        fun answer(res: Int, id: Int) {
            send(writer.header(MpProto.T_JOIN_ACK, roomId).i(nonce).b(res).b(id.coerceAtLeast(0)).i(nowMs()), addr, port)
        }
        // same device again (reconnect / repeated join packet)
        val existing = peers.firstOrNull { it.token == tok }
        if (existing != null) {
            existing.addr = addr; existing.port = port; existing.lastHeard = nowMs()
            if (!existing.connected) { existing.connected = true; existing.flags = existing.flags and MpProto.F_DISCONNECTED.inv(); emit(MpEvent.PlayerJoined(existing.name)) }
            lobbyDirty = true
            answer(MpProto.J_OK, existing.id)
            return
        }
        when {
            kicked.contains(tok) || kickedAddrs.contains(addr) -> answer(MpProto.J_KICKED, -1)
            vc != versionCode -> answer(MpProto.J_VERSION, -1)
            passHash.isNotEmpty() && !MessageDigest.isEqual(passHash, ph) -> answer(MpProto.J_BAD_PASS, -1)
            match != null -> answer(MpProto.J_STARTED, -1)
            peers.size >= settings.maxPlayers -> answer(MpProto.J_FULL, -1)
            else -> {
                val id = (1 until MpProto.MAX_PLAYERS).first { i -> peers.none { it.id == i } }
                var nm = name
                var n = 2
                while (peers.any { it.name == nm }) { nm = name.take(NAME_MAX - 2) + " " + n; n++ }
                val k = (tok xor (tok ushr 32)).toInt()
                val p = Peer(id, addr, port, nm, car.coerceIn(0, numCars - 1), paint or 0xFF000000.toInt(), tok, k)
                p.lastHeard = nowMs()
                peers.add(p)
                lobbyDirty = true
                answer(MpProto.J_OK, id)
                emit(MpEvent.PlayerJoined(nm))
            }
        }
    }

    private fun hostState(p: Peer, r: PacketReader) {
        val mid = r.i(); val seq = r.i()
        val x = r.f(); val z = r.f(); val yaw = r.f(); val speed = r.f(); val steer = r.s() / 1000f
        val flags = r.b(); val score = r.l(); val progress = r.b(); r.i()
        val m = match ?: return
        if (mid != m.cfg.matchId) return
        p.ackMatch = mid
        if (seq <= p.seq && p.seq - seq < 1_000_000) return   // old / duplicated packet
        // validation: inside the world, plausible speed and movement
        if (x < MpProto.WORLD_MIN || x > MpProto.WORLD_MAX || z < MpProto.WORLD_MIN || z > MpProto.WORLD_MAX) return
        if (kotlin.math.abs(speed) > MpProto.MAX_SPEED) return
        val now = nowMs()
        val dtMs = (now - p.stateAt).coerceAtLeast(1)
        if (p.seq >= 0 && !m.waiting()) {
            val dx = x - p.x; val dz = z - p.z
            val maxMove = MpProto.MAX_SPEED * dtMs / 1000f + 25f
            if (dx * dx + dz * dz > maxMove * maxMove) return
        }
        p.seq = seq
        p.x = x; p.z = z; p.yaw = yaw; p.speed = speed; p.steer = steer.coerceIn(-1f, 1f)
        p.flags = (flags and MpProto.F_DISCONNECTED.inv())
        p.stateAt = now
        // score: never decreases, limited growth per second (drift points / fares / metres)
        if (score > p.score) {
            val sec = ((now - p.lastScoreAt).coerceAtLeast(50)) / 1000f
            val cap = (m.scoreRateCap() * sec).toLong() + 50
            p.score += minOf(score - p.score, cap)
            p.lastScoreAt = now
        }
        // checkpoints: one at a time, only when the car really is at that gate
        if (m.course.count > 0 && progress == p.progress + 1 && progress <= m.course.count) {
            val cx = m.course.x[progress - 1]; val cz = m.course.z[progress - 1]
            val dx = x - cx; val dz = z - cz
            if (dx * dx + dz * dz < 45f * 45f && !m.waiting()) {
                p.progress = progress
                if (progress == m.course.count && p.finishMs == 0) p.finishMs = (now - m.cfg.startAtHostMs - p.pingMs / 2).coerceAtLeast(1)
            }
        }
    }

    /** host's own car, read from the match each tick */
    private fun hostSelfState(m: MpMatch) {
        val p = peers.firstOrNull { it.id == 0 } ?: return
        p.x = m.lx; p.z = m.lz; p.yaw = m.lyaw; p.speed = m.lspeed; p.steer = m.lsteer; p.flags = m.lflags
        p.score = m.lscore; p.lastHeard = nowMs(); p.stateAt = nowMs()
        if (m.lprogress > p.progress && m.lprogress <= m.course.count) {
            p.progress = m.lprogress
            if (p.progress == m.course.count && p.finishMs == 0) p.finishMs = (nowMs() - m.cfg.startAtHostMs).coerceAtLeast(1)
        }
    }

    private fun hostTick() {
        val now = nowMs()
        synchronized(lock) {
            val m = match
            // timeouts
            val it = peers.iterator()
            while (it.hasNext()) {
                val p = it.next()
                if (p.id == 0) continue
                val silent = now - p.lastHeard
                if (m == null && silent > 6000) { it.remove(); lobbyDirty = true; emit(MpEvent.PlayerLeft(p.name)) }
                else if (m != null && p.connected && silent > 4000) {
                    p.connected = false; p.flags = p.flags or MpProto.F_DISCONNECTED; emit(MpEvent.PlayerLeft(p.name))
                }
            }
            // beacons for the room browser
            if (now - lastBeacon > 1000) { lastBeacon = now; if (tr.online) publishOnline(now) else broadcastBeacon() }
            // pings (latency for the player list)
            if (now - lastPing > 1000) {
                lastPing = now
                for (p in peers) if (p.id != 0 && p.addr != null) send(writer.header(MpProto.T_PING, roomId).i(now), p.addr!!, p.port)
            }
            if (m == null) {
                if (lobbyDirty || now - lastLobbySent > 500) { lobbyDirty = false; lastLobbySent = now; sendLobby() }
                lastResults?.let { res -> if (now < resultsSentUntil && now % 300 < 30) sendResults(res) }
                return
            }
            hostSelfState(m)
            // START until every client acknowledged it (by sending its first state)
            if (now - lastLobbySent > 250) {
                lastLobbySent = now
                for (p in peers) if (p.id != 0 && p.ackMatch != m.cfg.matchId && p.addr != null) sendStart(m, p)
                if (lobbyDirty) { lobbyDirty = false; sendLobby() }
            }
            // snapshots, 20 Hz
            if (now - lastSnap >= stateIntervalMs) {
                lastSnap = now
                val w = writer.header(MpProto.T_SNAP, roomId).i(m.cfg.matchId).i(now).b(peers.size)
                for (p in peers) writePlayerState(w, p)
                sendPeers(w, onlyConnected = true)
                m.applySnapshot(this.peersSnapshot(), now)
            }
            // end of the match
            if (m.shouldEnd(now - m.cfg.startAtHostMs, peersSnapshot())) finishMatch(m)
        }
    }

    private fun writePlayerState(w: PacketWriter, p: Peer) {
        w.b(p.id).f(p.x).f(p.z).f(p.yaw).f(p.speed).s((p.steer * 1000).toInt())
            .b(p.flags or (if (p.connected) 0 else MpProto.F_DISCONNECTED) or (if (p.finishMs > 0) MpProto.F_FINISHED else 0))
            .l(p.score).b(p.progress).i(p.finishMs).s(p.pingMs.coerceAtMost(9999))
    }

    private fun peersSnapshot(): List<MpMatch.NetState> = peers.map {
        MpMatch.NetState(it.id, it.x, it.z, it.yaw, it.speed, it.steer,
            it.flags or (if (it.connected) 0 else MpProto.F_DISCONNECTED) or (if (it.finishMs > 0) MpProto.F_FINISHED else 0),
            it.score, it.progress, it.finishMs, it.pingMs)
    }

    private fun finishMatch(m: MpMatch) {
        val res = m.rank(peersSnapshot())
        lastResults = res
        resultsSentUntil = nowMs() + 4000
        sendResults(res)
        match = null
        m.ended = true
        for (p in peers) { p.ready = p.id == 0; p.ackMatch = 0 }
        // players that dropped during the match leave the room now
        peers.removeAll { !it.connected && it.id != 0 }
        lobbyDirty = true
        emit(MpEvent.Results(res))
    }

    private fun sendResults(res: MpResults) {
        val w = writer.header(MpProto.T_RESULTS, roomId).i(res.matchId).b(res.mode).b(res.entries.size)
        for (e in res.entries) w.b(e.id).str(e.name, NAME_MAX).b(e.car).b(e.rank).l(e.score).i(e.finishMs).bool(e.finished).bool(e.connected)
        sendPeers(w)
    }

    private fun writeSettings(w: PacketWriter, s: RoomSettings) {
        w.str(s.name, 24).b(s.maxPlayers).b(s.mode).s(s.timeLimit).b(s.checkpoints).b(s.startPoint).bool(s.collisions).b(s.traffic).b(s.tod)
    }

    private fun sendLobby() {
        val w = writer.header(MpProto.T_LOBBY, roomId).bool(match != null)
        writeSettings(w, settings)
        w.b(peers.size)
        for (p in peers) w.b(p.id).str(p.name, NAME_MAX).b(p.car).i(p.paint).bool(p.ready).s(p.pingMs.coerceAtMost(9999)).bool(p.connected)
        sendPeers(w)
        val st = LobbyState(settings, peers.map { PlayerInfo(it.id, it.name, it.car, it.paint, it.ready, it.pingMs, it.id == 0, it.connected) }, 0, true, match != null)
        lobby = st
        emit(MpEvent.Lobby(st))
    }

    private fun sendStart(m: MpMatch, p: Peer) {
        val c = m.cfg
        val w = writer.header(MpProto.T_START, roomId).i(c.matchId).i(c.seed).i((c.startAtHostMs - nowMs()))
        writeSettings(w, c.settings)
        for (i in 0 until MpProto.MAX_PLAYERS) w.b(c.slots[i] + 1).str(c.names[i], NAME_MAX).b(c.cars[i]).i(c.paints[i])
        send(w, p.addr!!, p.port)
    }

    private fun beaconPacket(): PacketWriter {
        val s = settings
        return writer.header(MpProto.T_BEACON, roomId).str(s.name, 24).str(localName, NAME_MAX).b(peers.size).b(s.maxPlayers).b(s.mode)
            .bool(match != null).bool(passHash.isNotEmpty()).i(port).i(versionCode)
    }

    private fun sendBeacon(addr: InetAddress, port: Int) { synchronized(lock) { send(beaconPacket(), addr, port) } }

    private var lastMeta = ""
    private var lastMetaAt = 0

    /** online: room info for the server's public room list (sent when it changes, else every 10 s) */
    private fun publishOnline(now: Int) {
        val s = settings
        fun q(v: String) = "\"" + v.filter { it >= ' ' && it != '\\' }.replace("\"", "'") + "\""
        val meta = "{\"t\":\"meta\",\"name\":${q(s.name)},\"host\":${q(localName)},\"players\":${peers.size},\"max\":${s.maxPlayers}," +
            "\"mode\":${s.mode},\"inGame\":${match != null},\"pw\":${passHash.isNotEmpty()},\"pub\":$publicRoom,\"vc\":$versionCode}"
        if (meta != lastMeta || now - lastMetaAt > 10_000) { lastMeta = meta; lastMetaAt = now; tr.publish(meta) }
    }

    private fun broadcastBeacon() {
        val w = beaconPacket()
        for (b in MpNet.broadcastAddresses()) send(w, b, MpProto.DISCOVERY_PORT)
    }

    // ================================================================== client
    private fun sendJoin() {
        val a = hostAddr ?: return
        val ph = if (joinPass.isEmpty()) ByteArray(0) else hashPass(roomId, joinPass)
        send(writer.header(MpProto.T_JOIN, roomId).i(versionCode).l(token).str(localName, NAME_MAX).b(localCar).i(localPaint).bytes(ph).i(key), a, hostPort)
        joinNonceSentAt = nowMs()
    }

    /** v3 quick chat (predefined message index); the host relays it to everyone */
    fun sendChat(msg: Int) {
        if (msg !in 0 until MpProto.CHAT_COUNT) return
        // sockets must not be touched on the UI thread (StrictMode): hand the send to a worker
        chatExec.execute { sendChatNow(msg) }
    }

    private val chatExec by lazy { java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "mp-chat").also { it.isDaemon = true } } }
    private val chatWriter = PacketWriter()

    private fun sendChatNow(msg: Int) {
        if (isHost) synchronized(lock) {
            val now = nowMs()
            val me = peers.firstOrNull { it.id == 0 } ?: return
            if (now - me.lastChat < 1200) return
            me.lastChat = now
            sendPeers(chatWriter.header(MpProto.T_CHAT, roomId).b(0).b(msg), onlyConnected = true)
            emit(MpEvent.Chat(0, me.name, msg))
        } else synchronized(lock) {
            val a = hostAddr ?: return
            if (localId < 0) return
            send(chatWriter.header(MpProto.T_CHAT, roomId).b(localId).i(key).b(msg), a, hostPort)
        }
    }

    private fun sendReady() {
        val a = hostAddr ?: return
        if (localId < 0) return
        send(writer.header(MpProto.T_READY, roomId).b(localId).i(key).bool(localReady).b(localCar).i(localPaint), a, hostPort)
    }

    /** online room as announced by its host (null on a LAN or before the beacon arrived) */
    @Volatile var onlineRoom: RoomInfo? = null; private set

    private fun clientPacket(r: PacketReader, addr: InetAddress, port: Int) {
        if (roomId == 0 && addr == hostAddr && r.type == MpProto.T_BEACON && r.roomId != 0 && !joined) {
            val name = r.str(24); val host = r.str(NAME_MAX); val n = r.b(); val max = r.b(); val mode = r.b()
            val inGame = r.bool(); val pass = r.bool(); val hp = r.i(); val vc = r.i()
            onlineRoom = RoomInfo(r.roomId, name, host, n, max, mode, inGame, pass, addr, hp, vc, SystemClock.elapsedRealtime())
            hostLastHeard = nowMs()
            val fail = when {
                vc != versionCode -> MpProto.J_VERSION
                pass && joinPass.isEmpty() -> MpProto.J_NEED_PASS
                else -> -1
            }
            if (fail >= 0) { emit(MpEvent.JoinFailed(fail)); running = false; closed = true; tr.close(); return }
            roomId = r.roomId
            joinNonceSentAt = 0
            return
        }
        if (addr != hostAddr || r.roomId != roomId) return
        hostLastHeard = nowMs()
        if (reconnecting) { reconnecting = false; emit(MpEvent.Reconnected) }
        when (r.type) {
            MpProto.T_JOIN_ACK -> {
                val nonce = r.i(); val res = r.b(); val id = r.b(); r.i()
                if (nonce != key || joined) return
                if (res == MpProto.J_OK) { localId = id; joined = true; sendReady() }
                else { emit(MpEvent.JoinFailed(res)); running = false; closed = true; tr.close() }
            }
            MpProto.T_LOBBY -> {
                if (!joined) return
                val inGame = r.bool()
                val s = readSettings(r)
                val n = r.b().coerceAtMost(MpProto.MAX_PLAYERS)
                val list = ArrayList<PlayerInfo>()
                for (i in 0 until n) {
                    val id = r.b(); val nm = r.str(NAME_MAX); val car = r.b().coerceIn(0, numCars - 1); val paint = r.i(); val ready = r.bool(); val ping = r.s(); val conn = r.bool()
                    list.add(PlayerInfo(id, nm, car, paint, ready, ping, id == 0, conn))
                }
                settings = s
                if (list.none { it.id == localId }) {
                    // the host no longer lists us (removed after a long silence)
                    if (!inGame) { close(MpProto.CLOSE_LOST); return }
                }
                val st = LobbyState(s, list, localId, false, inGame)
                lobby = st
                emit(MpEvent.Lobby(st))
            }
            MpProto.T_START -> {
                if (!joined) return
                val mid = r.i(); val seed = r.i(); val inMs = r.i()
                if (match?.cfg?.matchId == mid || shownResultsFor == mid) return
                val s = readSettings(r)
                val slots = IntArray(MpProto.MAX_PLAYERS); val names = Array(MpProto.MAX_PLAYERS) { "" }
                val cars = IntArray(MpProto.MAX_PLAYERS); val paints = IntArray(MpProto.MAX_PLAYERS)
                for (i in 0 until MpProto.MAX_PLAYERS) { slots[i] = r.b() - 1; names[i] = r.str(NAME_MAX); cars[i] = r.b().coerceIn(0, numCars - 1); paints[i] = r.i() }
                if (inMs !in -60_000..20_000) return
                val cfg = MatchConfig(mid, s, seed, 0, slots, names, cars, paints)
                val m = MpMatch(this, cfg, localId, SystemClock.elapsedRealtime() + inMs - rttMs / 2)
                match = m
                emit(MpEvent.Started(m))
            }
            MpProto.T_SNAP -> {
                val m = match ?: return
                val mid = r.i(); val hostT = r.i(); val n = r.b().coerceAtMost(MpProto.MAX_PLAYERS)
                if (mid != m.cfg.matchId) return
                val list = ArrayList<MpMatch.NetState>(n)
                for (i in 0 until n) {
                    val id = r.b(); val x = r.f(); val z = r.f(); val yaw = r.f(); val sp = r.f(); val st = r.s() / 1000f
                    val fl = r.b(); val sc = r.l(); val pr = r.b(); val fin = r.i(); val ping = r.s()
                    if (id >= MpProto.MAX_PLAYERS) throw MpBadPacket("id")
                    list.add(MpMatch.NetState(id, x, z, yaw, sp, st, fl, sc, pr, fin, ping))
                }
                m.applySnapshot(list, hostT)
            }
            MpProto.T_RESULTS -> {
                if (!joined) return
                val mid = r.i(); val mode = r.b(); val n = r.b().coerceAtMost(MpProto.MAX_PLAYERS)
                if (shownResultsFor == mid) return
                val list = ArrayList<MpResultEntry>()
                for (i in 0 until n) list.add(MpResultEntry(r.b(), r.str(NAME_MAX), r.b().coerceIn(0, numCars - 1), r.b(), r.l(), r.i(), r.bool(), r.bool()))
                shownResultsFor = mid
                match?.ended = true
                match = null
                localReady = false
                emit(MpEvent.Results(MpResults(mid, mode, list)))
            }
            MpProto.T_PING -> {
                val t = r.i()
                if (localId >= 0) send(writer.header(MpProto.T_PONG, roomId).b(localId).i(key).i(t), addr, port)
            }
            MpProto.T_PONG -> {
                val rtt = nowMs() - r.i()
                if (rtt in 0..5000) rttMs = if (rttMs == 0) rtt else (rttMs * 3 + rtt) / 4
            }
            MpProto.T_CHAT -> {
                if (!joined) return
                val from = r.b(); val msg = r.b()
                if (msg !in 0 until MpProto.CHAT_COUNT) return
                val name = lobby?.players?.firstOrNull { it.id == from }?.name ?: "?"
                emit(MpEvent.Chat(from, name, msg))
            }
            MpProto.T_KICK -> close(MpProto.CLOSE_KICKED)
            MpProto.T_CLOSED -> close(MpProto.CLOSE_HOST_LEFT)
            else -> {}
        }
    }

    private fun readSettings(r: PacketReader): RoomSettings {
        val name = r.str(24); val max = r.b().coerceIn(2, MpProto.MAX_PLAYERS); val mode = r.b()
        if (mode >= MpProto.NUM_MODES) throw MpBadPacket("mode")
        val tl = r.s().coerceIn(0, 3600); val cps = r.b().coerceIn(2, 20); val sp = r.b().coerceIn(0, MpCourse.NUM_STARTS - 1)
        val col = r.bool(); val tr = r.b().coerceIn(0, 2); val tod = r.b().coerceIn(0, 2)
        return RoomSettings(name, max, mode, tl, cps, sp, col, tr, tod)
    }

    private fun clientTick() {
        val now = nowMs()
        if (!joined) {
            if (now - joinStartedAt > (if (tr.online) 15000 else 6000)) { emit(MpEvent.JoinFailed(MpProto.J_TIMEOUT)); running = false; closed = true; tr.close(); return }
            if (roomId == 0) {
                // online: ask the host for its room beacon (room id, version, password) before joining
                if (now - joinNonceSentAt > 600) { send(writer.header(MpProto.T_BEACON, 0).i(versionCode), hostAddr ?: return, hostPort); joinNonceSentAt = now }
                return
            }
            if (now - joinNonceSentAt > 400) sendJoin()
            return
        }
        val a = hostAddr ?: return
        val silent = now - hostLastHeard
        if (silent > 12000) { close(MpProto.CLOSE_LOST); return }
        if (silent > 2500 && !reconnecting) { reconnecting = true; emit(MpEvent.Reconnecting) }
        if (now - lastClientPing > 500) {
            lastClientPing = now
            send(writer.header(MpProto.T_PING, roomId).b(localId).i(key).i(now), a, hostPort)
            // the lobby flag is repeated so a lost READY packet does not leave the host waiting
            if (match == null) sendReady()
        }
        val m = match
        if (m != null && now - lastStateSent >= stateIntervalMs) {
            lastStateSent = now
            m.stateSeq++
            send(writer.header(MpProto.T_STATE, roomId).b(localId).i(key).i(m.cfg.matchId).i(m.stateSeq)
                .f(m.lx).f(m.lz).f(m.lyaw).f(m.lspeed).s((m.lsteer * 1000).toInt()).b(m.lflags).l(m.lscore).b(m.lprogress).i(m.lfinishMs), a, hostPort)
        }
    }
}
