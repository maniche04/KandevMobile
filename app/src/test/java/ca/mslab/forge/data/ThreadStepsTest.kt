package ca.mslab.forge.data

import org.junit.Assert.*
import org.junit.Test

class ThreadStepsTest {
    private fun step(type: String, id: String = type) =
        ChatMessage(id, "session", "agent", "raw output\n".repeat(80), type, "2026-11-18T10:00:00Z", turnId = "turn")

    @Test fun activityFoldsInOrderWithoutAbsorbingRepliesOrDecisions() {
        val messages = listOf(step("thinking"), step("tool_execute"), step("status"), step("log"),
            step("message"), step("permission_request"), step("clarification_request"),
            step("tool_read").copy(requestsInput = true), step("tool_edit"), step("tool_write").copy(turnId = "next"))
        val groups = conversationGroups(messages)
        assertEquals(listOf(4, 1, 1, 1, 1, 1, 1), groups.map { it.messages.size })
        assertEquals(messages, groups.flatMap { it.messages })
        assertFalse(messages[7].isThreadStep)
        assertFalse(step("log").copy(author = "user").isThreadStep)
    }

    @Test fun noCommandArgumentsOrOutputLeakIntoSummary() {
        val command = step("tool_execute").copy(metadata = MessageMetadata(title = "large patch",
            normalized = NormalizedTool(shell = ShellExecution("/usr/bin/git diff --stat\nother command"))))
        assertEquals("Running git", command.stepLabel(true))
        assertEquals("Run git", command.stepLabel(false))
        assertEquals("Thinking", step("thinking").stepLabel(true))
        assertEquals("Activity log", step("log").stepLabel(false))
        val read = step("tool_read").copy(metadata = MessageMetadata(normalized = NormalizedTool(readFile = FileRef("src/Main.kt"))))
        assertEquals("Reading Main.kt", read.stepLabel(true))
    }

    @Test fun foldedSummarySwitchesFromCurrentActionToKindsOfWork() {
        val steps = listOf(step("thinking"), step("tool_read"), step("tool_read"), step("tool_edit"))
        assertEquals("Editing file", stepSummary(steps, live = true))
        assertEquals("File reads and edits", stepSummary(steps, live = false))
    }

    @Test fun completedAndFailedCommandsDoNotSpinDuringTheNextStep() {
        fun command(exit: Int?) = step("tool_execute").copy(metadata = MessageMetadata(
            normalized = NormalizedTool(shell = ShellExecution("test", ShellOutputSummary(exitCode = exit)))))
        assertTrue(command(1).stepFailed)
        assertTrue(command(1).stepSettled)
        assertTrue(command(0).stepSettled)
        assertFalse(command(0).stepFailed)
        assertFalse(command(null).stepSettled)
        assertTrue(step("tool_edit").copy(metadata = MessageMetadata(status = "failed")).stepFailed)
    }
}
