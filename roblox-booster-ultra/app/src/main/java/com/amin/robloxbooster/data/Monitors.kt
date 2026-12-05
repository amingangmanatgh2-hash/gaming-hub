package com.amin.robloxbooster.data

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.BatteryManager
import android.os.Build
import android.os.Process
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

data class RamInfo(
    val totalBytes: Long = 0,
    val availBytes: Long = 0,
    val thresholdBytes: Long = 0,
    val lowMemory: Boolean = false
) {
    val usedBytes: Long get() = (totalBytes - availBytes).coerceAtLeast(0)
    val usedPct: Int
        get() = if (totalBytes <= 0) 0
        else ((usedBytes.toDouble() / totalBytes) * 100).roundToInt()
    val availPct: Int get() = (100 - usedPct).coerceIn(0, 100)

    companion object {
        val EMPTY = RamInfo()
    }
}

data class BatteryInfo(
    val level: Int = -1,
    val temperatureC: Double = 0.0,
    val charging: Boolean = false,
    val voltageMv: Int = 0,
    val health: Int = BatteryManager.BATTERY_HEALTH_UNKNOWN
) {
    companion object {
        val EMPTY = BatteryInfo()
    }
}

data class DeviceInfo(
    val model: String,
    val manufacturer: String,
    val androidVersion: String,
    val sdkInt: Int,
    val cores: Int,
    val totalRam: Long,
    val securityPatch: String
)

data class AppActivity(
    val packageName: String,
    val label: String,
    val lastResumed: Long
)

enum class PerfStatus { OPTIMAL, GOOD, STRAINED, LOW_RAM, HIGH_CPU, THERMAL, UNKNOWN }

/**
 * Every value here comes from a public Android API or a documented
 * world-readable file (/proc/stat). Failures return null / empty so the UI
 * can honestly show "N/A" instead of inventing numbers.
 */
object Monitors {

    fun readRam(am: ActivityManager): RamInfo = try {
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        RamInfo(
            totalBytes = mi.totalMem,
            availBytes = mi.availMem,
            thresholdBytes = mi.threshold,
            lowMemory = mi.lowMemory
        )
    } catch (_: Exception) {
        RamInfo.EMPTY
    }

