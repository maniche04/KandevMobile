package ca.mslab.forge.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ca.mslab.forge.R
import ca.mslab.forge.ui.theme.AuraHairline
import ca.mslab.forge.ui.theme.AuraShapes
import ca.mslab.forge.ui.theme.ForgeCodeFont
import ca.mslab.forge.ui.theme.ForgeTheme
import ca.mslab.forge.ui.theme.SubtlePulseDot
import ca.mslab.forge.ui.theme.VeiledPanel
import ca.mslab.forge.ui.theme.providerAccentColor
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Icon, label and colors for a task or session state. */
internal data class StateVisual(val label: String, val icon: ImageVector, val color: Color, val container: Color, val active: Boolean = false)

private val RUNNING_STATES = setOf("RUNNING", "STARTING", "IN_PROGRESS", "SCHEDULING")

@Composable
internal fun stateVisual(state: String?): StateVisual {
    val status = ForgeTheme.status
    val scheme = MaterialTheme.colorScheme
    val value = state.orEmpty().uppercase()
    return when (value) {
        "RUNNING", "IN_PROGRESS" -> StateVisual(value.label(), Icons.Rounded.PlayCircle, status.info, status.infoContainer, true)
        "STARTING", "SCHEDULING" -> StateVisual(value.label(), Icons.Rounded.HourglassTop, status.info, status.infoContainer, true)
        "WAITING_FOR_INPUT" -> StateVisual("Your turn", Icons.Rounded.BackHand, status.warning, status.warningContainer)
        "REVIEW" -> StateVisual("Review", Icons.Rounded.RateReview, scheme.primary, scheme.primaryContainer)
        "BLOCKED" -> StateVisual("Blocked", Icons.Rounded.Block, status.warning, status.warningContainer)
        "COMPLETED", "DONE" -> StateVisual(value.label(), Icons.Rounded.CheckCircle, status.success, status.successContainer)
        "FAILED" -> StateVisual("Failed", Icons.Rounded.Error, scheme.error, scheme.errorContainer)
        "CANCELLED" -> StateVisual("Cancelled", Icons.Rounded.Cancel, status.neutral, status.neutralContainer)
        "CREATED", "TODO", "BACKLOG" -> StateVisual(value.label(), Icons.Rounded.RadioButtonUnchecked, status.neutral, status.neutralContainer)
        "" -> StateVisual("Unknown", Icons.Rounded.QuestionMark, status.neutral, status.neutralContainer)
        else -> StateVisual(value.label(), Icons.Rounded.Circle, status.neutral, status.neutralContainer, value in RUNNING_STATES)
    }
}

@Composable
internal fun StatusPill(visual: StateVisual, modifier: Modifier = Modifier) {
    Surface(
        modifier,
        color = visual.container.copy(alpha = 0.88f),
        contentColor = visual.color,
        shape = AuraShapes.chip,
        border = BorderStroke(0.75.dp, visual.color.copy(alpha = 0.32f)),
    ) {
        Row(
            Modifier.padding(start = 7.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (visual.active) SubtlePulseDot(visual.color, size = 6.5.dp, active = true)
            else Icon(visual.icon, null, Modifier.size(13.dp))
            Text(visual.label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** A small dot that breathes while something is live. */
@Composable
internal fun PulseDot(color: Color, modifier: Modifier = Modifier, size: Dp = 8.dp, pulsing: Boolean = true) {
    SubtlePulseDot(color = color, size = size, active = pulsing, modifier = modifier)
}

/** Resolves an agent profile id to its provider logo; installed by the app shell. */
internal val LocalAgentIcon = androidx.compose.runtime.staticCompositionLocalOf<(String?) -> ImageVector?> { { null } }

/** The provider's own logo (Claude, Codex, Gemini…) in its own colors; a generic spark until known. */
@Composable
internal fun AgentMark(
    profileId: String?,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    fallbackTint: Color = MaterialTheme.colorScheme.primary,
) {
    val logo = LocalAgentIcon.current(profileId)
    if (logo != null) androidx.compose.foundation.Image(logo, null, modifier.size(size))
    else Icon(Icons.Rounded.AutoAwesome, null, modifier.size(size), tint = fallbackTint)
}

/** Architectural chamfered badge framing a provider icon with subtle provider-tinted aura border. */
@Composable
internal fun AgentBadge(
    profileId: String?,
    agentName: String? = null,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
) {
    val dark = ForgeTheme.isDark
    val tint = providerAccentColor(agentName ?: profileId, dark) ?: MaterialTheme.colorScheme.primary
    Box(
        modifier
            .size(size)
            .clip(AuraShapes.chip)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.90f))
            .border(0.75.dp, tint.copy(alpha = 0.40f), AuraShapes.chip),
        contentAlignment = Alignment.Center,
    ) {
        AgentMark(profileId, size = size * 0.58f, fallbackTint = tint)
    }
}

/** Icon + text metadata, e.g. agent or executor name. */
@Composable
internal fun MetaItem(
    icon: ImageVector,
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    mono: Boolean = false,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, null, Modifier.size(14.dp), tint = color)
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontFamily = if (mono) ForgeCodeFont else null,
        )
    }
}

