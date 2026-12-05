package com.amin.robloxbooster.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Memory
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
import com.amin.robloxbooster.ui.components.BarMeter
import com.amin.robloxbooster.ui.components.GlowButton
import com.amin.robloxbooster.ui.components.InfoBanner
import com.amin.robloxbooster.ui.components.SectionCard
import com.amin.robloxbooster.ui.components.StatTile
import com.amin.robloxbooster.util.Format
import com.amin.robloxbooster.util.Permissions
import kotlin.math.roundToInt

@Composable
fun PerformanceScreen(viewModel: MainViewModel, modifier: Modifier = Modifier) {
    val ram by viewModel.ram.collectAsState()
    val cpu by viewModel.cpu.collectAsState()
    val battery by viewModel.battery.collectAsState()
    val device by viewModel.device.collectAsState()
    val cpuTemp by viewModel.cpuTemp.collectAsState()
    val activity by viewModel.activity.collectAsState()
    val cleaning by viewModel.cleaning.collectAsState()
    val cleaned by viewModel.cleanedBytes.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(Unit) { viewModel.refreshActivity() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ------------------------------------------------------ live memory
        SectionCard(
            title = stringResource(R.string.perf_live_memory),
            icon = Icons.Filled.Memory
        ) {
            Text(
                text = "${ram.usedPct}%",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(8.dp))
            BarMeter(pct = ram.usedPct)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(
                    label = stringResource(R.string.perf_used),
                    value = Format.bytes(ram.usedBytes),
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = stringResource(R.string.perf_available),
                    value = Format.bytes(ram.availBytes),
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = stringResource(R.string.perf_total),
                    value = Format.bytes(ram.totalBytes),
                    modifier = Modifier.weight(1f)
                )
            }
            if (ram.lowMemory) {
                Spacer(Modifier.height(8.dp))
                InfoBanner(text = stringResource(R.string.advice_low_ram), tone = 1)
            }
        }

        // ------------------------------------------------------------ CPU
        SectionCard(title = stringResource(R.string.perf_cpu_usage)) {
            Text(
                text = cpu?.let { "$it%" } ?: stringResource(R.string.common_na),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(6.dp))
            BarMeter(pct = cpu ?: 0)
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.perf_cpu_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // -------------------------------------------------------- battery
        SectionCard(title = stringResource(R.string.perf_battery_section)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(
                    label = stringResource(R.string.perf_level),
                    value = if (battery.level >= 0) "${battery.level}%"
                    else stringResource(R.string.common_na),
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = stringResource(R.string.perf_batt_temp),
                    value = if (battery.temperatureC > 0)
                        "${battery.temperatureC.roundToInt()}°C"
                    else stringResource(R.string.common_na),
                    sub = cpuTemp?.let { "SoC ${it.roundToInt()}°C" },
                    accent = battery.temperatureC >= 40.0,
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = stringResource(R.string.dashboard_network),
                    value = if (battery.charging) stringResource(R.string.perf_charging)
                    else stringResource(R.string.perf_not_charging),
                    modifier = Modifier.weight(1f)
                )
            }
            cpuTemp?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "SoC thermal zone: ${it.roundToInt()}°C",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // --------------------------------------------------- device info
        SectionCard(title = stringResource(R.string.perf_device_info)) {
            InfoRow("Device", "${device.manufacturer} ${device.model}")
            InfoRow("CPU cores", device.cores.toString())
            InfoRow("Total RAM", Format.bytes(device.totalRam))
            InfoRow("Android", "${device.androidVersion} (API ${device.sdkInt})")
            InfoRow("Security patch", device.securityPatch)
        }

        // ----------------------------------------------- background apps
        SectionCard(title = stringResource(R.string.perf_background)) {
            val acts = activity
            when {
                acts == null -> {
                    Text(
                        text = stringResource(R.string.perf_bg_limited),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    GlowButton(
                        text = stringResource(R.string.grant_usage_access),
                        onClick = { Permissions.openUsageSettings(context) },
                        primary = false
                    )
                }
                acts.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.perf_bg_none),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                else -> {
                    Text(
                        text = stringResource(R.string.perf_bg_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    acts.forEach { app ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            Text(
                                text = app.label,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = Format.timestamp(app.lastResumed),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // -------------------------------------------------------- cleanup
        SectionCard(
            title = stringResource(R.string.perf_cleanup),
            icon = Icons.Filled.CleaningServices
        ) {
            Text(
                text = stringResource(R.string.perf_cleanup_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            GlowButton(
                text = when {
                    cleaning -> stringResource(R.string.perf_cleanup_running)
                    cleaned != null && cleaned!! > 0 ->
                        stringResource(R.string.perf_cleanup_result, Format.bytes(cleaned!!))
                    cleaned != null -> stringResource(R.string.perf_cleanup_none)
                    else -> stringResource(R.string.perf_cleanup_run)
                },
                onClick = { viewModel.cleanOwnCache() },
                enabled = !cleaning,
                icon = Icons.Filled.CleaningServices
            )
        }

        // ----------------------------------------------------- safety note
        InfoBanner(text = stringResource(R.string.perf_safe_note))
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
