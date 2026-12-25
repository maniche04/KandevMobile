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

import androidx.compose.ui.platform.LocalUriHandler
import android.net.Uri

/** Open server routes in the user's browser. Never pass the app's bearer token to preview content. */
@Composable
private fun BrowserLink(model: ConnectionViewModel, path: String, label: String) {
    val browser = LocalUriHandler.current
    var error by remember { mutableStateOf(false) }
    TextButton({
        error = runCatching { browser.openUri(model.serverUrl.trimEnd('/') + path) }.isFailure
    }) { Text(label) }
    if (error) Text("Could not open a browser.")
}

@Composable
internal fun HtmlPreview(model: ConnectionViewModel, session: String, target: JsonObject, path: String, actions: PanelActions) {
    var url by remember(path) { mutableStateOf<String?>(null) }
    TextButton({
        actions.ask("Publish $path as a session preview? Opening it will run page scripts in your browser.") {
            val args = JsonObject(target + ("path" to JsonPrimitive(path)))
            val file = model.operation("workspace.file.get",args)
            check(!file.flag("is_binary") && file.text("error") == null)
            val preview = model.server.resource("task-sessions/$session/html-previews","POST",buildJsonObject {
                target.text("repo")?.let { put("repo",it) }
                put("path",path); put("content",requireNotNull(file.text("content")))
            }).jsonObject
            val port = preview.countValue("port")
            require(port in 1..65535)
            val relative = preview.text("path").orEmpty().trimStart('/').split('/').joinToString("/") { Uri.encode(it) }
            url = "/port-proxy/$session/$port/$relative?kandev_preview_version=${preview.countValue("version")}"
        }
    }) { Text("Publish HTML preview") }
    url?.let { BrowserLink(model,it,"Open HTML preview") }
}

