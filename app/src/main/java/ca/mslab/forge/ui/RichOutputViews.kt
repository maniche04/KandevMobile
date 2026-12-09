package ca.mslab.forge.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ca.mslab.forge.data.*
import ca.mslab.forge.ui.theme.*
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Native Compose renderer for Kandev `show_rich_output_kandev` presentations (v1 and v2).
 * Renders Charts (line/bar with touch tooltips), Tables, StatusLists, KPI Metrics, Callouts,
 * FilePreviews, and Group/Stack containers with Forge Aura styling.
 */
@Composable
internal fun RichOutputCard(
    document: RichOutputDocument,
    onOpenFile: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    VeiledPanel(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = AuraShapes.panel,
        containerColor = scheme.surfaceContainer.copy(alpha = 0.90f),
        borderColor = scheme.primary.copy(alpha = 0.35f),
        leftAccent = scheme.primary,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconBadge(Icons.Rounded.AutoGraph, size = 26.dp)
                Column(Modifier.weight(1f)) {
                    Text(document.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    document.description?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                }
                Tag("v${document.version}", mono = true)
            }
            AuraHairline()
            RichNodeView(document.root, onOpenFile)
        }
    }
}

@Composable
private fun RichNodeView(node: RichNode, onOpenFile: (String) -> Unit) {
    when (node) {
        is RichNode.Stack -> {
            // Horizontal stacks stay vertical on phones to keep tables/charts readable.
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                node.children.forEach { RichNodeView(it, onOpenFile) }
            }
        }
        is RichNode.Group -> {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (node.title.isNotBlank()) {
                    Text(
                        node.title.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                node.children.forEach { RichNodeView(it, onOpenFile) }
            }
        }
        is RichNode.Text -> {
            SelectionContainer {
                Text(node.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            }
        }
        is RichNode.Callout -> RichCalloutView(node)
        is RichNode.Metrics -> RichMetricsView(node)
        is RichNode.StatusList -> RichStatusListView(node)
        is RichNode.Table -> RichTableView(node)
        is RichNode.Chart -> RichChartView(node)
        is RichNode.FilePreview -> RichFilePreviewView(node, onOpenFile)
    }
}

@Composable
private fun RichCalloutView(node: RichNode.Callout) {
    val status = ForgeTheme.status
    val scheme = MaterialTheme.colorScheme
    val (accent, container, icon) = when (node.kind.lowercase()) {
        "success" -> Triple(status.success, status.successContainer, Icons.Rounded.CheckCircle)
        "warning" -> Triple(status.warning, status.warningContainer, Icons.Rounded.WarningAmber)
        "error" -> Triple(status.failed, status.failedContainer, Icons.Rounded.ErrorOutline)
        else -> Triple(status.info, status.infoContainer, Icons.Rounded.Info)
    }
    VeiledPanel(
        modifier = Modifier.fillMaxWidth(),
        shape = AuraShapes.chip,
        containerColor = container.copy(alpha = 0.65f),
        borderColor = accent.copy(alpha = 0.35f),
        leftAccent = accent,
    ) {
        Row(
            Modifier.padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(icon, null, Modifier.padding(top = 1.dp).size(16.dp), tint = accent)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                node.title?.let { Text(it, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = scheme.onSurface) }
                SelectionContainer { Text(node.text, style = MaterialTheme.typography.bodySmall, color = scheme.onSurface) }
            }
        }
    }
}

