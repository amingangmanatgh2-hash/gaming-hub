package com.amin.robloxbooster.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

enum class NetType { WIFI, MOBILE, ETHERNET, OTHER, NONE }

data class NetStatus(
    val connected: Boolean = false,
    val type: NetType = NetType.NONE,
    val validated: Boolean = false,
    val metered: Boolean = true
)

data class PingResult(
    val host: String,
    val sent: Int,
    val received: Int,
    val samplesMs: List<Float>,
    val avgMs: Float?,
    val minMs: Float?,
    val maxMs: Float?,
    val lossPct: Int,
    val viaIcmp: Boolean
) {
    companion object {
        fun error(host: String) = PingResult(
            host, 0, 0, emptyList(), null, null, null, 100, false
        )
    }
}

data class SpeedResult(
    val bytes: Long,
    val seconds: Double,
    val mbps: Double
)

data class DnsEntry(
    val host: String,
    val addresses: List<String>,
    val ms: Double,
    val ok: Boolean
)

/** Live connectivity from the platform NetworkCallback — no polling. */
fun connectivityFlow(context: Context): Flow<NetStatus> = callbackFlow {
    val cm = context.getSystemService(ConnectivityManager::class.java)

    fun snapshot(): NetStatus {
        if (cm == null) return NetStatus()
        val network: Network = cm.activeNetwork ?: return NetStatus()
        val caps = cm.getNetworkCapabilities(network) ?: return NetStatus()
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val type = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetType.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetType.MOBILE
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetType.ETHERNET
            else -> NetType.OTHER
        }
        return NetStatus(
            connected = hasInternet,
            type = if (hasInternet || validated) type else NetType.NONE,
            validated = validated,
            metered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED).not()
        )
    }

    trySend(snapshot())
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { trySend(snapshot()) }
        override fun onLost(network: Network) { trySend(snapshot()) }
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            trySend(snapshot())
        }
    }
    try {
        cm?.registerDefaultNetworkCallback(callback)
    } catch (e: Exception) {
        close(e)
    }
    awaitClose {
        try { cm?.unregisterNetworkCallback(callback) } catch (_: Exception) { }
    }
}.distinctUntilChanged().flowOn(Dispatchers.Main.immediate)

/**
 * Real round-trip measurement.
 * 1) ICMP via the system `ping` binary (works on most devices without root).
 * 2) Fallback: TCP connect timing to host:port when ICMP is blocked.
 */
suspend fun pingHost(host: String, count: Int = 4, timeoutSec: Int = 2): PingResult =
    withContext(Dispatchers.IO) {
        val samples = mutableListOf<Float>()
        var sent = count
        var received = 0
        var viaIcmp = true
        try {
            val process = ProcessBuilder(
                "ping", "-c", count.toString(), "-W", timeoutSec.toString(), host
            ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            process.waitFor()
            Regex("time=([0-9.]+)").findAll(output).forEach { m ->
                m.groupValues[1].toFloatOrNull()?.let { samples.add(it) }
            }
            Regex("(\\d+) packets transmitted").find(output)?.let {
                sent = it.groupValues[1].toIntOrNull() ?: count
            }
            Regex("(\\d+) received").find(output)?.let {
                received = it.groupValues[1].toIntOrNull() ?: samples.size
            }
            if (samples.isNotEmpty() && received == 0) received = samples.size
        } catch (_: Exception) {
            viaIcmp = false
            sent = count
            received = 0
            repeat(count) {
                val t = tcpConnectMs(host, 443, timeoutSec * 1000)
                if (t != null) {
                    samples.add(t)
                    received++
                }
            }
        }
        val loss = if (sent > 0) ((sent - received) * 100) / sent else 100
        PingResult(
            host = host,
            sent = sent,
            received = received,
            samplesMs = samples,
            avgMs = samples.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
            minMs = samples.minOrNull(),
            maxMs = samples.maxOrNull(),
            lossPct = loss.coerceIn(0, 100),
            viaIcmp = viaIcmp
        )
    }

private fun tcpConnectMs(host: String, port: Int, timeoutMs: Int): Float? = try {
    Socket().use { socket ->
        val t0 = System.nanoTime()
        socket.connect(InetSocketAddress(host, port), timeoutMs)
        ((System.nanoTime() - t0) / 1_000_000.0).toFloat()
    }
} catch (_: Exception) {
    null
}

/** Download throughput against Cloudflare's public speed endpoint. */
suspend fun measureDownload(bytes: Long = 12_000_000L): SpeedResult =
    withContext(Dispatchers.IO) {
        val url = URL("https://speed.cloudflare.com/__down?bytes=$bytes")
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = true
            val t0 = System.nanoTime()
            conn.connect()
            var total = 0L
            val buf = ByteArray(32 * 1024)
            conn.inputStream.use { input ->
                while (total < bytes) {
                    val r = input.read(buf)
                    if (r <= 0) break
                    total += r
                }
            }
            val seconds = (System.nanoTime() - t0) / 1e9
            val mbps = if (seconds > 0) (total * 8.0) / seconds / 1_000_000.0 else 0.0
            SpeedResult(total, seconds, mbps)
        } finally {
            conn.disconnect()
        }
    }

/** Upload throughput (POSTs a fixed payload to the same public endpoint). */
suspend fun measureUpload(bytes: Long = 5_000_000L): SpeedResult =
    withContext(Dispatchers.IO) {
        val url = URL("https://speed.cloudflare.com/__up")
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(bytes)
            val payload = ByteArray(64 * 1024) { (it % 251).toByte() }
            val t0 = System.nanoTime()
            conn.outputStream.use { out ->
                var written = 0L
                while (written < bytes) {
                    val chunk = minOf(payload.size.toLong(), bytes - written).toInt()
                    out.write(payload, 0, chunk)
                    written += chunk
                }
                out.flush()
            }
            // Force the request to complete so timing includes the handshake.
            val code = conn.responseCode
            if (code !in 200..399) throw IllegalStateException("HTTP $code")
            val seconds = (System.nanoTime() - t0) / 1e9
            val mbps = if (seconds > 0) (bytes * 8.0) / seconds / 1_000_000.0 else 0.0
            SpeedResult(bytes, seconds, mbps)
        } finally {
            conn.disconnect()
        }
    }

/** DNS resolution timing with real returned addresses. */
suspend fun resolveHost(host: String): DnsEntry =
    withContext(Dispatchers.IO) {
        try {
            val t0 = System.nanoTime()
            val addrs = InetAddress.getAllByName(host)
            val ms = (System.nanoTime() - t0) / 1e6
            DnsEntry(
                host = host,
                addresses = addrs.map { it.hostAddress ?: "?" }.distinct().take(4),
                ms = ms,
                ok = true
            )
        } catch (e: Exception) {
            DnsEntry(host, emptyList(), 0.0, ok = false)
        }
    }
