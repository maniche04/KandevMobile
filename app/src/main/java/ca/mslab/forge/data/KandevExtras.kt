package ca.mslab.forge.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ── Session Runtime Models, Modes & Config Options ──

@Serializable
data class SessionModelInfo(
    @SerialName("model_id") val modelId: String = "",
    val name: String = "",
    val description: String? = null,
    @SerialName("usage_multiplier") val usageMultiplier: String? = null,
)

@Serializable
data class SessionConfigChoice(
    val value: String = "",
    val name: String = "",
    val description: String? = null,
)

@Serializable
data class SessionConfigOption(
    val type: String = "",
    val id: String = "",
    val name: String = "",
    val description: String? = null,
    @SerialName("current_value") val currentValue: String = "",
    val category: String? = null,
    val options: List<SessionConfigChoice> = emptyList(),
)

@Serializable
data class SessionModelsSnapshot(
    @SerialName("session_id") val sessionId: String = "",
    @SerialName("current_model_id") val currentModelId: String = "",
    val models: List<SessionModelInfo> = emptyList(),
    @SerialName("config_options") val configOptions: List<SessionConfigOption> = emptyList(),
) {
    val activeModelId: String
        get() = currentModelId.ifBlank {
            configOptions.firstOrNull { it.id == "model" || it.category == "model" }?.currentValue.orEmpty()
        }

    val activeModelName: String
        get() {
            val id = activeModelId
            if (id.isBlank()) return ""
            return models.firstOrNull { it.modelId == id }?.name?.ifBlank { id }
                ?: configOptions.firstOrNull { it.id == "model" || it.category == "model" }
                    ?.options?.firstOrNull { it.value == id }?.name?.ifBlank { id }
                ?: id
        }
}

@Serializable
data class SessionModeOption(
    val id: String = "",
    val name: String = "",
    val description: String? = null,
)

@Serializable
data class SessionModeSnapshot(
    @SerialName("session_id") val sessionId: String = "",
    @SerialName("current_mode_id") val currentModeId: String = "",
    @SerialName("available_modes") val availableModes: List<SessionModeOption> = emptyList(),
) {
    val activeModeName: String
        get() = availableModes.firstOrNull { it.id == currentModeId }?.name?.ifBlank { currentModeId } ?: currentModeId
}

// ── Task & Session Token / Cost Usage ──

@Serializable
data class TaskUsageTotals(
    val scope: String = "",
    @SerialName("scope_id") val scopeId: String = "",
    @SerialName("tokens_in") val tokensIn: Long = 0L,
    @SerialName("tokens_cached_read") val tokensCachedRead: Long = 0L,
    @SerialName("tokens_cached_write") val tokensCachedWrite: Long = 0L,
    @SerialName("tokens_out") val tokensOut: Long = 0L,
    @SerialName("tokens_thought") val tokensThought: Long = 0L,
    @SerialName("tokens_total") val tokensTotal: Long = 0L,
    @SerialName("cost_subcents") val costSubcents: Long = 0L,
    @SerialName("event_count") val eventCount: Int = 0,
) {
    /** Kandev stores cost in subcents (1/100th of a cent = 1/10,000th of a dollar). */
    val costUsd: Double get() = costSubcents / 10_000.0
}

internal fun formatTokenCount(tokens: Long): String = when {
    tokens >= 1_000_000L -> "%.2fM".format(tokens / 1_000_000.0)
    tokens >= 10_000L -> "${tokens / 1_000L}k"
    tokens >= 1_000L -> "%.1fk".format(tokens / 1_000.0)
    else -> "$tokens"
}

internal fun formatUsdCost(subcents: Long): String {
    if (subcents <= 0L) return "$0.00"
    val usd = subcents / 10_000.0
    return if (usd < 0.01) "$%.4f".format(usd) else "$%.2f".format(usd)
}

// ── In-Session Message Search (`message.search`) ──

