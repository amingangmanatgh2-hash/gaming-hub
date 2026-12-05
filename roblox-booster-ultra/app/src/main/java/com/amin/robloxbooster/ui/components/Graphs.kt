package com.amin.robloxbooster.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Generic line chart used for ping stability and FPS history.
 * Values are real samples collected by the monitors.
 */
@Composable
fun LineGraph(
    values: List<Float>,
    modifier: Modifier = Modifier,
    lineColor: Color = MaterialTheme.colorScheme.primary,
    fillColor: Boolean = true
) {
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(120.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
        ) {
            // Background grid
            drawLine(
                color = surfaceVariant,
                start = Offset(0f, size.height / 2f),
                end = Offset(size.width, size.height / 2f),
                strokeWidth = 1f
            )
            if (values.isEmpty() || values.size < 2) return@Canvas

            val min = values.minOrNull() ?: 0f
            val max = values.maxOrNull() ?: 0f
            val range = (max - min).takeIf { it > 0f } ?: 1f
            val pad = 8f

            fun point(i: Int, v: Float): Offset {
                val x = i * (size.width / (values.size - 1).coerceAtLeast(1))
                val norm = (v - min) / range
                val y = size.height - pad - norm * (size.height - 2 * pad)
                return Offset(x, y)
            }

            val path = Path()
            values.forEachIndexed { i, v ->
                val p = point(i, v)
                if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }

            if (fillColor) {
                val fill = Path().apply {
                    addPath(path)
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(
                    path = fill,
                    brush = Brush.verticalGradient(
                        colors = listOf(lineColor.copy(alpha = 0.35f), Color.Transparent)
                    )
                )
            }
            drawPath(path = path, color = lineColor, style = Stroke(width = 3f))
        }
    }
}

/**
 * Frame-time graph with 16.7 ms (60 FPS) and 33.3 ms (30 FPS) guides.
 * Data comes from Choreographer callbacks of this app's UI.
 */
@Composable
fun FrameTimeGraph(
    frameTimesMs: List<Float>,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant
    val amber = Color(0xFFF97316)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(140.dp)
    ) {
        Canvas(Modifier.fillMaxWidth().height(140.dp)) {
            if (frameTimesMs.isEmpty()) {
                drawLine(
                    color = surfaceVariant,
                    start = Offset(0f, size.height / 2f),
                    end = Offset(size.width, size.height / 2f)
                )
                return@Canvas
            }
            val shown = frameTimesMs.takeLast(120)
            val maxMs = maxOf(shown.maxOrNull() ?: 0f, 33.3f * 1.4f)
            val pad = 6f

            fun yFor(ms: Float): Float {
                val norm = (ms / maxMs).coerceIn(0f, 1f)
                return size.height - pad - norm * (size.height - 2 * pad)
            }

            // Guide lines: 16.7ms (subtle) and 33.3ms (amber)
            drawLine(
                color = Color(0x55FFFFFF),
                start = Offset(0f, yFor(16.7f)),
                end = Offset(size.width, yFor(16.7f)),
                strokeWidth = 1f
            )
            drawLine(
                color = amber.copy(alpha = 0.7f),
                start = Offset(0f, yFor(33.3f)),
                end = Offset(size.width, yFor(33.3f)),
                strokeWidth = 1.5f
            )

            val path = Path()
            shown.forEachIndexed { i, ms ->
                val x = i * (size.width / (shown.size - 1).coerceAtLeast(1))
                val y = yFor(ms)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color = primary, style = Stroke(width = 2.5f))
        }
    }
}
