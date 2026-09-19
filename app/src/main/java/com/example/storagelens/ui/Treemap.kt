package com.example.storagelens.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.example.storagelens.data.FolderStat
import com.example.storagelens.util.formatBytes
import kotlin.math.roundToInt

private data class TileRect(val x: Int, val y: Int, val w: Int, val h: Int)

@Composable
fun FolderTreemap(folders: List<FolderStat>, modifier: Modifier = Modifier) {
    val visible = folders.filter { it.size > 0 }.take(8)
    if (visible.isEmpty()) return

    Layout(
        modifier = modifier,
        content = {
            visible.forEachIndexed { index, f ->
                val container = when (index % 4) {
                    0 -> MaterialTheme.colorScheme.primaryContainer
                    1 -> MaterialTheme.colorScheme.secondaryContainer
                    2 -> MaterialTheme.colorScheme.tertiaryContainer
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
                Surface(color = container, shape = RoundedCornerShape(12.dp)) {
                    Box(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.BottomStart) {
                        Text(
                            "${f.name}\n${formatBytes(f.size)}",
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val rects = treemapRects(visible.map { it.size.toDouble() }, 0, 0, width, height, true)
        val placeables = measurables.mapIndexed { i, measurable ->
            val r = rects[i]
            measurable.measure(Constraints.fixed(r.w.coerceAtLeast(1), r.h.coerceAtLeast(1)))
        }
        layout(width, height) {
            placeables.forEachIndexed { i, p ->
                val r = rects[i]
                p.placeRelative(r.x, r.y)
            }
        }
    }
}

private fun treemapRects(weights: List<Double>, x: Int, y: Int, w: Int, h: Int, vertical: Boolean): List<TileRect> {
    if (weights.size == 1) return listOf(TileRect(x + 2, y + 2, (w - 4).coerceAtLeast(1), (h - 4).coerceAtLeast(1)))
    val total = weights.sum().coerceAtLeast(1.0)
    var running = 0.0
    var split = 1
    while (split < weights.size - 1 && running + weights[split - 1] < total / 2.0) {
        running += weights[split - 1]
        split++
    }
    val first = weights.take(split)
    val second = weights.drop(split)
    val ratio = first.sum() / total
    return if (vertical) {
        val w1 = (w * ratio).roundToInt().coerceIn(1, (w - 1).coerceAtLeast(1))
        treemapRects(first, x, y, w1, h, false) + treemapRects(second, x + w1, y, w - w1, h, false)
    } else {
        val h1 = (h * ratio).roundToInt().coerceIn(1, (h - 1).coerceAtLeast(1))
        treemapRects(first, x, y, w, h1, true) + treemapRects(second, x, y + h1, w, h - h1, true)
    }
}
