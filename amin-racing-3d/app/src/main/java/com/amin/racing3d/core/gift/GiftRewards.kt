package com.amin.racing3d.core.gift

import com.amin.racing3d.core.SaveManager
import com.amin.racing3d.game.GameData
import com.amin.racing3d.game.StoryData
import org.json.JSONArray
import org.json.JSONObject

/**
 * Applies the grants of one server-confirmed redemption to the local save.
 *
 * The server decides WHAT a code gives (including random picks); the app only applies the
 * returned grant list. Everything is computed in memory and written in ONE synchronous commit
 * together with the redemption id, so a crash can never apply a reward twice or half-apply it,
 * and a replayed response (same redemption id) is ignored. Unknown grant types / ids are skipped,
 * so an older APK never crashes on a newer reward.
 */
object GiftRewards {
    const val K_APPLIED = "gift_applied"
    const val K_HISTORY = "gift_history"
    private const val MAX_HISTORY = 100

    /** one applied item for the reward summary */
    class Line(val icon: String, val fa: String, val en: String)

    class Applied(val lines: List<Line>, val alreadyApplied: Boolean)

    fun isApplied(save: SaveManager, redemptionId: String): Boolean =
        save.raw.getStringSet(K_APPLIED, emptySet())!!.contains(redemptionId)

