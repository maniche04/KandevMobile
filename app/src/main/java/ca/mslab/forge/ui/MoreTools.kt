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
import androidx.compose.ui.unit.dp
import ca.mslab.forge.data.*
import ca.mslab.forge.ui.theme.AuraShapes
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.util.UUID

@Composable
internal fun MoreTools(model: ConnectionViewModel, close: () -> Unit) {
    val task = model.task ?: return
    val session = model.session
    val tabs = listOf("Task","Dependencies","Completion","Placement","Repositories") +
        if (session == null) emptyList() else listOf("Plan","Sessions","Turn changes","Git","Files","Processes","Ports","Usage","Canvases","Activity")
    var tab by remember(task.id, session?.id) { mutableStateOf(tabs.first()) }
    ModalBottomSheet(onDismissRequest = close, shape = AuraShapes.sheet,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val actions = panelActions()
        Column(Modifier.fillMaxWidth().fillMaxHeight(.93f).padding(horizontal = 16.dp).imePadding()) {
            PanelTitle("Task & developer tools", actions, close)
            var choosing by remember { mutableStateOf(false) }
            val sections = listOf("Task" to tabs.take(5), "Conversation" to listOf("Plan","Sessions","Usage","Activity"),
                "Development" to listOf("Turn changes","Git","Files","Processes","Ports","Canvases"))
            Box {
                OutlinedButton({ choosing = true },Modifier.fillMaxWidth(), enabled = !actions.busy) {
                    Text(tab, Modifier.weight(1f))
                    Icon(Icons.Rounded.ExpandMore,"Choose tool")
                }
                DropdownMenu(choosing, { choosing = false }, modifier = Modifier.fillMaxWidth(.88f)) {
                    sections.forEach { (heading, names) ->
                        if (names.any { it in tabs }) {
                            Text(heading, Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            names.filter { it in tabs }.forEach { name ->
                                DropdownMenuItem(text = { Text(name) }, onClick = {
                                    tab = name; actions.notice = null; choosing = false
                                })
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
            key(tab) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (tab) {
                        "Task", "Dependencies", "Placement", "Repositories" -> TaskTools(model, task.id, tab, actions)
                        "Completion" -> CompletionTools(model, task, actions)
                        "Plan" -> PlanTools(model, task.id, actions)
                        "Sessions" -> SessionTools(model, task, requireNotNull(session), actions, close)
                        "Activity" -> ActivityHistory(model, requireNotNull(session).id, actions)
                        "Turn changes" -> TurnChanges(model, requireNotNull(session).id, actions)
                        "Git", "Files" -> GitFiles(model, requireNotNull(session).id, tab, actions)
                        else -> RuntimeTools(model, task, requireNotNull(session), tab, actions)
                    }
                }
            }
        }
    }
}

@Composable
internal fun SectionLabel(text: String) = Text(text, style = MaterialTheme.typography.titleSmall)

@Composable
internal fun Field(label: String, initial: String = "", lines: Int = 1): String {
    var value by remember(initial) { mutableStateOf(initial) }
    OutlinedTextField(value, { value = it }, label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
        singleLine = lines == 1, maxLines = lines)
    return value
}

@Composable
private fun TaskTools(model: ConnectionViewModel, id: String, tab: String, actions: PanelActions) {
    val api = model.server
    val path = "tasks/$id"
    RemoteData(id, actions, { api.resource(path) }) { result ->
        val row = result.jsonObject
        val title = row.text("title").orEmpty()
        val workspace = row.requiredId("workspace_id")
        when (tab) {
            "Task" -> {
                model.task?.let { StatusDetails(it, showUnread = model.readPreferences?.dot == true && !it.isDone() && model.steps.none { step -> step.id == it.stepId && step.completesTask }) }
                val name = Field("Title", title)
                val description = Field("Description", row.text("description").orEmpty(), 10)
                var priority by remember { mutableStateOf(row.text("priority").orEmpty()) }
                PanelTabs(listOf("low","medium","high","critical"), priority) { priority = it }
                Button({
                    actions.ask("Save changes to $title?") {
                        val fresh = api.resource(path).jsonObject
                        check(fresh.text("updated_at") == row.text("updated_at")) { "Task changed. Refresh first." }
                        api.resource(path, "PATCH", buildJsonObject {
                            if (name.trim() != title) put("title", name.trim())
                            if (description != row.text("description").orEmpty()) put("description", description)
                            if (priority != row.text("priority").orEmpty()) put("priority", priority)
                        })
                        model.reloadTask()
                    }
                }, enabled = name.isNotBlank() && !actions.busy) { Text("Save task") }
            }
            "Dependencies" -> {
                Fields(row, "blocked_reason")
                for (relation in listOf("depends_on","blocks","related")) {
                    val refs = row.rows(relation)
                    if (refs.isNotEmpty()) SectionLabel(relation.replace('_',' '))
                    refs.forEach { ref ->
                        val other = ref.requiredId()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton({ model.openTaskById(other) }, Modifier.weight(1f)) {
                                Text((ref.text("title") ?: other) + " · " + (ref.text("status") ?: ref.text("state").orEmpty()))
                            }
                            if (relation == "depends_on") TextButton({
                                actions.ask("Remove this dependency?") {
                                    api.resource("$path/dependencies/$other","DELETE")
                                    model.reloadTask()
                                }
                            }) { Text("Remove") }
                        }
                    }
                }
                val filter = Field("Find a prerequisite")
                model.tasks.filter { t -> t.id != id && t.title.contains(filter, true) &&
                    row.rows("depends_on").none { it.text("id") == t.id } }.take(20).forEach { other ->
                    TextButton({
                        actions.ask("Make $title depend on ${other.title}?") {
                            api.resource("$path/dependencies","POST", buildJsonObject { put("depends_on_task_id",other.id) })
                            model.reloadTask()
                        }
                    }) { Text("+ " + other.title) }
                }
            }
            "Placement" -> {
                val step = row.requiredId("workflow_step_id")
                val admitted = row.flag("wip_admitted")
                val peers = model.tasks.filter { it.stepId == step && it.admitted == admitted }.sortedBy { it.position }
                val index = peers.indexOfFirst { it.id == id }
                SectionLabel("Position in this column")
                Row {
                    for (delta in listOf(-1,1)) TextButton({
                        val target = index + delta
                        val order = peers.map { it.id }.toMutableList().apply { add(target, removeAt(index)) }
                        actions.ask("Move $title past ${peers[target].title}?") {
                            api.resource("workflow-steps/$step/tasks/reorder","PUT",buildJsonObject {
                                put("band", if (admitted) "admitted" else "queued")
                                put("ordered_task_ids",JsonArray(order.map(::JsonPrimitive)))
                            })
                            model.refresh()
                        }
                    }, enabled = index >= 0 && index + delta in peers.indices) { Text(if (delta < 0) "Move up" else "Move down") }
                }
                SectionLabel("Transfer to a compatible workflow")
                RemoteData(step, actions, { api.resource("$path/transfer-compatibility", query = mapOf("workspace_id" to workspace)) }) { response ->
                    val compatible = response.jsonObject.obj("compatible_step_ids_by_workflow")
                    val choices = model.steps.filter { it.workflowId != row.text("workflow_id") && compatible?.strings(it.workflowId)?.contains(it.id) == true }
                    if (choices.isEmpty()) Text("No compatible destination in this workspace.")
                    choices.forEach { destination ->
                        val label = model.workflows.firstOrNull { it.id == destination.workflowId }?.name.orEmpty() + " · " + destination.name
                        TextButton({
                            actions.ask("Transfer $title to $label?") {
                                api.resource("$path/transfer","POST",buildJsonObject {
                                    put("expected_source_workspace_id",workspace); put("expected_source_workflow_id",row.requiredId("workflow_id"))
                                    put("expected_source_workflow_step_id", step); put("expected_task_updated_at",row.text("updated_at"))
                                    put("destination_workspace_id", workspace); put("destination_workflow_id", destination.workflowId)
                                    put("destination_workflow_step_id",destination.id); put("idempotency_key",UUID.randomUUID().toString())
                                })
                                model.refresh()
                            }
                        }) { Text(label) }
                    }
                }
            }
            "Repositories" -> {
                val attached = row.rows("repositories")
                attached.forEach { repo ->
                    val repoId = repo.text("id") ?: return@forEach
                    val label = model.repositories[repo.text("repository_id")]?.name ?: repoId
                    SectionLabel(label)
                    val base = Field("Base branch", repo.text("base_branch").orEmpty())
                    Row {
                        TextButton({ actions.ask("Use $base as the base for $label?") {
                            api.resource("$path/repositories/$repoId","PATCH",buildJsonObject { put("base_branch",base) })
                            model.reloadTask()
                        } }, enabled = base.isNotBlank()) { Text("Change base") }
                        TextButton({ actions.ask("Detach $label from this task?") {
                            api.resource("$path/repositories/$repoId","DELETE")
                            model.reloadTask()
                        } }) { Text("Detach") }
                    }
                }
                SectionLabel("Add a repository")
                var selected by remember { mutableStateOf<Repository?>(null) }
                model.repositories.values.filter { r -> attached.none { it.text("repository_id") == r.id } }.forEach { repo ->
                    TextButton({ selected = repo }) { Text("Preview " + repo.name) }
                }
                selected?.let { repo ->
                    val sources = buildJsonArray { add(buildJsonObject { put("kind","repository"); put("repository_id",repo.id) }) }
                    RemoteData(repo.id, actions, { api.resource("$path/workspace-sources/preview","POST",buildJsonObject { put("sources",sources) }) }) {
                        val preview = it.jsonObject
                        Fields(preview,"workspace_path","placement")
                        preview.rows("sources").forEach { source -> Fields(source,"workspace_relative_path") }
                        Button({ actions.ask("Attach ${repo.name} at the previewed location?") {
                            api.resource("$path/workspace-sources","POST",buildJsonObject {
                                put("sources",sources); put("preview_revision",preview.text("revision"))
                                preview["placement"]?.let { value -> put("repository_placement",value) }
                            })
                            model.reloadTask()
                        } }) { Text("Attach") }
                    }
                }
            }
        }
    }
}
