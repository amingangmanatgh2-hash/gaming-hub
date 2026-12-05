// JVM stand-ins for the few Android classes the network layer touches (test only, never shipped).
@file:Suppress("unused", "UNUSED_PARAMETER")
package android.os

import java.util.concurrent.Executors

class Looper private constructor() {
    companion object { private val MAIN = Looper(); @JvmStatic fun getMainLooper(): Looper = MAIN }
}

/** one "main" thread running posted callbacks in order, like the UI thread */
open class Handler(looper: Looper) {
    companion object { val MAIN = Executors.newSingleThreadExecutor { r -> Thread(r, "main").also { it.isDaemon = true } } }
    fun post(r: Runnable): Boolean { MAIN.execute(r); return true }
    fun postDelayed(r: Runnable, ms: Long): Boolean { MAIN.execute { Thread.sleep(ms); r.run() }; return true }
    fun removeCallbacks(r: Runnable) {}
}

object SystemClock { @JvmStatic fun elapsedRealtime(): Long = System.nanoTime() / 1_000_000L }
