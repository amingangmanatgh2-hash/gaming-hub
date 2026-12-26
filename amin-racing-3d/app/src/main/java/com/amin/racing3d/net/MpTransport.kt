package com.amin.racing3d.net

import android.util.Log
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * How [MpSession] moves its packets. The session logic (host-authoritative rooms, lobby, match,
 * validation) is the same for both:
 *  - [UdpTransport]: one UDP socket, phones on the same Wi-Fi / hotspot (no internet).
 *  - [RelayTransport]: a WebSocket to an online room on the game server (play with anyone).
 * Peers are addressed by (InetAddress, port); the relay uses stand-in addresses 10.254.x.y.
 */
interface MpTransport {
    val localPort: Int
    /** true for the online relay: no LAN broadcasts, one upload for "send to everyone" */
    val online: Boolean
    fun send(data: ByteArray, len: Int, addr: InetAddress, port: Int)
    /** same packet to every connected guest (host only) */
    fun sendAll(data: ByteArray, len: Int)
    /** blocks up to ~200 ms; throws [SocketTimeoutException] when nothing arrived, [TransportClosed] when gone */
    fun receive(pk: DatagramPacket)
    fun close()
    /** called ~40×/s from the session's send thread (keep-alives) */
    fun tick() {}
    /** host: the relay should disconnect and bar this guest (online only) */
    fun kick(addr: InetAddress) {}
    /** host: room info for the online room list (JSON) */
    fun publish(meta: String) {}
}

/** the connection is over; [reason] is one of MpProto.CLOSE_* */
class TransportClosed(val reason: Int) : IOException("transport closed $reason")

class UdpTransport(host: Boolean) : MpTransport {
    private val socket: DatagramSocket
    override val localPort: Int
    override val online = false

    init {
        var lastErr: Exception? = null
        var s: DatagramSocket? = null
        val ports = if (host) (MpProto.GAME_PORT..MpProto.GAME_PORT + 3).toList() else listOf(0)
        for (p in ports) {
            try {
                val d = DatagramSocket(null)
                d.reuseAddress = true
                d.broadcast = true
                d.bind(InetSocketAddress(p))
                d.soTimeout = 200
                s = d
                break
            } catch (e: Exception) { lastErr = e }
        }
        socket = s ?: throw (lastErr ?: IllegalStateException("socket"))
        localPort = socket.localPort
    }

    override fun send(data: ByteArray, len: Int, addr: InetAddress, port: Int) {
        try { socket.send(DatagramPacket(data, 0, len, addr, port)) } catch (_: Exception) {}
    }
    override fun sendAll(data: ByteArray, len: Int) { /* the session sends to each peer itself */ }
    override fun receive(pk: DatagramPacket) = socket.receive(pk)
    override fun close() { try { socket.close() } catch (_: Exception) {} }
}

/**
 * Online: a WebSocket to the room's Durable Object (see amin-racing-gift-codes/src/mp.js).
 * Host frames are [dest][packet] (dest 255 = everyone), guest frames are the bare packet.
 * A dropped connection (mobile network switch, tunnel…) is re-opened automatically for ~12 s;
 * the server keeps the room for the host and the host keeps the player by its key.
 */
