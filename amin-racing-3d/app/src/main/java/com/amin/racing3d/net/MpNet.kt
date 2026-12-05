package com.amin.racing3d.net

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

/** Local network helpers (no internet needed). */
object MpNet {
    /** interfaces that look like Wi-Fi / hotspot / ethernet (not mobile data, not loopback / VPN) */
    private fun lanInterfaces(): List<NetworkInterface> = try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { ni ->
            try {
                ni.isUp && !ni.isLoopback && !ni.isVirtual && !ni.name.startsWith("rmnet") && !ni.name.startsWith("ccmni") &&
                    !ni.name.startsWith("tun") && !ni.name.startsWith("dummy") && !ni.name.startsWith("v4-")
            } catch (_: Exception) { false }
        }
    } catch (_: Exception) { emptyList() }

    /** IPv4 addresses of this phone on the local network (shown in the lobby for "join by IP") */
    fun localIpv4s(): List<String> = lanInterfaces().flatMap { ni ->
        ni.interfaceAddresses.mapNotNull { a -> (a.address as? Inet4Address)?.takeIf { it.isSiteLocalAddress }?.hostAddress }
    }.distinct()

    /** subnet broadcast addresses of every LAN interface + the limited broadcast address */
    fun broadcastAddresses(): List<InetAddress> {
        val out = ArrayList<InetAddress>()
        for (ni in lanInterfaces()) for (a in ni.interfaceAddresses) {
            val b = a.broadcast ?: continue
            if (a.address is Inet4Address && out.none { it == b }) out.add(b)
        }
        try { out.add(InetAddress.getByName("255.255.255.255")) } catch (_: Exception) {}
        return out
    }

    /** true when the phone has some local network (Wi-Fi client or its own hotspot) */
    fun hasLan(): Boolean = localIpv4s().isNotEmpty()

    /** many phones drop broadcast packets unless a multicast lock is held while browsing / playing */
    private var lock: WifiManager.MulticastLock? = null
    private var lockUsers = 0
    @Synchronized fun acquireLock(ctx: Context) {
        lockUsers++
        if (lock == null) {
            try {
                val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                lock = wm?.createMulticastLock("amin-racing-mp")?.also { it.setReferenceCounted(false); it.acquire() }
            } catch (_: Exception) {}
        }
    }
    @Synchronized fun releaseLock() {
        lockUsers = (lockUsers - 1).coerceAtLeast(0)
        if (lockUsers == 0) { try { lock?.release() } catch (_: Exception) {}; lock = null }
    }
}

/**
 * Room browser: listens for host beacons on [MpProto.DISCOVERY_PORT] and actively probes the
 * network (broadcast + an optional typed-in IP). Rooms not heard for 4 s disappear.
 */
class MpDiscovery(private val versionCode: Int, private val onRooms: (List<RoomInfo>) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val rooms = HashMap<Int, RoomInfo>()
    @Volatile private var running = false
    private var listen: DatagramSocket? = null
    private var probe: DatagramSocket? = null
    private var thread: Thread? = null
    private var probeThread: Thread? = null
    @Volatile private var manualIp: InetAddress? = null
    @Volatile var error: String? = null; private set

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "mp-discovery").also { it.isDaemon = true; it.start() }
        probeThread = Thread({ probeLoop() }, "mp-probe").also { it.isDaemon = true; it.start() }
    }

    fun stop() {
        running = false
        try { listen?.close() } catch (_: Exception) {}
        try { probe?.close() } catch (_: Exception) {}
    }

    /** clears the list and probes again right away */
    fun refresh() { synchronized(rooms) { rooms.clear() }; publish(); probeNow = true }
    @Volatile private var probeNow = true

    /** probes a typed-in address (when broadcasts are blocked by the router / hotspot) */
    fun probeIp(ip: InetAddress) { manualIp = ip; probeNow = true }

    private fun handle(buf: ByteArray, len: Int, from: InetAddress) {
        val r = try { PacketReader(buf, len) } catch (_: MpBadPacket) { return }
        if (r.type != MpProto.T_BEACON || r.roomId == 0) return
        try {
            val name = r.str(24); val host = r.str(MpSession.NAME_MAX); val n = r.b(); val max = r.b(); val mode = r.b()
            val inGame = r.bool(); val pass = r.bool(); val port = r.i(); val vc = r.i()
            if (mode >= MpProto.NUM_MODES || max !in 2..MpProto.MAX_PLAYERS || port < 1024) return
            val info = RoomInfo(r.roomId, name, host, n.coerceAtMost(max), max, mode, inGame, pass, from, port, vc, SystemClock.elapsedRealtime())
            synchronized(rooms) { rooms[r.roomId] = info }
        } catch (_: MpBadPacket) {}
    }

    private fun loop() {
        val s: DatagramSocket
        try {
            s = DatagramSocket(null)
            s.reuseAddress = true
            s.broadcast = true
            s.bind(InetSocketAddress(MpProto.DISCOVERY_PORT))
            s.soTimeout = 500
            listen = s
        } catch (e: Exception) {
            error = e.message ?: "socket"
            // the active probe still works (replies come back to the probe socket)
            return
        }
        val buf = ByteArray(MpProto.MAX_PACKET + 1)
        val pk = DatagramPacket(buf, buf.size)
        var lastPub = 0L
        while (running) {
            try {
                pk.length = buf.size
                s.receive(pk)
                if (pk.length <= MpProto.MAX_PACKET) handle(buf, pk.length, pk.address)
            } catch (_: SocketTimeoutException) {
            } catch (_: Exception) { if (!running) break }
            val now = SystemClock.elapsedRealtime()
            if (now - lastPub > 700) { lastPub = now; publish() }
        }
        try { s.close() } catch (_: Exception) {}
    }

    private fun probeLoop() {
        val s: DatagramSocket
        try {
            s = DatagramSocket()
            s.broadcast = true
            s.soTimeout = 300
            probe = s
        } catch (e: Exception) { error = e.message; return }
        val w = PacketWriter()
        val buf = ByteArray(MpProto.MAX_PACKET + 1)
        val pk = DatagramPacket(buf, buf.size)
        var lastProbe = 0L
        while (running) {
            val now = SystemClock.elapsedRealtime()
            if (probeNow || now - lastProbe > 2000) {
                probeNow = false; lastProbe = now
                w.header(MpProto.T_BEACON, 0).i(versionCode)
                val targets = ArrayList(MpNet.broadcastAddresses())
                manualIp?.let { targets.add(it) }
                for (t in targets) for (p in MpProto.GAME_PORT..MpProto.GAME_PORT + 3) {
                    try { s.send(DatagramPacket(w.array, 0, w.size, t, p)) } catch (_: Exception) {}
                }
            }
            try {
                pk.length = buf.size
                s.receive(pk)
                if (pk.length <= MpProto.MAX_PACKET) { handle(buf, pk.length, pk.address); publish() }
            } catch (_: SocketTimeoutException) {
            } catch (_: Exception) { if (!running) break }
        }
        try { s.close() } catch (_: Exception) {}
    }

    private fun publish() {
        val now = SystemClock.elapsedRealtime()
        val list = synchronized(rooms) {
            rooms.values.removeAll { now - it.lastSeen > 4000 }
            rooms.values.sortedBy { it.name.lowercase() }
        }
        main.post { if (running) onRooms(list) }
    }
}
