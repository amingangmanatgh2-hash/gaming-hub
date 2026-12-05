package com.amin.robloxbooster.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.amin.robloxbooster.MainViewModel
import com.amin.robloxbooster.R
import com.amin.robloxbooster.ui.components.GlowButton
import com.amin.robloxbooster.ui.components.InfoBanner
import com.amin.robloxbooster.ui.components.SectionCard
import com.amin.robloxbooster.ui.theme.Accents
import com.amin.robloxbooster.util.Feedback
import com.amin.robloxbooster.util.Permissions

@Composable
fun SettingsScreen(viewModel: MainViewModel, modifier: Modifier = Modifier) {
    val prefs = viewModel.prefs
    val locale by prefs.locale.collectAsState()
    val themeMode by prefs.themeMode.collectAsState()
    val accent by prefs.accent.collectAsState()
    val haptics by prefs.haptics.collectAsState()
    val sounds by prefs.sounds.collectAsState()
    val panelSize by prefs.panelSize.collectAsState()
    val panelOpacity by prefs.panelOpacity.collectAsState()
    val panelFps by prefs.panelFpsBadge.collectAsState()
    val sessionNotifs by prefs.sessionNotifs.collectAsState()

    val context = LocalContext.current
    val feedback = Feedback(context)
    var backupNotice by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(prefs.exportJson().toByteArray())
                }
                backupNotice = context.getString(R.string.set_backup_done)
            } catch (_: Exception) {
                backupNotice = context.getString(R.string.set_backup_error)
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val json = context.contentResolver.openInputStream(uri)
                    ?.use { it.readBytes().decodeToString() }
                val ok = json != null && prefs.importJson(json)
                backupNotice = context.getString(
                    if (ok) R.string.set_backup_loaded else R.string.set_backup_error
                )
                if (ok) feedback.beep(Feedback.Kind.SUCCESS)
            } catch (_: Exception) {
                backupNotice = context.getString(R.string.set_backup_error)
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
        // ------------------------------------------------------ language
        SectionCard(title = stringResource(R.string.set_language), icon = Icons.Filled.Language) {
            ChoiceRow(
                options = listOf(
                    "system" to stringResource(R.string.set_lang_system),
                    "en" to stringResource(R.string.set_lang_en),
                    "fa" to stringResource(R.string.set_lang_fa)
                ),
                selected = locale,
                onSelect = { prefs.setLocale(it); feedback.tick() }
            )
        }

        // -------------------------------------------------------- theme
        SectionCard(title = stringResource(R.string.set_theme), icon = Icons.Filled.DarkMode) {
            ChoiceRow(
                options = listOf(
                    "system" to stringResource(R.string.set_theme_system),
                    "dark" to stringResource(R.string.set_theme_dark),
                    "light" to stringResource(R.string.set_theme_light)
                ),
                selected = themeMode,
                onSelect = { prefs.setThemeMode(it); feedback.tick() }
            )
        }

        // ------------------------------------------------------- accent
        SectionCard(title = stringResource(R.string.set_accent), icon = Icons.Filled.Palette) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Accents.all.take(3).forEach { a ->
                    AccentChip(
                        label = stringResource(a.nameRes),
                        color = a.color,
                        selected = accent == a.id,
                        onClick = { prefs.setAccent(a.id); feedback.tick() },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Accents.all.drop(3).forEach { a ->
                    AccentChip(
                        label = stringResource(a.nameRes),
                        color = a.color,
                        selected = accent == a.id,
                        onClick = { prefs.setAccent(a.id); feedback.tick() },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // ------------------------------------------------- feedback
        SectionCard(title = stringResource(R.string.set_haptics)) {
            ToggleRow(
                label = stringResource(R.string.set_haptics),
                checked = haptics,
                onCheckedChange = { prefs.setHaptics(it) },
                icon = Icons.Filled.Vibration
            )
            GlowButton(
                text = stringResource(R.string.set_haptics_test),
                onClick = { feedback.tick(strong = true) },
                primary = false,
                enabled = haptics
            )
            Spacer(Modifier.height(8.dp))
            ToggleRow(
                label = stringResource(R.string.set_sounds),
                checked = sounds,
                onCheckedChange = { prefs.setSounds(it) },
                icon = Icons.Filled.VolumeUp
            )
            GlowButton(
                text = stringResource(R.string.set_sounds_test),
                onClick = { feedback.beep(Feedback.Kind.SUCCESS) },
                primary = false,
                enabled = sounds
            )
        }

        // ------------------------------------------------------ panel
        SectionCard(title = stringResource(R.string.set_panel)) {
            Text(
                text = stringResource(R.string.set_panel_size),
                style = MaterialTheme.typography.titleSmall
            )
            ChoiceRow(
                options = listOf(
                    "small" to stringResource(R.string.set_size_small),
                    "medium" to stringResource(R.string.set_size_medium),
                    "large" to stringResource(R.string.set_size_large)
                ),
                selected = panelSize,
                onSelect = { prefs.setPanelSize(it); feedback.tick() }
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "${stringResource(R.string.set_panel_opacity)} — $panelOpacity%",
                style = MaterialTheme.typography.titleSmall
            )
            Slider(
                value = panelOpacity.toFloat(),
                onValueChange = { prefs.setPanelOpacity(it.toInt()) },
                valueRange = 40f..100f
            )
            ToggleRow(
                label = stringResource(R.string.set_panel_fps_badge),
                checked = panelFps,
                onCheckedChange = { prefs.setPanelFpsBadge(it) }
            )
            Spacer(Modifier.height(6.dp))
            GlowButton(
                text = stringResource(R.string.set_battery_opt),
                onClick = { Permissions.requestIgnoreBatteryOptimizations(context) },
                primary = false
            )
            Text(
                text = stringResource(R.string.set_battery_opt_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // ------------------------------------------------ notifications
        SectionCard(
            title = stringResource(R.string.set_notifications),
            icon = Icons.Filled.Notifications
        ) {
            ToggleRow(
                label = stringResource(R.string.set_notif_session),
                checked = sessionNotifs,
                onCheckedChange = { prefs.setSessionNotifs(it) }
            )
            Text(
                text = stringResource(R.string.set_notif_session_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // ------------------------------------------------------ backup
        SectionCard(title = stringResource(R.string.set_backup), icon = Icons.Filled.Backup) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlowButton(
                    text = stringResource(R.string.set_backup_export),
                    onClick = { exportLauncher.launch("roblox-booster-ultra-settings.json") },
                    modifier = Modifier.weight(1f)
                )
                GlowButton(
                    text = stringResource(R.string.set_backup_import),
                    onClick = {
                        importLauncher.launch(
                            arrayOf("application/json", "text/plain", "*/*")
                        )
                    },
                    primary = false,
                    modifier = Modifier.weight(1f)
                )
            }
            backupNotice?.let {
                Spacer(Modifier.height(8.dp))
                InfoBanner(text = it)
            }
        }

        // ------------------------------------------------------- about
        SectionCard(title = stringResource(R.string.set_about)) {
            Text(
                text = stringResource(R.string.set_version),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.sec_native) + "\n" +
                    stringResource(R.string.sec_no_inject) + "\n" +
                    stringResource(R.string.sec_privacy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ChoiceRow(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (id, label) ->
            val isSel = selected == id
            SurfaceCardLike(
                selected = isSel,
                onClick = { onSelect(id) },
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSel) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SurfaceCardLike(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp, horizontal = 6.dp)
        ) { content() }
    }
}

@Composable
private fun AccentChip(
    label: String,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    SurfaceCardLike(selected = selected, onClick = onClick, modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.Canvas(
                Modifier
                    .padding(end = 6.dp)
                    .size(12.dp)
            ) {
                drawCircle(color = color, radius = size.minDimension / 2f)
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = 8.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
