package com.amin.robloxbooster

import android.app.ActivityManager
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.amin.robloxbooster.data.AppActivity
import com.amin.robloxbooster.data.BatteryInfo
import com.amin.robloxbooster.data.DeviceInfo
import com.amin.robloxbooster.data.DnsEntry
import com.amin.robloxbooster.data.FpsMeter
import com.amin.robloxbooster.data.Monitors
import com.amin.robloxbooster.data.NetStatus
import com.amin.robloxbooster.data.PingResult
import com.amin.robloxbooster.data.PerfStatus
import com.amin.robloxbooster.data.Prefs
import com.amin.robloxbooster.data.RamInfo
import com.amin.robloxbooster.data.RobloxInfo
import com.amin.robloxbooster.data.RobloxRepo
import com.amin.robloxbooster.data.SessionManager
import com.amin.robloxbooster.data.SpeedResult
import com.amin.robloxbooster.data.connectivityFlow
import com.amin.robloxbooster.data.measureDownload
import com.amin.robloxbooster.data.measureUpload
import com.amin.robloxbooster.data.pingHost
import com.amin.robloxbooster.data.resolveHost
import com.amin.robloxbooster.overlay.FloatingPanelService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Central real-data hub for every screen. All metrics come from
 * Monitors / NetMonitors / SessionManager — never from invented values.
 */
class MainViewModel(app: Application) : AndroidViewModel(app) {

    val prefs: Prefs = Prefs.get(app)
    val fpsMeter = FpsMeter()

    private val am: ActivityManager = app.getSystemService(ActivityManager::class.java)

    private val _ram = MutableStateFlow(RamInfo.EMPTY)
    val ram: StateFlow<RamInfo> = _ram

    private val _battery = MutableStateFlow(BatteryInfo.EMPTY)
    val battery: StateFlow<BatteryInfo> = _battery

    private val _cpu = MutableStateFlow<Int?>(null)
    val cpu: StateFlow<Int?> = _cpu

    private val _cpuTemp = MutableStateFlow<Double?>(null)
    val cpuTemp: StateFlow<Double?> = _cpuTemp

    private val _device = MutableStateFlow(Monitors.readDevice(app))
    val device: StateFlow<DeviceInfo> = _device

    private val _status = MutableStateFlow(PerfStatus.UNKNOWN)
    val status: StateFlow<PerfStatus> = _status

    private val _net = MutableStateFlow(NetStatus())
    val net: StateFlow<NetStatus> = _net

    private val _activity = MutableStateFlow<List<AppActivity>?>(null)
    val activity: StateFlow<List<AppActivity>?> = _activity

    private val _ping = MutableStateFlow<PingResult?>(null)
    val ping: StateFlow<PingResult?> = _ping

    private val _pingHistory = MutableStateFlow<List<Float>>(emptyList())
    val pingHistory: StateFlow<List<Float>> = _pingHistory

    private val _pingRunning = MutableStateFlow(false)
    val pingRunning: StateFlow<Boolean> = _pingRunning

    private val _speedDown = MutableStateFlow<SpeedResult?>(null)
    val speedDown: StateFlow<SpeedResult?> = _speedDown

    private val _speedUp = MutableStateFlow<SpeedResult?>(null)
    val speedUp: StateFlow<SpeedResult?> = _speedUp

    private val _speedRunning = MutableStateFlow(false)
    val speedRunning: StateFlow<Boolean> = _speedRunning

    private val _dns = MutableStateFlow<List<DnsEntry>>(emptyList())
    val dns: StateFlow<List<DnsEntry>> = _dns

    private val _dnsRunning = MutableStateFlow(false)
    val dnsRunning: StateFlow<Boolean> = _dnsRunning

    private val _cleanedBytes = MutableStateFlow<Long?>(null)
    val cleanedBytes: StateFlow<Long?> = _cleanedBytes

    private val _cleaning = MutableStateFlow(false)
    val cleaning: StateFlow<Boolean> = _cleaning

    private val _roblox = MutableStateFlow(RobloxInfo(false))
    val roblox: StateFlow<RobloxInfo> = _roblox

    private val _sessionElapsed = MutableStateFlow(0L)
    val sessionElapsed: StateFlow<Long> = _sessionElapsed

    private val _sessionRunning = MutableStateFlow(false)
    val sessionRunning: StateFlow<Boolean> = _sessionRunning

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice

    private var samplerJob: Job? = null

    init {
        SessionManager.restore(app)
        startSampler()
        viewModelScope.launch {
            connectivityFlow(app).collect { _net.value = it }
        }
        viewModelScope.launch {
            SessionManager.startedAt.collect { _sessionRunning.value = it > 0 }
        }
        refreshRoblox()
        refreshActivity()
    }