class RelayTransport(
    private val isHost: Boolean,
    private val url: String,
    private val headers: Map<String, String>,
    first: WsClient,
) : MpTransport {
    override val localPort = 1
    override val online = true
    @Volatile private var ws: WsClient? = first
    private val queue = LinkedBlockingQueue<ByteArray>(512)
    @Volatile private var closed = false
    @Volatile private var finalReason = 0
    private var lastSend = System.currentTimeMillis()
    private val out = ByteArray(MpProto.MAX_PACKET + 1)
    private val olock = Object()
    /** number of automatic reconnects so far (shown in debug / tests) */
    @Volatile var reconnects = 0; private set
    @Volatile var lastMeta: String? = null; private set
    /** guests currently connected to the relay (host side, from the server's join / leave notices) */
    val relayGuests = java.util.Collections.synchronizedSet(HashSet<Int>())
    private val reader = Thread({ readLoop() }, "mp-relay").also { it.isDaemon = true; it.start() }

    companion object {
        private const val TAG = "AminMP"
        val HOST_ADDR: InetAddress = InetAddress.getByAddress(byteArrayOf(10, 254.toByte(), 1, 0))
        fun guestAddr(id: Int): InetAddress = InetAddress.getByAddress(byteArrayOf(10, 254.toByte(), 0, id.toByte()))
        fun idOf(a: InetAddress): Int { val b = a.address; return if (b.size == 4 && b[0].toInt() == 10 && b[1] == 254.toByte() && b[2].toInt() == 0) b[3].toInt() and 0xFF else -1 }
        private val SENTINEL = ByteArray(0)
        fun reasonFor(code: Int): Int = when (code) {
            4000 -> MpProto.CLOSE_HOST_LEFT
            4003 -> MpProto.CLOSE_KICKED
            else -> MpProto.CLOSE_LOST
        }
    }

    private fun readLoop() {
        while (!closed) {
            val c = ws
            val m = try { c?.read() } catch (_: SocketTimeoutException) { continue } catch (_: Exception) { null }
            if (closed) break
            when (m) {
                is WsClient.Msg.Binary -> {
                    val d = m.data
                    if (isHost) {
                        if (d.size < 2 || d.size > MpProto.MAX_PACKET + 1) continue
                        queue.offer(d)
                    } else {
                        if (d.isEmpty() || d.size > MpProto.MAX_PACKET) continue
                        queue.offer(d)
                    }
                }
                is WsClient.Msg.Text -> if (m.text != "pong") onText(m.text)
                null -> {
                    val code = c?.closeCode ?: 1006
                    // final answers from the server: the host left, we were kicked / replaced
                    if (code == 4000 || code == 4003 || code == 4001) { finish(reasonFor(code)); break }
                    if (!reconnect()) { finish(MpProto.CLOSE_LOST); break }
                }
            }
        }
    }

    private fun onText(t: String) {
        // {"t":"join","c":3} / {"t":"leave","c":3}
        val type = Regex("\"t\"\\s*:\\s*\"(\\w+)\"").find(t)?.groupValues?.get(1) ?: return
        val id = Regex("\"c\"\\s*:\\s*(\\d+)").find(t)?.groupValues?.get(1)?.toIntOrNull() ?: return
        if (type == "join") relayGuests.add(id) else if (type == "leave") relayGuests.remove(id)
    }

    private fun reconnect(): Boolean {
        ws = null
        val until = System.currentTimeMillis() + 12_000
        var wait = 400L
        while (!closed && System.currentTimeMillis() < until) {
            try { Thread.sleep(wait) } catch (_: InterruptedException) { return false }
            try {
                val c = WsClient.connect(url, headers, 6000)
                ws = c
                reconnects++
                lastMeta?.let { try { c.sendText(it) } catch (_: Exception) {} }
                return true
            } catch (e: WsClient.Refused) {
                // the room is gone / we are not allowed back: stop trying
                if (e.status in 400..499) return false
            } catch (e: Exception) {
                Log.w(TAG, "relay reconnect", e)
            }
            wait = minOf(wait * 2, 3000L)
        }
        return false
    }

    private fun finish(reason: Int) {
        if (finalReason == 0) finalReason = reason
        queue.clear()
        queue.offer(SENTINEL)
    }

    override fun receive(pk: DatagramPacket) {
        if (finalReason != 0 && queue.isEmpty()) { queue.offer(SENTINEL) }
        val d = queue.poll(200, TimeUnit.MILLISECONDS) ?: throw SocketTimeoutException()
        if (d === SENTINEL) { queue.offer(SENTINEL); throw TransportClosed(finalReason.takeIf { it != 0 } ?: MpProto.CLOSE_LOST) }
        val buf = pk.data
        if (isHost) {
            val n = minOf(d.size - 1, buf.size)
            System.arraycopy(d, 1, buf, 0, n)
            pk.length = n
            pk.address = guestAddr(d[0].toInt() and 0xFF)
            pk.port = 1
        } else {
            val n = minOf(d.size, buf.size)
            System.arraycopy(d, 0, buf, 0, n)
            pk.length = n
            pk.address = HOST_ADDR
            pk.port = 1
        }
    }

    private fun frame(dest: Int, data: ByteArray, len: Int) {
        val c = ws ?: return
        try {
            synchronized(olock) {
                if (isHost) {
                    out[0] = dest.toByte()
                    System.arraycopy(data, 0, out, 1, len)
                    c.sendBinary(out, 0, len + 1)
                } else c.sendBinary(data, 0, len)
            }
            lastSend = System.currentTimeMillis()
        } catch (_: Exception) {
            // the reader notices the broken socket and reconnects
        }
    }

    override fun send(data: ByteArray, len: Int, addr: InetAddress, port: Int) {
        if (closed || len > MpProto.MAX_PACKET) return
        if (isHost) { val id = idOf(addr); if (id in 1..250) frame(id, data, len) }
        else if (addr == HOST_ADDR) frame(0, data, len)
    }

    override fun sendAll(data: ByteArray, len: Int) {
        if (closed || !isHost || len > MpProto.MAX_PACKET) return
        frame(255, data, len)
    }

    override fun tick() {
        // keep NAT / proxies from dropping a quiet socket; the server answers "pong" without waking the room
        if (System.currentTimeMillis() - lastSend > 20_000) {
            lastSend = System.currentTimeMillis()
            try { ws?.sendText("ping") } catch (_: Exception) {}
        }
    }

    override fun kick(addr: InetAddress) {
        val id = idOf(addr)
        if (isHost && id > 0) try { ws?.sendText("{\"t\":\"kick\",\"c\":$id}") } catch (_: Exception) {}
    }

    override fun publish(meta: String) {
        if (!isHost) return
        lastMeta = meta
        try { ws?.sendText(meta) } catch (_: Exception) {}
    }

    override fun close() {
        if (closed) return
        closed = true
        val c = ws
        try { if (isHost) c?.sendText("{\"t\":\"bye\"}") } catch (_: Exception) {}
        try { c?.close(1000) } catch (_: Exception) {}
        queue.offer(SENTINEL)
    }

    /** test hook: the network drops without a goodbye */
    internal fun simulateDrop() { ws?.abort() }
}
