// Minimal JVM re-implementation of Android's built-in org.json (same method signatures and the same
// lenient opt*/get* conversions), so the real game code can run in the JVM account test.
// Test only, never shipped (the APK uses the platform's org.json).
@file:Suppress("unused", "MemberVisibilityCanBePrivate")
package org.json

class JSONException(msg: String) : Exception(msg)

private object Null { override fun toString() = "null"; override fun equals(other: Any?) = other === this || other == null; override fun hashCode() = 0 }

private fun wrapNum(n: Any?): Any? = when (n) {
    is Float -> n.toDouble()
    is Short -> n.toInt()
    is Byte -> n.toInt()
    null -> JSONObject.NULL
    else -> n
}
private fun toBool(v: Any?): Boolean? = when (v) { is Boolean -> v; is String -> when (v.lowercase()) { "true" -> true; "false" -> false; else -> null }; else -> null }
private fun toDouble(v: Any?): Double? = when (v) { is Number -> v.toDouble(); is String -> v.trim().toDoubleOrNull(); else -> null }
private fun toInt(v: Any?): Int? = when (v) { is Int -> v; is Number -> v.toInt(); is String -> v.trim().toDoubleOrNull()?.toInt(); else -> null }
private fun toLong(v: Any?): Long? = when (v) { is Long -> v; is Int -> v.toLong(); is Number -> v.toLong(); is String -> v.trim().let { it.toLongOrNull() ?: it.toDoubleOrNull()?.toLong() }; else -> null }
private fun toStr(v: Any?): String? = if (v == null) null else if (v is String) v else write(v)

private fun jq(s: String): String {
    val b = StringBuilder("\"")
    for (c in s) when (c) {
        '"' -> b.append("\\\""); '\\' -> b.append("\\\\"); '\n' -> b.append("\\n"); '\r' -> b.append("\\r"); '\t' -> b.append("\\t")
        '\b' -> b.append("\\b"); '\u000c' -> b.append("\\f")
        else -> if (c < ' ') b.append(String.format("\\u%04x", c.code)) else b.append(c)
    }
    return b.append('"').toString()
}
private fun write(v: Any?): String = when (v) {
    null, JSONObject.NULL -> "null"
    is String -> jq(v)
    is Double -> if (v.isFinite() && v == Math.floor(v) && Math.abs(v) < 1e15) v.toLong().toString() else v.toString()
    is Number, is Boolean -> v.toString()
    is JSONObject -> v.toString()
    is JSONArray -> v.toString()
    else -> jq(v.toString())
}

private class Parser(val s: String) {
    var i = 0
    fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
    fun fail(m: String): Nothing = throw JSONException("$m at $i")
    fun value(): Any {
        ws(); if (i >= s.length) fail("end of input")
        return when (val c = s[i]) {
            '{' -> obj()
            '[' -> arr()
            '"' -> str()
            't' -> lit("true", true); 'f' -> lit("false", false); 'n' -> lit("null", JSONObject.NULL)
            else -> if (c == '-' || c.isDigit()) num() else fail("unexpected '$c'")
        }
    }
    fun lit(w: String, v: Any): Any { if (!s.startsWith(w, i)) fail("bad literal"); i += w.length; return v }
    fun num(): Any {
        val st = i
        while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
        val t = s.substring(st, i)
        if (!t.contains('.') && !t.contains('e') && !t.contains('E')) {
            t.toLongOrNull()?.let { return if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else it }
        }
        return t.toDoubleOrNull() ?: fail("bad number")
    }
    fun str(): String {
        i++; val b = StringBuilder()
        while (true) {
            if (i >= s.length) fail("unterminated string")
            val c = s[i++]
            when (c) {
                '"' -> return b.toString()
                '\\' -> {
                    val e = s[i++]
                    when (e) {
                        'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r'); 'b' -> b.append('\b'); 'f' -> b.append('\u000c')
                        'u' -> { b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        else -> b.append(e)
                    }
                }
                else -> b.append(c)
            }
        }
    }
    fun obj(): JSONObject {
        i++; val o = JSONObject(); ws()
        if (i < s.length && s[i] == '}') { i++; return o }
        while (true) {
            ws(); if (i >= s.length || s[i] != '"') fail("expected key")
            val k = str(); ws(); if (i >= s.length || s[i] != ':') fail("expected :"); i++
            o.map[k] = value(); ws()
            if (i >= s.length) fail("unterminated object")
            when (s[i++]) { ',' -> {}; '}' -> return o; else -> fail("expected , or }") }
        }
    }
    fun arr(): JSONArray {
        i++; val a = JSONArray(); ws()
        if (i < s.length && s[i] == ']') { i++; return a }
        while (true) {
            a.list.add(value()); ws()
            if (i >= s.length) fail("unterminated array")
            when (s[i++]) { ',' -> {}; ']' -> return a; else -> fail("expected , or ]") }
        }
    }
}