@Serializable
data class MessageSearchHit(
    val id: String = "",
    @SerialName("turn_id") val turnId: String? = null,
    @SerialName("author_type") val authorType: String = "",
    val type: String = "message",
    val snippet: String = "",
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class SearchMessagesResponse(
    val hits: List<MessageSearchHit> = emptyList(),
    val total: Int = 0,
)

// ── Code Walkthroughs (`task.walkthrough.*`) ──

@Serializable
data class WalkthroughStep(
    val title: String? = null,
    val repo: String? = null,
    val file: String = "",
    val line: Int = 1,
    @SerialName("line_end") val lineEnd: Int? = null,
    val text: String = "",
)

@Serializable
data class TaskWalkthrough(
    val id: String = "",
    @SerialName("task_id") val taskId: String = "",
    val title: String = "Walkthrough",
    val steps: List<WalkthroughStep> = emptyList(),
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

// ── AI Code Review & Findings (`task.review.*`) ──

@Serializable
data class TaskReviewRun(
    val id: String = "",
    @SerialName("task_id") val taskId: String = "",
    @SerialName("session_id") val sessionId: String = "",
    val trigger: String = "",
    @SerialName("agent_id") val agentId: String = "",
    val model: String = "",
    val status: String = "",
    @SerialName("error_code") val errorCode: String = "",
    @SerialName("error_message") val errorMessage: String = "",
    val summary: String = "",
    @SerialName("finding_count") val findingCount: Int = 0,
    @SerialName("file_count") val fileCount: Int = 0,
    @SerialName("duration_ms") val durationMs: Long = 0L,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("completed_at") val completedAt: String? = null,
)

@Serializable
data class TaskReviewFinding(
    val id: String = "",
    @SerialName("run_id") val runId: String = "",
    @SerialName("task_id") val taskId: String = "",
    @SerialName("repository_id") val repositoryId: String = "",
    @SerialName("repository_name") val repositoryName: String = "",
    @SerialName("file_path") val filePath: String = "",
    @SerialName("start_line") val startLine: Int = 1,
    @SerialName("end_line") val endLine: Int = 1,
    val side: String = "additions",
    val severity: String = "minor",
    val category: String = "",
    val title: String = "",
    val body: String = "",
    val suggestion: String = "",
    val status: String = "open",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class TaskReviewSnapshot(
    val runs: List<TaskReviewRun> = emptyList(),
    val findings: List<TaskReviewFinding> = emptyList(),
)

// ── GitHub Pull Requests, CI Checks, Reviews & Merge ──

@Serializable
data class TaskPR(
    val id: String = "",
    @SerialName("workspace_id") val workspaceId: String = "",
    @SerialName("task_id") val taskId: String = "",
    @SerialName("repository_id") val repositoryId: String = "",
    val owner: String = "",
    val repo: String = "",
    @SerialName("pr_number") val prNumber: Int = 0,
    @SerialName("pr_url") val prUrl: String = "",
    @SerialName("pr_title") val prTitle: String = "",
    @SerialName("head_branch") val headBranch: String = "",
    @SerialName("base_branch") val baseBranch: String = "",
    @SerialName("author_login") val authorLogin: String = "",
    val state: String = "open",
    @SerialName("review_state") val reviewState: String = "",
    @SerialName("checks_state") val checksState: String = "",
    @SerialName("mergeable_state") val mergeableState: String = "",
    @SerialName("review_count") val reviewCount: Int = 0,
    @SerialName("pending_review_count") val pendingReviewCount: Int = 0,
    @SerialName("checks_total") val checksTotal: Int = 0,
    @SerialName("checks_passing") val checksPassing: Int = 0,
    val additions: Int = 0,
    val deletions: Int = 0,
    @SerialName("is_draft") val isDraft: Boolean? = null,
)

@Serializable
internal data class TaskPRsResponse(
    @SerialName("task_prs") val taskPrs: Map<String, List<TaskPR>> = emptyMap(),
)

@Serializable
data class CheckRun(
    val id: Long = 0L,
    val name: String = "",
    val status: String = "",
    val conclusion: String? = null,
    @SerialName("html_url") val htmlUrl: String = "",
)

@Serializable
data class PRReview(
    val id: Long = 0L,
    val author: String = "",
    val state: String = "",
    val body: String = "",
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class PRComment(
    val id: Long = 0L,
    val author: String = "",
    val body: String = "",
    val path: String = "",
    val line: Int = 0,
    @SerialName("comment_type") val commentType: String = "issue",
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class GitHubPRDetail(
    val number: Int = 0,
    val title: String = "",
    val body: String? = null,
    @SerialName("html_url") val htmlUrl: String = "",
    val state: String = "open",
    @SerialName("head_branch") val headBranch: String = "",
    @SerialName("base_branch") val baseBranch: String = "",
    @SerialName("author_login") val authorLogin: String = "",
    @SerialName("repo_owner") val repoOwner: String = "",
    @SerialName("repo_name") val repoName: String = "",
    val draft: Boolean = false,
    val mergeable: Boolean = false,
    @SerialName("mergeable_state") val mergeableState: String? = null,
    val additions: Int = 0,
    val deletions: Int = 0,
)

@Serializable
data class GitHubPRStatus(
    val pr: GitHubPRDetail? = null,
    @SerialName("review_state") val reviewState: String = "",
    @SerialName("checks_state") val checksState: String = "",
    @SerialName("mergeable_state") val mergeableState: String = "",
    @SerialName("review_count") val reviewCount: Int = 0,
    @SerialName("checks_total") val checksTotal: Int = 0,
    @SerialName("checks_passing") val checksPassing: Int = 0,
)

@Serializable
data class PRFeedback(
    val pr: GitHubPRDetail? = null,
    val reviews: List<PRReview> = emptyList(),
    val comments: List<PRComment> = emptyList(),
    val checks: List<CheckRun> = emptyList(),
    @SerialName("checks_state") val checksState: String? = null,
    @SerialName("has_issues") val hasIssues: Boolean = false,
)

@Serializable
data class RepoMergeMethods(
    val merge: Boolean = true,
    val squash: Boolean = true,
    val rebase: Boolean = true,
)
