package ca.mslab.forge.data

import kotlinx.serialization.json.*

// Mirrors Kandev statussummary/unread_predicate.go. A trailing control or child tool
// must not prevent the last transcript message from advancing the shared cursor.
private val transcriptTypes = setOf("", "message", "content", "tool_call", "tool_read", "tool_edit",
    "tool_execute", "tool_search", "progress", "status", "error", "thinking", "todo", "script_execution", "agent_plan")

internal fun ChatMessage.qualifiesForUnread(): Boolean {
    if (author == "user" || type !in transcriptTypes || !metadata?.parentToolCallId.isNullOrEmpty()) return false
    if (type == "script_execution" && metadata?.scriptType == "setup") return false
    if (type == "status" && (content == "New session started" || content == "Session resumed")) return false
    return metadata?.actions !is JsonArray && metadata?.recoveryActions != JsonPrimitive(true)
}

internal data class ReadTarget(val messageId: String, val groupId: String)

internal fun List<ConversationGroup>.readTarget(): ReadTarget? {
    for (group in asReversed()) {
        val last = group.messages.lastOrNull { it.qualifiesForUnread() } ?: continue
        return ReadTarget(last.id, group.id)
    }
    return null
}

internal fun List<ChatMessage>.alreadyRead(target: String, cursor: String?): Boolean {
    if (cursor == null) return false
    if (target == cursor) return true
    val targetIndex = indexOfLast { it.id == target }
    return targetIndex >= 0 && indexOfLast { it.id == cursor } >= targetIndex
}

// Session snapshots and task summaries arrive independently. Compare revisions at
// the database write, after any intervening websocket event has committed.
internal fun TaskSummary.withFreshSummary(previous: TaskStatusSummary?): TaskSummary {
    if (previous == null || (summary != null && summary.revision >= previous.revision)) return this
    return copy(summary = previous, sessionState = previous.primarySession?.state ?: sessionState,
        activity = previous.activity, subagents = previous.subagents ?: subagents)
}

internal data class ReadPreferences(val dot: Boolean, val divider: Boolean, val revision: Long) {
    val enabled get() = dot || divider
}

internal fun JsonObject.readPreferences(): ReadPreferences? {
    val settings = obj("settings") ?: this
    if ("unread_task_dot" !in settings && "unread_divider" !in settings) return null
    return ReadPreferences(settings.flag("unread_task_dot"), settings.flag("unread_divider"), settings.countValue("revision"))
}

internal suspend fun KandevApi.enableReadTracking(): ReadPreferences {
    val result = resource("user/settings", "PATCH", buildJsonObject { put("unread_task_dot", true) })
    return requireNotNull(result.jsonObject.readPreferences()).also { check(it.dot) }
}
