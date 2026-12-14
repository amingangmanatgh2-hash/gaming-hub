// JVM stand-ins for the Android classes the account / save code touches (test only, never shipped).
// They are compiled on their own and put BEFORE android.jar on the runtime class path.
@file:Suppress("unused", "UNUSED_PARAMETER")
package android.os

import java.util.concurrent.LinkedBlockingQueue

class Looper private constructor() {
    companion object { private val MAIN = Looper(); @JvmStatic fun getMainLooper(): Looper = MAIN }
}

/** callbacks posted to the "main thread" are queued; the test drains them with Handler.QUEUE.take() */
open class Handler(looper: Looper) {
    companion object { @JvmField val QUEUE = LinkedBlockingQueue<Runnable>() }
    fun post(r: Runnable): Boolean { QUEUE.put(r); return true }
    fun postDelayed(r: Runnable, ms: Long): Boolean { QUEUE.put(r); return true }
    fun removeCallbacks(r: Runnable) {}
    fun removeCallbacksAndMessages(o: Any?) {}
}

object Build { @JvmField val MODEL: String = "JVM-test" }
object SystemClock { @JvmStatic fun elapsedRealtime(): Long = System.nanoTime() / 1_000_000L }
