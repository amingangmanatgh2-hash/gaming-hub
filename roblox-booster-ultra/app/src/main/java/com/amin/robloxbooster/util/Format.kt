package com.amin.robloxbooster.util

import java.util.Locale
import kotlin.math.roundToInt

object Format {

    fun bytes(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unit = 0
        while (value >= 1024 && unit < units.size - 1) {
            value /= 1024
            unit++
        }
        return if (value >= 100 || unit == 0) {
            String.format(Locale.US, "%d %s", value.roundToInt(), units[unit])
        } else {
            String.format(Locale.US, "%.1f %s", value, units[unit])
        }
    }

    fun duration(ms: Long): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    fun timestamp(ms: Long): String {
        if (ms <= 0L) return "—"
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        return sdf.format(java.util.Date(ms))
    }

    fun mbps(value: Double): String = String.format(Locale.US, "%.1f", value)

    fun ms(value: Float?): String =
        if (value == null) "—" else String.format(Locale.US, "%.0f", value)

    fun ms(value: Double?): String =
        if (value == null) "—" else String.format(Locale.US, "%.1f", value)
}
