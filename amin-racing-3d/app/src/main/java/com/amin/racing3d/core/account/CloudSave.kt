package com.amin.racing3d.core.account

import android.content.SharedPreferences
import com.amin.racing3d.core.SaveManager
import org.json.JSONArray
import org.json.JSONObject

/**
 * Whole-save export / import for the cloud save. Every SharedPreferences entry of the game save
 * is written with its type, except the keys that belong to THIS phone (gift-server identity,
 * account login, pending requests, inbox bookkeeping) so restoring on another phone never
 * breaks its login. Import is one atomic commit.
 */
object CloudSave {
    const val FORMAT = 1
    private val DEVICE_PREFIXES = arrayOf("gift_player_", "gift_pending_", "acc_")

    fun isDeviceKey(k: String) = DEVICE_PREFIXES.any { k.startsWith(it) }

    fun export(p: SharedPreferences): String {
        val data = JSONObject()
        for ((k, v) in p.all) {
            if (isDeviceKey(k) || v == null) continue
            val e = JSONObject()
            when (v) {
                is Int -> e.put("t", "i").put("v", v)
                is Long -> e.put("t", "l").put("v", v)
                is Float -> e.put("t", "f").put("v", v.toDouble())
                is Boolean -> e.put("t", "b").put("v", v)
                is String -> e.put("t", "s").put("v", v)
                is Set<*> -> e.put("t", "S").put("v", JSONArray(v.filterIsInstance<String>().sorted()))
                else -> continue
            }
            data.put(k, e)
        }
        return JSONObject().put("format", FORMAT).put("at", System.currentTimeMillis()).put("data", data).toString()
    }

    /** Replaces the game progress with [json]. Returns false (and changes nothing) when it is not a valid save. */
    fun import(p: SharedPreferences, json: String): Boolean {
        val root = try { JSONObject(json) } catch (_: Exception) { return false }
        if (root.optInt("format") != FORMAT) return false
        val data = root.optJSONObject("data") ?: return false
        val e = p.edit()
        for (k in p.all.keys) if (!isDeviceKey(k)) e.remove(k)
        val it = data.keys()
        while (it.hasNext()) {
            val k = it.next()
            if (isDeviceKey(k)) continue
            val o = data.optJSONObject(k) ?: continue
            when (o.optString("t")) {
                "i" -> e.putInt(k, o.optInt("v"))
                "l" -> e.putLong(k, o.optLong("v"))
                "f" -> e.putFloat(k, o.optDouble("v").toFloat())
                "b" -> e.putBoolean(k, o.optBoolean("v"))
                "s" -> e.putString(k, o.optString("v"))
                "S" -> { val a = o.optJSONArray("v") ?: JSONArray(); e.putStringSet(k, (0 until a.length()).map { i -> a.optString(i) }.toHashSet()) }
            }
        }
        return e.commit()
    }

    /** Wipes the progress (admin "reset progress"), keeping this phone's login. */
    fun reset(p: SharedPreferences) {
        val e = p.edit()
        for (k in p.all.keys) if (!isDeviceKey(k)) e.remove(k)
        e.commit()
    }

    /** "has this phone any real progress?" — decides whether logging in must ask which save to keep */
    fun hasProgress(save: SaveManager): Boolean {
        val p = save.raw
        return p.getInt("coins", SaveManager.START_COINS) != SaveManager.START_COINS || p.getInt("owned_cars", 1) != 1 || p.getInt("owned_cars2", 0) != 0 ||
            p.getInt(SaveManager.K_STORY_UNLOCKED, 0) != 0 || p.getInt("xp", 0) > 0
    }

    /** list summary shown in the admin panel */
    fun summary(save: SaveManager): JSONObject {
        var cars = 0
        for (i in com.amin.racing3d.game.GameData.cars.indices) if (save.isCarOwned(i)) cars++
        var story = 0
        for (i in com.amin.racing3d.game.StoryData.missions.indices) if (save.storyCompleted(i)) story++
        return JSONObject().put("coins", save.coins).put("cars", cars).put("story", story)
    }
}
