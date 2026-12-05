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
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.amin.robloxbooster.MainViewModel
import com.amin.robloxbooster.R
import com.amin.robloxbooster.data.RobloxRepo
import com.amin.robloxbooster.data.stabilityOf
import com.amin.robloxbooster.ui.components.FrameTimeGraph
import com.amin.robloxbooster.ui.components.GlowButton
import com.amin.robloxbooster.ui.components.LineGraph
import com.amin.robloxbooster.ui.components.SectionCard
import com.amin.robloxbooster.ui.components.StatTile
import com.amin.robloxbooster.util.Format
import kotlin.math.roundToInt

@Composable
fun FpsScreen(viewModel: MainViewModel, modifier: Modifier = Modifier) {
    val stats by viewModel.fpsMeter.state.collectAsState()
    val tools = remember { viewModel.detectGameTools() }
    var measuring by remember { mutableStateOf(true) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ------------------------------------------------------ big number
        SectionCard(title = stringResource(R.string.fps_current)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stats.fps.roundToInt().toString(),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "FPS",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    val (_, labelIdx, _) = stabilityOf(stats)
                    val labelRes = when (labelIdx) {
                        0 -> R.string.fps_stable
                        1 -> R.string.fps_ok
                        else -> R.string.fps_unstable
                    }
                    Text(
                        text = "${stringResource(R.string.fps_stability)}: " +
                            stringResource(labelRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = when (labelIdx) {
                            0 -> Color(0xFF22C55E)
                            1 -> Color(0xFFF97316)
                            else -> Color(0xFFFF2E4D)
                        }
                    )
                }
                GlowButton(
                    text = stringResource(
                        if (measuring) R.string.fps_stop else R.string.fps_start
                    ),
                    onClick = {
                        if (measuring) viewModel.fpsMeter.stop()
                        else viewModel.fpsMeter.start()
                        measuring = !measuring
                    },
                    primary = !measuring,
                    icon = if (measuring) Icons.Filled.Stop else Icons.Filled.PlayArrow
                )
            }
        }

        // --------------------------------------------------- summary tiles
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(
                label = stringResource(R.string.fps_avg),
                value = stats.fps.roundToInt().toString(),
                sub = "FPS",
                accent = true,
                modifier = Modifier.weight(1f)
            )
            StatTile(
                label = stringResource(R.string.fps_min),
                value = stats.minFps.roundToInt().toString(),
                sub = "FPS",
                modifier = Modifier.weight(1f)
            )
            StatTile(
                label = stringResource(R.string.fps_jank),
                value = "${stats.jankPct.roundToInt()}%",
                sub = stringResource(R.string.fps_frame_time) + " > 33 ms",
                modifier = Modifier.weight(1f)
            )
        }

        // ------------------------------------------------------ frame time
        SectionCard(title = stringResource(R.string.fps_frame_time)) {
            FrameTimeGraph(frameTimesMs = stats.frameTimesMs)
            Spacer(Modifier.height(6.dp))
            Text(
                text = "avg ${Format.ms(stats.avgFrameMs)} ms — " +
                    stringResource(R.string.fps_units_ms),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // ------------------------------------------------------- history
        SectionCard(title = stringResource(R.string.fps_history)) {
            if (stats.historyFps.isEmpty()) {
                Text(
                    text = stringResource(R.string.not_measured),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LineGraph(values = stats.historyFps)
            }
        }

        // ---------------------------------------------------- explanation
        SectionCard(title = stringResource(R.string.fps_explain_title)) {
            Text(
                text = stringResource(R.string.fps_explain_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // -------------------------------------------------- system tools
        SectionCard(title = stringResource(R.string.fps_system_tools)) {
            if (tools.isEmpty()) {
                Text(
                    text = stringResource(R.string.fps_tools_none),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                tools.forEach { tool ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        Text(
                            text = tool.label,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        GlowButton(
                            text = stringResource(R.string.fps_open_tool),
                            onClick = { viewModel.launchGameTool(tool) },
                            primary = false,
                            icon = Icons.Filled.Launch
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}
