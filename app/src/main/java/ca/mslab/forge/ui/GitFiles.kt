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
internal fun TextPreview(text: String) {
    SelectionContainer {
        Text(text.take(100_000) + if (text.length > 100_000) "\n… Preview truncated" else "",
            Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
            style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
    }
}

@Composable
internal fun TurnChanges(model: ConnectionViewModel, session: String, actions: PanelActions) {
    val path = "task-sessions/$session/turn-changes"
    var offset by remember { mutableIntStateOf(0) }
    RemoteData(offset,actions,{ model.server.resource(path,query = mapOf("offset" to "$offset","limit" to "20")) }) { result ->
        val page = result.jsonObject
        if (page.rows("change_sets").isEmpty()) Text("No retained changes")
        page.rows("change_sets").forEach { turn ->
            val id = turn.requiredId()
            var open by remember(id) { mutableStateOf(false) }
            TextButton({ open = !open }) { Text("Turn ${turn.text("turn_ordinal")} · ${turn.countValue("file_count")} files · ${turn.text("availability")}") }
            if (open) {
                Fields(turn,"reason","terminal_at","terminal_outcome","added_lines","deleted_lines")
                turn.rows("repositories").forEach { repo ->
                    Fields(repo,"display_name","reason")
                    val base = "$path/$id/repositories/${repo.requiredId()}/files"
                    var start by remember(base) { mutableIntStateOf(0) }
                    RemoteData(start,actions,{ model.server.resource(base,query = mapOf("offset" to "$start","limit" to "50")) }) { files ->
                        val batch = files.jsonObject
                        batch.rows("files").forEach { file ->
                            val fileId = file.requiredId()
                            var variant by remember(fileId) { mutableStateOf("") }
                            TextButton({ variant = if (variant.isEmpty()) "Patch" else "" }) { Text("${file.text("kind")} · ${file.text("path")}") }
                            if (variant.isNotEmpty()) {
                                Fields(file,"content_reason","content_availability","content_truncated")
                                val views = mapOf("Patch" to "canonical_patch","Before" to "old_rendering","After" to "new_rendering")
                                if (!file.flag("binary")) {
                                    PanelTabs(views.keys.toList(),variant) { variant = it }
                                    RemoteData(fileId to variant,actions,{
                                        model.server.resource("$path/$id/files/$fileId/content",query = mapOf("variant" to views.getValue(variant)))
                                    }) { data ->
                                        val encoded = data.jsonObject.text("content").orEmpty()
                                        val text = remember(encoded) { runCatching { java.util.Base64.getDecoder().decode(encoded).decodeToString() }.getOrDefault("Cannot decode content") }
                                        if (data.jsonObject.flag("truncated")) Text("Partial content")
                                        TextPreview(text)
                                    }
                                }
                            }
                        }
                        if (start > 0) TextButton({ start = maxOf(0,start-50) }) { Text("Previous files") }
                        batch.text("next_offset")?.toIntOrNull()?.let { next -> TextButton({ start = next }) { Text("More files") } }
                    }
                }
            }
        }
        if (offset > 0) TextButton({ offset = maxOf(0,offset-20) }) { Text("Newer turns") }
        page.text("next_offset")?.toIntOrNull()?.let { next -> TextButton({ offset = next }) { Text("Older turns") } }
    }
}

/** Same UTF-16 change marker as Kandev Web's review state. */
internal fun reviewMarker(diff: String) = diff.fold(5381) { hash, c -> hash * 33 + c.code }.toUInt().toString(16)

@Composable
internal fun GitFiles(model: ConnectionViewModel, session: String, tab: String, actions: PanelActions) {
    val statuses = model.tools.changes.statuses
    val identity = buildJsonObject { put("session_id",session) }
    LaunchedEffect(actions.revision) {
        runCatching { model.operation("session.git.refresh", JsonObject(identity + ("mode" to JsonPrimitive("fresh")))) }
    }
    var repo by remember { mutableStateOf("") }
    val names = statuses.keys.filter { it.isNotBlank() }
    if (names.size > 1 || (model.task?.repositories?.size ?: 0) > 1) {
        SectionLabel("Repository")
        PanelTabs(names,repo) { repo = it }
        if (repo !in names) { Text("Choose a repository. Refresh if the workspace is still loading."); return }
    }
    val target = if (repo.isEmpty()) identity else JsonObject(identity + ("repo" to JsonPrimitive(repo)))
    val status = statuses[repo] ?: statuses.values.singleOrNull()
    val label = listOfNotNull(repo.ifBlank { null },status?.branch).joinToString(" · ")
    fun change(action: String, title: String, params: JsonObject) {
        actions.ask("$title\n$label") {
            check(model.session?.id == session && model.live)
            val result = model.operation(action,JsonObject(target + params))
            check(result.text("success") != "false" && result.text("error") == null) { result.text("error") ?: "Operation failed" }
            model.tools.refreshDiffQuietly()
            if (model.tools.tab == WorkspaceTab.Files && model.tools.fileDraft == null && model.tools.file == null)
                model.tools.refresh()
        }
    }
    if (tab == "Files" && model.tools.fileDraft != null) {
        Text("Save or discard your file draft before managing files.")
        return
    }
    key(repo) {
        if (tab == "Files") {
            val path = Field("Relative file path",model.tools.file?.path.orEmpty())
            val valid = path.isNotBlank() && path.split('/').none { it == ".." || it == "." || it.isBlank() } && !path.startsWith("~")
            val destination = Field("New path for rename")
            if (valid) {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({ change("workspace.file.create","Create $path?",buildJsonObject { put("path",path) }) }) { Text("Create") }
                    TextButton({ change("workspace.file.rename","Rename $path to $destination?",buildJsonObject {
                        put("old_path",path); put("new_path",destination)
                    }) }, enabled = destination.split('/').none { it.isBlank() || it == "." || it == ".." } && !destination.startsWith("~")) { Text("Rename") }
                    TextButton({ change("workspace.file.delete","Delete $path? Unsaved and uncommitted content may be lost.",buildJsonObject { put("path",path) }) }) { Text("Delete") }
                }
                val ref = Field("Git reference","HEAD")
                var read by remember(path,ref) { mutableStateOf(false) }
                TextButton({ read = true }, enabled = ref.isNotBlank()) { Text("View at reference") }
                if (read) RemoteData(path to ref,actions,{
                    model.operation("workspace.file.get_at_ref", JsonObject(target + buildJsonObject { put("path",path); put("ref",ref) }))
                }) {
                    if (it.jsonObject.flag("is_binary")) Text("Binary file") else TextPreview(it.jsonObject.text("content").orEmpty())
                }
                if (path.endsWith(".html",true) || path.endsWith(".htm",true)) HtmlPreview(model, session, target, path, actions)
            }
        } else {
            SectionLabel(label.ifBlank { "Working tree" })
            val files = status?.files?.values.orEmpty()
            if (files.isEmpty()) Text(if (status == null) "Waiting for Git status" else "No working changes")
            files.forEach { file ->
                val params = buildJsonObject { put("paths",JsonArray(listOf(JsonPrimitive(file.path)))) }
                Text(file.path, fontWeight = FontWeight.Bold)
                FieldsForChange(file)
                Row {
                    if (!file.staged || file.unstagedChange != null) TextButton({
                        change("worktree.stage","Stage ${file.path}?",params)
                    }) { Text("Stage") }
                    if (file.staged || file.stagedChange != null) TextButton({
                        change("worktree.unstage","Unstage ${file.path}?",params)
                    }) { Text("Unstage") }
                }
            }
            val message = Field("Commit staged changes",lines = 4)
            Button({ change("worktree.commit","Commit all staged changes?\n$message",buildJsonObject {
                put("message",message); put("stage_all",false); put("amend",false)
            }) },enabled = message.isNotBlank() && status != null) { Text("Commit staged only") }
            SectionLabel("Branch operations")
            val branch = Field("Branch to merge or rebase onto")
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton({ change("worktree.pull","Pull remote changes?",buildJsonObject { put("rebase",false) }) }) { Text("Pull") }
                for (action in listOf("merge","rebase")) TextButton({
                    change("worktree.$action",if (action == "merge") "Merge $branch into the current branch?" else "Rebase onto $branch? This rewrites commits.",
                        buildJsonObject { put("base_branch",branch) })
                }, enabled = branch.isNotBlank()) { Text(action.replaceFirstChar { it.uppercase() }) }
            }
            val newName = Field("New branch name")
            TextButton({ change("worktree.rename_branch","Rename current branch to $newName?",buildJsonObject { put("new_name",newName) }) },
                enabled = newName.isNotBlank()) { Text("Rename branch") }
            SectionLabel("Session commits")
            RemoteData(session, actions, { model.operation("session.git.commits",identity) }) { result ->
                result.jsonObject.rows("commits").filter { it.text("repository_name").let { name -> repo.isEmpty() || name == repo } }.forEach { commit ->
                    val sha = commit.text("commit_sha") ?: return@forEach
                    Text(commit.text("commit_message").orEmpty())
                    Fields(commit,"author_name","committed_at")
                    TextButton({ change("worktree.revert_commit","Revert commit $sha?",buildJsonObject { put("commit_sha",sha) }) }) { Text("Revert ${sha.take(9)}") }
                }
            }
            SectionLabel("Review session changes")
            RemoteData(session, actions, {
                val diff = model.operation("session.cumulative_diff",identity).obj("cumulative_diff")?.obj("files")
                val reviews = model.operation("session.file_review.get",identity)
                buildJsonObject { put("files",diff ?: JsonObject(emptyMap())); put("reviews",reviews["reviews"] ?: JsonArray(emptyList())) }
            }) { result ->
                val reviews = result.jsonObject.rows("reviews").associateBy { it.text("file_path") }
                result.jsonObject.obj("files")?.values?.filterIsInstance<JsonObject>()?.forEach { file ->
                    val path = file.text("path") ?: return@forEach
                    val repository = file.text("repository_name")
                    if (repo.isNotBlank() && repository != repo) return@forEach
                    val key = if (repository == null) path else repository + '\u0000' + path
                    val diff = file.text("diff") ?: return@forEach
                    val hash = remember(diff) { reviewMarker(diff) }
                    val review = reviews[key]
                    val done = review?.flag("reviewed") == true && review.text("diff_hash") == hash
                    var open by remember(key) { mutableStateOf(false) }
                    TextButton({ open = !open }) { Text((if (done) "Reviewed · " else "") + path) }
                    if (open) {
                        TextPreview(diff)
                        TextButton({ actions.run {
                            model.operation("session.file_review.update",JsonObject(identity + buildJsonObject {
                                put("file_path",key); put("reviewed",!done); put("diff_hash",if (done) "" else hash)
                            }))
                        } }, enabled = diff.length <= 100_000 || done) { Text(if (done) "Mark unread" else "Mark reviewed") }
                    }
                }
            }
        }
    }
}

@Composable
private fun FieldsForChange(file: ChangedFile) {
    var expanded by remember(file) { mutableStateOf(false) }
    TextButton({ expanded = !expanded }) {
        Text((if (file.staged || file.stagedChange != null) "Staged · " else "") + file.status + " · +${file.additions} −${file.deletions}")
    }
    if (expanded) TextPreview(file.diff ?: file.unstagedChange?.diff ?: file.stagedChange?.diff ?: "No preview available")
}
