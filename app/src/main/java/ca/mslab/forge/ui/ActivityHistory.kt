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

/** Opt-in history browser for servers that expose the paged timeline. Never changes chat hydration. */
@Composable
internal fun ActivityHistory(model: ConnectionViewModel, session: String, actions: PanelActions) {
    val base = "task-sessions/$session"
    var before by remember { mutableStateOf("") }
    RemoteData(before, actions, {
        model.server.resource("$base/messages", query = buildMap {
            put("projection","timeline_v1"); put("sort","desc"); put("limit","20")
            if (before.isNotBlank()) put("before",before)
        })
    }) { result ->
        val page = result.jsonObject
        if (page.text("projection") != "timeline_v1") {
            Text("This server uses standard chat history. Open chat and load earlier messages to see older activity.")
        } else {
            page.rows("rows").forEach { row ->
                val group = row.text("type") == "activity_group"
                val summary = if (group) row else row.obj("children")
                val message = row.obj("message")
                val id = row.requiredId()
                val label = message?.text("content") ?: summary?.text("latest_action") ?: "Activity"
                if (summary == null) Text(label.take(280))
                else {
                    var open by remember(id) { mutableStateOf(false) }
                    TextButton({ open = !open }) { Text(label.take(120) + " · " + summary.countValue("count") + " steps") }
                    if (open) {
                        var cursor by remember(id) { mutableStateOf("") }
                        val route = if (group) "activity-groups/$id" else "subagents/$id/children"
                        RemoteData(id to cursor, actions, {
                            val part = model.server.resource("$base/$route",query = buildMap {
                                put("epoch",requireNotNull(summary.text("epoch"))); put("limit","50")
                                if (cursor.isNotEmpty()) put("before",cursor)
                            })
                            part
                        }) { child ->
                            child.jsonObject.rows("rows").forEach { item ->
                                val member = item.obj("message")
                                if (member != null) {
                                    Fields(member,"type","created_at")
                                    member.obj("metadata")?.let { Fields(it,"title","status") }
                                    member.text("content")?.let { TextPreview(it) }
                                } else Fields(item,"latest_action","count")
                            }
                            child.jsonObject.text("before")?.let { next -> TextButton({ cursor = next }) { Text("Older steps") } }
                            if (cursor.isNotEmpty()) TextButton({ cursor = "" }) { Text("Latest steps") }
                        }
                    }
                }
                HorizontalDivider()
            }
            page.text("before")?.let { next -> TextButton({ before = next }) { Text("Older activity") } }
            if (before.isNotEmpty()) TextButton({ before = "" }) { Text("Latest activity") }
        }
    }
}
