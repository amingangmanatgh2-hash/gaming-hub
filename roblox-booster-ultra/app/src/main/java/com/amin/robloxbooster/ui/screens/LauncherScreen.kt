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
import androidx.compose.material.icons.filled.Launch
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.amin.robloxbooster.MainViewModel
import com.amin.robloxbooster.R
import com.amin.robloxbooster.overlay.FloatingPanelService
import com.amin.robloxbooster.ui.components.GlowButton
import com.amin.robloxbooster.ui.components.InfoBanner
import com.amin.robloxbooster.ui.components.SectionCard
import com.amin.robloxbooster.ui.components.StatTile
import com.amin.robloxbooster.util.Feedback
import com.amin.robloxbooster.util.Format
import com.amin.robloxbooster.util.Permissions

@Composable
fun LauncherScreen(viewModel: MainViewModel, modifier: Modifier = Modifier) {
    val roblox by viewModel.roblox.collectAsState()
    val context = LocalContext.current
    val feedback = Feedback(context)

    LaunchedEffect(Unit) { viewModel.refreshRoblox() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionCard(title = stringResource(R.string.launch_title)) {
            Text(
                text = stringResource(
                    if (roblox.installed) R.string.launch_installed else R.string.launch_missing
                ),
                style = MaterialTheme.typography.titleMedium,
                color = if (roblox.installed) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.error
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile(
                    label = stringResource(R.string.launch_version),
                    value = roblox.versionName ?: "—",
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = stringResource(R.string.launch_last),
                    value = when {
                        roblox.lastUsedSystemMs != null ->
                            Format.timestamp(roblox.lastUsedSystemMs!!)
                        roblox.lastUsedLocalMs != null && roblox.lastUsedLocalMs!! > 0 ->
                            Format.timestamp(roblox.lastUsedLocalMs!!)
                        else -> stringResource(R.string.launch_last_never)
                    },
                    sub = if (roblox.lastUsedSystemMs != null)
                        stringResource(R.string.launch_last_usage) else null,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (roblox.installed) {
                    GlowButton(
                        text = stringResource(R.string.launch_play),
                        onClick = {
                            if (viewModel.launchRoblox()) feedback.beep(Feedback.Kind.SUCCESS)
                        },
                        icon = Icons.Filled.PlayArrow,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    GlowButton(
                        text = stringResource(R.string.launch_store),
                        onClick = { viewModel.openRobloxStore() },
                        icon = Icons.Filled.Storefront,
                        modifier = Modifier.weight(1f)
                    )
                }
                GlowButton(
                    text = stringResource(R.string.launch_app_settings),
                    onClick = { viewModel.openRobloxAppSettings() },
                    primary = false,
                    icon = Icons.Filled.Settings,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlowButton(
                    text = stringResource(R.string.launch_panel),
                    onClick = {
                        if (Permissions.overlayGranted(context)) {
                            viewModel.startPanel()
                        } else {
                            Permissions.openOverlaySettings(context)
                        }
                    },
                    primary = false,
                    icon = Icons.Filled.Speed,
                    modifier = Modifier.weight(1f)
                )
                GlowButton(
                    text = stringResource(R.string.launch_refresh),
                    onClick = { viewModel.refreshRoblox() },
                    primary = false,
                    icon = Icons.Filled.Refresh,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        InfoBanner(text = stringResource(R.string.launch_hint))

        if (FloatingPanelService.isRunning) {
            SectionCard(title = stringResource(R.string.open_panel)) {
                GlowButton(
                    text = stringResource(R.string.notif_action_stop),
                    onClick = { viewModel.stopPanel() },
                    primary = false,
                    icon = Icons.Filled.Launch
                )
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}
