@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package ca.mslab.forge.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ca.mslab.forge.data.*
import ca.mslab.forge.ui.theme.AuraShapes
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.util.UUID

/** All mutations are user initiated. Reads can refresh without repeating an action. */
internal class PanelActions(private val scope: CoroutineScope) {
    var revision by mutableIntStateOf(0)
    var busy by mutableStateOf(false)
    var notice by mutableStateOf<String?>(null)
    var confirm by mutableStateOf<Pair<String, suspend () -> Unit>?>(null)
    fun ask(label: String, work: suspend () -> Unit) { if (!busy) confirm = label to work }
    fun run(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        notice = null
        scope.launch {
            try {
                work()
                revision++
                notice = "Confirmed"
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                notice = "Not confirmed. Check the latest state before retrying. " + e.message.orEmpty().take(150)
            } finally { busy = false }
        }
    }
}

@Composable
internal fun panelActions(): PanelActions {
    val scope = rememberCoroutineScope()
    val actions = remember { PanelActions(scope) }
    actions.confirm?.let { (label, work) ->
        AlertDialog(onDismissRequest = { actions.confirm = null }, title = { Text("Confirm action") },
            text = { Text(label) }, confirmButton = { TextButton({
                actions.confirm = null
                actions.run(work)
            }) { Text("Confirm") } }, dismissButton = { TextButton({ actions.confirm = null }) { Text("Cancel") } })
    }
    return actions
}

@Composable
internal fun PanelStatus(actions: PanelActions) {
    if (actions.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    actions.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color =
        if (it == "Confirmed") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
}

@Composable
internal fun RemoteData(id: Any?, actions: PanelActions, read: suspend () -> JsonElement,
    content: @Composable (JsonElement) -> Unit) {
    key(id, actions.revision) {
        var data by remember { mutableStateOf<JsonElement?>(null) }
        var error by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(Unit) {
            try { data = read() } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                error = e.message ?: "Could not load"
            }
        }
        val result = data
        when {
            error != null -> TextButton({ actions.revision++ }) { Text("${error?.take(110)} · Retry") }
            result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            else -> content(result)
        }
    }
}

@Composable
internal fun PanelTitle(title: String, actions: PanelActions, close: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        IconButton({ actions.revision++ }, enabled = !actions.busy) { Icon(Icons.Rounded.Refresh, "Refresh") }
        IconButton(close) { Icon(Icons.Rounded.Close, "Close") }
    }
    PanelStatus(actions)
}

@Composable
internal fun PanelTabs(labels: List<String>, selected: String, change: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEach { label -> FilterChip(selected == label, { change(label) }, { Text(label) }) }
    }
}

@Composable
internal fun Fields(row: JsonObject, vararg keys: String) {
    keys.forEach { field -> row.text(field)?.let { value ->
        Text(field.replace('_',' ').replaceFirstChar { it.uppercase() } + " · " + value,
            style = MaterialTheme.typography.bodySmall)
    } }
}

@Composable
internal fun WorkRow(model: ConnectionViewModel, job: JsonObject) {
    val id = job.requiredId("work_id")
    val run = job.text("run_id")
    val session = model.session?.id ?: return
    val path = "task-sessions/$session/background-work/$id"
    val actions = panelActions()
    var open by remember(run) { mutableStateOf(false) }
    val state = job.text("state") ?: "unknown"
    val title = job.text("title") ?: job.text("kind") ?: "Work"
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth().clickable { open = !open }.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text(state, color = if (state == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, "Toggle details")
            }
            if (open) {
                LaunchedEffect(id, run, actions.revision) {
                    runCatching { model.server.resource(path).jsonObject.obj("workload") }.getOrNull()?.let {
                        currentCoroutineContext().ensureActive()
                        if (model.session?.id == session && it.text("run_id") == run) model.background.update(it)
                    }
                }
                Fields(job, "command", "started_at", "finished_at", "exit_code")
                if (job.flag("output_truncated")) Text("Earlier output omitted")
                job.text("output")?.let {
                    SelectionContainer { Text(it, Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState()),
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
                }
                if (job.obj("capabilities")?.flag("attributable_usage") == true) RemoteData(id to run, actions,
                    { model.server.resource("$path/usage") }) { Fields(it.jsonObject, "tokens_total", "cost_subcents", "provenance") }
                PanelStatus(actions)
                var data by remember(run) { mutableStateOf("") }
                if (job.allows("write_input")) OutlinedTextField(data, { data = it }, label = { Text("Exact input") })
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    for (action in listOf("stop","interrupt","close_input","write_input")) if (job.allows(action)) {
                        val label = action.replace('_', ' ').replaceFirstChar { it.uppercase() }
                        TextButton({
                            val input = data
                            actions.ask("$label for $title?" + if (action == "write_input") "\n$input" else "") {
                                val latest = requireNotNull(model.background.jobs[id])
                                check(model.session?.id == session && latest.text("run_id") == run && latest.allows(action))
                                val result = model.operation("session.background_work.action", buildJsonObject {
                                    put("session_id", session); put("work_id", id); put("action", action)
                                    run?.let { put("run_id", it) }
                                    put("operation_id", UUID.randomUUID().toString())
                                    if (action == "write_input") put("data", input)
                                })
                                check(result.flag("success") && !result.flag("uncertain")) { result.text("error") ?: "Check workload status" }
                                data = ""
                            }
                        }, enabled = model.live && !actions.busy && (action != "write_input" || data.isNotEmpty())) { Text(label) }
                    }
                }
            }
        }
    }
}