/** Chamfered architectural tag used for repositories, branches, and counts. */
@Composable
internal fun Tag(
    text: String,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
    content: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    mono: Boolean = false,
) {
    Surface(
        modifier,
        color = container,
        contentColor = content,
        shape = AuraShapes.chip,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
    ) {
        Row(
            Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(12.dp))
            Text(
                text,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontFamily = if (mono) ForgeCodeFont else null,
            )
        }
    }
}

/** Git additions/deletions in diff colors. */
@Composable
internal fun DiffStat(additions: Int, deletions: Int, modifier: Modifier = Modifier) {
    val status = ForgeTheme.status
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("+${compactCount(additions)}", style = MaterialTheme.typography.labelMedium, color = status.success, fontFamily = ForgeCodeFont)
        Text("−${compactCount(deletions)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error, fontFamily = ForgeCodeFont)
    }
}

@Composable
internal fun ForgeTopBar(
    title: String,
    subtitle: (@Composable () -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(ForgeTheme.chrome.copy(alpha = 0.82f))) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = if (onBack == null) 18.dp else 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = scheme.onSurface) }
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                subtitle?.invoke()
            }
            actions()
        }
        AuraHairline()
    }
}

@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

@Composable
internal fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        VeiledPanel(
            shape = AuraShapes.panel,
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
            borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
        ) {
            Icon(icon, null, Modifier.padding(16.dp).size(30.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        action?.invoke()
    }
}

@Composable
internal fun ErrorNotice(message: String, modifier: Modifier = Modifier) {
    Notice(
        message,
        Icons.Rounded.ErrorOutline,
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.88f),
        MaterialTheme.colorScheme.onErrorContainer,
        MaterialTheme.colorScheme.error,
        modifier,
    )
}

@Composable
internal fun InfoNotice(message: String, modifier: Modifier = Modifier, icon: ImageVector = Icons.Rounded.Info) {
    Notice(
        message,
        icon,
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
        MaterialTheme.colorScheme.onSurfaceVariant,
        MaterialTheme.colorScheme.primary,
        modifier,
    )
}

@Composable
private fun Notice(
    message: String,
    icon: ImageVector,
    container: Color,
    content: Color,
    accent: Color,
    modifier: Modifier,
) {
    VeiledPanel(
        modifier = modifier.fillMaxWidth(),
        shape = AuraShapes.panel,
        containerColor = container,
        borderColor = accent.copy(alpha = 0.32f),
        leftAccent = accent,
    ) {
        Row(
            Modifier.padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(icon, null, Modifier.padding(top = 1.dp).size(18.dp), tint = accent)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = content)
        }
    }
}

/** Signature Forge Aura obsidian-and-bronze chamfered emblem medallion (high contrast in both Light and Dark modes). */
@Composable
internal fun ForgeMarkBadge(size: Dp = 36.dp, modifier: Modifier = Modifier) {
    val shape = if (size >= 52.dp) AuraShapes.panel else AuraShapes.chip
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF281D15), Color(0xFF130F0C), Color(0xFF0A0908)),
                ),
            )
            .border(0.85.dp, Color(0x66D99A62), shape),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painterResource(R.drawable.forge_mark),
            contentDescription = "Forge",
            modifier = Modifier.size(size * 0.72f),
        )
    }
}

/** Chamfered icon tile used as an avatar for agents, files, and settings rows. */
@Composable
internal fun IconBadge(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    container: Color = MaterialTheme.colorScheme.primaryContainer,
    content: Color = MaterialTheme.colorScheme.onPrimaryContainer,
) {
    Box(
        modifier
            .size(size)
            .clip(AuraShapes.chip)
            .background(container)
            .border(0.75.dp, content.copy(alpha = 0.22f), AuraShapes.chip),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(size * 0.52f), tint = content)
    }
}

internal fun String.label() = lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

internal fun compactCount(value: Int): String = when {
    value >= 1_000_000 -> "%.1fM".format(value / 1_000_000.0)
    value >= 10_000 -> "${value / 1000}k"
    value >= 1_000 -> "%.1fk".format(value / 1000.0)
    else -> "$value"
}

private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")
private val dateFormat = DateTimeFormatter.ofPattern("MMM d")

/** "now", "5m", "3h", "2d", then a short date. Unparseable input yields an empty string. */
internal fun relativeTime(iso: String?, now: Instant = Instant.now()): String {
    val instant = iso?.takeIf { it.isNotBlank() }?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return ""
    val age = Duration.between(instant, now)
    return when {
        age.seconds < 60 -> "now"
        age.toMinutes() < 60 -> "${age.toMinutes()}m"
        age.toHours() < 24 -> "${age.toHours()}h"
        age.toDays() < 7 -> "${age.toDays()}d"
        else -> dateFormat.format(instant.atZone(ZoneId.systemDefault()))
    }
}

internal fun clockTime(iso: String?): String {
    val instant = iso?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return ""
    return clockFormat.format(instant.atZone(ZoneId.systemDefault()))
}
