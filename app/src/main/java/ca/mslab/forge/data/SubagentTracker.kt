package ca.mslab.forge.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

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
    val workId: String? = null,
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
internal fun trackSubagents(messages: List<ChatMessage>, session: AgentSession, turnId: String?, jobs: Collection<JsonObject> = emptyList()): SubagentTracker {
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
    val workers = jobs.filter { it.text("kind") == "subagent" }
    val linked = mutableSetOf<String>()
    val agents = parents.associate { parent ->
        val job = workers.firstOrNull { it.text("source_message_id") == parent.id } ?:
            workers.singleOrNull { it.text("source_call_id") != null && it.text("source_call_id") == parent.metadata?.toolCallId &&
                (it.text("origin_turn_id") == null || it.text("origin_turn_id") == parent.turnId) }
        val phase = when (job?.text("state")) {
            "running", "waiting" -> AgentPhase.Background
            "failed" -> AgentPhase.Failed
            "completed" -> AgentPhase.Completed
            "interrupted" -> AgentPhase.Cancelled
            "ended" -> AgentPhase.Unknown
            else -> parent.phase(current(parent))
        }
        job?.text("work_id")?.let(linked::add)
        parent.id to Subagent(parent, children[parent.id].orEmpty(), phase, job?.text("work_id"))
    }
    val current = agents.values.filter { current(it.message) || it.active }
    val observed = current.count { it.active } + workers.count { it.runningWork && it.text("work_id") !in linked }
    return SubagentTracker(visible.filterNot { it.id in owners }, agents, owners, current,
        maxOf(if (working) session.subagents ?: 0 else 0, observed))
}

/** Lightweight per-session evidence for the task list. Never retain prompts or results. */
internal data class ObservedAgents(val turnId: String?, val ids: Set<String>,
    val calls: Map<String, String> = emptyMap(), val workers: List<Worker> = emptyList()) {
    data class Worker(val message: String?, val call: String?, val turn: String?, val running: Boolean)

    val count: Int get() = workers.count { it.running } + ids.count { id ->
        workers.none { it.message == id || (it.call != null && it.call == calls[id] && (it.turn == null || it.turn == turnId)) }
    }

    fun withJobs(jobs: Collection<JsonObject>) = copy(workers = jobs.filter { it.text("kind") == "subagent" }.map {
        Worker(it.text("source_message_id"), it.text("source_call_id"), it.text("origin_turn_id"), it.runningWork)
    })

    fun update(message: ChatMessage): ObservedAgents {
        if (!message.isSubagent) return this
        val previous = if (turnId == message.turnId) ids else emptySet()
        val active = message.phase(true) in setOf(AgentPhase.Background, AgentPhase.Running)
        val links = if (turnId == message.turnId) calls - message.id else emptyMap()
        val call = message.metadata?.toolCallId
        return copy(turnId = message.turnId, ids = if (active) previous + message.id else previous - message.id,
            calls = if (active && !call.isNullOrBlank()) links + (message.id to call) else links)
    }

    companion object {
        fun from(messages: List<ChatMessage>): ObservedAgents {
            val turn = messages.lastOrNull { it.turnId != null }?.turnId
            return messages.asSequence().filter { it.turnId == turn && it.isSubagent }
                .fold(ObservedAgents(turn, emptySet())) { agents, message -> agents.update(message) }
        }
    }
}

/** Show one expandable row per workload, even when the conversation also has its tool call. */
internal data class MonitorEntry(val job: JsonObject?, val agent: Subagent?) {
    val id = job?.let { "work:" + it.requiredId("work_id") } ?: "chat:" + requireNotNull(agent).message.id
    val kind = job?.text("kind") ?: if (agent != null) "subagent" else "work"
    val title = job?.text("title") ?: agent?.task?.description?.takeIf { it.isNotBlank() }
        ?: agent?.message?.content?.takeIf { it.isNotBlank() } ?: kind.replaceFirstChar { it.uppercase() }
    val state = job?.text("state") ?: if (agent?.active == true) "running" else agent?.phase?.label?.lowercase() ?: "unknown"
    val active = state == "running" || state == "waiting"
    val history = state in setOf("ended", "completed", "interrupted", "cancelled")
}

internal fun SubagentTracker.monitorEntries(jobs: Map<String, JsonObject>): List<MonitorEntry> {
    val linked = agents.values.filter { it.workId != null }.associateBy { it.workId }
    return jobs.map { (id, job) -> MonitorEntry(job, linked[id]) } +
        current.filter { it.workId == null || it.workId !in jobs }.map { MonitorEntry(null, it) }
}
