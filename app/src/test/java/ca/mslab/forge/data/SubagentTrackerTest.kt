package ca.mslab.forge.data

import ca.mslab.forge.data.sync.storeJson
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class SubagentTrackerTest {
    private val session = AgentSession("s", state = "RUNNING", subagents = 0)
    private fun parent(id: String, status: String = "async_launched") =
        ChatMessage(id, "s", "agent", "Investigate", "tool_call", "2026-01-01T00:00:00Z", turnId = "t",
            metadata = MessageMetadata(status = "complete", toolCallId = "call-$id",
                normalized = NormalizedTool(kind = "subagent_task", subagent = SubagentTask(status = status))))
    private fun child(id: String, parent: String, status: String = "complete") =
        ChatMessage(id, "s", "agent", "", "tool_execute", "2026-01-01T00:01:00Z", turnId = "t",
            metadata = MessageMetadata(status = status, toolCallId = id, parentToolCallId = "call-$parent"))

    @Test fun concurrentAgentsOwnOnlyTheirToolsDespiteZeroServerCount() {
        val tracker = trackSubagents(listOf(parent("a"), parent("b"), child("1", "a"),
            child("2", "b", "error"), child("3", "a", "running")), session, "t")
        assertEquals(2, tracker.activeCount)
        assertEquals(listOf("a", "b"), conversationGroups(tracker.timeline).map { it.id })
        assertEquals(listOf("1", "3"), tracker.agents.getValue("a").children.map { it.id })
        assertEquals("3", tracker.agents.getValue("a").liveId)
        assertEquals(1, tracker.agents.getValue("b").errors)
        assertEquals(AgentPhase.Background, tracker.agents.getValue("b").phase)
    }

    @Test fun terminalPayloadOverridesDispatchAndOldBackgroundWorkIsNotSuccessful() {
        for ((status, phase) in mapOf("completed" to AgentPhase.Completed, "notFound" to AgentPhase.Failed,
            "errored" to AgentPhase.Failed, "interrupted" to AgentPhase.Cancelled, "shutdown" to AgentPhase.Cancelled,
            "unknown" to AgentPhase.Unknown, "started" to AgentPhase.Running)) {
            assertEquals(phase, trackSubagents(listOf(parent("a", status)), session, "t").current.single().phase)
        }
        val previous = trackSubagents(listOf(parent("a")), session, "next")
        assertEquals(AgentPhase.Unknown, previous.agents.getValue("a").phase)
        assertEquals(0, previous.activeCount)
        assertEquals(0, trackSubagents(listOf(parent("a")), session.copy(state = "COMPLETED", subagents = 2), null).activeCount)
        assertEquals(3, trackSubagents(emptyList(), session.copy(subagents = 3), "t").activeCount)
    }

    @Test fun paginationAndRemovalPreserveOrphansAndDecisions() {
        val tool = child("1", "a")
        val approval = child("2", "a").copy(type = "permission_request", requestsInput = true)
        val question = child("3", "a").copy(type = "message", requestsInput = true)
        val other = child("4", "a").copy(turnId = "old")
        val page = listOf(tool, approval, question, other)
        assertEquals(page, trackSubagents(page, session, "t").timeline)
        val loaded = trackSubagents(listOf(parent("a")) + page, session, "t")
        assertEquals(listOf(parent("a"), approval, question, other), loaded.timeline)
        assertEquals(mapOf("1" to "a"), loaded.parentByChild)
        assertEquals(page, trackSubagents(loaded.agents.getValue("a").children + page.drop(1), session, "t").timeline)
    }

    @Test fun reconnectRestoresMetadataAndReplacesDispatchWithResult() {
        val snapshot = storeJson.decodeFromString<ChatMessage>("""{
            "id":"a","session_id":"s","author_type":"agent","content":"Review","type":"tool_call",
            "created_at":"2026-01-01T00:00:00Z","turn_id":"t","metadata":{"status":"complete",
            "tool_call_id":"call-a","normalized":{"kind":"subagent_task","subagent_task":{
            "subagent_type":"reviewer","model":"test","is_async":true,"status":"completed",
            "duration_ms":1200,"total_tokens":500,"tool_use_count":3,"result_text":"Done"}}}}""")
        val rows = listOf(snapshot, child("1", "a"))
        val restored = storeJson.decodeFromString<List<ChatMessage>>(storeJson.encodeToString(rows))
        val tracker = trackSubagents(restored, session, "t")
        val agent = tracker.current.single()
        assertEquals(AgentPhase.Completed, agent.phase)
        assertEquals("Done", agent.task?.result)
        assertEquals(500L, agent.task?.tokens)
        assertEquals(1200L, agent.task?.durationMs)
        assertEquals(3, agent.task?.tools)
        assertEquals("reviewer", agent.task?.type)
        assertEquals("1", agent.children.single().id)
        assertEquals(0, tracker.activeCount)
    }

    @Test fun homeCountsUniqueActiveAgentsAndResetsForNewTurns() {
        val snapshot = ObservedAgents.from(listOf(parent("a"), parent("b"), child("1", "b")))
        assertEquals(setOf("a", "b"), snapshot.ids)
        assertEquals(snapshot, snapshot.update(parent("a")))
        assertEquals(setOf("b"), snapshot.update(parent("a", "completed")).ids)
        assertEquals(setOf("c"), snapshot.update(parent("c").copy(turnId = "next")).ids)
        assertTrue(ObservedAgents.from(listOf(parent("a"), child("1", "b").copy(turnId = "next"))).ids.isEmpty())
    }

    @Test fun taskSummaryAndSessionCountsSurviveCache() {
        val task = storeJson.decodeFromString<TaskSummary>("""{"id":"t","title":"Example","state":"IN_PROGRESS",
            "active_subagent_count":0,"status_summary":{"active_subagent_count":2}}""")
        assertEquals(2, storeJson.decodeFromString<TaskSummary>(storeJson.encodeToString(task)).summary?.subagents)
        val agent = storeJson.decodeFromString<AgentSession>("""{"id":"s","state":"RUNNING","active_subagent_count":1}""")
        assertEquals(1, agent.subagents)
    }
}
