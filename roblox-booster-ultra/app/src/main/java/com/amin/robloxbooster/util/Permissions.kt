package com.amin.robloxbooster.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.amin.robloxbooster.MainActivity
import com.amin.robloxbooster.R
import com.amin.robloxbooster.overlay.FloatingPanelService

object Permissions {

    /** Official Android screen for "Display over other apps". */
    fun openOverlaySettings(context: Context) {
        try {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }

    /** Official Android screen for Usage Access. */
    fun openUsageSettings(context: Context) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }

    /** Optional: ask Android to ignore battery optimization for this app. */
    fun requestIgnoreBatteryOptimizations(context: Context) {
        try {
            context.startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }

    fun overlayGranted(context: Context): Boolean = FloatingPanelService.overlayGranted(context)
}

/** Visible session milestone notification (user-toggleable in Settings). */
object SessionNotifications {
    private const val CHANNEL = "session_channel"
    private const val ID = 7710

    fun postMilestone(context: Context, minutes: Int) {
        try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL,
                        context.getString(R.string.notif_channel_session),
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = context.getString(R.string.notif_channel_session_desc)
                    }
                )
            }
            val intent = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.dashboard_session))
                .setContentText("$minutes min — ${context.getString(R.string.session_running)}")
                .setContentIntent(intent)
                .setAutoCancel(true)
                .build()
            nm.notify(ID + minutes, notif)
        } catch (_: Exception) {
        }
    }
}
