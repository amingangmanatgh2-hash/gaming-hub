package com.amin.robloxbooster.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/**
 * Single source of truth for user settings.
 * Backed by SharedPreferences; exposed as StateFlows for Compose.
 */
class Prefs private constructor(private val sp: SharedPreferences) {

    val locale = MutableStateFlow(sp.getString(K_LOCALE, "system") ?: "system")
    val themeMode = MutableStateFlow(sp.getString(K_THEME, "system") ?: "system")
    val accent = MutableStateFlow(sp.getString(K_ACCENT, "red") ?: "red")
    val haptics = MutableStateFlow(sp.getBoolean(K_HAPTICS, true))
    val sounds = MutableStateFlow(sp.getBoolean(K_SOUNDS, true))
    val panelSize = MutableStateFlow(sp.getString(K_PANEL_SIZE, "medium") ?: "medium")
    val panelOpacity = MutableStateFlow(sp.getInt(K_PANEL_OPACITY, 85))
    val panelFpsBadge = MutableStateFlow(sp.getBoolean(K_PANEL_FPS, false))
    val sessionNotifs = MutableStateFlow(sp.getBoolean(K_SESSION_NOTIFS, true))
    val gfxProfile = MutableStateFlow(sp.getString(K_GFX_PROFILE, "medium") ?: "medium")

    fun setLocale(v: String) = put(K_LOCALE, v) { locale.value = v }
    fun setThemeMode(v: String) = put(K_THEME, v) { themeMode.value = v }
    fun setAccent(v: String) = put(K_ACCENT, v) { accent.value = v }
    fun setHaptics(v: Boolean) = put(K_HAPTICS, v) { haptics.value = v }
    fun setSounds(v: Boolean) = put(K_SOUNDS, v) { sounds.value = v }
    fun setPanelSize(v: String) = put(K_PANEL_SIZE, v) { panelSize.value = v }
    fun setPanelOpacity(v: Int) = put(K_PANEL_OPACITY, v) { panelOpacity.value = v }
    fun setPanelFpsBadge(v: Boolean) = put(K_PANEL_FPS, v) { panelFpsBadge.value = v }
    fun setSessionNotifs(v: Boolean) = put(K_SESSION_NOTIFS, v) { sessionNotifs.value = v }
    fun setGfxProfile(v: String) = put(K_GFX_PROFILE, v) { gfxProfile.value = v }

    private fun put(key: String, value: Any?, apply: () -> Unit) {
        val e = sp.edit()
        when (value) {
            is String -> e.putString(key, value)
            is Boolean -> e.putBoolean(key, value)
            is Int -> e.putInt(key, value)
            else -> Unit
        }
        e.apply()
        apply()
    }

    /** Timestamp when this app last launched Roblox (local record). */
    fun setLastRobloxLaunch(t: Long) {
        sp.edit().putLong(K_LAST_ROBLOX, t).apply()
    }

    fun lastRobloxLaunch(): Long = sp.getLong(K_LAST_ROBLOX, 0L)

    /** JSON export of every setting (used by Backup/Restore). */
    fun exportJson(): String {
        val o = JSONObject()
        o.put(K_LOCALE, locale.value)
        o.put(K_THEME, themeMode.value)
        o.put(K_ACCENT, accent.value)
        o.put(K_HAPTICS, haptics.value)
        o.put(K_SOUNDS, sounds.value)
        o.put(K_PANEL_SIZE, panelSize.value)
        o.put(K_PANEL_OPACITY, panelOpacity.value)
        o.put(K_PANEL_FPS, panelFpsBadge.value)
        o.put(K_SESSION_NOTIFS, sessionNotifs.value)
        o.put(K_GFX_PROFILE, gfxProfile.value)
        o.put("schema", 1)
        o.put("app", "com.amin.robloxbooster")
        return o.toString(2)
    }

    fun importJson(json: String): Boolean = try {
        val o = JSONObject(json)
        if (o.optString("app") != "com.amin.robloxbooster" && o.optInt("schema", -1) != 1) {
            false
        } else {
            o.optString(K_LOCALE, null)?.let { setLocale(it) }
            o.optString(K_THEME, null)?.let { setThemeMode(it) }
            o.optString(K_ACCENT, null)?.let { setAccent(it) }
            if (o.has(K_HAPTICS)) setHaptics(o.getBoolean(K_HAPTICS))
            if (o.has(K_SOUNDS)) setSounds(o.getBoolean(K_SOUNDS))
            o.optString(K_PANEL_SIZE, null)?.let { setPanelSize(it) }
            if (o.has(K_PANEL_OPACITY)) setPanelOpacity(o.getInt(K_PANEL_OPACITY))
            if (o.has(K_PANEL_FPS)) setPanelFpsBadge(o.getBoolean(K_PANEL_FPS))
            if (o.has(K_SESSION_NOTIFS)) setSessionNotifs(o.getBoolean(K_SESSION_NOTIFS))
            o.optString(K_GFX_PROFILE, null)?.let { setGfxProfile(it) }
            true
        }
    } catch (_: Exception) {
        false
    }

    companion object {
        private const val FILE = "booster_prefs"
        private const val K_LOCALE = "locale"
        private const val K_THEME = "theme_mode"
        private const val K_ACCENT = "accent"
        private const val K_HAPTICS = "haptics"
        private const val K_SOUNDS = "sounds"
        private const val K_PANEL_SIZE = "panel_size"
        private const val K_PANEL_OPACITY = "panel_opacity"
        private const val K_PANEL_FPS = "panel_fps"
        private const val K_SESSION_NOTIFS = "session_notifs"
        private const val K_GFX_PROFILE = "gfx_profile"
        private const val K_LAST_ROBLOX = "last_roblox_launch"

        @Volatile
        private var instance: Prefs? = null

        fun get(context: Context): Prefs = instance ?: synchronized(this) {
            instance ?: Prefs(
                context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            ).also { instance = it }
        }

        /** Cheap synchronous read used in attachBaseContext before UI exists. */
        fun localeCode(context: Context): String =
            context.applicationContext
                .getSharedPreferences(FILE, Context.MODE_PRIVATE)
                .getString(K_LOCALE, "system") ?: "system"
    }
}
