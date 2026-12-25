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
internal fun CompletionTools(model: ConnectionViewModel, task: TaskSummary, actions: PanelActions) {
    val path = "tasks/${task.id}/completion-gate"
    RemoteData(task.id, actions, { model.server.resource(path) }) { result ->
        val gate = result.jsonObject
        val revision = gate.countValue("revision")
        val rows = gate.rows("criteria")
        fun replaceCriterion(id: String, description: String?, reason: String? = null) {
            val previous = rows.firstOrNull { it.text("id") == id }
            val prompt = when {
                description == null -> "Remove requirement: ${previous?.text("description")}"
                previous != null -> "Replace requirement: ${previous.text("description")}\nWith: $description"
                else -> "Add requirement: $description"
            }
            actions.ask(prompt + (reason?.let { "\nThis can weaken the completion gate. Reason: $it" } ?: "")) {
                val inputs = rows.mapNotNull { row ->
                    val currentId = row.requiredId()
                    if (currentId == id && description == null) return@mapNotNull null
                    buildJsonObject {
                        put("id", currentId)
                        put("description", if (currentId == id) description else row.text("description"))
                        put("evidence_subject", JsonObject(requireNotNull(row.obj("evidence_subject")) - "revision"))
                    }
                }.toMutableList()
                if (previous == null) inputs.add(buildJsonObject {
                    put("id", id); put("description", requireNotNull(description))
                    put("evidence_subject",buildJsonObject { put("kind","task_revision"); put("id",task.id) })
                })
                model.server.resource("$path/criteria","PUT",buildJsonObject {
                    put("expected_revision",revision); put("criteria",JsonArray(inputs))
                    if (reason != null) put("human_confirmation", buildJsonObject {
                        put("expected_revision", revision); put("reason", reason)
                    })
                })
                model.reloadTask()
            }
        }
        SectionLabel(if (gate.flag("blocked")) "Completion blocked" else "Completion criteria")
        gate.rows("blockers").forEach { Fields(it,"criterion_id","reason") }
        rows.forEach { row ->
            HorizontalDivider()
            Text(row.text("description").orEmpty(), fontWeight = FontWeight.Bold)
            Fields(row, "verified_at","verifier_kind")
            row.obj("evidence")?.let { Fields(it,"summary","reference") }
            val subject = row.obj("evidence_subject") ?: return@forEach
            Fields(subject, "kind","id","revision")
            val evidence = Field("Evidence summary",lines = 3)
            val ref = Field("Reference (optional)")
            val taskRevision = subject.text("kind") == "task_revision"
            val version = if (taskRevision) task.updatedAt else Field("Evidence revision", subject.text("revision").orEmpty())
            TextButton({
                actions.ask("Verify this criterion with the supplied evidence?\n$evidence") {
                    model.server.resource("$path/criteria/${row.requiredId()}/evidence","PUT",buildJsonObject {
                        put("expected_revision",revision)
                        put("evidence",buildJsonObject {
                            put("subject",JsonObject(subject + ("revision" to JsonPrimitive(version))))
                            put("summary",evidence)
                            if (ref.isNotBlank()) put("reference",ref)
                        })
                    })
                    model.reloadTask()
                }
            }, enabled = evidence.isNotBlank() && version.isNotBlank()) { Text("Verify with evidence") }
            var edit by remember(row, revision) { mutableStateOf(false) }
            TextButton({ edit = !edit }) { Text(if (edit) "Cancel editing" else "Edit or remove") }
            if (edit) {
                val description = Field("Requirement",row.text("description").orEmpty(),3)
                val reason = Field("Reason for change",lines = 2)
                Row {
                    TextButton({ replaceCriterion(row.requiredId(),description,reason) },
                        enabled = reason.isNotBlank() && description.isNotBlank() && description != row.text("description")) { Text("Replace") }
                    TextButton({ replaceCriterion(row.requiredId(),null,reason) }, enabled = reason.isNotBlank()) { Text("Remove") }
                }
            }
        }
        val new = Field("New criterion for this task revision",lines = 3)
        Button({ replaceCriterion(UUID.randomUUID().toString(), new) }, enabled = new.isNotBlank()) { Text("Add criterion") }
        SectionLabel("History")
        RemoteData(path,actions,{ model.server.resource("$path/history") }) { history ->
            history.jsonObject.rows("items").forEach { Fields(it,"action","reason","created_at"); HorizontalDivider() }
        }
    }
}

