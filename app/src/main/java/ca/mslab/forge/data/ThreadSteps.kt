package ca.mslab.forge.data

/** Activity can fold together, but prompts and decisions always retain their own row. */
internal val ChatMessage.isThreadStep: Boolean
    get() = author != "user" && !requestsInput && (isToolMessage(this) || type == "thinking" || type == "status")

internal val ChatMessage.stepFailed: Boolean
    get() = metadata?.status in setOf("failed", "error", "denied", "rejected") ||
        (metadata?.normalized?.shell?.output?.exitCode ?: 0) != 0

internal val ChatMessage.stepSettled: Boolean
    get() = stepFailed || metadata?.normalized?.shell?.output?.exitCode != null ||
        metadata?.status in setOf("completed", "complete", "success", "succeeded", "cancelled", "canceled", "done")

/** Never use raw command arguments, output or thinking text as a folded label. */
internal fun ChatMessage.stepLabel(live: Boolean): String {
    val file = toolFilePath?.substringAfterLast('/')?.substringAfterLast('\\')
        ?.take(80)?.lineSequence()?.firstOrNull()?.takeIf { it.isNotBlank() } ?: "file"
    val normalized = metadata?.normalized
    return when {
        normalized?.readFile != null || type == "tool_read" -> if (live) "Reading $file" else "Read $file"
        normalized?.modifyFile != null || type == "tool_edit" || type == "tool_write" ->
            if (live) "Editing $file" else "Edit $file"
        normalized?.shell != null || type == "tool_execute" || type == "script_execution" -> {
            val program = normalized?.shell?.command?.trimStart()?.take(80)?.substringBefore(' ')
                ?.substringAfterLast('/')?.takeIf { PROGRAM.matches(it) }
            if (live) "Running ${program ?: "a command"}" else program?.let { "Run $it" } ?: "Run command"
        }
        type in setOf("tool_search", "tool_grep", "tool_glob") -> if (live) "Searching files" else "File search"
        type in setOf("tool_web", "tool_fetch") -> if (live) "Looking up sources" else "Web lookup"
        type == "thinking" -> if (live) "Thinking" else "Reasoning"
        type == "log" -> "Activity log"
        type == "status" -> "Status update"
        else -> (metadata?.toolName ?: normalized?.generic?.name)?.takeIf { PROGRAM.matches(it) }
            ?.replace('_', ' ')?.replaceFirstChar { it.uppercase() } ?: if (live) "Using a tool" else "Tool activity"
    }
}

private val PROGRAM = Regex("[A-Za-z0-9_][A-Za-z0-9_.-]{0,39}")

/** Keep the running action specific and show the kinds of work once a group settles. */
internal fun stepSummary(steps: List<ChatMessage>, live: Boolean): String {
    if (live || steps.size == 1) return steps.last().stepLabel(live)
    val kinds = steps.asSequence().mapNotNull { step ->
        when {
            step.metadata?.normalized?.readFile != null || step.type == "tool_read" -> "file reads"
            step.metadata?.normalized?.modifyFile != null || step.type in setOf("tool_edit", "tool_write") -> "edits"
            step.metadata?.normalized?.shell != null || step.type in setOf("tool_execute", "script_execution") -> "commands"
            step.type in setOf("tool_search", "tool_grep", "tool_glob") -> "searches"
            step.type in setOf("tool_web", "tool_fetch") -> "web lookups"
            else -> null
        }
    }.distinct().take(2).toList()
    return kinds.joinToString(" and ").replaceFirstChar { it.uppercase() }.ifBlank { "Activity" }
}
