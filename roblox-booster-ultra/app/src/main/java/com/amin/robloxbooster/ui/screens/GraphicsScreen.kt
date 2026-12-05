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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.amin.robloxbooster.MainViewModel
import com.amin.robloxbooster.R
import com.amin.robloxbooster.ui.components.GlowButton
import com.amin.robloxbooster.ui.components.InfoBanner
import com.amin.robloxbooster.ui.components.SectionCard
import com.amin.robloxbooster.util.Feedback

private data class Profile(
    val id: String,
    val titleRes: Int,
    val descRes: Int
)

private val profiles = listOf(
    Profile("low", R.string.gfx_low, R.string.gfx_low_desc),
    Profile("medium", R.string.gfx_medium, R.string.gfx_med_desc),
    Profile("high", R.string.gfx_high, R.string.gfx_high_desc),
    Profile("ultra", R.string.gfx_ultra, R.string.gfx_ultra_desc)
)

@Composable
fun GraphicsScreen(viewModel: MainViewModel, modifier: Modifier = Modifier) {
    val selected by viewModel.prefs.gfxProfile.collectAsState()
    val context = LocalContext.current
    val feedback = Feedback(context)
    val clipboard = LocalClipboardManager.current

    fun checklist(profileId: String): String {
        val name = context.getString(
            profiles.find { it.id == profileId }?.titleRes ?: R.string.gfx_medium
        )
        return buildString {
            appendLine("Roblox Booster Ultra — $name")
            appendLine(context.getString(R.string.gfx_ingame_body))
            appendLine()
            appendLine(context.getString(R.string.gfx_stability_body))
            appendLine()
            appendLine(context.getString(R.string.gfx_resolution_body))
            appendLine()
            appendLine(context.getString(R.string.gfx_battery_body))
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ------------------------------------------------------- profiles
        SectionCard(title = stringResource(R.string.gfx_profiles)) {
            profiles.forEach { p ->
                val isSelected = selected == p.id
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(p.titleRes),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                            color = if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(p.descRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.padding(4.dp))
                    GlowButton(
                        text = if (isSelected) stringResource(R.string.common_done)
                        else stringResource(R.string.gfx_save_profile),
                        onClick = {
                            viewModel.prefs.setGfxProfile(p.id)
                            feedback.tick(strong = true)
                            feedback.beep(Feedback.Kind.SUCCESS)
                        },
                        primary = !isSelected,
                        enabled = !isSelected
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(
                    R.string.gfx_my_profile,
                    stringResource(
                        profiles.find { it.id == selected }?.titleRes ?: R.string.gfx_medium
                    )
                ),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(8.dp))
            GlowButton(
                text = stringResource(R.string.gfx_copy),
                onClick = {
                    clipboard.setText(AnnotatedString(checklist(selected)))
                    feedback.tick()
                },
                primary = false,
                icon = Icons.Filled.ContentCopy
            )
        }

        // --------------------------------------------------- guidance
        GuideCard(stringResource(R.string.gfx_stability_section), R.string.gfx_stability_body)
        GuideCard(stringResource(R.string.gfx_resolution_section), R.string.gfx_resolution_body)
        GuideCard(stringResource(R.string.gfx_battery_section), R.string.gfx_battery_body)
        GuideCard(stringResource(R.string.gfx_refresh_section), R.string.gfx_refresh_body)
        GuideCard(stringResource(R.string.gfx_ingame_section), R.string.gfx_ingame_body)

        InfoBanner(text = stringResource(R.string.gfx_disclaimer), tone = 1)
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun GuideCard(title: String, bodyRes: Int) {
    SectionCard(title = title) {
        Text(
            text = stringResource(bodyRes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
