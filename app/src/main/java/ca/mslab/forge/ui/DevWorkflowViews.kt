package ca.mslab.forge.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ca.mslab.forge.data.*
import ca.mslab.forge.ui.theme.*

/**
 * Bottom sheet for live Session controls & telemetry:
 * - Task & session token/cost usage breakdown
 * - Live Model switcher (`set-model`)
 * - Live Mode switcher (`set-mode`)
 * - Live Config options (`set-config-option`, e.g. reasoning effort)
 * - Session tab rename (`session.rename`)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SessionSettingsSheet(model: ConnectionViewModel, onDismiss: () -> Unit) {
    val dev = model.dev
    val session = model.session ?: return
    val haptics = rememberForgeHaptics()
    var renameText by rememberSaveable(session.id) { mutableStateOf(session.name) }

    LaunchedEffect(session.id) { dev.loadUsage() }

    ModalBottomSheet(
        onDismissRequest = { dev.clearSettingsNotice(); onDismiss() },
        shape = AuraShapes.sheet,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AgentBadge(session.agentProfileId.ifBlank { model.task?.agentProfileId }, model.task?.agentName, size = 34.dp)
                Column(Modifier.weight(1f)) {
                    Text("Session controls", style = MaterialTheme.typography.titleLarge)
                    Text(
                        session.name.ifBlank { model.task?.agentName ?: "Primary session" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (dev.settingsBusy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }

            dev.settingsError?.let { ErrorNotice(it) }
            dev.settingsNotice?.let { InfoNotice(it, icon = Icons.Rounded.CheckCircle) }

            // ── Token & Cost Usage ──
            UsageTotalsCard(dev)

            // ── Model Switcher ──
            val modelsSnap = dev.models
            val modelOptions = remember(modelsSnap) {
                if (modelsSnap == null) emptyList()
                else if (modelsSnap.models.isNotEmpty()) modelsSnap.models.map { it.modelId to it.name.ifBlank { it.modelId } }
                else modelsSnap.configOptions.firstOrNull { it.id == "model" || it.category == "model" }
                    ?.options?.map { it.value to it.name.ifBlank { it.value } }.orEmpty()
            }
            if (modelOptions.isNotEmpty()) {
                SectionLabel("Model")
                val activeId = modelsSnap?.activeModelId.orEmpty()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    modelOptions.forEach { (id, label) ->
                        val selected = id == activeId
                        VeiledPanel(
                            modifier = Modifier.fillMaxWidth(),
                            shape = AuraShapes.chip,
                            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                            else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.80f),
                            borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            leftAccent = if (selected) MaterialTheme.colorScheme.primary else null,
                            onClick = {
                                if (!dev.settingsBusy && !selected) {
                                    haptics.tick()
                                    dev.setModel(id)
                                }
                            },
                        ) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (label != id) Text(id, style = ForgeTheme.mono.meta, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (selected) Icon(Icons.Rounded.Check, "Active model", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }

            // ── Mode Switcher ──
            val modeSnap = dev.mode
            if (modeSnap != null && modeSnap.availableModes.isNotEmpty()) {
                SectionLabel("Mode")
                val modes = modeSnap.availableModes
                val selectedIdx = modes.indexOfFirst { it.id == modeSnap.currentModeId }.coerceAtLeast(0)
                ForgeChoiceGroup(
                    options = modes.map { it.name.ifBlank { it.id } },
                    selected = selectedIdx,
                    onSelect = { idx ->
                        if (!dev.settingsBusy) {
                            haptics.tick()
                            dev.setMode(modes[idx].id)
                        }
                    },
                )
            }

            // ── Extra Config Options (reasoning effort, etc.) ──
            val extraConfigs = modelsSnap?.configOptions
                ?.filter { it.id != "model" && it.category != "model" && it.options.isNotEmpty() }
                .orEmpty()
            extraConfigs.forEach { opt ->
                SectionLabel(opt.name.ifBlank { opt.id })
                val idx = opt.options.indexOfFirst { it.value == opt.currentValue }.coerceAtLeast(0)
                ForgeChoiceGroup(
                    options = opt.options.map { it.name.ifBlank { it.value } },
                    selected = idx,
                    onSelect = { i ->
                        if (!dev.settingsBusy) {
                            haptics.tick()
                            dev.setConfigOption(opt.id, opt.options[i].value)
                        }
                    },
                )
            }

            // ── Rename Session ──
            SectionLabel("Session name")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    shape = AuraShapes.panel,
                    placeholder = { Text("Custom tab name") },
                    textStyle = MaterialTheme.typography.bodyMedium,
                )
                ForgePrimaryButton(
                    text = "Save",
                    enabled = model.live && !dev.settingsBusy && renameText.trim() != session.name,
                    onClick = { haptics.confirm(); dev.renameSession(renameText) },
                )
            }
        }
    }
}

@Composable
private fun UsageTotalsCard(dev: DevWorkflowController) {
    val usage = dev.sessionUsage ?: dev.taskUsage
    val scheme = MaterialTheme.colorScheme
    VeiledPanel(
        modifier = Modifier.fillMaxWidth(),
        shape = AuraShapes.panel,
        containerColor = scheme.surfaceContainerHigh.copy(alpha = 0.85f),
        leftAccent = scheme.primary,
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Token, null, Modifier.size(16.dp), tint = scheme.primary)
                Spacer(Modifier.width(6.dp))
                Text(
                    if (dev.sessionUsage != null) "Session usage" else "Task usage",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (dev.usageLoading) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp)
                else IconButton(onClick = dev::loadUsage, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Refresh, "Refresh usage", Modifier.size(16.dp))
                }
            }
            if (usage == null || usage.tokensTotal == 0L) {
                Text("No token telemetry recorded yet.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UsageMetricTile("Total", formatTokenCount(usage.tokensTotal), Modifier.weight(1f))
                    UsageMetricTile("Cost", formatUsdCost(usage.costSubcents), Modifier.weight(1f))
                    UsageMetricTile("Turns", "${usage.eventCount}", Modifier.weight(1f))
                }
                val breakdown = buildList {
                    if (usage.tokensIn > 0) add("in ${formatTokenCount(usage.tokensIn)}")
                    if (usage.tokensCachedRead > 0) add("cached ${formatTokenCount(usage.tokensCachedRead)}")
                    if (usage.tokensOut > 0) add("out ${formatTokenCount(usage.tokensOut)}")
                    if (usage.tokensThought > 0) add("thought ${formatTokenCount(usage.tokensThought)}")
                }.joinToString(" · ")
                if (breakdown.isNotEmpty()) {
                    Text(breakdown, style = ForgeTheme.mono.meta, color = scheme.onSurfaceVariant)
                }
                dev.taskUsage?.takeIf { dev.sessionUsage != null && it.tokensTotal > usage.tokensTotal }?.let { total ->
                    Text(
                        "Whole task: ${formatTokenCount(total.tokensTotal)} tokens · ${formatUsdCost(total.costSubcents)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun UsageMetricTile(label: String, value: String, modifier: Modifier) {
    Column(
        modifier.clip(AuraShapes.chip).background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall, fontFamily = ForgeCodeFont, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
    }
}

/** Inline search bar & results drawer for WS `message.search` inside the active session. */
@Composable
internal fun InSessionSearchBar(
    model: ConnectionViewModel,
    onJumpToMessage: (String) -> Unit,
) {
    val dev = model.dev
    if (!dev.searchOpen) return
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().background(ForgeTheme.chrome.copy(alpha = 0.94f)).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        OutlinedTextField(
            value = dev.searchQuery,
            onValueChange = dev::updateSearchQuery,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = AuraShapes.panel,
            placeholder = { Text("Search messages in this session…") },
            leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(18.dp)) },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (dev.searchBusy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else if (dev.searchQuery.isNotBlank()) Tag("${dev.searchTotal}", mono = true)
                    IconButton(onClick = dev::closeSearch) { Icon(Icons.Rounded.Close, "Close search") }
                }
            },
            textStyle = MaterialTheme.typography.bodyMedium,
        )
        dev.searchError?.let { ErrorNotice(it) }
        if (dev.searchHits.isNotEmpty()) {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 220.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(dev.searchHits, key = { it.id }) { hit ->
                    VeiledPanel(
                        modifier = Modifier.fillMaxWidth(),
                        shape = AuraShapes.chip,
                        containerColor = scheme.surfaceContainerHigh.copy(alpha = 0.88f),
                        onClick = { onJumpToMessage(hit.id) },
                    ) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Tag(if (hit.authorType == "user") "You" else hit.type.label(), mono = hit.type.startsWith("tool_"))
                                Spacer(Modifier.weight(1f))
                                Text(clockTime(hit.createdAt), style = ForgeTheme.mono.meta, color = scheme.outline)
                            }
                            Text(hit.snippet.trim(), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        } else if (dev.searchQuery.trim().length >= 2 && !dev.searchBusy && dev.searchError == null) {
            Text("No matches in this session.", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
        AuraHairline()
    }
}

/** Interactive step-by-step Code Walkthrough sheet opening anchored files in Forge. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WalkthroughSheet(
    model: ConnectionViewModel,
    onOpenFile: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val dev = model.dev
    val wt = dev.walkthrough
    val haptics = rememberForgeHaptics()
    var stepIndex by rememberSaveable(wt?.id) { mutableIntStateOf(0) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { if (wt == null) dev.loadWalkthrough() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = AuraShapes.sheet,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconBadge(Icons.Rounded.Route, size = 34.dp, container = ForgeTheme.status.infoContainer, content = ForgeTheme.status.info)
                Column(Modifier.weight(1f)) {
                    Text(wt?.title ?: "Code Walkthrough", style = MaterialTheme.typography.titleLarge)
                    Text(
                        if (wt != null && wt.steps.isNotEmpty()) "Step ${(stepIndex + 1).coerceAtMost(wt.steps.size)} of ${wt.steps.size}"
                        else "Guided code tour",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (wt != null) IconButton(onClick = { confirmDelete = true }) {
                    Icon(Icons.Rounded.DeleteOutline, "Delete walkthrough", tint = MaterialTheme.colorScheme.error)
                }
            }

            dev.walkthroughError?.let { ErrorNotice(it) }

            if (dev.walkthroughLoading && wt == null) {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            } else if (wt == null || wt.steps.isEmpty()) {
                EmptyState(Icons.Rounded.Route, "No walkthrough yet", "When an agent creates a guided walkthrough for this task, it appears here.")
            } else {
                val safeIndex = stepIndex.coerceIn(0, wt.steps.lastIndex)
                val step = wt.steps[safeIndex]
                val lineLabel = if (step.lineEnd != null && step.lineEnd != step.line) "${step.line}–${step.lineEnd}" else "${step.line}"
                val loc = listOfNotNull(step.repo?.takeIf { it.isNotBlank() }, "${step.file}:$lineLabel").joinToString(":")

                VeiledPanel(
                    modifier = Modifier.fillMaxWidth(),
                    shape = AuraShapes.panel,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                    leftAccent = ForgeTheme.status.info,
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        step.title?.takeIf { it.isNotBlank() }?.let {
                            Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                        Row(
                            Modifier.fillMaxWidth().clip(AuraShapes.chip).background(MaterialTheme.colorScheme.surfaceContainer)
                                .clickable { onDismiss(); onOpenFile(step.file) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.Code, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(loc, style = ForgeTheme.mono.chip, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open file", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                        MarkdownText(step.text, Modifier.fillMaxWidth())
                    }
                }

                // Prev / Next step controls
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ForgeTonalButton(
                        text = "Previous",
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        enabled = safeIndex > 0,
                        modifier = Modifier.weight(1f),
                        onClick = { haptics.tick(); stepIndex = (safeIndex - 1).coerceAtLeast(0) },
                    )
                    ForgePrimaryButton(
                        text = if (safeIndex < wt.steps.lastIndex) "Next step" else "Done",
                        icon = if (safeIndex < wt.steps.lastIndex) Icons.AutoMirrored.Rounded.ArrowForward else Icons.Rounded.Check,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            haptics.tick()
                            if (safeIndex < wt.steps.lastIndex) stepIndex = safeIndex + 1 else onDismiss()
                        },
                    )
                }

                // Step index list
                SectionLabel("All steps")
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    wt.steps.forEachIndexed { idx, s ->
                        val active = idx == safeIndex
                        Row(
                            Modifier.fillMaxWidth().clip(AuraShapes.chip)
                                .background(if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f) else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.65f))
                                .clickable { haptics.tick(); stepIndex = idx }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Tag("${idx + 1}", mono = true)
                            Column(Modifier.weight(1f)) {
                                Text(s.title?.ifBlank { null } ?: s.file.substringAfterLast('/'), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${s.file}:${s.line}", style = ForgeTheme.mono.meta, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = "Delete walkthrough?",
            text = "This removes the saved code walkthrough for this task.",
            confirm = "Delete",
            onConfirm = { confirmDelete = false; dev.deleteWalkthrough(); onDismiss() },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** AI Code Review & Findings triage panel embedded in the Changes workspace tab. */
@Composable
internal fun ReviewSubPanel(
    model: ConnectionViewModel,
    onOpenFile: (String) -> Unit,
) {
    val dev = model.dev
    val snapshot = dev.review
    val haptics = rememberForgeHaptics()
    var filterIdx by rememberSaveable { mutableIntStateOf(0) } // 0 = Open, 1 = All, 2 = Settled
    var confirmClear by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { if (snapshot == null) dev.loadReview() }

    val latestRun = snapshot?.runs?.firstOrNull()
    val running = latestRun?.status in setOf("pending", "running")
    val findings = snapshot?.findings.orEmpty()
    val filtered = remember(findings, filterIdx) {
        when (filterIdx) {
            0 -> findings.filter { it.status == "open" }
            2 -> findings.filter { it.status != "open" }
            else -> findings
        }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        dev.reviewError?.let { err -> item { ErrorNotice(err) } }

        // Action & run header card
        item {
            VeiledPanel(
                modifier = Modifier.fillMaxWidth(),
                shape = AuraShapes.panel,
                containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.90f),
                leftAccent = if (running) ForgeTheme.status.info else MaterialTheme.colorScheme.primary,
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        IconBadge(Icons.AutoMirrored.Rounded.FactCheck, size = 32.dp)
                        Column(Modifier.weight(1f)) {
                            Text("AI Code Review", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            val sub = when {
                                latestRun == null -> "Run an advisory review pass on this task's diff"
                                running -> "Reviewing changes…"
                                latestRun.status == "failed" -> latestRun.errorMessage.ifBlank { "Last review failed" }
                                else -> "${findings.count { it.status == "open" }} open · ${findings.size} total findings"
                            }
                            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (dev.reviewLoading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    }
                    latestRun?.summary?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (running && latestRun != null) {
                            ForgePrimaryButton("Cancel review", icon = Icons.Rounded.Stop, danger = true, busy = dev.reviewBusy,
                                onClick = { haptics.reject(); dev.cancelReview(latestRun.id) })
                        } else {
                            ForgePrimaryButton("Run review", icon = Icons.Rounded.PlayArrow, enabled = model.live, busy = dev.reviewBusy,
                                onClick = { haptics.confirm(); dev.runReview() })
                        }
                        ForgeTonalButton("Refresh", icon = Icons.Rounded.Refresh, enabled = model.live && !dev.reviewLoading,
                            onClick = dev::loadReview)
                        if (findings.isNotEmpty() || snapshot?.runs?.isNotEmpty() == true) {
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { confirmClear = true }, enabled = model.live && !dev.reviewBusy) {
                                Icon(Icons.Rounded.DeleteSweep, "Clear review", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }

        if (findings.isNotEmpty()) {
            item {
                val openCount = findings.count { it.status == "open" }
                val settledCount = findings.size - openCount
                DiagonalSegmentBar(
                    options = listOf("Open ($openCount)", "All (${findings.size})", "Settled ($settledCount)"),
                    selected = filterIdx,
                    onSelect = { haptics.tick(); filterIdx = it },
                    height = 38.dp,
                )
            }
        }

        if (filtered.isEmpty()) {
            item {
                EmptyState(
                    Icons.Rounded.Verified,
                    if (findings.isEmpty()) "No review findings" else "Nothing in this filter",
                    if (findings.isEmpty()) "Run an AI code review or wait for an agent to publish findings." else "Switch filters to inspect other findings.",
                )
            }
        } else {
            items(filtered, key = { it.id }) { finding ->
                ReviewFindingCard(
                    finding = finding,
                    enabled = model.live,
                    onOpenFile = { onOpenFile(finding.filePath) },
                    onSetStatus = { next -> haptics.tick(); dev.updateFindingStatus(finding.id, next) },
                )
            }
        }
    }

    if (confirmClear) {
        ConfirmDialog(
            title = "Clear code review?",
            text = "Removes all review runs and findings for this task.",
            confirm = "Clear",
            onConfirm = { confirmClear = false; dev.clearReview() },
            onDismiss = { confirmClear = false },
        )
    }
}

@Composable
private fun ReviewFindingCard(
    finding: TaskReviewFinding,
    enabled: Boolean,
    onOpenFile: () -> Unit,
    onSetStatus: (String) -> Unit,
) {
    val status = ForgeTheme.status
    val scheme = MaterialTheme.colorScheme
    val (accent, sevContainer) = when (finding.severity.lowercase()) {
        "blocker" -> status.failed to status.failedContainer
        "major" -> status.warning to status.warningContainer
        "minor" -> status.info to status.infoContainer
        else -> status.neutral to status.neutralContainer
    }
    val lineText = if (finding.endLine > finding.startLine) "${finding.startLine}–${finding.endLine}" else "${finding.startLine}"
    val settled = finding.status != "open"

    VeiledPanel(
        modifier = Modifier.fillMaxWidth(),
        shape = AuraShapes.panel,
        containerColor = scheme.surfaceContainer.copy(alpha = if (settled) 0.62f else 0.90f),
        borderColor = accent.copy(alpha = if (settled) 0.25f else 0.45f),
        leftAccent = accent,
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Tag(finding.severity.uppercase(), container = sevContainer, content = accent, mono = true)
                if (finding.category.isNotBlank()) Tag(finding.category, mono = true)
                Spacer(Modifier.weight(1f))
                if (settled) Tag(finding.status.label(), content = if (finding.status == "resolved") status.success else status.neutral)
            }
            Text(finding.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Row(
                Modifier.fillMaxWidth().clip(AuraShapes.chip).background(scheme.surfaceContainerHigh.copy(alpha = 0.8f))
                    .clickable(onClick = onOpenFile).padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.Code, null, Modifier.size(14.dp), tint = scheme.primary)
                Text("${finding.filePath}:$lineText", style = ForgeTheme.mono.meta, color = scheme.primary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open file", Modifier.size(14.dp), tint = scheme.primary)
            }
            if (finding.body.isNotBlank()) {
                MarkdownText(finding.body, Modifier.fillMaxWidth())
            }
            if (finding.suggestion.isNotBlank()) {
                Surface(color = scheme.surfaceContainerHighest, shape = AuraShapes.chip) {
                    SelectionContainer {
                        Text(
                            finding.suggestion,
                            style = ForgeTheme.mono.code,
                            color = scheme.onSurface,
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (finding.status == "open") {
                    ForgeTonalButton("Resolve", icon = Icons.Rounded.Check, enabled = enabled, accent = status.success,
                        onClick = { onSetStatus("resolved") })
                    ForgeTonalButton("Dismiss", icon = Icons.Rounded.Close, enabled = enabled,
                        onClick = { onSetStatus("dismissed") })
                } else {
                    ForgeTonalButton("Reopen", icon = Icons.Rounded.Replay, enabled = enabled,
                        onClick = { onSetStatus("open") })
                }
            }
        }
    }
}

/** Linked GitHub Pull Request status, CI checks, review submission & merge panel inside Changes. */
@Composable
internal fun PrSubPanel(model: ConnectionViewModel) {
    val dev = model.dev
    val context = LocalContext.current
    val haptics = rememberForgeHaptics()
    var reviewingPr by remember { mutableStateOf<TaskPR?>(null) }
    var mergingPr by remember { mutableStateOf<TaskPR?>(null) }

    LaunchedEffect(Unit) { if (dev.prs.isEmpty()) dev.loadPRs() }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        dev.prError?.let { err -> item { ErrorNotice(err) } }
        dev.prNotice?.let { notice ->
            item {
                VeiledPanel(
                    modifier = Modifier.fillMaxWidth(),
                    shape = AuraShapes.panel,
                    containerColor = ForgeTheme.status.successContainer.copy(alpha = 0.85f),
                    leftAccent = ForgeTheme.status.success,
                ) {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(notice, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = dev::clearPrNotice) { Icon(Icons.Rounded.Close, "Dismiss") }
                    }
                }
            }
        }

        if (dev.prLoading && dev.prs.isEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            }
        } else if (dev.prs.isEmpty()) {
            item {
                EmptyState(
                    Icons.AutoMirrored.Rounded.AltRoute,
                    "No linked pull requests",
                    "Open a pull request from the Diffs tab or link one in Kandev to see live CI checks, reviews, and merge controls.",
                ) {
                    ForgeTonalButton("Refresh PRs", icon = Icons.Rounded.Refresh, enabled = model.live, onClick = dev::loadPRs)
                }
            }
        } else {
            items(dev.prs, key = { "${it.owner}/${it.repo}#${it.prNumber}" }) { pr ->
                val statusSnap = dev.prStatuses[pr.prNumber]
                val feedback = dev.prFeedbacks[pr.prNumber]
                PrCard(
                    pr = pr,
                    statusSnap = statusSnap,
                    feedback = feedback,
                    enabled = model.live && dev.prBusy == null,
                    busyAction = dev.prBusy,
                    onOpenBrowser = {
                        val url = pr.prUrl.ifBlank { statusSnap?.pr?.htmlUrl.orEmpty() }
                        if (url.isNotBlank()) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    },
                    onReview = { reviewingPr = pr },
                    onMerge = { mergingPr = pr },
                )
            }
        }
    }

    reviewingPr?.let { pr ->
        SubmitPrReviewDialog(
            pr = pr,
            onSubmit = { event, body ->
                haptics.confirm()
                dev.submitPRReview(pr, event, body)
                reviewingPr = null
            },
            onDismiss = { reviewingPr = null },
        )
    }

    mergingPr?.let { pr ->
        val methods = dev.mergeMethods["${pr.owner}/${pr.repo}"] ?: RepoMergeMethods()
        MergePrDialog(
            pr = pr,
            methods = methods,
            onMerge = { method ->
                haptics.confirm()
                dev.mergePR(pr, method)
                mergingPr = null
            },
            onDismiss = { mergingPr = null },
        )
    }
}

@Composable
private fun PrCard(
    pr: TaskPR,
    statusSnap: GitHubPRStatus?,
    feedback: PRFeedback?,
    enabled: Boolean,
    busyAction: String?,
    onOpenBrowser: () -> Unit,
    onReview: () -> Unit,
    onMerge: () -> Unit,
) {
    val st = ForgeTheme.status
    val scheme = MaterialTheme.colorScheme
    val state = statusSnap?.pr?.state ?: pr.state
    val isDraft = statusSnap?.pr?.draft ?: (pr.isDraft == true)
    val checksState = statusSnap?.checksState?.ifBlank { null } ?: pr.checksState
    val checksPassing = statusSnap?.checksPassing ?: pr.checksPassing
    val checksTotal = statusSnap?.checksTotal ?: pr.checksTotal
    val reviewState = statusSnap?.reviewState?.ifBlank { null } ?: pr.reviewState
    val mergeableState = statusSnap?.mergeableState?.ifBlank { null } ?: pr.mergeableState
    val accent = when {
        state == "merged" -> scheme.primary
        state == "closed" -> st.failed
        checksState == "failure" -> st.failed
        checksState == "success" -> st.success
        else -> st.info
    }

    VeiledPanel(
        modifier = Modifier.fillMaxWidth(),
        shape = AuraShapes.panel,
        containerColor = scheme.surfaceContainer.copy(alpha = 0.90f),
        borderColor = accent.copy(alpha = 0.42f),
        leftAccent = accent,
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tag("#${pr.prNumber}", mono = true, container = scheme.primaryContainer, content = scheme.onPrimaryContainer)
                Tag(
                    if (isDraft && state == "open") "DRAFT" else state.uppercase(),
                    content = accent,
                    mono = true,
                )
                Spacer(Modifier.weight(1f))
                if (pr.additions > 0 || pr.deletions > 0) DiffStat(pr.additions, pr.deletions)
                IconButton(onClick = onOpenBrowser, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open PR in browser", Modifier.size(16.dp), tint = scheme.primary)
                }
            }
            Text(statusSnap?.pr?.title?.ifBlank { null } ?: pr.prTitle.ifBlank { "${pr.owner}/${pr.repo} #${pr.prNumber}" },
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (pr.headBranch.isNotBlank() && pr.baseBranch.isNotBlank()) {
                Text("${pr.headBranch}  →  ${pr.baseBranch}", style = ForgeTheme.mono.meta, color = scheme.onSurfaceVariant)
            }

            // Status summary chips
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (checksTotal > 0 || checksState.isNotBlank()) {
                    val checkColor = when (checksState) {
                        "success" -> st.success; "failure" -> st.failed; else -> st.warning
                    }
                    Tag(
                        if (checksTotal > 0) "Checks $checksPassing/$checksTotal" else "Checks: $checksState",
                        icon = when (checksState) {
                            "success" -> Icons.Rounded.CheckCircle; "failure" -> Icons.Rounded.Cancel; else -> Icons.Rounded.Schedule
                        },
                        content = checkColor,
                    )
                }
                if (reviewState.isNotBlank()) {
                    val revColor = when (reviewState) {
                        "approved" -> st.success; "changes_requested" -> st.failed; else -> st.warning
                    }
                    Tag(reviewState.label(), icon = Icons.Rounded.RateReview, content = revColor)
                }
                if (mergeableState.isNotBlank() && state == "open") {
                    Tag(mergeableState.label(), mono = true)
                }
            }

            // Individual CI Check runs
            val checks = feedback?.checks.orEmpty()
            if (checks.isNotEmpty()) {
                AuraHairline()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("CI CHECKS", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
                    checks.take(10).forEach { run ->
                        val (icon, color) = when {
                            run.conclusion in setOf("success", "neutral", "skipped") -> Icons.Rounded.CheckCircle to st.success
                            run.conclusion in setOf("failure", "timed_out", "cancelled", "action_required") -> Icons.Rounded.Cancel to st.failed
                            else -> Icons.Rounded.Schedule to st.warning
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(icon, null, Modifier.size(14.dp), tint = color)
                            Text(run.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text((run.conclusion ?: run.status).lowercase(), style = ForgeTheme.mono.meta, color = color)
                        }
                    }
                }
            }

            // Actions for open PRs
            if (state == "open") {
                AuraHairline()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ForgeTonalButton(
                        text = "Review",
                        icon = Icons.Rounded.RateReview,
                        enabled = enabled,
                        busy = busyAction == "review",
                        modifier = Modifier.weight(1f),
                        onClick = onReview,
                    )
                    ForgePrimaryButton(
                        text = "Merge",
                        icon = Icons.AutoMirrored.Rounded.MergeType,
                        enabled = enabled && !isDraft,
                        busy = busyAction == "merge",
                        modifier = Modifier.weight(1f),
                        onClick = onMerge,
                    )
                }
            }
        }
    }
}

@Composable
private fun SubmitPrReviewDialog(pr: TaskPR, onSubmit: (String, String) -> Unit, onDismiss: () -> Unit) {
    val events = listOf("APPROVE" to "Approve", "COMMENT" to "Comment", "REQUEST_CHANGES" to "Changes")
    var selectedIdx by remember { mutableIntStateOf(0) }
    var body by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Review PR #${pr.prNumber}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DiagonalSegmentBar(
                    options = events.map { it.second },
                    selected = selectedIdx,
                    onSelect = { selectedIdx = it },
                    height = 38.dp,
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (selectedIdx == 0) "Comment (optional)" else "Review comment") },
                    maxLines = 6,
                    shape = AuraShapes.panel,
                )
            }
        },
        confirmButton = {
            val event = events[selectedIdx].first
            val canSubmit = event == "APPROVE" || body.isNotBlank()
            TextButton(onClick = { onSubmit(event, body.trim()) }, enabled = canSubmit) { Text("Submit") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun MergePrDialog(pr: TaskPR, methods: RepoMergeMethods, onMerge: (String) -> Unit, onDismiss: () -> Unit) {
    val options = buildList {
        if (methods.squash) add("squash" to "Squash")
        if (methods.merge) add("merge" to "Merge")
        if (methods.rebase) add("rebase" to "Rebase")
    }.ifEmpty { listOf("squash" to "Squash", "merge" to "Merge", "rebase" to "Rebase") }
    var selectedIdx by remember { mutableIntStateOf(0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Merge PR #${pr.prNumber}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Merges “${pr.prTitle.ifBlank { "#${pr.prNumber}" }}” into ${pr.baseBranch.ifBlank { "base" }}.", style = MaterialTheme.typography.bodySmall)
                DiagonalSegmentBar(
                    options = options.map { it.second },
                    selected = selectedIdx,
                    onSelect = { selectedIdx = it },
                    height = 38.dp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onMerge(options[selectedIdx].first) }) { Text("Merge now") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