@Composable
private fun RichMetricsView(node: RichNode.Metrics) {
    val scheme = MaterialTheme.colorScheme
    val rows = node.items.chunked(2)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { item ->
                    VeiledPanel(
                        modifier = Modifier.weight(1f),
                        shape = AuraShapes.chip,
                        containerColor = scheme.surfaceContainerHigh.copy(alpha = 0.86f),
                    ) {
                        Column(Modifier.padding(horizontal = 10.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                item.label.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                item.value,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                fontFamily = ForgeCodeFont,
                                color = scheme.primary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            item.detail?.let {
                                Text(it, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun RichStatusListView(node: RichNode.StatusList) {
    val status = ForgeTheme.status
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        node.title?.let { Text(it, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }
        VeiledPanel(
            modifier = Modifier.fillMaxWidth(),
            shape = AuraShapes.chip,
            containerColor = scheme.surfaceContainerLow.copy(alpha = 0.85f),
        ) {
            Column(Modifier.fillMaxWidth()) {
                node.items.forEachIndexed { idx, item ->
                    if (idx > 0) AuraHairline()
                    val (icon, color) = when (item.status) {
                        "passed" -> Icons.Rounded.CheckCircle to status.success
                        "failed" -> Icons.Rounded.Cancel to status.failed
                        "running" -> Icons.Rounded.PlayCircle to status.info
                        "skipped" -> Icons.Rounded.DoNotDisturbOn to status.neutral
                        else -> Icons.Rounded.Schedule to status.warning
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(icon, item.status, Modifier.padding(top = 1.dp).size(16.dp), tint = color)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(item.label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Tag(item.status, content = color)
                            }
                            item.detail?.let {
                                Text(it, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RichTableView(node: RichNode.Table) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        node.title?.let { Text(it, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }
        if (node.rows.isEmpty()) {
            InfoNotice(node.csvPath?.let { "Table data sourced from $it (no resolved rows in snapshot)." } ?: "No rows in table.")
            return
        }
        val colWidth = if (node.columns.size <= 2) 150.dp else 128.dp
        val totalWidth = colWidth * node.columns.size
        Surface(
            shape = AuraShapes.chip,
            border = BorderStroke(0.75.dp, scheme.outlineVariant),
            color = scheme.surfaceContainerLow.copy(alpha = 0.88f),
        ) {
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                Row(Modifier.width(totalWidth).background(scheme.surfaceContainerHigh)) {
                    node.columns.forEach { col ->
                        Text(
                            col.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface,
                            modifier = Modifier.width(colWidth).padding(horizontal = 10.dp, vertical = 8.dp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                node.rows.forEachIndexed { rowIdx, cells ->
                    HorizontalDivider(Modifier.width(totalWidth), color = scheme.outlineVariant, thickness = 0.75.dp)
                    Row(
                        Modifier.width(totalWidth)
                            .background(if (rowIdx % 2 == 1) scheme.surfaceContainer.copy(alpha = 0.45f) else Color.Transparent),
                    ) {
                        node.columns.indices.forEach { colIdx ->
                            val value = cells.getOrElse(colIdx) { "" }
                            val isNumeric = value.matches(Regex("""^-?[\d,]+(\.\d+)?(%|ms|s|MB|GB|KiB|MiB)?$"""))
                            SelectionContainer {
                                Text(
                                    value,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = if (isNumeric) ForgeCodeFont else null,
                                    color = scheme.onSurface,
                                    modifier = Modifier.width(colWidth).padding(horizontal = 10.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RichChartView(node: RichNode.Chart) {
    val scheme = MaterialTheme.colorScheme
    val status = ForgeTheme.status
    val seriesColors = remember(scheme.primary, status.info, status.success, status.warning) {
        listOf(scheme.primary, status.info, status.success, status.warning)
    }
    var selectedIdx by remember(node) { mutableStateOf<Int?>(null) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                if (node.chartType == "line") Icons.AutoMirrored.Rounded.ShowChart else Icons.Rounded.BarChart,
                null,
                Modifier.size(16.dp),
                tint = scheme.primary,
            )
            Text(node.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Tag(node.chartType.uppercase(), mono = true)
        }
        if (node.labels.isEmpty() || node.series.isEmpty()) {
            InfoNotice(node.csvPath?.let { "Chart data sourced from $it (snapshot unavailable)." } ?: "No chart data available.")
            if (node.summary.isNotBlank()) Text(node.summary, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            return
        }

        // Compute Y bounds
        val allValues = node.series.flatMap { it.values.filterNotNull() }
        val rawMin = allValues.minOrNull() ?: 0.0
        val rawMax = allValues.maxOrNull() ?: 1.0
        val minVal = if (node.chartType == "bar") minOf(0.0, rawMin) else if (rawMin == rawMax) rawMin - 1.0 else rawMin
        val maxVal = if (rawMax == minVal) minVal + 1.0 else rawMax * 1.08
        val span = (maxVal - minVal).coerceAtLeast(1e-6)
        val gridTicks = listOf(maxVal, minVal + span * 0.5, minVal)

        // Interactive Canvas plot
        val gridColor = scheme.outlineVariant
        val highlightColor = scheme.primary.copy(alpha = 0.20f)
        VeiledPanel(
            modifier = Modifier.fillMaxWidth(),
            shape = AuraShapes.chip,
            containerColor = scheme.surfaceContainerLowest.copy(alpha = 0.85f),
        ) {
            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth().height(168.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Y axis labels
                    Column(Modifier.fillMaxHeight().width(42.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.End) {
                        gridTicks.forEach { tick ->
                            Text(formatChartNumber(tick), style = ForgeTheme.mono.meta, color = scheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                    // Plot area
                    Canvas(
                        Modifier.weight(1f).fillMaxHeight().pointerInput(node.labels.size) {
                            detectTapGestures { offset ->
                                val count = node.labels.size
                                if (count > 0 && size.width > 0) {
                                    val idx = ((offset.x / size.width) * count).toInt().coerceIn(0, count - 1)
                                    selectedIdx = if (selectedIdx == idx) null else idx
                                }
                            }
                        },
                    ) {
                        val w = size.width
                        val h = size.height
                        val padV = 6.dp.toPx()
                        val plotH = (h - padV * 2).coerceAtLeast(1f)
                        fun yFor(v: Double): Float = padV + plotH * (1f - ((v - minVal) / span).toFloat().coerceIn(0f, 1f))

                        // Horizontal dashed gridlines
                        val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                        listOf(0f, 0.5f, 1f).forEach { frac ->
                            val y = padV + plotH * frac
                            drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx(), pathEffect = if (frac < 1f) dash else null)
                        }

                        val n = node.labels.size
                        val slotW = w / n.coerceAtLeast(1)

                        // Selected highlight band
                        selectedIdx?.let { sel ->
                            drawRect(highlightColor, topLeft = Offset(sel * slotW, 0f), size = Size(slotW, h))
                        }

                        if (node.chartType == "bar") {
                            val seriesCount = node.series.size.coerceAtLeast(1)
                            val groupPad = (slotW * 0.16f).coerceAtMost(10.dp.toPx())
                            val barW = ((slotW - groupPad * 2) / seriesCount).coerceAtLeast(3.dp.toPx())
                            val zeroY = yFor(0.0.coerceIn(minVal, maxVal))
                            node.series.forEachIndexed { sIdx, s ->
                                val col = seriesColors[sIdx % seriesColors.size]
                                s.values.forEachIndexed { i, v ->
                                    if (v == null || i >= n) return@forEachIndexed
                                    val x = i * slotW + groupPad + sIdx * barW
                                    val y = yFor(v)
                                    val top = minOf(y, zeroY)
                                    val barH = abs(zeroY - y).coerceAtLeast(2.dp.toPx())
                                    drawRoundRect(
                                        color = col,
                                        topLeft = Offset(x, top),
                                        size = Size((barW - 1.5.dp.toPx()).coerceAtLeast(2.dp.toPx()), barH),
                                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                                    )
                                }
                            }
                        } else {
                            // Line chart
                            node.series.forEachIndexed { sIdx, s ->
                                val col = seriesColors[sIdx % seriesColors.size]
                                val path = Path()
                                var started = false
                                s.values.forEachIndexed { i, v ->
                                    if (v == null || i >= n) {
                                        started = false
                                        return@forEachIndexed
                                    }
                                    val cx = if (n == 1) w * 0.5f else i * slotW + slotW * 0.5f
                                    val cy = yFor(v)
                                    if (!started) { path.moveTo(cx, cy); started = true } else path.lineTo(cx, cy)
                                }
                                drawPath(path, col, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                                // Data point dots
                                s.values.forEachIndexed { i, v ->
                                    if (v == null || i >= n) return@forEachIndexed
                                    val cx = if (n == 1) w * 0.5f else i * slotW + slotW * 0.5f
                                    val cy = yFor(v)
                                    val r = if (selectedIdx == i) 4.5.dp.toPx() else if (n <= 20) 2.8.dp.toPx() else 0f
                                    if (r > 0f) drawCircle(col, radius = r, center = Offset(cx, cy))
                                }
                            }
                        }
                    }
                }

                // X-axis first / middle / last tick labels
                Row(Modifier.fillMaxWidth().padding(start = 48.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(node.labels.first(), style = ForgeTheme.mono.meta, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (node.labels.size >= 3) {
                        Text(node.labels[node.labels.size / 2], style = ForgeTheme.mono.meta, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
                    }
                    if (node.labels.size >= 2) {
                        Text(node.labels.last(), style = ForgeTheme.mono.meta, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                // Interactive tap tooltip bar
                selectedIdx?.let { idx ->
                    val label = node.labels.getOrNull(idx).orEmpty()
                    val valuesText = node.series.joinToString("  ·  ") { s ->
                        val v = s.values.getOrNull(idx)?.let(::formatChartNumber) ?: "—"
                        "${s.label}: $v"
                    }
                    Surface(color = scheme.surfaceContainerHigh, shape = AuraShapes.chip) {
                        Text(
                            "$label — $valuesText",
                            style = ForgeTheme.mono.meta,
                            color = scheme.onSurface,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }

        // Legend chips
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            node.series.forEachIndexed { idx, s ->
                val col = seriesColors[idx % seriesColors.size]
                Row(
                    Modifier.clip(AuraShapes.chip).background(scheme.surfaceContainerHigh.copy(alpha = 0.85f))
                        .border(0.75.dp, col.copy(alpha = 0.40f), AuraShapes.chip)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(col))
                    Text(s.label, style = MaterialTheme.typography.labelSmall, color = scheme.onSurface)
                }
            }
        }

        if (node.summary.isNotBlank()) {
            Text(node.summary, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
    }
}

private fun formatChartNumber(value: Double): String {
    val absV = abs(value)
    return when {
        absV >= 1_000_000 -> "%.1fM".format(value / 1_000_000.0)
        absV >= 10_000 -> "%.0fk".format(value / 1_000.0)
        absV >= 1_000 -> "%.1fk".format(value / 1_000.0)
        abs(value - value.roundToInt()) < 1e-4 -> "${value.roundToInt()}"
        absV >= 10 -> "%.1f".format(value)
        else -> "%.2f".format(value)
    }
}

@Composable
private fun RichFilePreviewView(node: RichNode.FilePreview, onOpenFile: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val isDiff = node.path.endsWith(".diff", true) || node.path.endsWith(".patch", true)
    VeiledPanel(
        modifier = Modifier.fillMaxWidth(),
        shape = AuraShapes.chip,
        containerColor = scheme.surfaceContainerHigh.copy(alpha = 0.88f),
        borderColor = scheme.primary.copy(alpha = 0.30f),
        onClick = { onOpenFile(node.path) },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IconBadge(if (isDiff) Icons.Rounded.Difference else Icons.Rounded.Description, size = 30.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(node.title ?: node.path.substringAfterLast('/'), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(node.repo, node.path).joinToString(":"),
                    style = ForgeTheme.mono.meta,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                node.caption?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open file", Modifier.size(18.dp), tint = scheme.primary)
        }
    }
}

/** Inline chat card for `show_walkthrough_kandev` tool calls with step preview and walkthrough launcher. */
@Composable
internal fun WalkthroughToolCard(
    preview: WalkthroughToolPreview,
    onOpenWalkthrough: () -> Unit,
    onOpenFile: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    VeiledPanel(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = AuraShapes.panel,
        containerColor = scheme.surfaceContainer.copy(alpha = 0.90f),
        borderColor = ForgeTheme.status.info.copy(alpha = 0.40f),
        leftAccent = ForgeTheme.status.info,
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconBadge(Icons.Rounded.Route, size = 28.dp, container = ForgeTheme.status.infoContainer, content = ForgeTheme.status.info)
                Column(Modifier.weight(1f)) {
                    Text(preview.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("${preview.steps.size} guided steps", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                }
                ForgeTonalButton("Open tour", icon = Icons.Rounded.PlayArrow, accent = ForgeTheme.status.info, onClick = onOpenWalkthrough)
            }
            AuraHairline()
            preview.steps.take(4).forEachIndexed { idx, step ->
                val loc = buildString {
                    step.repo?.let { append(it).append(':') }
                    append(step.file).append(':').append(step.line)
                    step.lineEnd?.takeIf { it != step.line }?.let { append('-').append(it) }
                }
                Row(
                    Modifier.fillMaxWidth().clip(AuraShapes.chip).clickable { onOpenFile(step.file) }.padding(horizontal = 4.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Tag("${idx + 1}", mono = true)
                    Column(Modifier.weight(1f)) {
                        Text(step.title ?: step.text.lineSequence().firstOrNull().orEmpty(), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(loc, style = ForgeTheme.mono.meta, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (preview.steps.size > 4) {
                Text("+${preview.steps.size - 4} more steps in tour", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}
