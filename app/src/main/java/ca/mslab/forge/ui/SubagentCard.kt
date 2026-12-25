package ca.mslab.forge.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ca.mslab.forge.data.*
import ca.mslab.forge.ui.theme.AuraShapes
import ca.mslab.forge.ui.theme.ForgeTheme
import java.text.NumberFormat
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay

@Composable
internal fun SubagentBadge(task: TaskSummary) {
    val count = task.summary?.subagents ?: task.subagents
    if (count > 0) Text(if (count == 1) "1 active subagent" else "$count active subagents",
        style = MaterialTheme.typography.labelMedium, color = ForgeTheme.status.info)
}

@Composable
private fun elapsedTime(agent: Subagent): String? {
    val reported = agent.task?.durationMs?.takeIf { it > 0 }
    if (reported != null && reported < 1000) return "${reported}ms"
    if (!agent.active && reported == null) return null
    val seconds by produceState(0L, agent.message.createdAt, agent.active, reported) {
        if (!agent.active || reported != null) return@produceState
        val start = runCatching { Instant.parse(agent.message.createdAt) }.getOrNull() ?: return@produceState
        while (true) {
            value = Duration.between(start, Instant.now()).seconds.coerceAtLeast(0)
            delay(1000)
        }
    }
    val s = reported?.div(1000) ?: seconds
    return if (s < 60) "${s}s" else "${s / 60}m ${s % 60}s"
}

@Composable
internal fun SubagentCard(agent: Subagent, onTool: (String) -> Unit) {
    var expanded by rememberSaveable(agent.message.id) { mutableStateOf<Boolean?>(null) }
    val open = expanded ?: agent.active
    val task = agent.task
    val result = task?.result?.trim()?.takeIf { it.isNotEmpty() }
    val body = result ?: task?.prompt?.takeIf { agent.children.isEmpty() && it.isNotBlank() }
    val tint = when (agent.phase) {
        AgentPhase.Failed -> MaterialTheme.colorScheme.error
        AgentPhase.Completed -> ForgeTheme.status.success
        AgentPhase.Running, AgentPhase.Background -> ForgeTheme.status.info
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val elapsed = elapsedTime(agent)
    val count = agent.children.size
    val info = buildList {
        task?.model?.takeIf { it.isNotBlank() }?.let { add(it) }
        elapsed?.let { add(it) }
        if (count > 0) add(if (count == 1) "1 tool call" else "$count tool calls")
        task?.tools?.takeIf { count == 0 || it != count }?.let { add(if (it == 1) "1 tool reported" else "$it tools reported") }
        task?.tokens?.takeIf { it > 0 }?.let { add(NumberFormat.getIntegerInstance().format(it) + " tokens") }
    }
    Surface(Modifier.fillMaxWidth(), shape = AuraShapes.panel, color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f))) {
        Column {
            val expandable = count > 0 || body != null
            Column(Modifier.fillMaxWidth().clickable(enabled = expandable, onClickLabel = if (open) "Collapse agent" else "Expand agent") {
                expanded = !open
            }.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Icon(Icons.Rounded.AccountTree, null, Modifier.size(16.dp), tint = tint)
                    Text(task?.name ?: task?.type ?: "Subagent", Modifier.weight(1f), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                    if (agent.active) PulseDot(tint, size = 6.dp)
                    Text(agent.phase.label, color = tint, style = MaterialTheme.typography.labelMedium)
                    if (expandable) Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, Modifier.size(18.dp))
                }
                Text(task?.description?.ifBlank { null } ?: agent.message.content.ifBlank { "Delegated task" },
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                if (agent.active) agent.latest?.let {
                    Text(it.stepLabel(it.id == agent.liveId), style = MaterialTheme.typography.bodySmall, color = tint)
                }
                if (info.isNotEmpty()) Text(info.joinToString(" · "), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (agent.errors > 0) Text(if (agent.errors == 1) "1 tool error" else "${agent.errors} tool errors",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                if (!open && result != null) Text(result.lineSequence().first(), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
            if (open) {
                if (body != null) MarkdownText(body, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), foldCode = true)
                if (count > 4) TextButton(onClick = { onTool(agent.latest!!.id) }) { Text("View all $count calls") }
                agent.children.takeLast(4).forEach { child ->
                    val live = child.id == agent.liveId
                    Row(Modifier.fillMaxWidth().clickable { onTool(child.id) }.padding(horizontal = 12.dp).heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(child.stepLabel(live), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        if (child.stepFailed) Text("Failed", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                        Icon(Icons.Rounded.ExpandMore, "Show tool details", Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SubagentMonitor(model: ConnectionViewModel, tracker: SubagentTracker, onTool: (String) -> Unit) {
    var show by rememberSaveable { mutableStateOf(false) }
    val count = tracker.activeCount
    val jobs = model.background.jobs.values
    val others = jobs.count { it.runningWork && it.text("kind") != "subagent" }
    if (count == 0 && tracker.current.isEmpty() && jobs.isEmpty() && !show) return
    val label = when (count) {
        0 -> if (jobs.isEmpty()) "Subagents · ${tracker.current.size} this turn" else "Background work"
        1 -> "1 active subagent"
        else -> "$count active subagents"
    }
    Row(Modifier.fillMaxWidth().clickable { show = true }.padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Rounded.AccountTree, null, Modifier.size(16.dp), tint = ForgeTheme.status.info)
        Text(label + if (others > 0) " · $others other active" else "", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        Icon(Icons.Rounded.ExpandLess, "Show subagents", Modifier.size(18.dp))
    }
    if (show) ModalBottomSheet(onDismissRequest = { show = false }, shape = AuraShapes.sheet) {
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Text("Background work", style = MaterialTheme.typography.titleLarge) }
            for ((kind, rows) in jobs.groupBy { it.text("kind") ?: "Other" }) {
                item { Text(kind.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleMedium) }
                items(rows.sortedByDescending { it.runningWork }, key = { "work:" + it.text("work_id") }) { WorkRow(model, it) }
            }
            if (tracker.current.isNotEmpty()) item { Text("Conversation", style = MaterialTheme.typography.titleMedium) }
            if (count > tracker.current.count { it.active } && jobs.none { it.text("kind") == "subagent" }) item {
                Text("Some active agents have no details in the loaded history.", style = MaterialTheme.typography.bodySmall)
            }
            items(tracker.current.sortedByDescending { it.active }, key = { it.message.id }) { agent ->
                SubagentCard(agent) { show = false; onTool(it) }
            }
        }
    }
}
