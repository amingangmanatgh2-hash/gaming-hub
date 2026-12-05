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
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.amin.robloxbooster.MainViewModel
import com.amin.robloxbooster.R
import com.amin.robloxbooster.data.NetType
import com.amin.robloxbooster.ui.components.GlowButton
import com.amin.robloxbooster.ui.components.InfoBanner
import com.amin.robloxbooster.ui.components.LineGraph
import com.amin.robloxbooster.ui.components.SectionCard
import com.amin.robloxbooster.ui.components.StatTile
import com.amin.robloxbooster.util.Format
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun NetworkScreen(viewModel: MainViewModel, modifier: Modifier = Modifier) {
    val net by viewModel.net.collectAsState()
    val ping by viewModel.ping.collectAsState()
    val pingRunning by viewModel.pingRunning.collectAsState()
    val pingHistory by viewModel.pingHistory.collectAsState()
    val speedDown by viewModel.speedDown.collectAsState()
    val speedUp by viewModel.speedUp.collectAsState()
    val speedRunning by viewModel.speedRunning.collectAsState()
    val dns by viewModel.dns.collectAsState()
    val dnsRunning by viewModel.dnsRunning.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // --------------------------------------------------- connection
        SectionCard(title = stringResource(R.string.net_status), icon = Icons.Filled.Wifi) {
            Text(
                text = stringResource(
                    if (net.connected) R.string.net_connected else R.string.net_disconnected
                ),
                style = MaterialTheme.typography.titleLarge,
                color = if (net.connected) Color(0xFF22C55E) else Color(0xFFFF2E4D)
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(
                    label = stringResource(R.string.dashboard_network),
                    value = when (net.type) {
                        NetType.WIFI -> stringResource(R.string.net_type_wifi)
                        NetType.MOBILE -> stringResource(R.string.net_type_mobile)
                        NetType.ETHERNET -> stringResource(R.string.net_type_ethernet)
                        NetType.NONE -> stringResource(R.string.common_na)
                        NetType.OTHER -> stringResource(R.string.net_type_other)
                    },
                    sub = if (net.validated) stringResource(R.string.net_validated)
                    else stringResource(R.string.net_not_validated),
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = stringResource(R.string.net_ping),
                    value = ping?.avgMs?.let { "${it.roundToInt()} ms" }
                        ?: stringResource(R.string.not_measured),
                    sub = if (ping?.viaIcmp == true) "ICMP" else "TCP",
                    accent = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // -------------------------------------------------------- ping
        SectionCard(title = stringResource(R.string.net_ping), icon = Icons.Filled.Speed) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlowButton(
                    text = "8.8.8.8",
                    onClick = { viewModel.runPing("8.8.8.8", 4) },
                    enabled = !pingRunning,
                    modifier = Modifier.weight(1f)
                )
                GlowButton(
                    text = "1.1.1.1",
                    onClick = { viewModel.runPing("1.1.1.1", 4) },
                    primary = false,
                    enabled = !pingRunning,
                    modifier = Modifier.weight(1f)
                )
                GlowButton(
                    text = "roblox.com",
                    onClick = { viewModel.runPing("roblox.com", 4) },
                    primary = false,
                    enabled = !pingRunning,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
            if (pingRunning) {
                Text(
                    text = stringResource(R.string.net_ping_running),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            ping?.let { p ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(
                        label = stringResource(R.string.net_ping_internet),
                        value = p.avgMs?.let { "${it.roundToInt()} ms" }
                            ?: stringResource(R.string.common_na),
                        sub = "min ${Format.ms(p.minMs)} / max ${Format.ms(p.maxMs)}",
                        modifier = Modifier.weight(1f)
                    )
                    StatTile(
                        label = stringResource(R.string.net_loss),
                        value = "${p.lossPct}%",
                        sub = "${p.received}/${p.sent}",
                        accent = p.lossPct > 0,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (p.host == "roblox.com") {
                    Spacer(Modifier.height(8.dp))
                    InfoBanner(
                        text = stringResource(R.string.net_ping_roblox) + " — " +
                            stringResource(R.string.net_disclaimer),
                        tone = 1
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.net_latency_graph),
                style = MaterialTheme.typography.titleSmall
            )
            if (pingHistory.isEmpty()) {
                Text(
                    text = stringResource(R.string.not_measured),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LineGraph(values = pingHistory)
            }

            Spacer(Modifier.height(8.dp))
            GlowButton(
                text = stringResource(R.string.net_ping_run),
                onClick = { viewModel.runPing("8.8.8.8", 10) },
                primary = false,
                enabled = !pingRunning
            )
        }

        // ------------------------------------------------------- speed
        SectionCard(title = stringResource(R.string.net_speed)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(
                    label = stringResource(R.string.net_download),
                    value = speedDown?.let { "${Format.mbps(it.mbps)} Mbps" }
                        ?: stringResource(R.string.common_na),
                    sub = speedDown?.let {
                        stringResource(
                            R.string.net_speed_result,
                            Format.bytes(it.bytes),
                            "${Format.mbps(it.seconds)}s"
                        )
                    },
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = stringResource(R.string.net_upload),
                    value = speedUp?.let { "${Format.mbps(it.mbps)} Mbps" }
                        ?: stringResource(R.string.common_na),
                    sub = speedUp?.let {
                        stringResource(
                            R.string.net_speed_result,
                            Format.bytes(it.bytes),
                            "${Format.mbps(it.seconds)}s"
                        )
                    },
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(10.dp))
            GlowButton(
                text = if (speedRunning) stringResource(R.string.net_speed_running)
                else stringResource(R.string.net_speed_run),
                onClick = { viewModel.runSpeedTest() },
                enabled = !speedRunning,
                icon = Icons.Filled.Speed
            )
        }

        // -------------------------------------------------------- DNS
        SectionCard(title = stringResource(R.string.net_dns), icon = Icons.Filled.Dns) {
            GlowButton(
                text = if (dnsRunning) stringResource(R.string.net_dns_running)
                else stringResource(R.string.net_dns_run),
                onClick = { viewModel.runDns() },
                primary = false,
                enabled = !dnsRunning
            )
            dns.forEach { entry ->
                Spacer(Modifier.height(8.dp))
                Text(
                    text = entry.host,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = if (entry.ok) {
                        stringResource(R.string.net_dns_time, Format.ms(entry.ms)) +
                            "\n" + entry.addresses.joinToString(", ")
                    } else stringResource(R.string.common_error, "resolution failed"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // -------------------------------------------------- disclaimer
        SectionCard(title = stringResource(R.string.net_disclaimer_title)) {
            Text(
                text = stringResource(R.string.net_disclaimer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(8.dp))
    }

    // Fresh ping right after entering the tab (auto loop also runs in root).
    LaunchedEffect(Unit) {
        if (ping == null) {
            delay(300)
            viewModel.runPing("8.8.8.8", 4)
        }
    }
}
