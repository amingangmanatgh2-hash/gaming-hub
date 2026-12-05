@file:Suppress("unused", "UNUSED_PARAMETER")
package android.net.wifi
class WifiManager {
    inner class MulticastLock { fun setReferenceCounted(b: Boolean) {}; fun acquire() {}; fun release() {} }
    fun createMulticastLock(tag: String): MulticastLock = MulticastLock()
}
