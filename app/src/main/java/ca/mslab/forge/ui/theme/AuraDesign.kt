package ca.mslab.forge.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Procedural tech backdrops crafted specifically for Forge (decoupled from the colour palette).
 * Crisp Compose Canvas engineering surfaces that adapt cleanly to both Light and Dark modes.
 */
enum class ForgeBackdropStyle(val label: String, val detail: String) {
    Blueprint("Blueprint", "Precision drafting grid with registration reticles"),
    Lattice("Lattice", "Isometric architectural mesh & angled facets"),
    Circuit("Circuit", "Subtle PCB signal traces and terminal nodes"),
    Anvil("Anvil", "Concentric forged-steel radar arcs & crosshairs"),
    Clean("Clean", "Pure tonal canvas without background geometry");

    companion object {
        fun of(saved: String?): ForgeBackdropStyle =
            entries.firstOrNull { it.name.equals(saved, ignoreCase = true) || it.label.equals(saved, ignoreCase = true) } ?: Blueprint
    }
}

/** Sharp 45° diagonal-chamfered architectural geometry across buttons, chips, cards, and sheets. */
object AuraShapes {
    /** Asymmetric 45° chamfer (top-right + bottom-left) for primary actions & segment bars. */
    val action = CutCornerShape(topStart = 0.dp, topEnd = 9.dp, bottomEnd = 0.dp, bottomStart = 9.dp)
    /** Tight 45° chamfer for chips, tags, inline badges, and code blocks. */
    val chip = CutCornerShape(topStart = 0.dp, topEnd = 6.dp, bottomEnd = 0.dp, bottomStart = 6.dp)
    /** Architectural chamfered panel for cards, composer, inputs, and notices. */
    val panel = CutCornerShape(topStart = 0.dp, topEnd = 12.dp, bottomEnd = 0.dp, bottomStart = 12.dp)
    /** User message bubble with crisp diagonal chamfer. */
    val mine = CutCornerShape(topStart = 9.dp, topEnd = 0.dp, bottomEnd = 0.dp, bottomStart = 9.dp)
    /** Bottom sheets & dialogs with clean chamfered top corners. */
    val sheet = CutCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomEnd = 0.dp, bottomStart = 0.dp)
}

/** Provider-specific identity accent for subtle ambient aura and provider chips. */
fun providerAccentColor(identifier: String?, dark: Boolean): Color? {
    val key = identifier?.lowercase().orEmpty()
    if (key.isBlank()) return null
    return when {
        "claude" in key || "anthropic" in key -> if (dark) Color(0xFFE8986E) else Color(0xFFC25C2E)
        "openai" in key || "codex" in key || "gpt" in key -> if (dark) Color(0xFF6DD4A8) else Color(0xFF1F7A54)
        "gemini" in key || "antigravity" in key || "google" in key -> if (dark) Color(0xFF7EB4FF) else Color(0xFF2860B8)
        "opencode" in key -> if (dark) Color(0xFFC59BFF) else Color(0xFF6B3DB8)
        "pi" == key || key.startsWith("pi-") || key.startsWith("pi_") -> if (dark) Color(0xFF6CD2E8) else Color(0xFF1D748B)
        "cursor" in key -> if (dark) Color(0xFF9FB5D6) else Color(0xFF3E5578)
        else -> null
    }
}

/** Purposeful haptics: decisions, ticks, toggles. Never per streamed token. */
class ForgeHaptics(private val h: HapticFeedback) {
    fun confirm() = h.performHapticFeedback(HapticFeedbackType.Confirm)
    fun reject() = h.performHapticFeedback(HapticFeedbackType.Reject)
    fun tick() = h.performHapticFeedback(HapticFeedbackType.SegmentTick)
    fun toggle(on: Boolean) = h.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
    fun press() = h.performHapticFeedback(HapticFeedbackType.ContextClick)
}

@Composable
fun rememberForgeHaptics(): ForgeHaptics {
    val h = LocalHapticFeedback.current
    return remember(h) { ForgeHaptics(h) }
}

