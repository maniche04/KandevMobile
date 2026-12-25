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

@Composable
internal fun StatusDetails(task: TaskSummary) {
    val s = task.summary ?: return
    val notes = buildList {
        if (s.unread.isNotEmpty()) add("${s.unread.size} unread session" + if (s.unread.size > 1) "s" else "")
        s.launchQueue?.let { queue ->
            val capacity = queue.obj("capacity")
            val slots = when {
                capacity == null -> ""
                capacity.flag("needs_configuration") -> " · configuration needed"
                else -> " · ${capacity.countValue("in_use")}/${capacity.countValue("limit")} slots used"
            }
            add((if (queue.flag("retrying")) "Retrying" else "Launch waiting") + " · " +
                (queue.text("reason") ?: "queued").replace('_',' ') + slots)
        }
        s.quotaWait?.let { add("Quota wait · " + (it.text("deadline") ?: "retry pending")) }
        if (s.gate?.flag("blocked") == true) add("Completion blocked · ${s.gate.countValue("blocker_count")}")
        (s.turnError ?: s.taskError)?.let { add("Failed · " + it.preview) }
        s.pullRequest?.let {
            if (it.flag("has_any_merge_conflicts") || it.flag("has_merge_conflicts")) add("PR conflicts")
            else if (it.flag("attention") || it.flag("corner_has_failure")) add("PR · " + (it.text("ci_state") ?: "needs attention"))
        }
    }
    if (notes.isNotEmpty()) Text(notes.joinToString(" · "), style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
}

@Composable
internal fun InboxButton(model: ConnectionViewModel) {
    val workspace = model.workspace?.id ?: return
    var show by remember(workspace) { mutableStateOf(false) }
    IconButton({ show = true }) { Icon(Icons.Rounded.Inbox, "Open inbox") }
    if (!show) return
    ModalBottomSheet(onDismissRequest = { show = false }, shape = AuraShapes.sheet,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        var tab by remember { mutableStateOf("Attention") }
        val actions = panelActions()
        Column(Modifier.fillMaxWidth().fillMaxHeight(.9f).padding(horizontal = 16.dp)) {
            PanelTitle("Inbox", actions) { show = false }
            PanelTabs(listOf("Attention","Questions","Hidden","Failures","Recovery","History","Archived"), tab) { tab = it }
            key(tab) {
                if (tab == "Attention") {
                    val tasks = model.tasks.filter { it.needsYou() || it.summary?.turnError != null || it.summary?.taskError != null ||
                        it.summary?.unread?.isNotEmpty() == true || it.summary?.gate?.flag("blocked") == true ||
                        it.summary?.pullRequest?.flag("attention") == true || it.state == "FAILED" }
                    LazyColumn {
                        if (tasks.isEmpty()) item { Text("Nothing needs attention") }
                        items(tasks, key = { it.id }) { task ->
                            ListItem(headlineContent = { Text(task.title) }, supportingContent = {
                                Column { Text(task.agentStatus().label); StatusDetails(task) }
                            }, modifier = Modifier.clickable {
                                show = false
                                model.openTaskById(task.id, review = task.pendingAction != null,
                                    sessionId = if (task.pendingAction == null) task.summary?.unread?.firstOrNull() else null)
                            })
                        }
                    }
                } else {
                    val path = when (tab) {
                        "Hidden" -> "clarification-inbox/hidden"
                        "Failures" -> "failed-inbox"
                        "Recovery" -> "clarification-inbox/recovery-blocks"
                        "History" -> "clarification-inbox/history"
                        "Archived" -> "workspaces/$workspace/tasks"
                        else -> "clarification-inbox"
                    }
                    var cursor by remember { mutableStateOf("") }
                    var page by remember { mutableIntStateOf(1) }
                    RemoteData(page to cursor, actions, {
                        model.server.resource(path, query = if (tab == "Archived")
                            mapOf("only_archived" to "true","page" to "$page","page_size" to "50")
                        else mapOf("workspace_id" to workspace) + if (cursor.isBlank()) emptyMap() else mapOf("cursor" to cursor))
                    }) { data ->
                        val payload = data.jsonObject
                        val rows = listOf("bundles","blocks","rows","tasks").flatMap(payload::rows)
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (rows.isEmpty()) item { Text("No items") }
                            items(rows) { row ->
                                val id = row.text("task_id") ?: row.text("id") ?: return@items
                                val pending = row.text("pending_id")
                                OutlinedCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(row.text("task_title") ?: row.text("title") ?: id, fontWeight = FontWeight.Bold)
                                        Fields(row, "context","reason","session_state","snooze_until","created_at")
                                        row.rows("messages").forEach { msg -> msg.obj("metadata")?.obj("question")?.text("prompt")?.let { Text(it) } }
                                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                                            if (tab == "Archived") TextButton({
                                                actions.ask("Restore this archived task?") {
                                                    model.server.resource("tasks/$id/unarchive", "POST")
                                                    model.refresh()
                                                }
                                            }) { Text("Restore") }
                                            else TextButton({
                                                show = false
                                                model.openTaskById(id, tab == "Questions", row.text("session_id"))
                                            }) { Text("Open") }
                                            if (pending != null && tab in listOf("Questions","Hidden")) {
                                                val choices = if (tab == "Hidden") listOf("Restore") else listOf("1h","4h","24h","Dismiss")
                                                choices.forEach { choice ->
                                                    TextButton({
                                                        actions.run {
                                                            model.server.resource("clarification-inbox/sidecar/$pending",
                                                                if (choice == "Restore") "DELETE" else "PUT", buildJsonObject {
                                                                    if (choice == "Dismiss") put("state","dismissed")
                                                                    else if (choice != "Restore") { put("state","snoozed"); put("snooze_duration",choice) }
                                                                })
                                                        }
                                                    }) { Text(if (choice.endsWith("h")) "Snooze $choice" else choice) }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            item {
                                val next = payload.text("next_cursor")
                                if (next != null && tab in listOf("History","Recovery")) TextButton({ cursor = next }) { Text("Next page") }
                                else if (next != null || payload.flag("truncated")) Text("Only the newest items are shown.")
                                if (page > 1 || cursor.isNotEmpty()) TextButton({ page = 1; cursor = "" }) { Text("First page") }
                                if (tab == "Archived" && page * 50 < payload.countValue("total")) TextButton({ page++ }) { Text("More archived tasks") }
                            }
                        }
                    }
                }
            }
        }
    }
}
