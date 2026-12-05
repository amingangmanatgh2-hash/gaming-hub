@file:Suppress("unused", "UNUSED_PARAMETER")
package android.util
object Log { @JvmStatic fun w(t: String, m: String, e: Throwable): Int { println("W/$t: $m $e"); return 0 } }