    @Synchronized
    fun apply(save: SaveManager, redemptionId: String, code: String, at: Long, grants: JSONArray): Applied {
        val p = save.raw
        val applied = HashSet(p.getStringSet(K_APPLIED, emptySet())!!)
        if (applied.contains(redemptionId)) return Applied(emptyList(), true)

        // ---- in-memory working copy of everything a grant can touch
        var coins = p.getInt("coins", SaveManager.START_COINS).toLong().coerceIn(0L, SaveManager.MAX_COINS.toLong())
        var unlimited = p.getBoolean(SaveManager.K_UNLIMITED, false)
        var owned = p.getInt("owned_cars", 1)
        var owned2 = p.getInt(SaveManager.K_OWNED2, 0)
        fun has(id: Int) = if (id < 31) (owned and (1 shl id)) != 0 else (owned2 and (1 shl (id - 31))) != 0
        fun own(id: Int) { if (id < 31) owned = owned or (1 shl id) else owned2 = owned2 or (1 shl (id - 31)) }
        var story = p.getInt(SaveManager.K_STORY_UNLOCKED, 0)
        var envs = p.getInt("unlocked_envs", 1)
        val upg = HashMap<String, Int>()
        val temp = HashMap<String, Pair<Int, Long>>()
        fun lvl(car: Int, cat: Int) = upg["upg_${car}_$cat"] ?: p.getInt("upg_${car}_$cat", 0)
        fun setLvl(car: Int, cat: Int, v: Int) { upg["upg_${car}_$cat"] = v.coerceIn(0, GameData.MAX_UPGRADE) }
        val selected = p.getInt("selected_car", 0).coerceIn(0, GameData.cars.size - 1)
        val lines = ArrayList<Line>()
        val now = System.currentTimeMillis()

        fun carsOf(v: Any?): List<Int> = when (v) {
            "all" -> GameData.cars.indices.toList()
            "owned" -> GameData.cars.indices.filter { has(it) }
            "selected" -> listOf(selected)
            is JSONArray -> (0 until v.length()).map { v.optInt(it, -1) }.filter { it in GameData.cars.indices }
            is Number -> listOf(v.toInt()).filter { it in GameData.cars.indices }
            else -> emptyList()
        }
        fun catsOf(a: JSONArray?): List<Int> =
            if (a == null) emptyList() else (0 until a.length()).mapNotNull { GameData.UPG_KEYS[a.optString(it)] }.distinct()
        fun levelOf(v: Any?): Int = when (v) {
            "max" -> GameData.MAX_UPGRADE
            is Number -> v.toInt().coerceIn(0, GameData.MAX_UPGRADE)
            else -> -1
        }
        fun carsLabelFa(cs: List<Int>) = if (cs.size == 1) "ماشین " + carNameFa(cs[0]) else "${cs.size} ماشین"
        fun carsLabelEn(cs: List<Int>) = if (cs.size == 1) carNameEn(cs[0]) else "${cs.size} cars"

        for (i in 0 until grants.length()) {
            val g = grants.optJSONObject(i) ?: continue
            when (g.optString("g")) {
                "money" -> {
                    val a = g.optLong("amount", 0L).coerceIn(0L, SaveManager.MAX_COINS.toLong())
                    if (a > 0) {
                        coins = (coins + a).coerceAtMost(SaveManager.MAX_COINS.toLong())
                        lines += Line("💰", "${fmt(a)} سکه", "${fmt(a)} coins")
                    }
                }
                "money_unlimited" -> {
                    unlimited = true
                    lines += Line("♾", "پول نامحدود", "Unlimited money")
                }
                "cars" -> {
                    val ids = carsOf(g.optJSONArray("ids"))
                    var n = 0
                    for (id in ids) if (!has(id)) { own(id); n++ }
                    if (ids.isNotEmpty()) {
                        val myth = ids.filter { GameData.isMythic(it) }
                        val fa = if (ids.size == 1) carNameFa(ids[0]) else if (myth.size == ids.size) "${ids.size} ماشین افسانه‌ای" else "${ids.size} ماشین"
                        val en = if (ids.size == 1) carNameEn(ids[0]) else if (myth.size == ids.size) "${ids.size} mythic cars" else "${ids.size} cars"
                        lines += Line(if (myth.isNotEmpty()) "👑" else "🏎", fa + if (n == 0) " (از قبل داشتید)" else "", en + if (n == 0) " (already owned)" else "")
                    }
                }
                "missions" -> {
                    val a = g.optJSONArray("ids") ?: JSONArray()
                    var n = 0
                    for (k in 0 until a.length()) {
                        val m = a.optInt(k, -1)
                        if (m in StoryData.missions.indices && m < 31) { story = story or (1 shl m); n++ }
                    }
                    if (n > 0) lines += Line("🔓", if (n >= StoryData.missions.size) "همهٔ مراحل داستان باز شد" else "$n مرحلهٔ داستان باز شد",
                        if (n >= StoryData.missions.size) "All story missions unlocked" else "$n story missions unlocked")
                }
                "upgrade" -> {
                    val cs = carsOf(g.opt("cars")); val cats = catsOf(g.optJSONArray("cats")); val to = levelOf(g.opt("level"))
                    if (cs.isEmpty() || cats.isEmpty() || to < 0) continue
                    for (c in cs) for (cat in cats) if (lvl(c, cat) < to) setLvl(c, cat, to)
                    lines += Line("🔧", "ارتقا تا سطح $to — ${catsFa(cats)} — ${carsLabelFa(cs)}", "Upgrade to level $to — ${catsEn(cats)} — ${carsLabelEn(cs)}")
                }
                "upgrade_custom" -> {
                    val cs = carsOf(g.opt("cars")); val cats = catsOf(g.optJSONArray("cats"))
                    val from = g.optInt("from", 0).coerceIn(0, GameData.MAX_UPGRADE)
                    val to = levelOf(g.opt("to")).let { if (it < 0) GameData.MAX_UPGRADE else it }
                    val amount = g.optInt("amount", 0).coerceIn(0, GameData.MAX_UPGRADE)
                    val permanent = g.optBoolean("permanent", true)
                    val hours = g.optInt("hours", 24).coerceIn(1, 24 * 90)
                    if (cs.isEmpty() || cats.isEmpty()) continue
                    for (c in cs) for (cat in cats) {
                        val cur = lvl(c, cat)
                        // start at least at `from`, add `amount` levels (0 = straight to `to`), never above `to`
                        val base = maxOf(cur, from)
                        val target = (if (amount > 0) base + amount else to).coerceAtMost(to)
                        if (permanent) { if (target > cur) setLvl(c, cat, target) }
                        else if (target > cur) temp["${c}_$cat"] = target to (now + hours * 3_600_000L)
                    }
                    val tail = if (permanent) "" else " ($hours ساعت)"
                    lines += Line("🛠", "ارتقای سفارشی ${catsFa(cats)} تا سطح $to$tail — ${carsLabelFa(cs)}",
                        "Custom upgrade ${catsEn(cats)} up to $to${if (permanent) "" else " ($hours h)"} — ${carsLabelEn(cs)}")
                }
                "message" -> {
                    val t = g.optString("text").take(300)
                    if (t.isNotBlank()) lines += Line("💬", t, t)
                }
                "mystery" -> {
                    val title = g.optString("title").ifBlank { "جعبهٔ شانس" }
                    val label = g.optString("label")
                    val chance = g.optDouble("chance", 0.0)
                    lines += Line("🎁", "$title: " + (if (label.isNotBlank()) "«$label»" else "گزینهٔ ${g.optInt("pick") + 1}") + if (chance > 0) " (شانس ${fmtPct(chance)}٪)" else "",
                        (if (g.optString("title").isBlank()) "Mystery box" else title) + ": " + label.ifBlank { "option ${g.optInt("pick") + 1}" } + if (chance > 0) " (${fmtPct(chance)}% chance)" else "")
                }
                "everything_max" -> {
                    for (c in GameData.cars.indices) {
                        own(c)
                        for (cat in 0 until GameData.NUM_UPG) setLvl(c, cat, GameData.MAX_UPGRADE)
                    }
                    for (m in StoryData.missions.indices) if (m < 31) story = story or (1 shl m)
                    for (e in GameData.envs.indices) if (e < 31) envs = envs or (1 shl e)
                    unlimited = true
                    lines += Line("⭐", "همه‌چیز حداکثر: همهٔ ماشین‌ها، ارتقاها، مراحل، نقشه‌ها و پول نامحدود",
                        "EVERYTHING MAX: all cars, upgrades, missions, maps and unlimited money")
                }
            }
        }

        // ---- one atomic commit: rewards + "this redemption is applied" + history entry
        val e = p.edit()
        e.putInt("coins", coins.toInt())
        e.putBoolean(SaveManager.K_UNLIMITED, unlimited)
        e.putInt("owned_cars", owned)
        e.putInt(SaveManager.K_OWNED2, owned2)
        e.putInt(SaveManager.K_STORY_UNLOCKED, story)
        e.putInt("unlocked_envs", envs)
        for ((k, v) in upg) e.putInt(k, v)
        for ((k, v) in temp) { e.putInt("tupg_$k", v.first); e.putLong("tupg_until_$k", v.second) }
        applied.add(redemptionId)
        e.putStringSet(K_APPLIED, applied)
        e.putString(K_HISTORY, appendHistory(p.getString(K_HISTORY, "[]") ?: "[]", redemptionId, code, at, lines))
        e.commit()
        return Applied(lines, false)
    }