/** Subtle tactile spring compression on press, respecting system reduced motion. */
@Composable
fun Modifier.pressScale(interaction: MutableInteractionSource, pressed: Float = 0.96f): Modifier {
    val isPressed by interaction.collectIsPressedAsState()
    val reduced = ForgeTheme.reducedMotion
    val scale by animateFloatAsState(
        targetValue = if (isPressed && !reduced) pressed else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "pressScale",
    )
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/**
 * Full-screen atmospheric Forge procedural backdrop.
 * Combines palette surface, subtle top-right ambient aura (tinted by active provider or palette primary),
 * and razor-sharp Compose Canvas drafting/circuit/lattice/anvil geometry.
 */
@Composable
fun ForgeBackdrop(
    modifier: Modifier = Modifier,
    style: ForgeBackdropStyle = ForgeTheme.backdrop,
    chatVeil: Boolean = false,
    accentOverride: Color? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val isDark = ForgeTheme.isDark
    val canvas = MaterialTheme.colorScheme.surface
    val glow = accentOverride ?: MaterialTheme.colorScheme.primary
    val lineColor = MaterialTheme.colorScheme.onSurface
    val accentLine = glow

    Box(modifier.fillMaxSize().background(canvas)) {
        if (style != ForgeBackdropStyle.Clean) {
            val strength = when {
                isDark && chatVeil -> 0.68f
                isDark -> 1.0f
                chatVeil -> 0.55f
                else -> 0.85f
            }
            Canvas(Modifier.fillMaxSize()) {
                // Soft ambient radial glow anchored near top-right corner
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            glow.copy(alpha = (if (isDark) 0.14f else 0.06f) * strength),
                            glow.copy(alpha = (if (isDark) 0.04f else 0.015f) * strength),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.85f, size.height * 0.10f),
                        radius = size.maxDimension * 0.65f,
                    ),
                )
                // Secondary cooler counter-glow near bottom-left
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentLine.copy(alpha = (if (isDark) 0.07f else 0.03f) * strength),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.12f, size.height * 0.86f),
                        radius = size.maxDimension * 0.50f,
                    ),
                )

                val baseAlpha = (if (isDark) 0.075f else 0.055f) * strength
                val hiAlpha = (if (isDark) 0.16f else 0.11f) * strength
                when (style) {
                    ForgeBackdropStyle.Blueprint -> drawBlueprintGrid(lineColor.copy(alpha = baseAlpha), accentLine.copy(alpha = hiAlpha))
                    ForgeBackdropStyle.Lattice -> drawIsometricLattice(lineColor.copy(alpha = baseAlpha), accentLine.copy(alpha = hiAlpha))
                    ForgeBackdropStyle.Circuit -> drawCircuitTraces(lineColor.copy(alpha = baseAlpha * 1.15f), accentLine.copy(alpha = hiAlpha))
                    ForgeBackdropStyle.Anvil -> drawAnvilRadial(lineColor.copy(alpha = baseAlpha * 1.1f), accentLine.copy(alpha = hiAlpha))
                    ForgeBackdropStyle.Clean -> Unit
                }
            }
            // Subtle bottom grounding veil so content & docks read crisply
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.68f to canvas.copy(alpha = if (chatVeil) 0.42f else 0.20f),
                        1.0f to canvas.copy(alpha = if (chatVeil) 0.64f else 0.45f),
                    ),
                ),
            )
        }
        content()
    }
}

private fun DrawScope.drawBlueprintGrid(minor: Color, accent: Color) {
    val step = 32.dp.toPx()
    val majorEvery = 4
    val stroke = 0.75.dp.toPx()
    val cols = (size.width / step).toInt() + 1
    val rows = (size.height / step).toInt() + 1
    for (c in 0..cols) {
        val x = c * step
        val isMajor = c % majorEvery == 0
        drawLine(if (isMajor) accent.copy(alpha = accent.alpha * 0.55f) else minor, Offset(x, 0f), Offset(x, size.height), stroke)
    }
    for (r in 0..rows) {
        val y = r * step
        val isMajor = r % majorEvery == 0
        drawLine(if (isMajor) accent.copy(alpha = accent.alpha * 0.55f) else minor, Offset(0f, y), Offset(size.width, y), stroke)
    }
    // Precision drafting crosshairs at major intersections
    val arm = 5.dp.toPx()
    val crossStroke = 1.dp.toPx()
    for (c in majorEvery..cols step majorEvery) {
        for (r in majorEvery..rows step majorEvery) {
            val x = c * step
            val y = r * step
            drawLine(accent, Offset(x - arm, y), Offset(x + arm, y), crossStroke)
            drawLine(accent, Offset(x, y - arm), Offset(x, y + arm), crossStroke)
        }
    }
    // Subtle 45° architectural corner brackets
    val pad = 16.dp.toPx()
    val bracket = 22.dp.toPx()
    val bStroke = 1.25.dp.toPx()
    drawLine(accent, Offset(size.width - pad - bracket, pad), Offset(size.width - pad, pad), bStroke)
    drawLine(accent, Offset(size.width - pad, pad), Offset(size.width - pad, pad + bracket), bStroke)
    drawLine(accent, Offset(pad, size.height - pad - bracket), Offset(pad, size.height - pad), bStroke)
    drawLine(accent, Offset(pad, size.height - pad), Offset(pad + bracket, size.height - pad), bStroke)
}