@Composable
internal fun RuntimeTools(model: ConnectionViewModel, task: TaskSummary, session: AgentSession, tab: String, actions: PanelActions) {
    val id = session.id
    val api = model.server
    val identity = buildJsonObject { put("session_id",id) }
    when (tab) {
        "Canvases" -> {
            Text("Interactive canvases open in the browser with your Kandev sign-in.")
            RemoteData(task.id,actions,{ api.resource("tasks/${task.id}/canvases",query = mapOf("workspace_id" to model.workspace?.id.orEmpty())) }) {
                val rows = it.jsonObject.rows("canvases")
                if (rows.isEmpty()) Text("No canvases for this task")
                rows.forEach { row ->
                    BrowserLink(model,"/canvases/" + Uri.encode(row.requiredId()),row.text("title") ?: "Open canvas")
                    Fields(row,"status","scope_kind")
                }
            }
        }
        "Usage" -> {
            val path = "tasks/${task.id}/sessions/$id/usage"
            SectionLabel("Session totals")
            RemoteData(id,actions,{ api.resource(path) }) {
                Fields(it.jsonObject,"tokens_total","tokens_in","tokens_out","tokens_cached_read","tokens_thought","cost_subcents","estimated_event_count","unpriced_event_count")
            }
            SectionLabel("Usage by turn")
            var cursor by remember { mutableStateOf("") }
            RemoteData(cursor,actions,{ api.resource("$path/turns",query = if (cursor.isEmpty()) emptyMap() else mapOf("cursor" to cursor)) }) { result ->
                result.jsonObject.rows("turns").forEach { turn ->
                    val tid = turn.requiredId("turn_id")
                    var expanded by remember(tid) { mutableStateOf(false) }
                    val title = model.messages.firstOrNull { it.turnId == tid && it.author == "user" }?.content?.take(90) ?: tid.take(10)
                    TextButton({ expanded = !expanded }) { Text(title) }
                    Fields(turn,"completeness")
                    turn.obj("total")?.let { Fields(it,"total_tokens","cost_subcents") }
                    if (expanded) RemoteData(tid,actions,{ api.resource("$path/turns/$tid") }) { details ->
                        for (scope in listOf("direct","child")) details.jsonObject.obj(scope)?.let {
                            SectionLabel(if (scope == "child") "Subagents" else "Main agent")
                            Fields(it,"input_tokens","cached_read_tokens","output_tokens","thought_tokens","total_tokens","cost_subcents")
                        }
                        details.jsonObject.rows("responses").forEach { Fields(it,"model","provider","total_tokens","cost_source","cost_subcents") }
                    }
                    HorizontalDivider()
                }
                result.jsonObject.text("next_cursor")?.let { next -> TextButton({ cursor = next }) { Text("Next page") } }
                if (cursor.isNotEmpty()) TextButton({ cursor = "" }) { Text("First page") }
            }
        }
        "Ports" -> {
            SectionLabel("Forwarded ports")
            RemoteData(id,actions,{ model.operation("port.tunnel.list",identity) }) {
                val tunnels = it.jsonObject.rows("tunnels")
                if (tunnels.isEmpty()) Text("No active tunnels")
                tunnels.forEach { row ->
                    val port = row.countValue("port")
                    TextButton({ actions.ask("Stop forwarding port $port?") {
                        model.operation("port.tunnel.stop",buildJsonObject { put("session_id",id); put("port",port) })
                    } }) { Text("Stop $port → ${row.text("tunnel_port")}") }
                }
            }
            SectionLabel("Listening ports")
            RemoteData(id,actions,{ model.operation("port.list",identity) }) {
                val ports = it.jsonObject.rows("ports")
                if (ports.isEmpty()) Text("No listening ports reported")
                ports.forEach { row ->
                    val port = row.countValue("port")
                    Fields(row,"process","address","port")
                    Row {
                        BrowserLink(model,"/port-proxy/$id/$port/","Open preview")
                        TextButton({ actions.ask("Forward session port $port on the Kandev host? This can expose the service to other clients.") {
                            model.operation("port.tunnel.start",buildJsonObject { put("session_id",id); put("port",port); put("tunnel_port",0) })
                        } }) { Text("Forward") }
                    }
                }
            }
        }
        "Processes" -> {
            val base = "task-sessions/$id/processes"
            val repos = task.repositories.mapNotNull { model.repositories[it.repositoryId] }
            var repo by remember { mutableStateOf(repos.singleOrNull()?.name.orEmpty()) }
            if (repos.size > 1) PanelTabs(repos.map { it.name },repo) { repo = it }
            val script = Field("Configured script name (blank for development server)").trim()
            val name = script.ifEmpty { "development server" }
            Button({ actions.ask("Start $name for ${repo.ifEmpty { "this repository" }} in this session?") {
                api.resource("$base/start","POST",buildJsonObject {
                    put("kind",if (script.isBlank()) "dev" else "custom")
                    if (script.isNotEmpty()) put("script_name",script)
                    repos.singleOrNull { it.name == repo }?.let { put("repo_id",it.id) }
                })
            } }, enabled = task.repositories.size <= 1 || repos.count { it.name == repo } == 1) { Text("Start $name") }
            RemoteData(id,actions,{ api.resource(base) }) { result ->
                val processes = (result as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
                if (processes.isEmpty()) Text("No processes")
                processes.forEach { process ->
                    val pid = process.requiredId()
                    SectionLabel(process.text("script_name") ?: process.text("kind") ?: pid)
                    Fields(process,"command","status","working_dir","exit_code","started_at")
                    var open by remember(pid) { mutableStateOf(false) }
                    Row {
                        TextButton({ open = !open }) { Text(if (open) "Hide output" else "View output") }
                        if (process.text("status") == "running") TextButton({
                            actions.ask("Stop ${process.text("command") ?: pid}?") { api.resource("$base/$pid/stop","POST") }
                        }) { Text("Stop") }
                    }
                    if (open) RemoteData(pid,actions,{ api.resource("$base/$pid",query = mapOf("include_output" to "true")) }) {
                        TextPreview(it.jsonObject.rows("output").joinToString("") { chunk -> (chunk["data"] as? JsonPrimitive)?.content.orEmpty() }.takeLast(100_000))
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
