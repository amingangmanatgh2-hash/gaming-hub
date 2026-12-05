@file:Suppress("unused", "UNUSED_PARAMETER")
package android.content
abstract class Context {
    companion object { const val WIFI_SERVICE = "wifi" }
    abstract val applicationContext: Context
    abstract fun getSystemService(name: String): Any?
}
