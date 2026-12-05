package com.amin.robloxbooster.data

import android.view.Choreographer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

data class FpsStats(
    val fps: Float = 0f,
    val avgFrameMs: Float = 0f,
    val minFps: Float = 0f,
    val jankPct: Float = 0f,
    val frameTimesMs: List<Float> = emptyList(),
    val historyFps: List<Float> = emptyList(),
    val samples: Int = 0
)

/**
 * Measures the frame rate of THIS app's UI with Choreographer callbacks.
 * Android provides no public API to read another app's (Roblox's) render
 * loop, so we never claim these numbers belong to Roblox.
 */
class FpsMeter {

    private val choreographer = Choreographer.getInstance()
    private val _state = MutableStateFlow(FpsStats())
    val state: StateFlow<FpsStats> = _state

    private var running = false
    private var lastFrameNanos = 0L
    private var lastHistoryAt = 0L
    private val frameTimes = ArrayDeque<Float>()
    private val history = ArrayDeque<Float>()

    private val callback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            if (lastFrameNanos != 0L) {
                val dtMs = (frameTimeNanos - lastFrameNanos) / 1_000_000f
                if (dtMs in 1f..250f) {
                    frameTimes.addLast(dtMs)
                    if (frameTimes.size > 150) frameTimes.removeFirst()
                    if (frameTimeNanos - lastHistoryAt >= 1_000_000_000L) {
                        lastHistoryAt = frameTimeNanos
                        val fpsNow = if (dtMs > 0f) 1000f / dtMs else 0f
                        history.addLast(fpsNow.roundToInt().toFloat())
                        if (history.size > 90) history.removeFirst()
                    }
                    emit()
                }
            }
            lastFrameNanos = frameTimeNanos
            choreographer.postFrameCallback(this)
        }
    }

    fun start() {
        if (running) return
        running = true
        lastFrameNanos = 0L
        lastHistoryAt = 0L
        frameTimes.clear()
        history.clear()
        choreographer.postFrameCallback(callback)
    }

    fun stop() {
        running = false
        choreographer.removeFrameCallback(callback)
    }

    private fun emit() {
        val frames = frameTimes.toList()
        if (frames.isEmpty()) return
        val avg = frames.average().toFloat()
        val fps = if (avg > 0f) 1000f / avg else 0f
        // 33.4ms ≈ dropped frame at 30fps floor / 2 dropped at 60fps.
        val jank = frames.count { it > 33.4f }
        _state.value = FpsStats(
            fps = fps,
            avgFrameMs = avg,
            minFps = history.minOrNull() ?: fps,
            jankPct = (jank * 100f) / frames.size,
            frameTimesMs = frames,
            historyFps = history.toList(),
            samples = frames.size
        )
    }
}

/** Returns (score 0..100, labelIndex 0=stable 1=ok 2=unstable, jankRounded). */
fun stabilityOf(stats: FpsStats): Triple<Int, Int, Int> {
    if (stats.samples < 10) return Triple(0, 1, 0)
    val score = (100f - stats.jankPct).roundToInt().coerceIn(0, 100)
    val label = when {
        score >= 92 -> 0
        score >= 75 -> 1
        else -> 2
    }
    return Triple(score, label, stats.jankPct.roundToInt())
}
