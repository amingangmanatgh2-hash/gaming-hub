@file:Suppress("unused", "UNUSED_PARAMETER")
package android.content

abstract class Context {
    companion object { const val MODE_PRIVATE = 0 }
    abstract fun getApplicationContext(): Context
    abstract fun getSharedPreferences(name: String, mode: Int): SharedPreferences
}

interface SharedPreferences {
    interface Editor {
        fun putString(k: String, v: String?): Editor
        fun putStringSet(k: String, v: MutableSet<String>?): Editor
        fun putInt(k: String, v: Int): Editor
        fun putLong(k: String, v: Long): Editor
        fun putFloat(k: String, v: Float): Editor
        fun putBoolean(k: String, v: Boolean): Editor
        fun remove(k: String): Editor
        fun clear(): Editor
        fun commit(): Boolean
        fun apply()
    }
    fun getAll(): MutableMap<String, *>
    fun getString(k: String, d: String?): String?
    fun getStringSet(k: String, d: MutableSet<String>?): MutableSet<String>?
    fun getInt(k: String, d: Int): Int
    fun getLong(k: String, d: Long): Long
    fun getFloat(k: String, d: Float): Float
    fun getBoolean(k: String, d: Boolean): Boolean
    fun contains(k: String): Boolean
    fun edit(): Editor
}

/** in-memory SharedPreferences with Android's typed getters (ClassCastException on a wrong type) */
class MemPrefs : SharedPreferences {
    val map = java.util.concurrent.ConcurrentHashMap<String, Any>()
    override fun getAll(): MutableMap<String, *> = HashMap(map)
    override fun getString(k: String, d: String?) = (map[k] as String?) ?: d
    @Suppress("UNCHECKED_CAST") override fun getStringSet(k: String, d: MutableSet<String>?) = (map[k] as MutableSet<String>?)?.let { HashSet(it) } ?: d
    override fun getInt(k: String, d: Int) = (map[k] as Int?) ?: d
    override fun getLong(k: String, d: Long) = (map[k] as Long?) ?: d
    override fun getFloat(k: String, d: Float) = (map[k] as Float?) ?: d
    override fun getBoolean(k: String, d: Boolean) = (map[k] as Boolean?) ?: d
    override fun contains(k: String) = map.containsKey(k)
    override fun edit(): SharedPreferences.Editor = Ed()
    inner class Ed : SharedPreferences.Editor {
        private val put = HashMap<String, Any?>(); private var clear = false
        override fun putString(k: String, v: String?) = also { put[k] = v }
        override fun putStringSet(k: String, v: MutableSet<String>?) = also { put[k] = v?.let { HashSet(it) } }
        override fun putInt(k: String, v: Int) = also { put[k] = v }
        override fun putLong(k: String, v: Long) = also { put[k] = v }
        override fun putFloat(k: String, v: Float) = also { put[k] = v }
        override fun putBoolean(k: String, v: Boolean) = also { put[k] = v }
        override fun remove(k: String) = also { put[k] = null }
        override fun clear() = also { clear = true }
        override fun commit(): Boolean { if (clear) map.clear(); for ((k, v) in put) if (v == null) map.remove(k) else map[k] = v; return true }
        override fun apply() { commit() }
    }
}

class FakeContext : Context() {
    val prefs = MemPrefs()
    override fun getApplicationContext(): Context = this
    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs
}