    class HistoryItem(val id: String, val code: String, val at: Long, val lines: List<Line>)

    fun history(save: SaveManager): List<HistoryItem> {
        val out = ArrayList<HistoryItem>()
        val a = try { JSONArray(save.raw.getString(K_HISTORY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val ls = o.optJSONArray("l") ?: JSONArray()
            out += HistoryItem(o.optString("id"), o.optString("code"), o.optLong("at"),
                (0 until ls.length()).mapNotNull { k -> ls.optJSONObject(k)?.let { Line(it.optString("i"), it.optString("fa"), it.optString("en")) } })
        }
        return out.sortedByDescending { it.at }
    }

    private fun appendHistory(json: String, id: String, code: String, at: Long, lines: List<Line>): String {
        val a = try { JSONArray(json) } catch (_: Exception) { JSONArray() }
        val o = JSONObject().put("id", id).put("code", code).put("at", at)
        val ls = JSONArray()
        for (l in lines) ls.put(JSONObject().put("i", l.icon).put("fa", l.fa).put("en", l.en))
        o.put("l", ls)
        a.put(o)
        val start = maxOf(0, a.length() - MAX_HISTORY)
        val trimmed = JSONArray()
        for (i in start until a.length()) trimmed.put(a.get(i))
        return trimmed.toString()
    }

    private fun fmt(v: Long) = String.format(java.util.Locale.US, "%,d", v)
    private fun fmtPct(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else String.format(java.util.Locale.US, "%.1f", v)

    private val CAT_FA = mapOf(GameData.UPG_ENGINE to "موتور", GameData.UPG_ACCEL to "شتاب", GameData.UPG_SPEED to "حداکثر سرعت",
        GameData.UPG_HANDLING to "فرمان‌پذیری", GameData.UPG_BRAKES to "ترمز", GameData.UPG_SUSPENSION to "تعلیق",
        GameData.UPG_TIRES to "لاستیک", GameData.UPG_NITRO to "نیترو")
    private val CAT_EN = mapOf(GameData.UPG_ENGINE to "engine", GameData.UPG_ACCEL to "acceleration", GameData.UPG_SPEED to "top speed",
        GameData.UPG_HANDLING to "handling", GameData.UPG_BRAKES to "braking", GameData.UPG_SUSPENSION to "suspension",
        GameData.UPG_TIRES to "tires", GameData.UPG_NITRO to "nitro")
    private fun catsFa(c: List<Int>) = if (c.size >= GameData.NUM_UPG) "همهٔ بخش‌ها" else c.joinToString("، ") { CAT_FA[it] ?: "?" }
    private fun catsEn(c: List<Int>) = if (c.size >= GameData.NUM_UPG) "all parts" else c.joinToString(", ") { CAT_EN[it] ?: "?" }

    private val MYTH_FA = arrayOf("سیمرغ", "رخش", "تندر", "توفان", "شاهین", "زاگرس", "ققنوس", "هما", "اژدها", "شبدیز", "کاوه", "دماوند", "تیر", "آرش", "جمشید")
    private val MYTH_EN = arrayOf("Simorgh", "Rakhsh", "Tondar", "Toofan", "Shahin", "Zagros", "Ghoghnoos", "Homa", "Azhdaha", "Shabdiz", "Kaveh", "Damavand", "Tir", "Arash", "Jamshid")
    private val REG_FA = arrayOf("اسپرت", "ماسل", "شاسی‌بلند", "سوپرکار", "کلاسیک", "سدان", "وانت", "آفرود", "پلیس", "مسابقه‌ای", "هاچبک رالی", "برقی GT", "تاکسی", "کوپه دریفت")
    private val REG_EN = arrayOf("Sports", "Muscle", "SUV", "Hypercar", "Classic", "Sedan", "Pickup", "Off-road", "Police", "Race car", "Rally hatch", "Electric GT", "Taxi", "Drift coupe")
    private val IR_FA = arrayOf("۲۰۶ اسپرت", "پراید ۱۳۱", "پیکان جوانان", "سمند سورن", "پارس ELX", "وانت زامیاد")
    private val IR_EN = arrayOf("206 Sport", "Pride 131", "Peykan Javanan", "Samand Soren", "Pars ELX", "Zamyad Pickup")
    fun carNameFa(id: Int) = if (GameData.isIranian(id)) IR_FA[id - GameData.IRANIAN_BASE] else if (GameData.isMythic(id)) (MYTH_FA.getOrNull(id - GameData.MYTHIC_BASE)?.let { "$it (افسانه‌ای سطح ${id - GameData.MYTHIC_BASE + 1})" } ?: "#$id") else REG_FA.getOrElse(id) { "#$id" }
    fun carNameEn(id: Int) = if (GameData.isIranian(id)) IR_EN[id - GameData.IRANIAN_BASE] else if (GameData.isMythic(id)) (MYTH_EN.getOrNull(id - GameData.MYTHIC_BASE)?.let { "$it (mythic level ${id - GameData.MYTHIC_BASE + 1})" } ?: "#$id") else REG_EN.getOrElse(id) { "#$id" }
}