@Composable
internal fun PlanTools(model: ConnectionViewModel, task: String, actions: PanelActions) {
    val base = buildJsonObject { put("task_id",task) }
    var mode by remember { mutableStateOf("Comments") }
    PanelTabs(listOf("Comments","Revisions"),mode) { mode = it }
    if (mode == "Revisions") {
        RemoteData(task,actions,{ model.operation("task.plan.revisions.list",base) }) { list ->
            val revisions = list.jsonObject.rows("revisions")
            if (revisions.isEmpty()) Text("No revisions")
            revisions.forEach { row ->
                val id = row.requiredId()
                val details = JsonObject(base + ("revision_id" to JsonPrimitive(id)))
                var open by remember(id) { mutableStateOf(false) }
                TextButton({ open = !open }) { Text("Revision ${row.text("revision_number")} · ${row.text("author_name") ?: row.text("author_kind")} · ${row.text("created_at")}") }
                if (open) RemoteData(id, actions, { model.operation("task.plan.revision.get",details) }) {
                    MarkdownText(it.jsonObject.text("content").orEmpty())
                    OutlinedButton({
                        actions.ask("Restore revision ${row.text("revision_number")} as the current plan? This adds a new revision.") {
                            model.operation("task.plan.revert",details)
                            model.tools.refresh()
                        }
                    }, enabled = model.tools.planDraft == null) { Text("Restore revision") }
                }
            }
        }
        return
    }
    RemoteData(task, actions, { model.operation("task.plan.get",base) }) { plan ->
        val planId = plan.jsonObject.text("id")
        if (planId == null) { Text("Create a plan first."); return@RemoteData }
        val content = plan.jsonObject.text("content").orEmpty()
        val payload = JsonObject(base + ("plan_id" to JsonPrimitive(planId)))
        var selection by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(content)) }
        OutlinedTextField(selection, { selection = it }, readOnly = true, label = { Text("Select a passage") },
            maxLines = 10, modifier = Modifier.fillMaxWidth())
        val range = selection.selection
        val comment = Field("Comment on selection",lines = 4)
        Button({
            val selected = content.substring(range.min, range.max)
            actions.run {
                check(model.operation("task.plan.get",base).text("content") == content) { "Plan changed. Refresh first." }
                model.operation("task.plan.comments.create",JsonObject(payload + buildJsonObject {
                    put("id",UUID.randomUUID().toString()); put("body",comment); put("selected_text",selected)
                    put("anchor_from",range.min); put("anchor_to",range.max)
                }))
            }
        }, enabled = !range.collapsed && comment.isNotBlank() && !actions.busy) { Text("Add comment") }
        RemoteData(planId, actions, { model.operation("task.plan.comments.list",base) }) { snapshot ->
            snapshot.jsonObject.rows("comments").forEach { row ->
                HorizontalDivider()
                Text(row.text("selected_text").orEmpty(), color = MaterialTheme.colorScheme.primary)
                val body = Field("Comment",row.text("body").orEmpty(),5)
                val target = JsonObject(payload + buildJsonObject {
                    put("id",row.requiredId()); put("expected_version",row.countValue("version"))
                })
                Row {
                    TextButton({
                        actions.run {
                            model.operation("task.plan.comments.update",JsonObject(target + buildJsonObject {
                                put("body", body)
                                put("attachment_ids",JsonArray(row.rows("attachments").map { JsonPrimitive(it.requiredId("attachment_id")) }))
                            }))
                        }
                    }, enabled = body.isNotBlank() && body != row.text("body")) { Text("Save") }
                    TextButton({ actions.ask("Delete this comment?") { model.operation("task.plan.comments.delete",target) } }) { Text("Delete") }
                }
            }
        }
    }
}

@Composable
internal fun SessionTools(model: ConnectionViewModel, task: TaskSummary, session: AgentSession, actions: PanelActions, close: () -> Unit) {
    val id = session.id
    SectionLabel(session.name.ifBlank { "Current session" })
    if (!session.primary) OutlinedButton({ actions.ask("Make this the task’s primary session?") {
        model.operation("session.set_primary",buildJsonObject { put("session_id",id) })
        model.reloadTask()
        model.sessionActions.refreshState()
    } }) { Text("Make primary") }
    SectionLabel("Fork from a turn")
    val turns = model.messages.filter { it.turnId != null && it.author == "user" }.distinctBy { it.turnId }
    if (turns.isEmpty()) Text("No user turns loaded.")
    turns.asReversed().forEach { turn ->
        TextButton({ actions.ask("Fork a new session from this turn?\n" + turn.content.take(160)) {
            val result = model.operation("session.fork",buildJsonObject {
                put("task_id",task.id); put("session_id",id); put("turn_id",turn.turnId)
                put("request_id",UUID.randomUUID().toString())
            })
            model.openTaskById(result.requiredId("task_id"),sessionId = result.requiredId("session_id"))
            close()
        } }) { Text(turn.content.take(100).ifBlank { turn.createdAt }) }
    }
    SectionLabel("MCP connection")
    val server = Field("MCP server ID")
    var result by remember { mutableStateOf<JsonObject?>(null) }
    Row {
        for (action in listOf("authenticate","retry")) TextButton({
            actions.ask(if (action == "authenticate") "Open an authentication terminal for $server?" else "Retry connection to $server?") {
                result = model.server.resource("task-sessions/$id/mcp/$action","POST",buildJsonObject { put("server_id",server) }).jsonObject
            }
        }, enabled = server.isNotBlank()) { Text(action.replaceFirstChar { it.uppercase() }) }
    }
    result?.let { response ->
        Fields(response,"status","label","message")
        response.text("terminal_id")?.let { terminal ->
            TextButton({
                model.tools.selectTab(WorkspaceTab.Terminal)
                model.tools.connectTerminal(TerminalInfo(terminal))
                close()
            }) { Text("Open authentication terminal") }
        }
    }
}