private fun DrawScope.drawIsometricLattice(minor: Color, accent: Color) {
    val spacing = 46.dp.toPx()
    val stroke = 0.8.dp.toPx()
    val angle = PI / 6.0 // 30° isometric lines
    val dx = cos(angle).toFloat()
    val dy = sin(angle).toFloat()
    val diag = size.maxDimension * 1.6f
    val count = ((size.width + size.height) / spacing).toInt() + 4
    for (i in -count..count) {
        val offset = i * spacing
        val color = if (i % 4 == 0) accent.copy(alpha = accent.alpha * 0.65f) else minor
        drawLine(color, Offset(offset - diag * dx, -diag * dy), Offset(offset + diag * dx, diag * dy), stroke)
        drawLine(color, Offset(offset + diag * dx, -diag * dy), Offset(offset - diag * dx, diag * dy), stroke)
    }
    // Highlighted chamfered diamond focal frame in upper-right quadrant
    val cx = size.width * 0.78f
    val cy = size.height * 0.24f
    val r = 68.dp.toPx()
    val diamond = Path().apply {
        moveTo(cx, cy - r * 0.6f)
        lineTo(cx + r, cy)
        lineTo(cx, cy + r * 0.6f)
        lineTo(cx - r, cy)
        close()
    }
    drawPath(diamond, accent, style = Stroke(width = 1.2.dp.toPx()))
}

private fun DrawScope.drawCircuitTraces(minor: Color, accent: Color) {
    val unit = 36.dp.toPx()
    val stroke = 1.dp.toPx()
    val nodeR = 2.8.dp.toPx()
    // Deterministic architectural PCB traces routed with 45° chamfers
    val traces = listOf(
        listOf(0.05f to 0.14f, 0.24f to 0.14f, 0.30f to 0.20f, 0.62f to 0.20f, 0.68f to 0.14f, 0.94f to 0.14f),
        listOf(0.96f to 0.28f, 0.76f to 0.28f, 0.68f to 0.36f, 0.42f to 0.36f),
        listOf(0.04f to 0.48f, 0.20f to 0.48f, 0.28f to 0.56f, 0.52f to 0.56f),
        listOf(0.95f to 0.64f, 0.72f to 0.64f, 0.64f to 0.72f, 0.28f to 0.72f, 0.22f to 0.78f, 0.06f to 0.78f),
        listOf(0.14f to 0.88f, 0.48f to 0.88f, 0.54f to 0.82f, 0.86f to 0.82f),
    )
    // Subtle dot matrix backing
    val cols = (size.width / unit).toInt()
    val rows = (size.height / unit).toInt()
    for (c in 1..cols) {
        for (r in 1..rows) {
            drawCircle(minor, radius = 0.9.dp.toPx(), center = Offset(c * unit, r * unit))
        }
    }
    traces.forEachIndexed { idx, pts ->
        val path = Path().apply {
            pts.forEachIndexed { i, (fx, fy) ->
                val x = size.width * fx
                val y = size.height * fy
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        val color = if (idx % 2 == 0) accent.copy(alpha = accent.alpha * 0.75f) else minor
        drawPath(path, color, style = Stroke(width = stroke))
        val end = pts.last()
        val start = pts.first()
        drawCircle(color, radius = nodeR, center = Offset(size.width * end.first, size.height * end.second), style = Stroke(width = stroke))
        drawCircle(color, radius = nodeR * 0.55f, center = Offset(size.width * start.first, size.height * start.second))
    }
}

private fun DrawScope.drawAnvilRadial(minor: Color, accent: Color) {
    val cx = size.width * 0.82f
    val cy = size.height * 0.18f
    val maxR = size.maxDimension * 0.85f
    val rings = 7
    val dash = PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 6.dp.toPx()))
    for (i in 1..rings) {
        val r = maxR * (i / rings.toFloat())
        val isAccent = i == 2 || i == 4
        drawCircle(
            color = if (isAccent) accent.copy(alpha = accent.alpha * 0.7f) else minor,
            radius = r,
            center = Offset(cx, cy),
            style = Stroke(width = if (isAccent) 1.1.dp.toPx() else 0.75.dp.toPx(), pathEffect = if (i % 2 == 1) dash else null),
        )
    }
    // Radiating precision spokes
    val spokeCount = 8
    for (s in 0 until spokeCount) {
        val rad = (s * 45.0) * PI / 180.0
        drawLine(
            minor,
            Offset(cx + cos(rad).toFloat() * 24.dp.toPx(), cy + sin(rad).toFloat() * 24.dp.toPx()),
            Offset(cx + cos(rad).toFloat() * maxR, cy + sin(rad).toFloat() * maxR),
            strokeWidth = 0.7.dp.toPx(),
        )
    }
}

