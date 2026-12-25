package ca.mslab.forge.ui.theme

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.sin

enum class BackdropStrength(val factor: Float) {
    Soft(0.55f), Medium(1f), Bold(1.55f);

    companion object {
        fun of(saved: String?) = entries.firstOrNull { it.name == saved } ?: Medium
    }
}

/** Paths are built once per size and tint. All coordinates stay inside the clipped edge panel. */
internal fun Modifier.edgeArt(style: ForgeBackdropStyle, color: Color, opacity: Float) = drawWithCache {
    val w = size.width
    val h = size.height
    val line = Stroke(1.4.dp.toPx())
    fun ink(amount: Float) = color.copy(alpha = opacity * amount)
    fun point(x: Float, y: Float) = Offset(w * x, h * y)
    fun polygon(points: List<Offset>) = Path().apply {
        moveTo(points.first().x, points.first().y)
        for (p in points.drop(1)) lineTo(p.x, p.y)
        close()
    }
    when (style) {
        ForgeBackdropStyle.Tide, ForgeBackdropStyle.Aurora -> {
            val tide = style == ForgeBackdropStyle.Tide
            val curves = List(if (tide) 13 else 3) { i ->
                val t = if (tide) i / 12f else i / 2f
                Path().apply {
                    moveTo(0f, h * (0.93f - t * 0.55f))
                    cubicTo(w * 0.32f, h * (0.86f - t), w * 0.62f, h * (0.08f + t * 0.34f), w, h * (0.56f - t * 0.48f))
                    if (!tide) {
                        lineTo(w, 0f)
                        lineTo(0f, 0f)
                        close()
                    }
                }
            }
            val wash = Brush.linearGradient(listOf(ink(0.15f), ink(0.64f), ink(0.06f)), Offset.Zero, point(1f, 0.6f))
            onDrawBehind {
                curves.forEachIndexed { i, path ->
                    if (tide) drawPath(path, ink(0.25f + i * 0.06f), style = line)
                    else drawPath(path, wash)
                }
            }
        }
        ForgeBackdropStyle.Summit -> {
            val peaks = listOf(
                polygon(listOf(point(0f, 1f), point(0.34f, 0.12f), point(0.8f, 1f))),
                polygon(listOf(point(0.32f, 1f), point(0.78f, 0.24f), point(1f, 0.65f), point(1f, 1f))),
                polygon(listOf(point(0f, 0.42f), point(0.72f, 1f), point(0f, 1f))),
            )
            val mist = Brush.verticalGradient(listOf(ink(0.88f), ink(0.12f)))
            onDrawBehind { peaks.forEach { drawPath(it, mist) } }
        }
        ForgeBackdropStyle.Relay -> {
            val nodes = listOf(point(0.04f, 0.42f), point(0.29f, 0.23f), point(0.5f, 0.58f),
                point(0.75f, 0.32f), point(0.96f, 0.6f), point(0.84f, 0.79f), point(0.65f, 0.87f))
            val links = listOf(0 to 1, 1 to 2, 2 to 3, 3 to 4, 3 to 5, 4 to 5, 2 to 6, 5 to 6)
            val radius = minOf(5.dp.toPx(), h * 0.062f)
            onDrawBehind {
                for ((a, b) in links) drawLine(ink(0.62f), nodes[a], nodes[b], line.width)
                for (node in nodes) {
                    drawCircle(ink(0.22f), radius * 2.4f, node)
                    drawCircle(ink(1f), radius, node)
                }
            }
        }
        ForgeBackdropStyle.Prism -> {
            val facets = List(6) { i ->
                polygon(listOf(point(1f, 0f), point(0.12f + i * 0.13f, 0f), point(0.5f + i * 0.1f, 0.94f - i * 0.08f)))
            }
            onDrawBehind {
                facets.forEachIndexed { i, path -> drawPath(path, ink(if (i % 2 == 0) 0.48f else 0.22f)) }
            }
        }
        ForgeBackdropStyle.Pulse -> {
            val bars = List(39) { i ->
                val x = (i + 0.5f) / 39f
                val level = 0.16f + 0.7f * sin(x * 8f) * sin(x * 8f) * (0.68f + 0.32f * sin(i * 1.8f))
                point(x, 1f - level)
            }
            val fade = Brush.verticalGradient(listOf(ink(1f), ink(0.26f)))
            onDrawBehind {
                bars.forEach { drawLine(fade, it, Offset(it.x, h), strokeWidth = w / 65f) }
            }
        }
        else -> onDrawBehind {}
    }
}