class JSONObject() {
    internal val map = LinkedHashMap<String, Any>()

    constructor(json: String) : this() {
        val p = Parser(json); val v = p.value()
        if (v !is JSONObject) throw JSONException("not an object")
        map.putAll(v.map)
    }
    constructor(m: Map<*, *>) : this() { for ((k, v) in m) map[k.toString()] = wrapNum(v)!! }

    companion object {
        @JvmField val NULL: Any = Null
        @JvmStatic fun quote(s: String?): String = jq(s ?: "")
        @JvmStatic fun numberToString(n: Number): String = write(n)
    }

    fun length(): Int = map.size
    fun put(name: String, value: Boolean): JSONObject { map[name] = value; return this }
    fun put(name: String, value: Double): JSONObject { map[name] = value; return this }
    fun put(name: String, value: Int): JSONObject { map[name] = value; return this }
    fun put(name: String, value: Long): JSONObject { map[name] = value; return this }
    fun put(name: String, value: Any?): JSONObject { if (value == null) map.remove(name) else map[name] = wrapNum(value)!!; return this }
    fun putOpt(name: String?, value: Any?): JSONObject { if (name != null && value != null) put(name, value); return this }
    fun accumulate(name: String, value: Any?): JSONObject = put(name, value)
    fun remove(name: String?): Any? = map.remove(name)
    fun isNull(name: String?): Boolean { val v = map[name]; return v == null || v === NULL }
    fun has(name: String?): Boolean = map.containsKey(name)
    fun opt(name: String?): Any? = map[name]
    fun get(name: String): Any = map[name] ?: throw JSONException("No value for $name")
    fun getBoolean(name: String): Boolean = toBool(get(name)) ?: throw JSONException("not a boolean: $name")
    fun optBoolean(name: String?): Boolean = optBoolean(name, false)
    fun optBoolean(name: String?, fallback: Boolean): Boolean = toBool(opt(name)) ?: fallback
    fun getDouble(name: String): Double = toDouble(get(name)) ?: throw JSONException("not a double: $name")
    fun optDouble(name: String?): Double = optDouble(name, Double.NaN)
    fun optDouble(name: String?, fallback: Double): Double = toDouble(opt(name)) ?: fallback
    fun getInt(name: String): Int = toInt(get(name)) ?: throw JSONException("not an int: $name")
    fun optInt(name: String?): Int = optInt(name, 0)
    fun optInt(name: String?, fallback: Int): Int = toInt(opt(name)) ?: fallback
    fun getLong(name: String): Long = toLong(get(name)) ?: throw JSONException("not a long: $name")
    fun optLong(name: String?): Long = optLong(name, 0L)
    fun optLong(name: String?, fallback: Long): Long = toLong(opt(name)) ?: fallback
    fun getString(name: String): String = toStr(get(name))!!
    fun optString(name: String?): String = toStr(opt(name)) ?: ""
    fun optString(name: String?, fallback: String?): String? = toStr(opt(name)) ?: fallback
    fun getJSONArray(name: String): JSONArray = get(name) as? JSONArray ?: throw JSONException("not an array: $name")
    fun optJSONArray(name: String?): JSONArray? = opt(name) as? JSONArray
    fun getJSONObject(name: String): JSONObject = get(name) as? JSONObject ?: throw JSONException("not an object: $name")
    fun optJSONObject(name: String?): JSONObject? = opt(name) as? JSONObject
    fun keys(): MutableIterator<String> = ArrayList(map.keys).iterator()
    fun names(): JSONArray? = if (map.isEmpty()) null else JSONArray(map.keys)
    override fun toString(): String = map.entries.joinToString(",", "{", "}") { jq(it.key) + ":" + write(it.value) }
    fun toString(indent: Int): String = toString()
}

