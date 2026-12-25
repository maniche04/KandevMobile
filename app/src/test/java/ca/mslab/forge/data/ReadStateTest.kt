package ca.mslab.forge.data

import ca.mslab.forge.data.sync.storeJson
import ca.mslab.forge.ui.inAttention
import ca.mslab.forge.ui.showUnread
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class ReadStateTest {
    private val task = TaskSummary("t", "Change", "IN_PROGRESS", stepId = "step",
        summary = TaskStatusSummary(unread = listOf("s","other"), revision = 7))
    private val reply = ChatMessage("m","s","agent","Result","message","2026-01-01T00:00:00Z")

    @Test fun newerWebReadWinsOverLateMobileRefreshWithoutClearingOtherSession() {
        val read = storeJson.decodeFromString<TaskStatusSummary>("""{"revision":8,"unread_session_ids":["other"]}""")
        assertEquals(listOf("other"), task.withFreshSummary(read).summary?.unread)
        val cleared = storeJson.decodeFromString<TaskStatusSummary>("""{"revision":9}""")
        assertTrue(task.withFreshSummary(cleared).summary!!.unread.isEmpty())
        assertEquals(cleared, task.copy(summary = null).withFreshSummary(cleared).summary)
        val newReply = task.copy(summary = TaskStatusSummary(revision = 10, unread = listOf("s")))
        assertEquals(listOf("s"), newReply.withFreshSummary(cleared).summary?.unread)
    }

    @Test fun doneIsOptInAndUnreadAloneNeverRequiresAction() {
        val done = task.copy(state = "COMPLETED")
        assertTrue(task.showUnread(emptySet()))
        assertFalse(task.inAttention(emptySet()))
        assertFalse(done.showUnread(emptySet()))
        assertFalse(task.showUnread(setOf("step")))
        assertTrue(done.showUnread(emptySet(), includeDone = true))
        assertFalse(done.inAttention(emptySet()))
        assertTrue(done.copy(summary = TaskStatusSummary(pendingAction = "permission")).inAttention(emptySet()))
    }

    @Test fun hiddenTailDoesNotBlockReadAndEarlierPhoneCannotMoveCursorBack() {
        val tail = listOf(reply.copy(id="request",type="permission_request"),
            reply.copy(id="child",type="tool_call",metadata=MessageMetadata(parentToolCallId="a")),
            reply.copy(id="setup",type="script_execution",metadata=MessageMetadata(scriptType="setup")),
            reply.copy(id="footer", metadata=MessageMetadata(actions=JsonArray(emptyList()))),
            reply.copy(id="resume", type="status", content="Session resumed"),
            reply.copy(id="sent",author="user"))
        assertNull(conversationGroups(tail).readTarget())
        assertEquals(ReadTarget("m","m"), conversationGroups(listOf(reply) + tail).readTarget())
        assertTrue((listOf(reply) + tail).alreadyRead("m","sent"))
        assertFalse((listOf(reply) + tail).alreadyRead("sent","m"))
        val group = listOf(reply.copy(type="tool_read"),reply.copy(type="tool_edit",id="edit"))
        assertEquals(ReadTarget("edit","m"), conversationGroups(group).readTarget())
    }

    @Test fun eitherWebSettingTracksReadsAndMissingSettingsAreUnknown() {
        fun prefs(raw: String) = storeJson.parseToJsonElement(raw).jsonObject.readPreferences()
        assertNull(prefs("""{"settings":{}}"""))
        assertFalse(prefs("""{"settings":{"unread_task_dot":false,"unread_divider":false}}""")!!.enabled)
        assertTrue(prefs("""{"settings":{"unread_divider":true}}""")!!.enabled)
        assertEquals(ReadPreferences(true,false,42), prefs("""{"revision":42,"unread_task_dot":true}"""))
    }

    @Test fun optInOnlyChangesTheSharedDotSetting() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"settings":{"unread_task_dot":true,"unread_divider":false}}"""))
            val api = KandevApi(server.url("/").toString(),"fixture")
            assertTrue(api.enableReadTracking().enabled)
            val request = server.takeRequest()
            assertEquals("PATCH",request.method)
            assertEquals("/api/v1/user/settings",request.path)
            assertEquals("""{"unread_task_dot":true}""",request.body.readUtf8())
        }
    }

    @Test fun serverMayReturnAnotherDevicesNewerPosition() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"session_id":"s","last_read_message_id":"other-phone"}"""))
            server.enqueue(MockResponse().setBody("""{"session_id":"wrong","last_read_message_id":"m"}"""))
            val api = KandevApi(server.url("/").toString(),"fixture")
            assertEquals("other-phone",api.markRead("s","m"))
            val sent = server.takeRequest()
            assertEquals("POST",sent.method)
            assertEquals("/api/v1/task-sessions/s/mark-read",sent.path)
            assertEquals("""{"message_id":"m"}""",sent.body.readUtf8())
            assertTrue(runCatching { api.markRead("s","m") }.isFailure)
        }
    }
}
