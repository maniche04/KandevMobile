package ca.mslab.forge.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SubagentTask(
    val description: String? = null,
    val name: String? = null,
    @SerialName("subagent_type") val type: String? = null,
    val model: String? = null,
    val status: String? = null,
    @SerialName("is_async") val async: Boolean = false,
    @SerialName("duration_ms") val durationMs: Long? = null,
    @SerialName("total_tokens") val tokens: Long? = null,
    @SerialName("tool_use_count") val tools: Int? = null,
    @SerialName("result_text") val result: String? = null,
    val prompt: String? = null,
)

internal val ChatMessage.isSubagent get() = isThreadStep && metadata?.normalized?.kind == "subagent_task"

internal enum class AgentPhase(val label: String) {
    Running("Running"), Background("Background"), Completed("Completed"),
    Failed("Failed"), Cancelled("Cancelled"), Unknown("Status unknown")
}

internal data class Subagent(
    val message: ChatMessage,
    val children: List<ChatMessage>,
    val phase: AgentPhase,
) {
    val task = message.metadata?.normalized?.subagent
    val active = phase == AgentPhase.Running || phase == AgentPhase.Background
    val latest = children.lastOrNull()
    val liveId = latest?.takeIf { active && !it.stepSettled }?.id
    val errors = children.count { it.stepFailed }
}

internal data class SubagentTracker(
    val timeline: List<ChatMessage>,
    val agents: Map<String, Subagent>,
    val parentByChild: Map<String, String>,
    val current: List<Subagent>,
    val activeCount: Int,
)

private fun ChatMessage.phase(current: Boolean): AgentPhase {
    val task = metadata?.normalized?.subagent
    val status = task?.status?.lowercase()
    val dispatch = metadata?.status?.lowercase()
    val states = listOf(status, dispatch)
    val success = setOf("completed", "complete", "success", "succeeded", "done")
    return when {
        states.any { it in setOf("error", "failed", "errored", "notfound", "denied", "rejected") } -> AgentPhase.Failed
        states.any { it in setOf("cancelled", "canceled", "shutdown", "interrupted") } -> AgentPhase.Cancelled
        status in success -> AgentPhase.Completed
        status == "unknown" -> AgentPhase.Unknown
        // A successful dispatch can leave a worker running out of band.
        task?.async == true || status == "async_launched" ->
            if (current) AgentPhase.Background else AgentPhase.Unknown
        status in setOf("started", "pendinginit", "running", "in_progress") ->
            if (current) AgentPhase.Running else AgentPhase.Unknown
        dispatch in success -> AgentPhase.Completed
        current && dispatch in setOf("running", "in_progress", "pending") -> AgentPhase.Running
        else -> AgentPhase.Unknown
    }
}

/** Rebuild from the loaded snapshot so late parents, revisions and removals are reversible. */
internal fun trackSubagents(messages: List<ChatMessage>, session: AgentSession, turnId: String?): SubagentTracker {
    val working = session.state in setOf("RUNNING", "STARTING")
    val visible = visibleMessages(messages)
    val parents = visible.filter { it.isSubagent }
    val calls = parents.groupBy { it.metadata?.toolCallId }
    val owners = mutableMapOf<String, String>()
    val children = mutableMapOf<String, MutableList<ChatMessage>>()
    for (child in visible) {
        val id = child.metadata?.parentToolCallId?.takeIf { it.isNotBlank() } ?: continue
        // Decisions and standalone previews keep their own interactive rows.
        if (!child.isThreadStep || !isToolMessage(child) || child.isSubagent ||
            child.imageReadPath != null || isStandaloneRichTool(child)) continue
        val parent = calls[id]?.singleOrNull { it.sessionId == child.sessionId &&
            (it.turnId == child.turnId || it.turnId == null || child.turnId == null) } ?: continue
        owners[child.id] = parent.id
        children.getOrPut(parent.id) { mutableListOf() }.add(child)
    }
    val currentId = turnId ?: messages.lastOrNull { it.turnId != null }?.turnId
    fun current(m: ChatMessage) = working && m.turnId == currentId
    val agents = parents.associate { parent ->
        parent.id to Subagent(parent, children[parent.id].orEmpty(), parent.phase(current(parent)))
    }
    val current = agents.values.filter { current(it.message) }
    return SubagentTracker(visible.filterNot { it.id in owners }, agents, owners, current,
        if (working) maxOf(session.subagents ?: 0, current.count { it.active }) else 0)
}

/** Lightweight per-session evidence for the task list. Never retain prompts or results. */
internal data class ObservedAgents(val turnId: String?, val ids: Set<String>) {
    fun update(message: ChatMessage): ObservedAgents {
        if (!message.isSubagent) return this
        val previous = if (turnId == message.turnId) ids else emptySet()
        val active = message.phase(true) in setOf(AgentPhase.Background, AgentPhase.Running)
        return ObservedAgents(message.turnId, if (active) previous + message.id else previous - message.id)
    }

    companion object {
        fun from(messages: List<ChatMessage>): ObservedAgents {
            val turn = messages.lastOrNull { it.turnId != null }?.turnId
            return messages.asSequence().filter { it.turnId == turn && it.isSubagent }
                .fold(ObservedAgents(turn, emptySet())) { agents, message -> agents.update(message) }
        }
    }
}
