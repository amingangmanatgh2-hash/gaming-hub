package com.amin.robloxbooster.data

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings

/** Roblox's official package name. */
const val ROBLOX_PACKAGE = "com.roblox.client"

data class RobloxInfo(
    val installed: Boolean,
    val versionName: String? = null,
    val lastUsedSystemMs: Long? = null,
    val lastUsedLocalMs: Long? = null
)

object RobloxRepo {

    fun info(context: Context): RobloxInfo {
        val pm = context.packageManager
        val installed = try {
            pm.getPackageInfo(ROBLOX_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
        if (!installed) {
            return RobloxInfo(false, null, null, Prefs.get(context).lastRobloxLaunch())
        }
        val version = try {
            pm.getPackageInfo(ROBLOX_PACKAGE, 0).versionName
        } catch (_: Exception) {
            null
        }
        return RobloxInfo(
            installed = true,
            versionName = version,
            lastUsedSystemMs = systemLastUsed(context),
            lastUsedLocalMs = Prefs.get(context).lastRobloxLaunch()
        )
    }

    /** Last time the system saw Roblox used (requires usage access). */
    private fun systemLastUsed(context: Context): Long? {
        if (!Monitors.usageAccessGranted(context)) return null
        return try {
            val usm = context.getSystemService(UsageStatsManager::class.java) ?: return null
            val now = System.currentTimeMillis()
            val stats = usm.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY,
                now - 14L * 24 * 3600 * 1000,
                now
            )
            stats?.firstOrNull { it.packageName == ROBLOX_PACKAGE }?.lastTimeUsed
        } catch (_: Exception) {
            null
        }
    }

    /** Launches Roblox; records the local timestamp on success. */
    fun launch(context: Context): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(ROBLOX_PACKAGE)
            ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            Prefs.get(context).setLastRobloxLaunch(System.currentTimeMillis())
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Opens Android's app-info screen for Roblox (its official settings entry point). */
    fun openAppSettings(context: Context) {
        try {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$ROBLOX_PACKAGE")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }

    /** Store listing when Roblox is missing. */
    fun openStore(context: Context) {
        try {
            context.startActivity(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("market://details?id=$ROBLOX_PACKAGE")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
            try {
                context.startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://play.google.com/store/apps/details?id=$ROBLOX_PACKAGE")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
            }
        }
    }

    data class GameTool(val label: String, val packageName: String)

    /** Manufacturer game tools that expose a launcher activity, if present. */
    fun detectGameTools(context: Context): List<GameTool> {
        val candidates = listOf(
            GameTool("Samsung Game Booster", "com.samsung.android.game.gamehome"),
            GameTool("Xiaomi Game Turbo", "com.miui.securitycenter"),
            GameTool("OnePlus Games", "com.oneplus.gamespace"),
            GameTool("ASUS Game Center", "com.asus.gamelauncher"),
            GameTool("Realme Games", "com.realme.gamebasemanager")
        )
        return candidates.filter { c ->
            context.packageManager.getLaunchIntentForPackage(c.packageName) != null
        }
    }

    fun launchGameTool(context: Context, tool: GameTool): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(tool.packageName)
            ?: return false
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) {
            false
        }
    }
}