    private fun startSampler() {
        samplerJob?.cancel()
        samplerJob = viewModelScope.launch {
            var tick = 0
            while (true) {
                val ramInfo = Monitors.readRam(am)
                val batt = Monitors.readBattery(getApplication())
                _ram.value = ramInfo
                _battery.value = batt
                if (tick % 3 == 0) {
                    _cpu.value = Monitors.sampleCpuUsage(600)
                    _cpuTemp.value = Monitors.readCpuTemperatureC()
                }
                tick++
                _status.value = Monitors.statusOf(ramInfo, _cpu.value, batt)
                SessionManager.tick()
                _sessionElapsed.value = SessionManager.elapsedMs.value
                delay(2000)
            }
        }
    }

    // --------------------------------------------------------------- actions

    /**
     * One-tap ping against a host. Callers must label roblox.com results
     * as "web ping", never as game-server ping.
     */
    fun runPing(host: String = "8.8.8.8", count: Int = 4) {
        if (_pingRunning.value) return
        _pingRunning.value = true
        viewModelScope.launch {
            try {
                val result = pingHost(host, count)
                _ping.value = result
                result.avgMs?.let { avg ->
                    _pingHistory.update { old -> (old + avg).takeLast(60) }
                }
            } catch (e: Exception) {
                _ping.value = PingResult.error(host)
                _notice.value = e.message
            } finally {
                _pingRunning.value = false
            }
        }
    }

    fun startAutoPing(intervalMs: Long = 8000): Job {
        runPing("8.8.8.8", count = 1)
        return viewModelScope.launch {
            while (true) {
                delay(intervalMs)
                if (!_pingRunning.value) runPing("8.8.8.8", count = 1)
            }
        }
    }

    fun runSpeedTest() {
        if (_speedRunning.value) return
        _speedRunning.value = true
        viewModelScope.launch {
            try {
                _speedDown.value = measureDownload()
                _speedUp.value = measureUpload()
            } catch (e: Exception) {
                _notice.value = e.message ?: e.toString()
            } finally {
                _speedRunning.value = false
            }
        }
    }

    fun runDns() {
        if (_dnsRunning.value) return
        _dnsRunning.value = true
        viewModelScope.launch {
            try {
                val hosts = listOf("roblox.com", "cloudflare.com", "google.com")
                _dns.value = hosts.map { resolveHost(it) }
            } catch (e: Exception) {
                _notice.value = e.message
            } finally {
                _dnsRunning.value = false
            }
        }
    }

    fun cleanOwnCache() {
        if (_cleaning.value) return
        _cleaning.value = true
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val freed = Monitors.cleanOwnTemporaryFiles(getApplication())
                _cleanedBytes.value = freed
            } finally {
                _cleaning.value = false
            }
        }
    }

    fun clearNotice() { _notice.value = null }
    fun clearCleanResult() { _cleanedBytes.value = null }

    fun refreshActivity() {
        viewModelScope.launch(Dispatchers.IO) {
            _activity.value = Monitors.recentActivity(getApplication())
        }
    }

    fun refreshRoblox() {
        viewModelScope.launch(Dispatchers.IO) {
            _roblox.value = RobloxRepo.info(getApplication())
        }
    }

    fun launchRoblox(): Boolean {
        val ok = RobloxRepo.launch(getApplication())
        if (ok) refreshRoblox()
        return ok
    }

    fun openRobloxAppSettings() = RobloxRepo.openAppSettings(getApplication())
    fun openRobloxStore() = RobloxRepo.openStore(getApplication())

    fun startSession() {
        SessionManager.start(getApplication())
        _sessionRunning.value = true
    }

    fun stopSession() {
        SessionManager.stop(getApplication())
        _sessionRunning.value = false
        _sessionElapsed.value = 0
    }

    fun startPanel() {
        FloatingPanelService.start(getApplication())
    }

    fun stopPanel() {
        FloatingPanelService.stop(getApplication())
    }

    fun panelOverlayGranted(): Boolean =
        FloatingPanelService.overlayGranted(getApplication())

    fun detectGameTools(): List<RobloxRepo.GameTool> =
        RobloxRepo.detectGameTools(getApplication())

    fun launchGameTool(tool: RobloxRepo.GameTool): Boolean =
        RobloxRepo.launchGameTool(getApplication(), tool)

    fun sessionMilestoneCheck(): Int? {
        SessionManager.tick()
        val m = SessionManager.pollMilestone()
        return if (m != null && prefs.sessionNotifs.value) m else null
    }

    /** Forces one synchronous CPU sample (used by tests/debug). */
    suspend fun sampleCpuNow(): Int? = withContext(Dispatchers.IO) {
        Monitors.sampleCpuUsage(300)
    }
}