/**
 * Interlocking diagonal-slashed segment control — NO rounded pill buttons.
 * Adjacent segments meet along crisp parallel diagonal cuts (`/`).
 */
@Composable
fun DiagonalSegmentBar(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
) {
    val scheme = MaterialTheme.colorScheme
    val hairline = scheme.outlineVariant
    val slantFraction = 0.24f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(AuraShapes.action)
            .background(scheme.surfaceContainerLow.copy(alpha = 0.86f))
            .border(0.75.dp, hairline, AuraShapes.action),
    ) {
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { idx, label ->
                val isSelected = idx == selected
                val bg by animateColorAsState(if (isSelected) scheme.primary else Color.Transparent, label = "segBg")
                val fg by animateColorAsState(if (isSelected) scheme.onPrimary else scheme.onSurfaceVariant, label = "segFg")
                val isFirst = idx == 0
                val isLast = idx == options.lastIndex

                val segmentShape = remember(isFirst, isLast, slantFraction) {
                    GenericShape { size, _ ->
                        val dx = size.height * slantFraction
                        val leftTop = if (isFirst) 0f else dx
                        val leftBottom = 0f
                        val rightTop = size.width
                        val rightBottom = if (isLast) size.width else size.width - dx
                        moveTo(leftTop, 0f)
                        lineTo(rightTop, 0f)
                        lineTo(rightBottom, size.height)
                        lineTo(leftBottom, size.height)
                        close()
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(segmentShape)
                        .background(bg)
                        .drawWithContent {
                            drawContent()
                            if (!isLast && !isSelected) {
                                val dx = size.height * slantFraction
                                drawLine(
                                    color = hairline.copy(alpha = 0.85f),
                                    start = Offset(size.width, 0f),
                                    end = Offset(size.width - dx, size.height),
                                    strokeWidth = 0.75.dp.toPx(),
                                )
                            }
                        }
                        .clickable(role = Role.RadioButton) { onSelect(idx) }
                        .semantics {
                            this.role = Role.RadioButton
                            stateDescription = if (isSelected) "Selected" else "Not selected"
                        }
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Stacked diagonal choice group for 2–6 options. */
@Composable
fun ForgeChoiceGroup(
    options: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    val rows = if (options.size <= 4) listOf(options.indices.toList()) else options.indices.chunked((options.size + 1) / 2)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { row ->
            DiagonalSegmentBar(
                options = row.map { options[it] },
                selected = row.indexOf(selected),
                onSelect = { pos -> onSelect(row[pos]) },
                height = 40.dp,
            )
        }
    }
}

/** Chamfered architectural veiled panel — diagonal-cut corners, crisp hairline, optional 3dp left accent rail. */
@Composable
fun VeiledPanel(
    modifier: Modifier = Modifier,
    shape: Shape = AuraShapes.panel,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.86f),
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    leftAccent: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(containerColor)
            .border(BorderStroke(0.75.dp, borderColor.copy(alpha = 0.85f)), shape)
            .then(
                if (leftAccent != null) Modifier.drawWithContent {
                    drawContent()
                    drawRect(
                        color = leftAccent,
                        topLeft = Offset.Zero,
                        size = Size(3.dp.toPx(), size.height),
                    )
                } else Modifier,
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        content = content,
    )
}

/** Subtle breathing pulse dot with halo, respecting reduced motion. */
@Composable
fun SubtlePulseDot(
    color: Color,
    size: Dp = 7.dp,
    active: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val reduced = ForgeTheme.reducedMotion
    val alpha = if (active && !reduced) {
        val inf = rememberInfiniteTransition(label = "pulseDot")
        inf.animateFloat(
            initialValue = 0.30f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Reverse),
            label = "a",
        ).value
    } else 1f
    Canvas(modifier.size(size)) {
        if (active) {
            drawCircle(color.copy(alpha = alpha * 0.28f), radius = this.size.minDimension * 0.88f)
        }
        drawCircle(color.copy(alpha = alpha), radius = this.size.minDimension * 0.45f)
    }
}

/** Razor-thin animated chromatic spectrum rim along the chat composer edge. */
@Composable
fun PrismaticSpectrumEdge(
    modifier: Modifier = Modifier,
    active: Boolean = true,
    height: Dp = 2.dp,
    accentOverride: Color? = null,
) {
    if (!ForgeTheme.spectrumRim) return
    val reduced = ForgeTheme.reducedMotion
    val scheme = MaterialTheme.colorScheme
    val status = ForgeTheme.status
    val core = accentOverride ?: scheme.primary
    val colors = remember(core, status.info, status.warning, status.success, scheme.outline) {
        listOf(scheme.outline, core, status.info, status.warning, status.success, core, scheme.outline)
    }
    val shift = if (reduced) 0.25f else {
        val inf = rememberInfiniteTransition(label = "spectrum")
        inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(if (active) 3600 else 8000, easing = LinearEasing)),
            label = "shift",
        ).value
    }
    Canvas(modifier.fillMaxWidth().height(height)) {
        val w = size.width
        val offsetX = w * shift
        drawRect(
            brush = Brush.linearGradient(
                colors = colors,
                start = Offset(offsetX - w, 0f),
                end = Offset(offsetX + w, 0f),
            ),
            alpha = if (active) 0.92f else 0.55f,
        )
    }
}

