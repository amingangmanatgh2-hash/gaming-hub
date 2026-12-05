package com.amin.robloxbooster.util

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import com.amin.robloxbooster.data.Prefs

/** Real haptic + sound feedback, both gated by user settings. */
class Feedback(private val context: Context) {

    private val prefs: Prefs get() = Prefs.get(context)

    fun tick(strong: Boolean = false) {
        if (!prefs.haptics.value) return
        try {
            val vibrator = context.getSystemService(Vibrator::class.java) ?: return
            if (Build.VERSION.SDK_INT >= 26) {
                val ms = if (strong) 35L else 12L
                val amp = if (strong) 180 else 90
                vibrator.vibrate(VibrationEffect.createOneShot(ms, amp))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(if (strong) 35L else 12L)
            }
        } catch (_: Exception) {
        }
    }

    fun beep(kind: Kind = Kind.CLICK) {
        if (!prefs.sounds.value) return
        try {
            val tone = when (kind) {
                Kind.CLICK -> ToneGenerator.TONE_PROP_ACK
                Kind.SUCCESS -> ToneGenerator.TONE_PROP_NACK
                Kind.ALERT -> ToneGenerator.TONE_ALERT_ERROR
            }
            val gen = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
            gen.startTone(tone, 70)
            // Release shortly after; ToneGenerator has no auto-dispose.
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                { try { gen.release() } catch (_: Exception) { } },
                400L
            )
        } catch (_: Exception) {
        }
    }

    enum class Kind { CLICK, SUCCESS, ALERT }
}