class JSONArray() {
    internal val list = ArrayList<Any>()

    constructor(json: String) : this() {
        val v = Parser(json).value()
        if (v !is JSONArray) throw JSONException("not an array")
        list.addAll(v.list)
    }
    constructor(c: Collection<*>?) : this() { c?.forEach { list.add(wrapNum(it)!!) } }

    fun length(): Int = list.size
    fun put(value: Boolean): JSONArray { list.add(value); return this }
    fun put(value: Double): JSONArray { list.add(value); return this }
    fun put(value: Int): JSONArray { list.add(value); return this }
    fun put(value: Long): JSONArray { list.add(value); return this }
    fun put(value: Any?): JSONArray { list.add(wrapNum(value)!!); return this }
    fun put(index: Int, value: Any?): JSONArray { while (list.size <= index) list.add(JSONObject.NULL); list[index] = wrapNum(value)!!; return this }
    fun isNull(index: Int): Boolean { val v = opt(index); return v == null || v === JSONObject.NULL }
    fun get(index: Int): Any = list.getOrNull(index) ?: throw JSONException("Index $index out of range")
    fun opt(index: Int): Any? = list.getOrNull(index)
    fun remove(index: Int): Any? = if (index in list.indices) list.removeAt(index) else null
    fun getBoolean(index: Int): Boolean = toBool(get(index)) ?: throw JSONException("not a boolean")
    fun optBoolean(index: Int): Boolean = optBoolean(index, false)
    fun optBoolean(index: Int, fallback: Boolean): Boolean = toBool(opt(index)) ?: fallback
    fun getDouble(index: Int): Double = toDouble(get(index)) ?: throw JSONException("not a double")
    fun optDouble(index: Int): Double = optDouble(index, Double.NaN)
    fun optDouble(index: Int, fallback: Double): Double = toDouble(opt(index)) ?: fallback
    fun getInt(index: Int): Int = toInt(get(index)) ?: throw JSONException("not an int")
    fun optInt(index: Int): Int = optInt(index, 0)
    fun optInt(index: Int, fallback: Int): Int = toInt(opt(index)) ?: fallback
    fun getLong(index: Int): Long = toLong(get(index)) ?: throw JSONException("not a long")
    fun optLong(index: Int): Long = optLong(index, 0L)
    fun optLong(index: Int, fallback: Long): Long = toLong(opt(index)) ?: fallback
    fun getString(index: Int): String = toStr(get(index))!!
    fun optString(index: Int): String = toStr(opt(index)) ?: ""
    fun optString(index: Int, fallback: String?): String? = toStr(opt(index)) ?: fallback
    fun getJSONArray(index: Int): JSONArray = get(index) as? JSONArray ?: throw JSONException("not an array")
    fun optJSONArray(index: Int): JSONArray? = opt(index) as? JSONArray
    fun getJSONObject(index: Int): JSONObject = get(index) as? JSONObject ?: throw JSONException("not an object")
    fun optJSONObject(index: Int): JSONObject? = opt(index) as? JSONObject
    fun join(sep: String): String = list.joinToString(sep) { write(it) }
    override fun toString(): String = list.joinToString(",", "[", "]") { write(it) }
    fun toString(indent: Int): String = toString()
}
