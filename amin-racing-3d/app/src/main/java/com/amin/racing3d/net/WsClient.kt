package com.amin.racing3d.net

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Minimal WebSocket client (RFC 6455) on a plain java.net socket – no libraries, so the APK stays
 * small. Enough for the online rooms: binary + text messages, ping / pong, close codes.
 * [connect] blocks (call it off the UI thread); [read] blocks until the next message.
 */
class WsClient private constructor(private val sock: Socket) {
    private val inp: InputStream = BufferedInputStream(sock.getInputStream(), 16 * 1024)
    private val out: OutputStream = sock.getOutputStream()
    private val rnd = SecureRandom()
    private val wlock = Object()
    @Volatile var closed = false; private set
    /** close code sent by the server (1006 = connection lost without a close frame) */
    @Volatile var closeCode = 0; private set

    /** HTTP status of a refused upgrade, with the server's JSON body (error code + Persian / English message) */
    class Refused(val status: Int, val body: String) : IOException("HTTP $status")

    sealed class Msg {
        class Binary(val data: ByteArray) : Msg()
        class Text(val text: String) : Msg()
    }

    companion object {
        private const val MAX_MESSAGE = 64 * 1024
        private const val GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

        /** [url] is ws:// or wss://. Throws [Refused] when the server answers without upgrading. */
        fun connect(url: String, headers: Map<String, String>, timeoutMs: Int = 10_000): WsClient {
            val u = URI(url)
            val tls = when (u.scheme) { "wss" -> true; "ws" -> false; else -> throw IOException("scheme") }
            val host = u.host ?: throw IOException("host")
            val port = if (u.port > 0) u.port else if (tls) 443 else 80
            val raw = Socket()
            raw.tcpNoDelay = true
            raw.connect(InetSocketAddress(host, port), timeoutMs)
            val s: Socket = if (tls) {
                val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, port, true) as SSLSocket
                ssl.useClientMode = true
                // hostname check (the default factory only checks the chain)
                val p = ssl.sslParameters
                p.endpointIdentificationAlgorithm = "HTTPS"
                ssl.sslParameters = p
                ssl.soTimeout = timeoutMs
                ssl.startHandshake()
                ssl
            } else raw
            s.soTimeout = timeoutMs
            try {
                val keyBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
                val key = Base64.getEncoder().encodeToString(keyBytes)
                val path = (u.rawPath ?: "/").ifEmpty { "/" } + (u.rawQuery?.let { "?$it" } ?: "")
                val sb = StringBuilder()
                sb.append("GET ").append(path).append(" HTTP/1.1\r\n")
                sb.append("Host: ").append(host).append(if ((tls && port != 443) || (!tls && port != 80)) ":$port" else "").append("\r\n")
                sb.append("Upgrade: websocket\r\nConnection: Upgrade\r\n")
                sb.append("Sec-WebSocket-Key: ").append(key).append("\r\n")
                sb.append("Sec-WebSocket-Version: 13\r\n")
                for ((k, v) in headers) if (k.none { it == '\r' || it == '\n' } && v.none { it == '\r' || it == '\n' }) sb.append(k).append(": ").append(v).append("\r\n")
                sb.append("\r\n")
                s.getOutputStream().write(sb.toString().toByteArray(Charsets.UTF_8))
                s.getOutputStream().flush()
                val c = WsClient(s)
                val head = c.readHead()
                val lines = head.split("\r\n")
                val status = lines.firstOrNull()?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: 0
                val hdr = HashMap<String, String>()
                for (l in lines.drop(1)) { val i = l.indexOf(':'); if (i > 0) hdr[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim() }
                if (status != 101) {
                    val len = hdr["content-length"]?.toIntOrNull()?.coerceIn(0, 8192) ?: 0
                    val body = ByteArray(len)
                    var n = 0
                    try { while (n < len) { val r = c.inp.read(body, n, len - n); if (r < 0) break; n += r } } catch (_: IOException) {}
                    try { s.close() } catch (_: Exception) {}
                    throw Refused(status, String(body, 0, n, Charsets.UTF_8))
                }
                val expect = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + GUID).toByteArray()))
                if (hdr["sec-websocket-accept"] != expect) throw IOException("bad handshake")
                s.soTimeout = 0
                return c
            } catch (e: Exception) {
                try { s.close() } catch (_: Exception) {}
                throw e
            }
        }
    }

    private fun readHead(): String {
        val b = ByteArrayOutputStream()
        var last4 = 0
        while (true) {
            val c = inp.read()
            if (c < 0) throw EOFException("handshake")
            b.write(c)
            last4 = (last4 shl 8) or c
            if (last4 == 0x0D0A0D0A) break
            if (b.size() > 16 * 1024) throw IOException("header too large")
        }
        return b.toString("UTF-8")
    }

    /** read timeout for [read]; 0 = wait forever */
    fun setReadTimeout(ms: Int) { try { sock.soTimeout = ms } catch (_: Exception) {} }

    fun sendBinary(data: ByteArray, off: Int = 0, len: Int = data.size) = frame(0x2, data, off, len)
    fun sendText(s: String) { val b = s.toByteArray(Charsets.UTF_8); frame(0x1, b, 0, b.size) }

    private fun frame(op: Int, data: ByteArray, off: Int, len: Int) {
        if (closed) throw IOException("closed")
        val hdr = ByteArray(14)
        var n = 0
        hdr[n++] = (0x80 or op).toByte()
        when {
            len < 126 -> hdr[n++] = (0x80 or len).toByte()
            len < 65536 -> { hdr[n++] = (0x80 or 126).toByte(); hdr[n++] = (len ushr 8).toByte(); hdr[n++] = len.toByte() }
            else -> { hdr[n++] = (0x80 or 127).toByte(); for (i in 7 downTo 0) hdr[n++] = (len.toLong() ushr (8 * i)).toByte() }
        }
        val mask = ByteArray(4).also { rnd.nextBytes(it) }
        System.arraycopy(mask, 0, hdr, n, 4); n += 4
        val body = ByteArray(n + len)
        System.arraycopy(hdr, 0, body, 0, n)
        for (i in 0 until len) body[n + i] = (data[off + i].toInt() xor mask[i and 3].toInt()).toByte()
        synchronized(wlock) { out.write(body); out.flush() }
    }

    private fun readFully(b: ByteArray, len: Int) {
        var n = 0
        while (n < len) { val r = inp.read(b, n, len - n); if (r < 0) throw EOFException(); n += r }
    }

    /** next data message; null when the connection is closed ([closeCode] says why). */
    fun read(): Msg? {
        var acc: ByteArrayOutputStream? = null
        var accOp = 0
        try {
            while (!closed) {
                val b0 = inp.read()
                if (b0 < 0) throw EOFException()
                val b1 = inp.read()
                if (b1 < 0) throw EOFException()
                val fin = b0 and 0x80 != 0
                val op = b0 and 0x0F
                var len = (b1 and 0x7F).toLong()
                if (len == 126L) { len = ((inp.read() shl 8) or inp.read()).toLong() }
                else if (len == 127L) { len = 0; repeat(8) { len = (len shl 8) or inp.read().toLong() } }
                if (len < 0 || len > MAX_MESSAGE) throw IOException("frame too large")
                val masked = b1 and 0x80 != 0
                val mk = ByteArray(4)
                if (masked) readFully(mk, 4)
                val payload = ByteArray(len.toInt())
                readFully(payload, payload.size)
                if (masked) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mk[i and 3].toInt()).toByte()
                when (op) {
                    0x8 -> {
                        closeCode = if (payload.size >= 2) ((payload[0].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF) else 1005
                        try { frame(0x8, payload, 0, minOf(payload.size, 2)) } catch (_: Exception) {}
                        shutdown()
                        return null
                    }
                    0x9 -> { try { frame(0xA, payload, 0, payload.size) } catch (_: Exception) {} }
                    0xA -> {}
                    0x0, 0x1, 0x2 -> {
                        if (op != 0) { acc = ByteArrayOutputStream(); accOp = op }
                        val a = acc ?: throw IOException("continuation")
                        a.write(payload)
                        if (a.size() > MAX_MESSAGE) throw IOException("message too large")
                        if (fin) {
                            val data = a.toByteArray()
                            return if (accOp == 0x1) Msg.Text(String(data, Charsets.UTF_8)) else Msg.Binary(data)
                        }
                    }
                    else -> throw IOException("opcode $op")
                }
            }
        } catch (e: java.net.SocketTimeoutException) {
            throw e
        } catch (e: IOException) {
            if (closeCode == 0) closeCode = 1006
            shutdown()
        }
        return null
    }

    /** polite close (code 1000) */
    fun close(code: Int = 1000) {
        if (closed) return
        try { frame(0x8, byteArrayOf((code ushr 8).toByte(), code.toByte()), 0, 2) } catch (_: Exception) {}
        if (closeCode == 0) closeCode = code
        shutdown()
    }

    /** test hook: drop the connection without a close frame */
    internal fun abort() = shutdown()

    private fun shutdown() {
        closed = true
        try { sock.close() } catch (_: Exception) {}
    }
}
