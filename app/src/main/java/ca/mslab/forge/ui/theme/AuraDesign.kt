package ca.mslab.forge.ui.theme

import androidx.annotation.DrawableRes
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
import androidx.compose.foundation.Image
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
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ca.mslab.forge.R

/**
 * Forge engravings and subtle accents, decoupled from the colour palette
 * so you can pair any colour family with any backdrop.
 */
enum class ForgeBackdropStyle(val label: String, val detail: String, @DrawableRes val drawable: Int?) {
    Aurora("Aurora", "Layered ribbons of light across the top", null),
    Tide("Tide", "Flowing contour lines above the conversation", null),
    Summit("Summit", "Overlapping mountain ridges along the bottom", null),
    Relay("Relay", "A constellation of linked agents across the top", null),
    Prism("Prism", "Faceted glass in the upper right corner", null),
    Pulse("Pulse", "A rhythm of vertical bars along the bottom", null),
    Monolith("Monolith", "Engraved architectural prism sunburst & astrolabe rings", R.drawable.art_forge_monolith),
    Scanline("Scanline", "CRT halftone scanline forged wave & targeting reticle", R.drawable.art_forge_scanline),
    Silicon("Silicon", "Engraved processor die & 45° routed bus cathedral", R.drawable.art_forge_silicon),
    Lattice("Lattice", "Multi-depth isometric wireframe megastructure", R.drawable.art_forge_lattice),
    Halo("Halo", "A soft glow in the upper right corner", null),
    Orbit("Orbit", "Fine concentric arcs in the upper left corner", null),
    Dusk("Dusk", "A low band of light along the bottom edge", null),
    Clean("Clean", "Pure tonal canvas without background artwork", null);

    companion object {
        fun of(saved: String?): ForgeBackdropStyle = when (saved?.lowercase()) {
            "blueprint", "monolith" -> Monolith
            "anvil", "scanline" -> Scanline
            "circuit", "silicon" -> Silicon
            "lattice" -> Lattice
            "clean", "none" -> Clean
            else -> entries.firstOrNull {
                it.name.equals(saved, ignoreCase = true) || it.label.equals(saved, ignoreCase = true)
            } ?: Monolith
        }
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
 * Full-screen engravings or a small accent confined to one edge.
 * In Dark mode: monochrome luminous engraving subtly veiled with the palette's tone and provider glow.
 * In Light mode: luminance-inverted ink-on-paper etching so artwork stays crisp on light surfaces.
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
    val resId = style.drawable

    Box(modifier.fillMaxSize().background(canvas)) {
        if (resId != null) {
            val filter = remember(isDark) {
                if (isDark) {
                    ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0.14f) })
                } else {
                    ColorFilter.colorMatrix(
                        ColorMatrix(
                            floatArrayOf(
                                -0.30f, -0.59f, -0.11f, 0f, 255f,
                                -0.30f, -0.59f, -0.11f, 0f, 255f,
                                -0.30f, -0.59f, -0.11f, 0f, 255f,
                                0f, 0f, 0f, 1f, 0f,
                            ),
                        ),
                    )
                }
            }
            Image(
                painter = painterResource(resId),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.Center,
                alpha = when {
                    isDark && chatVeil -> 0.22f
                    isDark -> 0.30f
                    chatVeil -> 0.11f
                    else -> 0.15f
                },
                colorFilter = filter,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to glow.copy(alpha = if (isDark) 0.14f else 0.04f),
                            0.24f to canvas.copy(alpha = if (isDark) 0.32f else 0.56f),
                            0.72f to canvas.copy(alpha = if (isDark) 0.44f else 0.64f),
                            1.0f to canvas.copy(alpha = if (isDark) 0.66f else 0.76f),
                        ),
                    ),
            )
        } else if (style != ForgeBackdropStyle.Clean) {
            val strength = ForgeTheme.state.backdropStrength.factor
            val bottom = style == ForgeBackdropStyle.Dusk || style == ForgeBackdropStyle.Summit || style == ForgeBackdropStyle.Pulse
            val height = when (style) {
                ForgeBackdropStyle.Dusk -> 0.18f
                ForgeBackdropStyle.Halo, ForgeBackdropStyle.Orbit -> 0.28f
                else -> 0.38f
            }
            val edge = Modifier.align(if (bottom) Alignment.BottomCenter else Alignment.TopCenter)
                .fillMaxWidth().fillMaxHeight(height).clipToBounds()
            val intensity = strength * (if (chatVeil) 0.68f else 1f)
            if (style == ForgeBackdropStyle.Halo || style == ForgeBackdropStyle.Orbit || style == ForgeBackdropStyle.Dusk) {
                val opacity = (if (isDark) 0.15f else 0.10f) * intensity
                Canvas(edge) {
                    val tint = glow.copy(alpha = opacity)
                    val clear = glow.copy(alpha = 0f)
                    when (style) {
                        ForgeBackdropStyle.Halo -> drawRect(
                            Brush.radialGradient(listOf(tint, clear), Offset(size.width, 0f), size.height),
                        )
                        ForgeBackdropStyle.Orbit -> {
                            val radius = size.minDimension
                            for (i in 1..6) {
                                drawCircle(
                                    glow.copy(alpha = opacity * (7 - i) / 6f),
                                    radius * (0.24f + i * 0.12f),
                                    center = Offset.Zero,
                                    style = Stroke(width = 1.dp.toPx()),
                                )
                            }
                        }
                        ForgeBackdropStyle.Dusk -> drawRect(Brush.verticalGradient(listOf(clear, tint)))
                        else -> Unit
                    }
                }
            } else {
                Box(edge.edgeArt(style, glow, (if (isDark) 0.44f else 0.33f) * intensity))
            }
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to glow.copy(alpha = if (isDark) 0.08f else 0.03f),
                            0.35f to Color.Transparent,
                        ),
                    ),
            )
        }
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            content()
        }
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
    ) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            content()
        }
    }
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
