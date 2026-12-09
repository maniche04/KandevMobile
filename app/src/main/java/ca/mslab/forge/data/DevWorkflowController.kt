package ca.mslab.forge.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Coordinates the advanced Kandev developer features for the active task/session:
 * - Session runtime models, modes, config options & session rename
 * - Task & session token/cost usage totals
 * - In-session message search (`message.search`)
 * - Code walkthroughs (`task.walkthrough.*`)
 * - AI Code Review runs & findings triage (`task.review.*`)
 * - Linked GitHub PR status, CI check runs, review submission & merge
 */
internal class DevWorkflowController(
    private val scope: CoroutineScope,
    private val request: suspend (String, JsonObject) -> JsonObject,
    private val api: () -> KandevApi?,
    private val onSessionRenamed: (String, String) -> Unit = { _, _ -> },
) {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private var workspaceId: String = ""
    private var taskId: String = ""
    private var sessionId: String = ""
    private var connected by mutableStateOf(false)
    private var generation = 0

    // ── Session runtime settings (models, modes, config options) ──
    var models by mutableStateOf<SessionModelsSnapshot?>(null); private set
    var mode by mutableStateOf<SessionModeSnapshot?>(null); private set
    var settingsBusy by mutableStateOf(false); private set
    var settingsError by mutableStateOf<String?>(null); private set
    var settingsNotice by mutableStateOf<String?>(null); private set

    // ── Token & cost usage ──
    var taskUsage by mutableStateOf<TaskUsageTotals?>(null); private set
    var sessionUsage by mutableStateOf<TaskUsageTotals?>(null); private set
    var usageLoading by mutableStateOf(false); private set

    // ── In-session message search ──
    var searchOpen by mutableStateOf(false); private set
    var searchQuery by mutableStateOf(""); private set
    var searchHits by mutableStateOf<List<MessageSearchHit>>(emptyList()); private set
    var searchTotal by mutableStateOf(0); private set
    var searchBusy by mutableStateOf(false); private set
    var searchError by mutableStateOf<String?>(null); private set
    private var searchJob: Job? = null

    // ── Walkthroughs ──
    var walkthrough by mutableStateOf<TaskWalkthrough?>(null); private set
    var walkthroughLoading by mutableStateOf(false); private set
    var walkthroughError by mutableStateOf<String?>(null); private set

    // ── AI Code Review ──
    var review by mutableStateOf<TaskReviewSnapshot?>(null); private set
    var reviewLoading by mutableStateOf(false); private set
    var reviewBusy by mutableStateOf(false); private set
    var reviewError by mutableStateOf<String?>(null); private set

    // ── Linked Pull Requests ──
    var prs by mutableStateOf<List<TaskPR>>(emptyList()); private set
    var prStatuses by mutableStateOf<Map<Int, GitHubPRStatus>>(emptyMap()); private set
    var prFeedbacks by mutableStateOf<Map<Int, PRFeedback>>(emptyMap()); private set
    var mergeMethods by mutableStateOf<Map<String, RepoMergeMethods>>(emptyMap()); private set
    var prLoading by mutableStateOf(false); private set
    var prBusy by mutableStateOf<String?>(null); private set
    var prError by mutableStateOf<String?>(null); private set
    var prNotice by mutableStateOf<String?>(null); private set

    fun bind(workspace: String, task: String, session: String) {
        if (workspace == workspaceId && task == taskId && session == sessionId) return
        val taskChanged = task != taskId
        val sessionChanged = session != sessionId
        workspaceId = workspace
        taskId = task
        sessionId = session
        generation++
        if (sessionChanged) {
            models = null; mode = null; settingsError = null; settingsNotice = null
            sessionUsage = null
            closeSearch()
        }
        if (taskChanged) {
            taskUsage = null
            walkthrough = null; walkthroughError = null
            review = null; reviewError = null
            prs = emptyList(); prStatuses = emptyMap(); prFeedbacks = emptyMap(); mergeMethods = emptyMap()
            prError = null; prNotice = null
        }
        if (task.isNotBlank() && connected) {
            refreshTaskExtras()
        }
    }

    fun onConnected() {
        connected = true
        if (taskId.isNotBlank()) refreshTaskExtras()
    }

    fun onDisconnected() {
        connected = false
    }

    fun refreshTaskExtras() {
        if (taskId.isBlank()) return
        loadUsage()
        loadWalkthrough()
        loadReview()
        loadPRs()
    }

    // ── Live WebSocket events ──

    fun onEvent(event: WireMessage) {
        val payload = event.payload
        when (event.action) {
            "session.models_updated" -> {
                if (payload["session_id"]?.jsonPrimitive?.contentOrNull != sessionId) return
                runCatching { json.decodeFromJsonElement(SessionModelsSnapshot.serializer(), payload) }.getOrNull()?.let { snap ->
                    val empty = snap.currentModelId.isBlank() && snap.models.isEmpty() && snap.configOptions.isEmpty()
                    if (!empty || models == null) models = snap
                }
            }
            "session.mode_changed" -> {
                if (payload["session_id"]?.jsonPrimitive?.contentOrNull != sessionId) return
                runCatching { json.decodeFromJsonElement(SessionModeSnapshot.serializer(), payload) }.getOrNull()?.let { snap ->
                    val keptModes = snap.availableModes.ifEmpty { mode?.availableModes.orEmpty() }
                    mode = snap.copy(availableModes = keptModes)
                }
            }
            "task.walkthrough.created", "task.walkthrough.updated" -> {
                if (payload["task_id"]?.jsonPrimitive?.contentOrNull != taskId) return
                runCatching { json.decodeFromJsonElement(TaskWalkthrough.serializer(), payload) }.getOrNull()?.let {
                    walkthrough = it
                }
            }
            "task.walkthrough.deleted" -> {
                if (payload["task_id"]?.jsonPrimitive?.contentOrNull == taskId) walkthrough = null
            }
            "task.review.run_updated" -> {
                if (payload["task_id"]?.jsonPrimitive?.contentOrNull != taskId) return
                val runObj = payload["run"] as? JsonObject ?: return
                val run = runCatching { json.decodeFromJsonElement(TaskReviewRun.serializer(), runObj) }.getOrNull() ?: return
                val cur = review ?: TaskReviewSnapshot()
                val updatedRuns = listOf(run) + cur.runs.filterNot { it.id == run.id }
                review = cur.copy(runs = updatedRuns)
            }
            "task.review.findings_published" -> {
                if (payload["task_id"]?.jsonPrimitive?.contentOrNull != taskId) return
                val incoming = payload["findings"]?.jsonArray?.mapNotNull {
                    runCatching { json.decodeFromJsonElement(TaskReviewFinding.serializer(), it) }.getOrNull()
                }.orEmpty()
                val superseded = payload["superseded_ids"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }?.toSet().orEmpty()
                val incomingIds = incoming.map { it.id }.toSet()
                val cur = review ?: TaskReviewSnapshot()
                val merged = cur.findings.filterNot { it.id in superseded || it.id in incomingIds } + incoming
                review = cur.copy(findings = merged)
            }
            "task.review.finding_updated" -> {
                if (payload["task_id"]?.jsonPrimitive?.contentOrNull != taskId) return
                val fObj = payload["finding"] as? JsonObject ?: return
                val updated = runCatching { json.decodeFromJsonElement(TaskReviewFinding.serializer(), fObj) }.getOrNull() ?: return
                val cur = review ?: TaskReviewSnapshot()
                review = cur.copy(findings = cur.findings.map { if (it.id == updated.id) updated else it })
            }
            "task.review.cleared" -> {
                if (payload["task_id"]?.jsonPrimitive?.contentOrNull == taskId) {
                    review = TaskReviewSnapshot()
                }
            }
        }
    }

    // ── Session model / mode / config / rename ──

    fun setModel(modelId: String) {
        val sid = sessionId.takeIf { it.isNotBlank() } ?: return
        val client = api() ?: return
        val gen = generation
        settingsBusy = true; settingsError = null; settingsNotice = null
        scope.launch {
            try {
                client.setSessionModel(sid, modelId)
                if (gen == generation) {
                    models = models?.copy(currentModelId = modelId)
                    settingsNotice = "Model updated"
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (gen == generation) settingsError = e.message ?: "Could not switch model." }
            finally { if (gen == generation) settingsBusy = false }
        }
    }

    fun setMode(modeId: String) {
        val sid = sessionId.takeIf { it.isNotBlank() } ?: return
        val client = api() ?: return
        val gen = generation
        settingsBusy = true; settingsError = null; settingsNotice = null
        scope.launch {
            try {
                client.setSessionMode(sid, modeId)
                if (gen == generation) {
                    mode = mode?.copy(currentModeId = modeId)
                    settingsNotice = "Mode updated"
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (gen == generation) settingsError = e.message ?: "Could not switch mode." }
            finally { if (gen == generation) settingsBusy = false }
        }
    }

    fun setConfigOption(configId: String, value: String) {
        val sid = sessionId.takeIf { it.isNotBlank() } ?: return
        val client = api() ?: return
        val gen = generation
        settingsBusy = true; settingsError = null; settingsNotice = null
        scope.launch {
            try {
                client.setSessionConfigOption(sid, configId, value)
                if (gen == generation) {
                    models = models?.let { snap ->
                        snap.copy(configOptions = snap.configOptions.map { opt ->
                            if (opt.id == configId) opt.copy(currentValue = value) else opt
                        })
                    }
                    settingsNotice = "Option updated"
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (gen == generation) settingsError = e.message ?: "Could not update option." }
            finally { if (gen == generation) settingsBusy = false }
        }
    }

    fun renameSession(name: String) {
        val sid = sessionId.takeIf { it.isNotBlank() } ?: return
        val gen = generation
        settingsBusy = true; settingsError = null; settingsNotice = null
        scope.launch {
            try {
                request("session.rename", buildJsonObject { put("session_id", sid); put("name", name.trim()) })
                if (gen == generation) {
                    onSessionRenamed(sid, name.trim())
                    settingsNotice = if (name.isBlank()) "Session name cleared" else "Session renamed"
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (gen == generation) settingsError = e.message ?: "Could not rename session." }
            finally { if (gen == generation) settingsBusy = false }
        }
    }

    // ── Token & cost usage ──

    fun loadUsage() {
        val tid = taskId.takeIf { it.isNotBlank() } ?: return
        val sid = sessionId.takeIf { it.isNotBlank() }
        val client = api() ?: return
        val gen = generation
        usageLoading = true
        scope.launch {
            try {
                val tUsage = runCatching { client.taskUsage(tid, null) }.getOrNull()
                val sUsage = sid?.let { runCatching { client.taskUsage(tid, it) }.getOrNull() }
                if (gen == generation) {
                    if (tUsage != null) taskUsage = tUsage
                    if (sUsage != null) sessionUsage = sUsage
                }
            } finally {
                if (gen == generation) usageLoading = false
            }
        }
    }

    // ── In-session message search ──

    fun toggleSearch() {
        if (searchOpen) closeSearch() else searchOpen = true
    }

    fun closeSearch() {
        searchJob?.cancel()
        searchOpen = false
        searchQuery = ""
        searchHits = emptyList()
        searchTotal = 0
        searchError = null
        searchBusy = false
    }

    fun updateSearchQuery(query: String) {
        searchQuery = query
        if (query.trim().length < 2) {
            searchJob?.cancel()
            searchHits = emptyList()
            searchTotal = 0
            searchError = null
            searchBusy = false
            return
        }
        runSearch(query.trim())
    }

    fun runSearch(query: String = searchQuery.trim()) {
        val sid = sessionId.takeIf { it.isNotBlank() } ?: return
        if (query.isEmpty()) return
        val gen = generation
        searchJob?.cancel()
        searchBusy = true; searchError = null
        searchJob = scope.launch {
            try {
                val resp = request("message.search", buildJsonObject {
                    put("session_id", sid)
                    put("query", query)
                    put("limit", 40)
                })
                val parsed = json.decodeFromJsonElement(SearchMessagesResponse.serializer(), resp)
                if (gen == generation) {
                    searchHits = parsed.hits
                    searchTotal = parsed.total
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (gen == generation) searchError = e.message ?: "Search failed."
            } finally {
                if (gen == generation) searchBusy = false
            }
        }
    }

    // ── Code Walkthroughs ──

    fun loadWalkthrough() {
        val tid = taskId.takeIf { it.isNotBlank() } ?: return
        if (!connected) return
        val gen = generation
        walkthroughLoading = true; walkthroughError = null
        scope.launch {
            try {
                val resp = request("task.walkthrough.get", buildJsonObject { put("task_id", tid) })
                if (gen == generation) {
                    walkthrough = if (resp.containsKey("id") && resp["id"]?.jsonPrimitive?.contentOrNull?.isNotBlank() == true) {
                        runCatching { json.decodeFromJsonElement(TaskWalkthrough.serializer(), resp) }.getOrNull()
                    } else null
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                // Older servers or tasks without walkthroughs return empty/error silently.
            } finally {
                if (gen == generation) walkthroughLoading = false
            }
        }
    }

    fun deleteWalkthrough() {
        val tid = taskId.takeIf { it.isNotBlank() } ?: return
        val gen = generation
        walkthroughLoading = true; walkthroughError = null
        scope.launch {
            try {
                request("task.walkthrough.delete", buildJsonObject { put("task_id", tid) })
                if (gen == generation) walkthrough = null
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (gen == generation) walkthroughError = e.message ?: "Could not delete walkthrough." }
            finally { if (gen == generation) walkthroughLoading = false }
        }
    }

    // ── AI Code Review & Findings ──

    fun loadReview() {
        val tid = taskId.takeIf { it.isNotBlank() } ?: return
        if (!connected) return
        val gen = generation
        reviewLoading = true; reviewError = null
        scope.launch {
            try {
                val resp = request("task.review.get", buildJsonObject { put("task_id", tid) })
                if (gen == generation) {
                    review = runCatching { json.decodeFromJsonElement(TaskReviewSnapshot.serializer(), resp) }.getOrNull()
                        ?: TaskReviewSnapshot()
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                // Older servers without review API remain quiet.
            } finally {
                if (gen == generation) reviewLoading = false
            }
        }
    }

    fun runReview() {
        val tid = taskId.takeIf { it.isNotBlank() } ?: return
        val gen = generation
        reviewBusy = true; reviewError = null
        scope.launch {
            try {
                val resp = request("task.review.run", buildJsonObject {
                    put("task_id", tid)
                    put("session_id", sessionId)
                    put("repository_id", "")
                    put("agent_profile_id", "")
                })
                val runObj = resp["run"] as? JsonObject
                if (gen == generation && runObj != null) {
                    val run = runCatching { json.decodeFromJsonElement(TaskReviewRun.serializer(), runObj) }.getOrNull()
                    if (run != null) {
                        val cur = review ?: TaskReviewSnapshot()
                        review = cur.copy(runs = listOf(run) + cur.runs.filterNot { it.id == run.id })
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (gen == generation) reviewError = e.message ?: "Could not start code review."
            } finally {
                if (gen == generation) reviewBusy = false
            }
        }
    }

    fun cancelReview(runId: String) {
        val gen = generation
        reviewBusy = true; reviewError = null
        scope.launch {
            try {
                request("task.review.cancel", buildJsonObject { put("run_id", runId) })
                if (gen == generation) loadReview()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (gen == generation) reviewError = e.message ?: "Could not cancel review." }
            finally { if (gen == generation) reviewBusy = false }
        }
    }

    fun updateFindingStatus(findingId: String, status: String) {
        val gen = generation
        reviewError = null
        scope.launch {
            try {
                val resp = request("task.review.finding.update", buildJsonObject {
                    put("finding_id", findingId)
                    put("status", status)
                })
                val updated = (resp["finding"] as? JsonObject)?.let {
                    runCatching { json.decodeFromJsonElement(TaskReviewFinding.serializer(), it) }.getOrNull()
                }
                if (gen == generation) {
                    val cur = review ?: TaskReviewSnapshot()
                    review = cur.copy(findings = cur.findings.map {
                        if (it.id == findingId) updated ?: it.copy(status = status) else it
                    })
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (gen == generation) reviewError = e.message ?: "Could not update finding." }
        }
    }

    fun clearReview() {
        val tid = taskId.takeIf { it.isNotBlank() } ?: return
        val gen = generation
        reviewBusy = true; reviewError = null
        scope.launch {
            try {
                request("task.review.clear", buildJsonObject { put("task_id", tid) })
                if (gen == generation) review = TaskReviewSnapshot()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (gen == generation) reviewError = e.message ?: "Could not clear review." }
            finally { if (gen == generation) reviewBusy = false }
        }
    }

    // ── Linked Pull Requests, CI Checks, Review & Merge ──

    fun loadPRs() {
        val tid = taskId.takeIf { it.isNotBlank() } ?: return
        val wid = workspaceId.takeIf { it.isNotBlank() } ?: return
        val client = api() ?: return
        val gen = generation
        prLoading = true; prError = null
        scope.launch {
            try {
                val list = runCatching { client.listTaskPRs(tid) }.getOrDefault(emptyList())
                if (gen == generation) {
                    prs = list
                    list.forEach { pr -> loadPRDetail(wid, pr, gen) }
                }
            } finally {
                if (gen == generation) prLoading = false
            }
        }
    }

    private fun loadPRDetail(wid: String, pr: TaskPR, gen: Int) {
        val client = api() ?: return
        if (pr.owner.isBlank() || pr.repo.isBlank() || pr.prNumber <= 0) return
        scope.launch {
            val st = runCatching { client.prStatus(wid, pr.owner, pr.repo, pr.prNumber) }.getOrNull()
            val fb = runCatching { client.prFeedback(wid, pr.owner, pr.repo, pr.prNumber) }.getOrNull()
            val mm = runCatching { client.repoMergeMethods(wid, pr.owner, pr.repo) }.getOrNull()
            if (gen == generation) {
                if (st != null) prStatuses = prStatuses + (pr.prNumber to st)
                if (fb != null) prFeedbacks = prFeedbacks + (pr.prNumber to fb)
                if (mm != null) mergeMethods = mergeMethods + ("${pr.owner}/${pr.repo}" to mm)
            }
        }
    }

    fun submitPRReview(pr: TaskPR, event: String, body: String) {
        val wid = workspaceId.takeIf { it.isNotBlank() } ?: return
        val client = api() ?: return
        val gen = generation
        prBusy = "review"; prError = null; prNotice = null
        scope.launch {
            try {
                client.submitPRReview(wid, pr.owner, pr.repo, pr.prNumber, event, body)
                if (gen == generation) {
                    prNotice = "Review submitted on PR #${pr.prNumber}."
                    loadPRDetail(wid, pr, gen)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (gen == generation) prError = e.message ?: "Could not submit review." }
            finally { if (gen == generation) prBusy = null }
        }
    }

    fun mergePR(pr: TaskPR, method: String) {
        val wid = workspaceId.takeIf { it.isNotBlank() } ?: return
        val client = api() ?: return
        val gen = generation
        prBusy = "merge"; prError = null; prNotice = null
        scope.launch {
            try {
                val status = client.mergePR(wid, pr.owner, pr.repo, pr.prNumber, method)
                if (gen == generation) {
                    prNotice = if (status == "queued") "PR #${pr.prNumber} added to merge queue." else "PR #${pr.prNumber} merged."
                    loadPRs()
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (gen == generation) prError = e.message ?: "Could not merge PR." }
            finally { if (gen == generation) prBusy = null }
        }
    }

    fun clearPrNotice() { prNotice = null }
    fun clearSettingsNotice() { settingsNotice = null; settingsError = null }
}