/** Chamfered primary action button (44–48dp tall). */
@Composable
fun ForgePrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    danger: Boolean = false,
    enabled: Boolean = true,
    busy: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val bg = if (danger) ForgeTheme.status.failed else MaterialTheme.colorScheme.primary
    val fg = if (danger) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onPrimary
    Row(
        modifier
            .heightIn(min = 44.dp)
            .pressScale(interaction)
            .clip(AuraShapes.action)
            .background(if (enabled && !busy) bg else bg.copy(alpha = 0.38f))
            .clickable(interaction, null, enabled = enabled && !busy, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = fg)
            Spacer(Modifier.width(8.dp))
        } else if (icon != null) {
            Icon(icon, null, Modifier.size(18.dp), tint = fg)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Chamfered secondary/tonal action button with crisp hairline border. */
@Composable
fun ForgeTonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
    accent: Color? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    val fg = accent ?: scheme.onSurface
    Row(
        modifier
            .heightIn(min = 42.dp)
            .pressScale(interaction)
            .clip(AuraShapes.action)
            .background(scheme.surfaceContainerHigh.copy(alpha = 0.88f))
            .border(0.75.dp, (accent ?: scheme.outlineVariant).copy(alpha = if (accent != null) 0.45f else 0.85f), AuraShapes.action)
            .clickable(interaction, null, enabled = enabled && !busy, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp, color = fg)
            Spacer(Modifier.width(6.dp))
        } else if (icon != null) {
            Icon(icon, null, Modifier.size(17.dp), tint = fg.copy(alpha = if (enabled) 1f else 0.38f))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg.copy(alpha = if (enabled) 1f else 0.38f),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Hairline horizontal rule. */
@Composable
fun AuraHairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(0.75.dp).background(MaterialTheme.colorScheme.outlineVariant))
}
