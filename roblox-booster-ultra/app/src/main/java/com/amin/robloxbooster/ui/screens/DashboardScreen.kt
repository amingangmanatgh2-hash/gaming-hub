package com.amin.robloxbooster.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.amin.robloxbooster.MainViewModel
import com.amin.robloxbooster.R
import com.amin.robloxbooster.data.NetType
import com.amin.robloxbooster.data.PerfStatus
import com.amin.robloxbooster.ui.components.BarMeter
import com.amin.robloxbooster.ui.components.GlowButton
import com.amin.robloxbooster.ui.components.InfoBanner
import com.amin.robloxbooster.ui.components.SectionCard
import com.amin.robloxbooster.ui.components.StatTile
import com.amin.robloxbooster.ui.components.StatusPill
import com.amin.robloxbooster.ui.components.adviceRes
import com.amin.robloxbooster.util.Format
import com.amin.robloxbooster.util.Permissions
import com.amin.robloxbooster.util.SessionNotifications
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun DashboardScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier,
    onOpenFps: () -> Unit = {}
) {
    val ram by viewModel.ram.collectAsState()
    val cpu by viewModel.cpu.collectAsState()
    val battery by viewModel.battery.collectAsState()
    val device by viewModel.device.collectAsState()
    val status by viewModel.status.collectAsState()
    val net by viewModel.net.collectAsState()
    val ping by viewModel.ping.collectAsState()
    val sessionRunning by viewModel.sessionRunning.collectAsState()
    val sessionElapsed by viewModel.sessionElapsed.collectAsState()
    val cleanResult by viewModel.cleanedBytes.collectAsState()
    val notice by viewModel.notice.collectAsState()
    val context = LocalContext.current

    // Session milestone notifications (real, user-toggleable).
    LaunchedEffect(sessionRunning) {
        while (sessionRunning) {
            delay(30_000)
            val milestone = viewModel.sessionMilestoneCheck()
            if (milestone != null) {
                SessionNotifications.postMilestone(context, milestone)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ---------------------------------------------------------- session
        SectionCard(title = stringResource(R.string.dashboard_session)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (sessionRunning) Format.duration(sessionElapsed) else "00:00",
                        style = MaterialTheme.typography.headlineSmall,
                        color = if (sessionRunning) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(
                            if (sessionRunning) R.string.session_running
                            else R.string.dashboard_session
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                GlowButton(
                    text = stringResource(
                        if (sessionRunning) R.string.session_stop else R.string.session_start
                    ),
                    onClick = {
                        if (sessionRunning) viewModel.stopSession() else viewModel.startSession()
                    },
                    primary = !sessionRunning
                )
            }
        }

        // ---------------------------------------------------------- device
        SectionCard(title = stringResource(R.string.dashboard_device)) {
            Text(
                text = "${device.manufacturer} ${device.model}",
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(
                    label = stringResource(R.string.dashboard_ram),
                    value = Format.bytes(device.totalRam),
                    sub = stringResource(R.string.cores, device.cores),
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = "Android",
                    value = device.androidVersion,
                    sub = "API ${device.sdkInt}",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // ------------------------------------------------------ live stats
        SectionCard(title = stringResource(R.string.dashboard_title)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(
                        label = stringResource(R.string.dashboard_ram),
                        value = "${ram.usedPct}%",
                        sub = stringResource(
                            R.string.used_of,
                            Format.bytes(ram.usedBytes),
                            Format.bytes(ram.totalBytes)
                        ),
                        accent = true,
                        modifier = Modifier.weight(1f)
                    )
                    StatTile(
                        label = stringResource(R.string.dashboard_cpu),
                        value = cpu?.let { "$it%" } ?: stringResource(R.string.common_na),
                        sub = stringResource(R.string.perf_cpu_usage),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(
                        label = stringResource(R.string.dashboard_battery),
                        value = if (battery.level >= 0) "${battery.level}%"
                        else stringResource(R.string.common_na),
                        sub = if (battery.charging) stringResource(R.string.perf_charging)
                        else stringResource(R.string.perf_not_charging),
                        modifier = Modifier.weight(1f)
                    )
                    StatTile(
                        label = stringResource(R.string.dashboard_temperature),
                        value = if (battery.temperatureC > 0)
                            "${battery.temperatureC.roundToInt()}°C"
                        else stringResource(R.string.common_na),
                        sub = stringResource(R.string.perf_batt_temp),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(
                        label = stringResource(R.string.dashboard_network),
                        value = when {
                            !net.connected -> stringResource(R.string.net_disconnected)
                            net.type == NetType.WIFI -> stringResource(R.string.net_type_wifi)
                            net.type == NetType.MOBILE -> stringResource(R.string.net_type_mobile)
                            else -> stringResource(R.string.net_type_other)
                        },
                        sub = ping?.avgMs?.let { "${it.roundToInt()} ms" }
                            ?: stringResource(R.string.not_measured),
                        modifier = Modifier.weight(1f)
                    )
                    StatTile(
                        label = stringResource(R.string.dashboard_status),
                        value = stringResource(
                            when (status) {
                                PerfStatus.OPTIMAL -> R.string.status_optimal
                                PerfStatus.GOOD -> R.string.status_good
                                PerfStatus.STRAINED -> R.string.status_strained
                                PerfStatus.LOW_RAM -> R.string.status_low_ram
                                PerfStatus.HIGH_CPU -> R.string.status_high_cpu
                                PerfStatus.THERMAL -> R.string.status_thermal
                                PerfStatus.UNKNOWN -> R.string.status_unknown
                            }
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // ---------------------------------------------------------- status
        SectionCard(title = stringResource(R.string.dashboard_status)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusPill(status)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(adviceRes(status)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }
            if (ram.totalBytes > 0) {
                Spacer(Modifier.height(10.dp))
                BarMeter(pct = ram.usedPct)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${stringResource(R.string.perf_used)} ${ram.usedPct}% — " +
                        "${Format.bytes(ram.availBytes)} ${stringResource(R.string.perf_available)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // --------------------------------------------------- quick actions
        SectionCard(title = stringResource(R.string.quick_actions)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlowButton(
                        text = stringResource(R.string.open_panel),
                        onClick = {
                            if (Permissions.overlayGranted(context)) {
                                viewModel.startPanel()
                            } else {
                                Permissions.openOverlaySettings(context)
                            }
                        },
                        icon = Icons.Filled.Speed,
                        modifier = Modifier.weight(1f)
                    )
                    GlowButton(
                        text = stringResource(R.string.clean_now),
                        onClick = { viewModel.cleanOwnCache() },
                        primary = false,
                        icon = Icons.Filled.Memory,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlowButton(
                        text = stringResource(R.string.open_roblox),
                        onClick = {
                            if (!viewModel.launchRoblox()) viewModel.openRobloxStore()
                        },
                        icon = Icons.Filled.PlayArrow,
                        modifier = Modifier.weight(1f)
                    )
                    GlowButton(
                        text = stringResource(R.string.view_fps_center),
                        onClick = onOpenFps,
                        primary = false,
                        icon = Icons.Filled.Speed,
                        modifier = Modifier.weight(1f)
                    )
                }
                cleanResult?.let { freed ->
                    InfoBanner(
                        text = if (freed > 0) stringResource(
                            R.string.perf_cleanup_result, Format.bytes(freed)
                        ) else stringResource(R.string.perf_cleanup_none)
                    )
                }
                notice?.let { msg ->
                    InfoBanner(text = stringResource(R.string.common_error, msg), tone = 1)
                }
            }
        }

        Spacer(Modifier.height(8.dp))
    }

    // Auto-dismiss transient messages; refresh Roblox status when visible.
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(5000)
            viewModel.clearNotice()
        }
    }
    LaunchedEffect(cleanResult) {
        if (cleanResult != null) {
            delay(8000)
            viewModel.clearCleanResult()
        }
    }
    LaunchedEffect(Unit) {
        viewModel.refreshRoblox()
    }
}
