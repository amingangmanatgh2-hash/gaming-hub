package com.amin.robloxbooster.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * In-app gaming session timer (start/stop, persistence, milestone hooks).
 * Not a hidden background service — it only ticks while the UI or the
 * visible foreground panel is alive.
 */
object SessionManager {

    private const val KEY = "session_started_at"

    private val _startedAt = MutableStateFlow(0L)
    val startedAt: StateFlow<Long> = _startedAt

    private val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs: StateFlow<Long> = _elapsedMs

    /** Last milestone (minutes) we notified for — resets on stop. */
    var lastMilestoneMin: Int = 0
        private set

    fun restore(context: Context) {
        val sp = context.getSharedPreferences("booster_session", Context.MODE_PRIVATE)
        val start = sp.getLong(KEY, 0L)
        _startedAt.value = start
        if (start > 0) _elapsedMs.value = System.currentTimeMillis() - start
    }

    fun start(context: Context) {
        if (_startedAt.value > 0L) return
        val now = System.currentTimeMillis()
        _startedAt.value = now
        _elapsedMs.value = 0L
        lastMilestoneMin = 0
        context.getSharedPreferences("booster_session", Context.MODE_PRIVATE)
            .edit().putLong(KEY, now).apply()
    }

    fun stop(context: Context) {
        _startedAt.value = 0L
        _elapsedMs.value = 0L
        lastMilestoneMin = 0
        context.getSharedPreferences("booster_session", Context.MODE_PRIVATE)
            .edit().remove(KEY).apply()
    }

    fun tick() {
        val start = _startedAt.value
        _elapsedMs.value = if (start > 0) System.currentTimeMillis() - start else 0L
    }

    val isRunning: Boolean get() = _startedAt.value > 0L

    /** Returns crossed milestone minutes (30, 60, 90, ...) exactly once each. */
    fun pollMilestone(): Int? {
        if (_startedAt.value <= 0L) return null
        val minutes = (_elapsedMs.value / 60_000L).toInt()
        val milestone = minutes / 30 * 30
        return if (milestone >= 30 && milestone > lastMilestoneMin) {
            lastMilestoneMin = milestone
            milestone
        } else null
    }
}