    fun readBattery(context: Context): BatteryInfo = try {
        // Sticky broadcast query: returns the last battery intent without a receiver.
        val filter = android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val intent = context.registerReceiver(null, filter)
        if (intent == null) BatteryInfo.EMPTY else {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, 0)
            val voltage = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
            val health = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)
            BatteryInfo(
                level = if (scale > 0 && level >= 0) ((level * 100f) / scale).roundToInt() else -1,
                temperatureC = tempTenths / 10.0,
                charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL,
                voltageMv = voltage,
                health = health
            )
        }
    } catch (_: Exception) {
        BatteryInfo.EMPTY
    }

    /**
     * Battery temperature is always available. On top of that, many SoCs expose
     * a CPU/SoC thermal zone under /sys/class/thermal — read it when readable.
     */
    fun readCpuTemperatureC(): Double? {
        return try {
            val zones = File("/sys/class/thermal")
            if (!zones.isDirectory) return null
            val candidates = zones.listFiles()?.filter {
                it.isDirectory && it.name.startsWith("thermal_zone")
            } ?: return null
            var best: Double? = null
            for (zone in candidates) {
                val type = try {
                    File(zone, "type").readText().trim()
                } catch (_: Exception) {
                    continue
                }
                val isCpu = type.contains("cpu", ignoreCase = true) ||
                    type.contains("soc", ignoreCase = true) ||
                    type.contains("tsens_tz_sensor", ignoreCase = true)
                if (!isCpu) continue
                val raw = try {
                    File(zone, "temp").readText().trim().toDoubleOrNull()
                } catch (_: Exception) {
                    null
                } ?: continue
                // Some kernels report milli-C, some deci-C.
                val c = if (raw > 500) raw / 1000.0 else raw / 10.0
                if (c in -30.0..130.0) {
                    best = if (best == null) c else maxOf(best, c)
                }
            }
            best
        } catch (_: Exception) {
            null
        }
    }

    fun readDevice(context: Context): DeviceInfo = DeviceInfo(
        model = Build.MODEL ?: "Unknown",
        manufacturer = Build.MANUFACTURER ?: "Unknown",
        androidVersion = Build.VERSION.RELEASE ?: "?",
        sdkInt = Build.VERSION.SDK_INT,
        cores = Runtime.getRuntime().availableProcessors(),
        totalRam = readRam(context.getSystemService(ActivityManager::class.java)).totalBytes,
        securityPatch = Build.VERSION.SECURITY_PATCH ?: "?"
    )

    /**
     * Samples /proc/stat twice with a short delay and returns aggregate CPU
     * usage percent, or null when the kernel hides the file from apps.
     */
    suspend fun sampleCpuUsage(sampleMs: Long = 700): Int? = withContext(Dispatchers.IO) {
        val a = readProcStat() ?: return@withContext null
        delay(sampleMs)
        val b = readProcStat() ?: return@withContext null
        val dTotal = b.first - a.first
        val dIdle = b.second - a.second
        if (dTotal <= 0L) return@withContext null
        val usage = ((dTotal - dIdle).toDouble() / dTotal) * 100.0
        usage.roundToInt().coerceIn(0, 100)
    }

    private fun readProcStat(): Pair<Long, Long>? {
        return try {
            val line = File("/proc/stat").useLines { seq ->
                seq.firstOrNull { it.startsWith("cpu ") }
            } ?: return null
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size < 5) return null
            val nums = parts.drop(1).map { it.toLongOrNull() ?: 0L }
            val idle = (nums.getOrNull(3) ?: 0L) + (nums.getOrNull(4) ?: 0L)
            val total = nums.sum()
            total to idle
        } catch (_: Exception) {
            null
        }
    }

    fun usageAccessGranted(context: Context): Boolean {
        return try {
            val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
            val mode = appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Recent ACTIVITY_RESUMED events the system exposes to this app.
     * Returns null when usage access has not been granted.
     */
    fun recentActivity(context: Context, windowMs: Long = 30 * 60_000L): List<AppActivity>? {
        if (!usageAccessGranted(context)) return null
        return try {
            val usm = context.getSystemService(UsageStatsManager::class.java) ?: return null
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(now - windowMs, now)
            val lastByPkg = LinkedHashMap<String, Long>()
            val ev = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(ev)
                if (ev.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                    lastByPkg[ev.packageName] = ev.timeStamp
                }
            }
            val pm = context.packageManager
            lastByPkg.entries
                .filter { it.key != context.packageName }
                .sortedByDescending { it.value }
                .take(6)
                .map { (pkg, ts) ->
                    val label = try {
                        val info = pm.getApplicationInfo(pkg, 0)
                        pm.getApplicationLabel(info).toString()
                    } catch (_: Exception) {
                        pkg
                    }
                    AppActivity(pkg, label, ts)
                }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Deletes ONLY this application's temporary data (cache, code cache,
     * external cache). Never touches other packages — Android would deny it
     * anyway without root. Returns bytes freed.
     */
    fun cleanOwnTemporaryFiles(context: Context): Long = try {
        var freed = 0L
        freed += deleteRecursively(context.cacheDir)
        freed += deleteRecursively(context.codeCacheDir)
        context.externalCacheDir?.let { freed += deleteRecursively(it) }
        val tmp = File(context.filesDir, "tmp")
        if (tmp.isDirectory) freed += deleteRecursively(tmp)
        // Ask the runtime to release its own soft references afterwards.
        System.gc()
        freed
    } catch (_: Exception) {
        0L
    }

    private fun deleteRecursively(file: File?): Long {
        if (file == null || !file.exists()) return 0L
        var freed = 0L
        if (file.isDirectory) {
            file.listFiles()?.forEach { freed += deleteRecursively(it) }
        }
        val size = file.length()
        if (file.delete()) freed += size
        return freed
    }

    /** Deterministic status from real thresholds (documented in README). */
    fun statusOf(ram: RamInfo, cpuPct: Int?, battery: BatteryInfo): PerfStatus {
        if (battery.temperatureC >= 41.0) return PerfStatus.THERMAL
        if (ram.totalBytes > 0 && ram.availPct < 12) return PerfStatus.LOW_RAM
        if (cpuPct != null && cpuPct >= 80) return PerfStatus.HIGH_CPU
        if (ram.totalBytes > 0 && ram.availPct < 25) return PerfStatus.STRAINED
        if (cpuPct != null && cpuPct >= 60) return PerfStatus.STRAINED
        return if (ram.totalBytes > 0) PerfStatus.GOOD else PerfStatus.UNKNOWN
    }

    fun isSystemApp(context: Context, pkg: String): Boolean = try {
        val info = context.packageManager.getApplicationInfo(pkg, 0)
        (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
    } catch (_: Exception) {
        false
    }
}
