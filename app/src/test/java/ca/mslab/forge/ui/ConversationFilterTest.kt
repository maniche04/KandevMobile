package ca.mslab.forge.ui

import ca.mslab.forge.data.WireMessage
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test

class ConversationFilterTest {
    @Test fun onlySelectedEventsEnterTheInbox() {
        fun accepts(action: String, key: String, id: String) =
            WireMessage(type = "notification", action = action, payload = buildJsonObject { put(key, id) })
                .forConversation("scope", "session", "task")
        for (action in listOf("task.plan.updated", "task.walkthrough.updated", "task.review.findings_published")) {
            assertTrue(accepts(action, "task_id", "task"))
            assertFalse(accepts(action, "task_id", "other"))
        }
        assertTrue(accepts("session.conversation.changed", "scope_id", "scope"))
        assertFalse(accepts("session.conversation.changed", "scope_id", "previous"))
        assertFalse(accepts("session.message.updated", "session_id", "session"))
        for (action in listOf("session.state_changed", "session.activity_changed", "message.queue.status_changed",
            "session.models_updated", "session.mode_changed", "session.git.event", "session.workspace.file.changes")) {
            assertTrue(accepts(action, "session_id", "session"))
            assertFalse(accepts(action, "session_id", "other"))
        }
    }
}
