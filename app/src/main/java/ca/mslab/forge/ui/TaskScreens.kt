package ca.mslab.forge.ui

import kotlinx.coroutines.flow.collectLatest
import androidx.lifecycle.repeatOnLifecycle
import ca.mslab.forge.data.qualifiesForUnread
import ca.mslab.forge.data.readTarget
import ca.mslab.forge.data.alreadyRead
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import ca.mslab.forge.data.ChatMessage
import ca.mslab.forge.data.PendingInput
import ca.mslab.forge.data.approvalsByToolCall
import ca.mslab.forge.data.isAutoApproved
import ca.mslab.forge.data.isDeniedPermission
import ca.mslab.forge.data.isOpenPermission
import ca.mslab.forge.data.isOpenableFilePath
import ca.mslab.forge.data.toolFilePath
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import ca.mslab.forge.data.trackSubagents
import ca.mslab.forge.data.SessionAction
import ca.mslab.forge.data.ENDED_STATES
import ca.mslab.forge.data.InputMode
import ca.mslab.forge.data.db.RuntimeRow
import androidx.compose.ui.input.key.*
import ca.mslab.forge.data.sync.TodoItem
import ca.mslab.forge.data.sync.storeJson
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import ca.mslab.forge.data.MAX_ATTACHMENTS
import ca.mslab.forge.data.TaskSummary
import ca.mslab.forge.data.WorkspaceTab
import ca.mslab.forge.data.conversationGroups
import ca.mslab.forge.data.imageReadPath
import ca.mslab.forge.data.isToolMessage
import ca.mslab.forge.data.isThreadStep
import ca.mslab.forge.data.isStandaloneRichTool
import ca.mslab.forge.data.stepFailed
import ca.mslab.forge.data.stepLabel
import ca.mslab.forge.data.stepSettled
import ca.mslab.forge.data.stepSummary
import ca.mslab.forge.data.outgoingAnchor
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import ca.mslab.forge.data.formatTokenCount
import ca.mslab.forge.data.parseRichOutputMessage
import ca.mslab.forge.data.parseWalkthroughToolMessage
import ca.mslab.forge.ui.theme.AuraHairline
import ca.mslab.forge.ui.theme.AuraShapes
import ca.mslab.forge.ui.theme.ForgeCodeFont
import ca.mslab.forge.ui.theme.ForgeTheme
import ca.mslab.forge.ui.theme.PrismaticSpectrumEdge
import ca.mslab.forge.ui.theme.VeiledPanel
import ca.mslab.forge.ui.theme.providerAccentColor
import java.time.Instant

/** Chat scroll position; held above the tabs so a trip to Files keeps your place. */
@Stable
internal class ChatViewState {
    val list = LazyListState()
    var following by mutableStateOf(true)
}

@Composable
internal fun TaskConversationScreen(model: ConnectionViewModel) {
    val tools = model.tools
    val session = model.session
    // Back walks out of a panel first (open file, then the panel) before it leaves the task.
    BackHandler(enabled = session != null && tools.tab != WorkspaceTab.Chat) { tools.back() }
    val chat = remember(session?.id) { ChatViewState() }
    val pending = settledPending(model)
    var sessionControlsOpen by rememberSaveable { mutableStateOf(false) }
    var walkthroughOpen by rememberSaveable { mutableStateOf(false) }
    var jumpToMessageId by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize()) {
        TaskTopBar(
            model = model,
            onSearch = { model.dev.toggleSearch() },
            onSessionControls = { sessionControlsOpen = true },
            onWalkthrough = { walkthroughOpen = true },
        )
        SessionStrip(model, onOpenControls = { sessionControlsOpen = true })
        InSessionSearchBar(model) { hitId ->
            model.dev.closeSearch()
            if (tools.tab != WorkspaceTab.Chat) tools.selectTab(WorkspaceTab.Chat)
            jumpToMessageId = hitId
        }
        // Cached sessions paint at once; only show progress when there is nothing to show yet.
        if (model.busy && model.sessions.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        model.error?.let { ErrorNotice(it, Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
        model.sessionActions.notice?.let { InfoNotice(it, Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
        model.housekeepingError?.let { ErrorNotice(it, Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (session == null) {
                if (!model.busy) EmptyState(Icons.Rounded.Forum, "No session yet",
                    "Start a session for this task in Kandev, then reload.") {
                    FilledTonalButton(onClick = { model.task?.let(model::openTask) }, shape = AuraShapes.action) {
                        Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Reload sessions")
                    }
                }
            } else if (tools.tab == WorkspaceTab.Chat) {
                ReadingColumn {
                    ConversationContent(
                        model = model,
                        chat = chat,
                        composer = pending == null,
                        jumpToMessageId = jumpToMessageId,
                        onJumpHandled = { jumpToMessageId = null },
                        onOpenWalkthrough = { walkthroughOpen = true },
                    )
                }
            } else WorkspacePanel(tools, connection = model, onOpenWalkthrough = { walkthroughOpen = true })
        }
        // The agent is waiting on you: the request takes the composer's place, on every tab.
        var shown by remember { mutableStateOf(pending) }
        if (pending != null) shown = pending
        AnimatedVisibility(pending != null && session != null) { shown?.let { ReadingColumn(Modifier.wrapContentHeight()) { PendingInputDock(model, it) } } }
        val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        if (!keyboardVisible) TaskTabs(model)
    }
    InputResponseSheet(model)
    AttachmentPreviewSheet(model)
    if (sessionControlsOpen && session != null) SessionSettingsSheet(model) { sessionControlsOpen = false }
    if (walkthroughOpen) WalkthroughSheet(model, onOpenFile = model::openFileFromChat) { walkthroughOpen = false }
}

/** On wide screens the conversation keeps a readable line length, centred; on phones it is simply full width. */
@Composable
internal fun ReadingColumn(modifier: Modifier = Modifier.fillMaxSize(), content: @Composable () -> Unit) {
    val maxMeasure = if (ForgeTheme.readingLayout) 680.dp else 880.dp
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = maxMeasure)) { content() }
    }
}

/** Compact bottom tabs; Changes carries changed files + open review findings count. */
@Composable
private fun TaskTabs(model: ConnectionViewModel) {
    val tools = model.tools
    val changed = model.task?.summary?.git?.changedFiles ?: 0
    val openFindings = model.dev.review?.findings?.count { it.status == "open" } ?: 0
    val changesBadge = changed + openFindings
    Surface(color = ForgeTheme.chrome.copy(alpha = 0.94f)) {
        Column {
            AuraHairline()
            Row(Modifier.fillMaxWidth().navigationBarsPadding().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                WorkspaceTab.entries.forEach { tab ->
                    val selected = tools.tab == tab
                    val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    Column(Modifier.weight(1f).fillMaxHeight().clickable(enabled = !tools.fileSaving) { tools.selectTab(tab) },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Box(
                            Modifier.height(2.5.dp).width(if (selected) 24.dp else 0.dp)
                                .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent),
                        )
                        Spacer(Modifier.height(4.dp))
                        BadgedBox(badge = { if (tab == WorkspaceTab.Changes && changesBadge > 0) Badge { Text(compactCount(changesBadge)) } }) {
                            Icon(tabIcon(tab, selected), null, Modifier.size(21.dp), tint = color)
                        }
                        Text(tab.title, style = MaterialTheme.typography.labelSmall, color = color,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
        }
    }
}

private fun tabIcon(tab: WorkspaceTab, selected: Boolean): ImageVector = when (tab) {
    WorkspaceTab.Chat -> if (selected) Icons.Rounded.Forum else Icons.Rounded.ChatBubbleOutline
    WorkspaceTab.Plan -> Icons.Rounded.Checklist
    WorkspaceTab.Changes -> Icons.Rounded.Difference
    WorkspaceTab.Files -> if (selected) Icons.Rounded.Folder else Icons.Rounded.FolderOpen
    WorkspaceTab.Terminal -> Icons.Rounded.Terminal
}

@Composable
private fun TaskTopBar(
    model: ConnectionViewModel,
    onSearch: () -> Unit,
    onSessionControls: () -> Unit,
    onWalkthrough: () -> Unit,
) {
    var switcher by remember { mutableStateOf(false) }
    var panel by remember(model.task?.id, model.session?.id) { mutableStateOf(false) }
    if (panel) MoreTools(model) { panel = false }
    var menu by remember { mutableStateOf(false) }
    var moveSheet by remember { mutableStateOf(false) }
    var archiveConfirm by remember { mutableStateOf(false) }
    var endConfirm by remember { mutableStateOf(false) }
    var deleteConfirm by remember { mutableStateOf<ca.mslab.forge.data.AgentSession?>(null) }
    val context = LocalContext.current
    val task = model.task
    val repository = task?.repositories?.firstOrNull()
    val repoName = repository?.let { model.repositories[it.repositoryId]?.name }
    val branch = model.session?.baseBranch?.takeIf { it.isNotBlank() } ?: repository?.baseBranch
    val git = task?.summary?.git
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(ForgeTheme.chrome.copy(alpha = 0.82f))) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = model::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = scheme.onSurface) }
            Column(Modifier.weight(1f).clip(AuraShapes.chip).clickable { switcher = true }.padding(horizontal = 4.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(task?.title.orEmpty(), style = MaterialTheme.typography.titleSmall, color = scheme.onSurface, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Icon(Icons.Rounded.ExpandMore, "Switch task", Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val meta = listOfNotNull(repoName, branch?.let { "⎇ $it" }).joinToString(" · ")
                    if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false), fontFamily = ForgeCodeFont)
                    if (git != null && (git.additions > 0 || git.deletions > 0)) DiffStat(git.additions, git.deletions)
                }
            }
            if (model.dev.walkthrough != null) {
                IconButton(onClick = onWalkthrough) {
                    Icon(Icons.Rounded.Route, "Code walkthrough", tint = ForgeTheme.status.info)
                }
            }
            if (model.session != null) {
                IconButton(onClick = onSearch) {
                    Icon(Icons.Rounded.Search, "Search messages",
                        tint = if (model.dev.searchOpen) scheme.primary else scheme.onSurfaceVariant)
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More", tint = scheme.onSurfaceVariant) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Task & developer tools") }, leadingIcon = { Icon(Icons.Rounded.Build, null) },
                        onClick = { menu = false; panel = true })
                    if (model.session != null) {
                        DropdownMenuItem(text = { Text("Model, mode & usage") }, leadingIcon = { Icon(Icons.Rounded.Tune, null) },
                            onClick = { menu = false; onSessionControls() })
                    }
                    DropdownMenuItem(text = { Text("Code walkthrough") }, leadingIcon = { Icon(Icons.Rounded.Route, null) },
                        onClick = { menu = false; onWalkthrough() })
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text("Reconnect") }, leadingIcon = { Icon(Icons.Rounded.Sync, null) },
                        enabled = !model.sending, onClick = { menu = false; model.retryConversation() })
                    DropdownMenuItem(text = { Text("Refresh session state") }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                        enabled = model.live && !model.sessionActions.busy, onClick = { menu = false; model.sessionActions.refreshState() })
                    // Ending the agent process is deliberate, so it lives here; Stop by the composer only interrupts the turn.
                    if (model.sessionActions.offers(SessionAction.End)) DropdownMenuItem(text = { Text("End agent session") },
                        leadingIcon = { Icon(Icons.Rounded.StopCircle, null) }, enabled = model.sessionActions.enabled,
                        onClick = { menu = false; endConfirm = true })
                    model.session?.takeIf { it.state !in setOf("RUNNING", "STARTING") && model.sessions.size > 1 }?.let { selected ->
                        DropdownMenuItem(text = { Text("Delete this session") }, leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                            enabled = model.live && !model.housekeepingBusy, onClick = { menu = false; deleteConfirm = selected })
                    }
                    if (task != null) {
                        DropdownMenuItem(text = { Text("Open in browser") }, leadingIcon = { Icon(Icons.Rounded.OpenInBrowser, null) },
                            onClick = {
                                menu = false
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(model.serverUrl.trimEnd('/') + "/t/" + task.id))) }
                            })
                        DropdownMenuItem(text = { Text("Move to…") }, leadingIcon = { Icon(Icons.Rounded.MoveDown, null) },
                            enabled = model.steps.any { it.workflowId == task.workflowId },
                            onClick = { menu = false; moveSheet = true })
                        DropdownMenuItem(text = { Text("Copy task ID") }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                            onClick = {
                                menu = false
                                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Task ID", task.id))
                            })
                        DropdownMenuItem(text = { Text("Archive task") }, leadingIcon = { Icon(Icons.Rounded.Archive, null) },
                            enabled = !model.housekeepingBusy, onClick = { menu = false; archiveConfirm = true })
                    }
                }
            }
        }
        AuraHairline()
    }
    if (switcher) TaskSwitcherSheet(model) { switcher = false }
    if (moveSheet && task != null) MoveTaskSheet(model, task) { moveSheet = false }
    if (archiveConfirm && task != null) ArchiveTaskDialog(model, task) { archiveConfirm = false }
    if (endConfirm) ConfirmDialog("End the agent session?",
        "The agent process stops and the session ends. You can resume it later from the conversation.", "End session",
        onConfirm = { endConfirm = false; model.sessionActions.perform(SessionAction.End) }) { endConfirm = false }
    deleteConfirm?.let { target ->
        ConfirmDialog("Delete this session?", "Its conversation is removed from Kandev. This can't be undone.", "Delete",
            onConfirm = { deleteConfirm = null; model.deleteSession(target) }) { deleteConfirm = null }
    }
}

/** A plain confirm/cancel dialog for the few destructive actions. */
@Composable
internal fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

/** Archive from the task screen or a long-press on home; the task leaves the board once Kandev confirms. */
@Composable
internal fun ArchiveTaskDialog(model: ConnectionViewModel, task: TaskSummary, onArchived: () -> Unit = {}, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = { if (!model.housekeepingBusy) { model.clearHousekeepingError(); onDismiss() } },
        title = { Text("Archive this task?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("“${task.title}” leaves the board and its running agents stop. Restore it from Inbox → More → Archived.")
                model.housekeepingError?.let { ErrorNotice(it) }
            }
        },
        confirmButton = {
            TextButton(onClick = { model.archiveTask(task) { model.clearHousekeepingError(); onDismiss(); onArchived() } }, enabled = !model.housekeepingBusy) {
                if (model.housekeepingBusy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Text("Archive")
            }
        },
        dismissButton = { TextButton(onClick = { model.clearHousekeepingError(); onDismiss() }, enabled = !model.housekeepingBusy) { Text("Cancel") } })
}

/** Jump between tasks without going back: what needs you and what is running first, then recent. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskSwitcherSheet(model: ConnectionViewModel, onDismiss: () -> Unit) {
    val candidates = remember(model.tasks) {
        model.tasks.sortedWith(compareByDescending<TaskSummary> { it.needsYou() }
            .thenByDescending { it.summary?.running == true }
            .thenByDescending { ca.mslab.forge.data.sync.epochMillis(it.lastActivityAt) }).take(25)
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text("Switch task", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 560.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(candidates, key = { it.id }) { task ->
                val repository = task.repositories.firstOrNull()
                Box(Modifier.background(if (task.id == model.task?.id) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)) {
                    TaskRowItem(task, 0, repository?.let { model.repositories[it.repositoryId]?.name }, repository?.baseBranch,
                        task.primarySessionId?.let { model.runtimes[it] },
                        showUnread = model.readPreferences?.dot == true && model.steps.none { it.id == task.stepId && it.completesTask }) {
                        onDismiss(); if (task.id != model.task?.id) model.openTask(task)
                    }
                }
            }
        }
    }
}

/** One slim row: agent and session, live state, model/usage controls chip, context use, and Start. */
@Composable
private fun SessionStrip(model: ConnectionViewModel, onOpenControls: () -> Unit) {
    val status = ForgeTheme.status
    val session = model.session
    val controller = model.sessionActions
    var menu by remember { mutableStateOf(false) }
    var newSession by remember { mutableStateOf(false) }
    val runtime = session?.id?.let { model.runtimes[it] }
    val open = remember(model.steps) { openSteps(model.steps) }
    // Same settle delay as the request dock: a request that auto-approves within a moment never flashes "Needs approval".
    val agent = sessionStatus(model.task, session, open, settledPending(model))
    val look = statusLook(agent)
    // Only announce a lost connection once it has lasted; switching screens never flashes it.
    var stale by remember { mutableStateOf(false) }
    LaunchedEffect(model.live) { if (model.live) stale = false else { kotlinx.coroutines.delay(2_500); stale = true } }
    val (dot, label) = when {
        stale -> status.warning to (model.liveStatus.takeIf { it != "Live" } ?: "Offline") + if (model.messages.isNotEmpty()) " · saved" else ""
        session?.cancellationPending == true -> status.warning to "Stopping…"
        agent == AgentStatus.Running -> look.color to "Working"
        agent == AgentStatus.Background -> look.color to "Background work"
        else -> look.color to agent.label
    }
    val leftLabel = session?.name?.ifBlank { null } ?: model.task?.agentName?.takeIf { it.isNotBlank() } ?: "Agent"
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(ForgeTheme.chrome.copy(alpha = 0.74f))) {
        Row(Modifier.fillMaxWidth().height(42.dp).padding(start = 10.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box {
                Row(Modifier.clip(AuraShapes.chip).clickable(enabled = !model.sending) { menu = true }
                    .padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AgentBadge(session?.agentProfileId?.ifBlank { null } ?: model.task?.agentProfileId, model.task?.agentName, size = 24.dp)
                    Text(leftLabel,
                        style = MaterialTheme.typography.labelLarge, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 148.dp))
                    if (model.sessions.size > 1) {
                        val index = model.sessions.indexOfFirst { it.id == session?.id } + 1
                        Text("$index/${model.sessions.size}", style = ForgeTheme.mono.meta, color = scheme.outline)
                    }
                    Icon(Icons.Rounded.ArrowDropDown, "Sessions", Modifier.size(16.dp), tint = scheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    model.sessions.forEachIndexed { index, item ->
                        val itemVisual = stateVisual(item.state)
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(item.name.ifBlank { "Session ${index + 1}" } + (if (item.primary) " · primary" else "") +
                                        (if (model.readPreferences?.dot == true && item.id in model.task?.summary?.unread.orEmpty()) " · unread" else ""),
                                        style = MaterialTheme.typography.bodyMedium)
                                    Text(listOf(itemVisual.label, relativeTime(item.updatedAt.ifBlank { item.startedAt })).filter { it.isNotBlank() }
                                        .joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                                }
                            },
                            leadingIcon = {
                                BadgedBox(badge = { Box(Modifier.size(7.dp).clip(CircleShape).background(itemVisual.color)) }) {
                                    AgentMark(item.agentProfileId.ifBlank { null } ?: model.task?.agentProfileId, size = 20.dp)
                                }
                            },
                            trailingIcon = { if (session?.id == item.id) Icon(Icons.Rounded.Check, "Current", tint = scheme.primary) },
                            onClick = { menu = false; if (session?.id != item.id) model.openSession(item) })
                    }
                    if (model.sessions.isNotEmpty()) HorizontalDivider()
                    DropdownMenuItem(text = { Text("New session") }, leadingIcon = { Icon(Icons.Rounded.Add, null) },
                        enabled = model.live, onClick = { menu = false; model.clearCreateError(); model.loadLaunchOptions(); newSession = true })
                }
            }
            if (newSession) NewSessionSheet(model) { newSession = false }
            Surface(
                modifier = Modifier.clip(AuraShapes.chip).clickable(enabled = stale && !model.sending) { model.retryConversation() },
                color = dot.copy(alpha = 0.14f),
                contentColor = dot,
                shape = AuraShapes.chip,
                border = BorderStroke(0.75.dp, dot.copy(alpha = 0.30f)),
            ) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (stale || agent.working) PulseDot(dot, size = 6.5.dp)
                    else Icon(look.icon, null, Modifier.size(12.dp))
                    Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            Spacer(Modifier.weight(1f))
            // Compact tappable Model / Mode / Usage pill (never repeats the agent name already shown on the left)
            if (session != null) {
                val modelLabel = model.dev.models?.activeModelName?.takeIf { it.isNotBlank() && !it.equals(leftLabel, ignoreCase = true) }
                val tokLabel = (model.dev.sessionUsage ?: model.dev.taskUsage)?.takeIf { it.tokensTotal > 0L }?.let { formatTokenCount(it.tokensTotal) }
                val chipText = tokLabel ?: modelLabel?.take(12)
                Surface(
                    onClick = onOpenControls,
                    shape = AuraShapes.chip,
                    color = scheme.surfaceContainerHigh.copy(alpha = 0.85f),
                    border = BorderStroke(0.75.dp, scheme.outlineVariant),
                ) {
                    Row(Modifier.padding(horizontal = 7.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Rounded.Tune, "Session controls", Modifier.size(13.dp), tint = scheme.primary)
                        if (chipText != null) {
                            Text(chipText, style = ForgeTheme.mono.meta, color = scheme.onSurface, maxLines = 1)
                        }
                    }
                }
            }
            if (runtime != null && runtime.contextSize > 0) {
                val used = (runtime.contextUsed * 100 / runtime.contextSize).toInt().coerceIn(0, 100)
                Text("$used%", style = ForgeTheme.mono.meta,
                    color = if (used >= 85) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline)
            }
            // Stop sits in the working bar by the composer and Resume in the banner that replaces it; only Start lives here.
            if (controller.offers(SessionAction.Start)) {
                TextButton(onClick = { controller.perform(SessionAction.Start) }, contentPadding = PaddingValues(horizontal = 8.dp),
                    enabled = controller.enabled && !model.sending && !model.inputs.busy && !model.tools.fileSaving,
                    modifier = Modifier.height(34.dp)) {
                    if (controller.busy) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Start", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        AuraHairline()
    }
}

@Composable
private fun ConversationContent(
    model: ConnectionViewModel,
    chat: ChatViewState,
    composer: Boolean,
    jumpToMessageId: String? = null,
    onJumpHandled: () -> Unit = {},
    onOpenWalkthrough: () -> Unit = {},
) {
    val session = model.session ?: return
    val pickAttachments = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), model::addDocuments)
    // Paths in agent text open in Files (images preview; changed files show their diff).
    CompositionLocalProvider(LocalFileOpener provides model::openFileFromChat) {
    Column(Modifier.fillMaxSize()) {
        key(session.id) {
            val listState = chat.list
            val priorRead = session.lastRead
            val unread = model.readPreferences?.divider == true && session.id in model.task?.summary?.unread.orEmpty()
            val firstUnread = remember(priorRead, unread, model.messages) {
                val index = model.messages.indexOfFirst { it.id == priorRead }
                if (!unread || index < 0) null else model.messages.asSequence().drop(index + 1)
                    .firstOrNull { it.qualifiesForUnread() }?.id
            }
            val scope = rememberCoroutineScope()
            var detailId by rememberSaveable { mutableStateOf<String?>(null) }
            val outgoing = model.pendingOutgoing
            // Settled approvals become a badge on their tool row instead of a duplicate card.
            val tracker = remember(model.messages, session, model.currentTurn, model.background.jobs) {
                trackSubagents(model.messages, session, model.currentTurn?.id, model.background.jobs.values)
            }
            val groups = remember(tracker.timeline, outgoing) {
                conversationGroups(tracker.timeline, outgoing.mapNotNull { it.after })
            }
            // A sent prompt keeps its place in the thread; replies that stream in before Kandev's copy go below it.
            val outgoingAt = remember(groups, outgoing) { outgoing.groupBy { outgoingAnchor(groups, it.after) } }
            val approvals = remember(model.messages) { approvalsByToolCall(model.messages) }
            val working = session.state in setOf("RUNNING", "STARTING")
            val liveId = if (!working) null else groups.lastOrNull()?.messages?.lastOrNull()
                ?.takeIf { it.isThreadStep && !it.stepSettled }?.id
            detailId?.let { id ->
                val owner = tracker.parentByChild[id]?.let(tracker.agents::get)
                if (owner != null) StepSheet(owner.children, id, owner.liveId, approvals, model) { detailId = null }
                else groups.firstOrNull { group -> group.messages.any { it.id == id } }?.let { group ->
                    StepSheet(group.messages, id, liveId, approvals, model) { detailId = null }
                }
            }
            val target = remember(groups) { groups.readTarget() }
            val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
            LaunchedEffect(target, model.live, model.syncingHistory, lifecycle, session.lastRead, model.readPreferences?.enabled) {
                if (target == null || model.readPreferences?.enabled != true || !model.live || model.syncingHistory ||
                    model.messages.alreadyRead(target.messageId, session.lastRead)) return@LaunchedEffect
                lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                    snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.key == target.groupId } }
                        .collectLatest { visible ->
                            if (visible) {
                                kotlinx.coroutines.delay(600)
                                model.markVisibleRead(session.id, target.messageId)
                            }
                        }
                }
            }
            // Follow the conversation unless you scrolled up yourself to read; reaching the bottom resumes following.
            var following by chat::following
            LaunchedEffect(listState) {
                snapshotFlow { listState.isScrollInProgress to listState.firstVisibleItemIndex }.collect { (scrolling, index) ->
                    if (index == 0) following = true else if (scrolling) following = false
                }
            }
            // Sending is your own action: always bring the new bubble into view.
            LaunchedEffect(outgoing.size) { if (outgoing.isNotEmpty()) { following = true; listState.scrollToItem(0) } }
            LaunchedEffect(groups.size, groups.lastOrNull()?.messages?.size) { if (following) listState.scrollToItem(0) }
            LaunchedEffect(jumpToMessageId, groups) {
                val target = jumpToMessageId ?: return@LaunchedEffect
                val anchor = tracker.parentByChild[target] ?: target
                val reversedIdx = groups.asReversed().indexOfFirst { g -> g.messages.any { it.id == anchor } }
                if (reversedIdx >= 0) {
                    following = false
                    val g = groups.asReversed()[reversedIdx]
                    val hit = g.messages.first { it.id == anchor }
                    if (anchor != target || (anchor !in tracker.agents && hit.isThreadStep && !isStandaloneRichTool(hit))) detailId = target
                    val sentAbove = outgoingAt.filterKeys { it >= groups.lastIndex - reversedIdx }.values.sumOf { it.size }
                    listState.animateScrollToItem(reversedIdx + sentAbove)
                }
                onJumpHandled()
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(Modifier.fillMaxSize(), state = listState, reverseLayout = true,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    groups.asReversed().forEachIndexed { index, group ->
                        outgoingAt[groups.size - 1 - index]?.let { sent -> items(sent.asReversed(), key = { "out:${it.id}" }) { OutgoingBubble(it) } }
                        val message = group.messages.first()
                        val previousIndex = groups.size - 2 - index
                        // Activity between two replies from the same speaker doesn't need another avatar.
                        val olderIndex = if (groups.getOrNull(previousIndex)?.messages?.first()?.isThreadStep == true)
                            previousIndex - 1 else previousIndex
                        val older = groups.getOrNull(olderIndex)?.messages?.lastOrNull()
                        val header = older == null || outgoingAt.containsKey(previousIndex) || outgoingAt.containsKey(olderIndex) ||
                            older.author != message.author || older.turnId != message.turnId || older.requestsInput
                        item(key = group.id) {
                            if (firstUnread != null && group.messages.any { it.id == firstUnread || it.id == tracker.parentByChild[firstUnread] })
                                Text("New since last visit", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                            val agent = tracker.agents[message.id]
                            if (agent != null) SubagentCard(agent) { detailId = it }
                            else MessageCard(group.messages, model, header, approvals, group.messages.last().id == liveId,
                                onOpenWalkthrough, onStep = { detailId = group.messages.last().id })
                        }
                    }
                    outgoingAt[-1]?.let { sent -> items(sent.asReversed(), key = { "out:${it.id}" }) { OutgoingBubble(it) } }
                    if (model.hasOlder) item(key = "older") {
                        TextButton(onClick = model::loadOlder, enabled = !model.loadingOlder && !model.syncingHistory,
                            modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.History, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text(if (model.loadingOlder) "Loading…" else "Load earlier messages")
                        }
                    }
                    if (model.messages.isEmpty() && outgoing.isEmpty()) item {
                        if (model.live) EmptyState(Icons.Rounded.Forum, "No messages yet", "Send a prompt to get the agent going.")
                        else Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
                    }
                }
                val away by remember { derivedStateOf { listState.firstVisibleItemIndex > 2 } }
                if (away) Surface(
                    onClick = { scope.launch { listState.animateScrollToItem(0) } },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp).size(38.dp),
                    shape = AuraShapes.chip,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.KeyboardArrowDown, "Scroll to latest", Modifier.size(20.dp))
                    }
                }
            }
            val monitor: @Composable () -> Unit = { SubagentMonitor(model, tracker) { detailId = it } }
            if (working) WorkingBar(model, session, monitor) else monitor()
        }
        if (session.state !in setOf("RUNNING", "STARTING")) TodoStrip(model.runtimes[session.id], false)
        // An ended session can't take messages; offer the ways back instead of a composer that would be refused.
        if (session.state in ENDED_STATES) SessionEndedBanner(model, session)
        else if (composer) Composer(model, session, onAttach = { pickAttachments.launch(arrayOf("*/*")) })
    }
    }
}

/**
 * While the agent works: elapsed time, plan progress, and Stop —
 * right above the composer, where your thumb already is.
 */
@Composable
private fun WorkingBar(model: ConnectionViewModel, session: ca.mslab.forge.data.AgentSession, agents: @Composable () -> Unit) {
    val status = ForgeTheme.status
    val runtime = model.runtimes[session.id]
    val controller = model.sessionActions
    val started = model.turnStartedAt
    val elapsed by produceState("", started) {
        val since = started?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return@produceState
        while (true) {
            val seconds = java.time.Duration.between(since, Instant.now()).seconds.coerceAtLeast(0)
            value = if (seconds < 3600) "%d:%02d".format(seconds / 60, seconds % 60) else "${seconds / 3600}h ${seconds % 3600 / 60}m"
            kotlinx.coroutines.delay(1_000)
        }
    }
    val todos = remember(runtime?.todosJson) {
        runtime?.todosJson?.let { runCatching { storeJson.decodeFromString(ListSerializer(TodoItem.serializer()), it) }.getOrNull() }.orEmpty()
    }
    var expanded by rememberSaveable { mutableStateOf(false) }
    Surface(color = status.infoContainer.copy(alpha = 0.55f)) {
        Column(Modifier.fillMaxWidth()) {
            agents()
            Row(Modifier.fillMaxWidth().clickable(enabled = todos.isNotEmpty()) { expanded = !expanded }
                .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PulseDot(status.info, size = 8.dp)
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (session.cancellationPending) "Stopping…" else if (session.activity == "background") "Background work" else "Working", style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold, color = status.info)
                    if (elapsed.isNotEmpty()) Text(elapsed, style = MaterialTheme.typography.labelMedium, fontFamily = ForgeCodeFont,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (todos.isNotEmpty()) Text("· ${todos.count { it.status == "completed" }}/${todos.size} steps",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // Interrupts this turn only; the agent stays up, so you can steer it with your next message.
                if (controller.offers(SessionAction.Interrupt)) TextButton(onClick = { controller.perform(SessionAction.Interrupt) },
                    enabled = controller.enabled && !model.sending && !model.inputs.busy && !model.tools.fileSaving,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    contentPadding = PaddingValues(horizontal = 10.dp)) {
                    if (controller.busy) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Rounded.Stop, "Stop this turn", Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp)); Text("Stop", style = MaterialTheme.typography.labelLarge)
                }
            }
            if (expanded) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                todos.forEach { TodoLine(it) }
            }
        }
    }
}

@Composable
private fun TodoLine(item: TodoItem) {
    val status = ForgeTheme.status
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(when (item.status) {
            "completed" -> Icons.Rounded.CheckCircle
            "in_progress" -> Icons.Rounded.PlayCircle
            "failed" -> Icons.Rounded.Error
            else -> Icons.Rounded.RadioButtonUnchecked
        }, null, Modifier.size(15.dp), tint = when (item.status) {
            "completed" -> status.success; "in_progress" -> status.info
            "failed" -> MaterialTheme.colorScheme.error; else -> MaterialTheme.colorScheme.outline
        })
        Text(item.description, style = MaterialTheme.typography.bodySmall,
            color = if (item.status == "completed") MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
    }
}

/** The agent's plan for this turn: "3/7 · Writing tests", expandable to the full list. */
@Composable
private fun TodoStrip(runtime: RuntimeRow?, running: Boolean) {
    val todos = remember(runtime?.todosJson) {
        runtime?.todosJson?.let { runCatching { storeJson.decodeFromString(ListSerializer(TodoItem.serializer()), it) }.getOrNull() }.orEmpty()
    }
    if (todos.isEmpty() || (!running && todos.all { it.status == "completed" })) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    val status = ForgeTheme.status
    val done = todos.count { it.status == "completed" }
    val current = todos.firstOrNull { it.status == "in_progress" } ?: todos.firstOrNull { it.status != "completed" }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(progress = { done / todos.size.toFloat() }, modifier = Modifier.size(16.dp), strokeWidth = 2.5.dp,
                    color = status.info, trackColor = MaterialTheme.colorScheme.outlineVariant)
                Text("$done/${todos.size}", style = MaterialTheme.typography.labelMedium, fontFamily = ForgeCodeFont)
                Text(current?.description.orEmpty(), style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(if (expanded) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess, null, Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.outline)
            }
            if (expanded) todos.forEach { TodoLine(it) }
        }
    }
}

@Composable
private fun Composer(model: ConnectionViewModel, session: ca.mslab.forge.data.AgentSession, onAttach: () -> Unit) {
    val mode = model.inputMode
    val queueing = mode == InputMode.Queue
    val canQueue = queueing && session.queueIncarnationId.isNotBlank()
    val canSend = model.live && model.inputs.pending == null && !model.sending && !model.attachments.importing &&
        !model.sessionActions.busy && (model.draft.isNotBlank() || model.attachments.files.isNotEmpty()) &&
        mode in setOf(InputMode.Direct, InputMode.Steer)
    val queueEnabled = model.live && canQueue && !model.sending && !model.attachments.importing && model.inputs.pending == null &&
        (model.draft.isNotBlank() || model.attachments.files.isNotEmpty()) && !model.queue.full
    val enabled = if (queueing) queueEnabled else canSend
    val providerAccent = providerAccentColor(model.task?.agentName ?: session.agentProfileId, ForgeTheme.isDark)
    val scheme = MaterialTheme.colorScheme
    Surface(color = ForgeTheme.chrome.copy(alpha = 0.88f), contentColor = scheme.onSurface) {
        Column(Modifier.fillMaxWidth()) {
            PrismaticSpectrumEdge(active = session.state in setOf("RUNNING", "STARTING") || model.draft.isNotBlank(), accentOverride = providerAccent)
            Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                model.sendError?.let { ErrorNotice(it) }
                model.queue.error?.let { ErrorNotice(it) }
                if (model.queue.count > 0) QueuePanel(model)
                val commands = if (model.draft.startsWith("/")) model.commands.map { "/" + it.trimStart('/') }
                    .filter { it.startsWith(model.draft, true) }.take(6) else if (model.draft.isEmpty()) model.suggestions else emptyList()
                if (commands.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState())) {
                    commands.forEach { choice -> TextButton({ model.editDraft(choice + " ") }) { Text(choice.take(80)) } }
                }
                AttachmentComposer(model)
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(onClick = onAttach, modifier = Modifier.size(44.dp),
                        enabled = !model.sending && !model.attachments.importing && model.attachments.files.size < MAX_ATTACHMENTS) {
                        Icon(Icons.Rounded.AttachFile, "Attach files", tint = scheme.onSurfaceVariant)
                    }
                    // Hardware keyboards (tablets, Chromebooks): Ctrl/⌘+Enter sends; plain Enter stays a newline.
                    TextField(value = model.draft, onValueChange = model::editDraft,
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp).onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.key == Key.Enter && (event.isCtrlPressed || event.isMetaPressed)) {
                                if (enabled) model.submitDraft(); true
                            } else false
                        }, enabled = !model.sending, maxLines = 6,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                        placeholder = { Text(when (mode) {
                            InputMode.Queue -> "Queue a follow-up…"
                            InputMode.Steer -> "Steer the agent…"
                            else -> "Message the agent…"
                        }, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant) },
                        shape = AuraShapes.panel,
                        colors = TextFieldDefaults.colors(
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                            disabledIndicatorColor = Color.Transparent,
                            focusedTextColor = scheme.onSurface, unfocusedTextColor = scheme.onSurface,
                            focusedContainerColor = scheme.surfaceContainerHigh.copy(alpha = 0.88f),
                            unfocusedContainerColor = scheme.surfaceContainerHigh.copy(alpha = 0.80f),
                            disabledContainerColor = scheme.surfaceContainer))
                    FilledIconButton(
                        onClick = model::submitDraft,
                        enabled = enabled,
                        shape = AuraShapes.action,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = scheme.primary,
                            contentColor = scheme.onPrimary,
                            disabledContainerColor = scheme.surfaceContainerHigh.copy(alpha = 0.80f),
                            disabledContentColor = scheme.onSurfaceVariant.copy(alpha = 0.50f),
                        ),
                        modifier = Modifier.size(44.dp),
                    ) {
                        if (model.sending || model.attachments.uploading != null)
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = scheme.onPrimary)
                        else if (queueing) Icon(Icons.Rounded.AddToQueue, "Queue follow-up", Modifier.size(20.dp))
                        else Icon(Icons.AutoMirrored.Rounded.Send, if (mode == InputMode.Steer) "Send into this turn" else "Send", Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

/** One quiet line in the transcript. The sheet owns all commands and streaming output. */
@Composable
private fun StepSummaryRow(steps: List<ChatMessage>, live: Boolean, approved: Boolean, onOpen: () -> Unit) {
    val last = steps.last()
    val failures = steps.count { it.stepFailed }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val label = stepSummary(steps, live)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(AuraShapes.chip)
            .clickable(onClickLabel = "Show step details", onClick = onOpen).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (live) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp, color = ForgeTheme.status.info)
        else Icon(toolIcon(last), null, Modifier.size(16.dp), tint = muted)
        Text(label, style = MaterialTheme.typography.labelLarge, color = muted,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (steps.size > 1) Text("· ${steps.size} steps", style = MaterialTheme.typography.labelMedium, color = muted)
        if (failures > 0) Text("$failures failed", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
        if (approved) Icon(Icons.Rounded.VerifiedUser, "Approved", Modifier.size(14.dp), tint = ForgeTheme.status.success)
        Icon(Icons.Rounded.ExpandMore, null, Modifier.size(18.dp), tint = muted)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StepSheet(
    steps: List<ChatMessage>,
    initialId: String,
    liveId: String?,
    approvals: Map<String, ChatMessage>,
    model: ConnectionViewModel,
    onClose: () -> Unit,
) {
    // Anchor by id so the inspected command stays open as newer steps arrive.
    var selected by rememberSaveable(initialId) { mutableStateOf<String?>(initialId) }
    val newestFirst = steps.asReversed()
    val list = rememberLazyListState(initialFirstVisibleItemIndex = newestFirst.indexOfFirst { it.id == initialId }.coerceAtLeast(0))
    ModalBottomSheet(onDismissRequest = onClose, shape = AuraShapes.sheet) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (steps.size == 1) "Step details" else "Activity · ${steps.size} steps", Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close details") }
        }
        LazyColumn(state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            items(newestFirst, key = { it.id }) { message ->
                val open = selected == message.id
                val live = message.id == liveId
                val exit = message.metadata?.normalized?.shell?.output?.exitCode
                val tint = when {
                    message.stepFailed -> MaterialTheme.colorScheme.error
                    live -> ForgeTheme.status.info
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(
                        onClickLabel = if (open) "Hide details" else "Show details",
                    ) { selected = if (open) null else message.id },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(toolIcon(message), null, Modifier.size(16.dp), tint = tint)
                    Text(message.stepLabel(live), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(when {
                        exit != null -> "exit $exit"
                        message.stepFailed -> "Failed"
                        live -> "Running"
                        else -> clockTime(message.createdAt)
                    }, style = ForgeTheme.mono.meta, color = tint)
                    Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, Modifier.size(18.dp), tint = tint)
                }
                if (open) StepDetails(message, model, message.metadata?.toolCallId?.let(approvals::get), onClose)
                AuraHairline()
            }
        }
    }
}

private fun toolIcon(message: ChatMessage): ImageVector = when (message.type) {
    "tool_execute", "script_execution" -> Icons.Rounded.Terminal
    "tool_read" -> Icons.Rounded.Visibility
    "tool_edit", "tool_write" -> Icons.Rounded.EditNote
    "tool_search", "tool_grep", "tool_glob" -> Icons.Rounded.Search
    "tool_fetch", "tool_web" -> Icons.Rounded.Public
    "thinking" -> Icons.Rounded.Psychology
    "log", "status" -> Icons.Rounded.Info
    "permission_request" -> Icons.Rounded.Shield
    "clarification_request" -> Icons.Rounded.QuestionAnswer
    else -> Icons.Rounded.Build
}

@Composable
private fun MessageCard(
    messages: List<ChatMessage>,
    model: ConnectionViewModel,
    header: Boolean,
    approvals: Map<String, ChatMessage> = emptyMap(),
    live: Boolean = false,
    onOpenWalkthrough: () -> Unit,
    onStep: () -> Unit,
) {
    val message = messages.first()
    val tool = messages.size == 1 && isToolMessage(message)
    // An open approval usually settles within a second via provider auto-approval; only show it if it lingers.
    if (message.isOpenPermission()) {
        var lingering by remember(message.id) { mutableStateOf(false) }
        LaunchedEffect(message.id) { kotlinx.coroutines.delay(2_500); lingering = true }
        if (!lingering) return
    }
    val richDoc = remember(message.id, message.updatedAt, message.metadata) {
        if (tool) parseRichOutputMessage(message) else null
    }
    if (richDoc != null) {
        RichOutputCard(richDoc, onOpenFile = model::openFileFromChat)
        return
    }
    val walkthroughPreview = remember(message.id, message.updatedAt, message.metadata) {
        if (tool) parseWalkthroughToolMessage(message) else null
    }
    if (walkthroughPreview != null) {
        WalkthroughToolCard(walkthroughPreview, onOpenWalkthrough = onOpenWalkthrough, onOpenFile = model::openFileFromChat)
        return
    }
    when {
        message.author == "user" -> UserBubble(message, model)
        message.isThreadStep -> {
            val approved = messages.any { it.metadata?.toolCallId?.let(approvals::get)?.isDeniedPermission() == false }
            StepSummaryRow(messages, live, approved, onStep)
            message.imageReadPath?.let { ChatImageThumbnail(message, it, model) }
        }
        else -> AgentMessage(message, model, header)
    }
}

/** Your prompts: compact, right-aligned, architectural diagonal chamfer. */
@Composable
private fun UserBubble(message: ChatMessage, model: ConnectionViewModel) {
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, start = 40.dp), horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f), contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = AuraShapes.mine, border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (message.content.isNotBlank()) MarkdownText(message.content, Modifier.wrapContentWidth())
                MessageAttachments(message, model)
            }
        }
        Text(clockTime(message.createdAt), style = ForgeTheme.mono.meta, color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(end = 4.dp))
    }
}

/** A message you just sent: shown at once, marked until Kandev's copy replaces it in the stream. */
@Composable
private fun OutgoingBubble(message: OutgoingMessage) {
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, start = 40.dp), horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f), contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = AuraShapes.mine, border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (message.content.isNotBlank()) MarkdownText(message.content, Modifier.wrapContentWidth())
                if (message.files > 0) MetaItem(Icons.Rounded.AttachFile, if (message.files == 1) "1 file" else "${message.files} files")
            }
        }
        Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (message.acknowledged) Icon(Icons.Rounded.Check, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.outline)
            else CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = MaterialTheme.colorScheme.outline)
            Text(if (message.acknowledged) "Sent" else "Sending…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
    }
}

/** Agent text runs full width without a bubble, like a document; requests get an accent rail. */
@Composable
private fun AgentMessage(message: ChatMessage, model: ConnectionViewModel, header: Boolean) {
    // Long replies open in full; "Show less" folds them when you want to skim past.
    var expanded by rememberSaveable(message.id) { mutableStateOf(true) }
    val status = ForgeTheme.status
    val request = message.type in setOf("permission_request", "clarification_request")
    val activePending = if (request) model.inputs.pending?.takeIf { pending ->
        when (pending) {
            is PendingInput.Permission -> message.type == "permission_request" &&
                message.id == pending.message.id &&
                message.metadata?.requestId == pending.message.metadata?.requestId
            is PendingInput.Questions -> message.type == "clarification_request" &&
                message.metadata?.pendingId == pending.pendingId &&
                (message.metadata?.status == null || message.metadata.status == "pending")
        }
    } else null
    val content = (if (message.type == "clarification_request") message.metadata?.question?.prompt ?: message.content else message.content)
        .ifBlank { message.type.label() }
    val long = content.length > 2000
    val (icon, title) = when (message.type) {
        "clarification_request" -> Icons.Rounded.QuestionAnswer to (message.metadata?.question?.title?.ifBlank { "Question" } ?: "Question")
        "permission_request" -> Icons.Rounded.Shield to "Approval"
        "message", "content" -> Icons.Rounded.AutoAwesome to (model.task?.agentName?.takeIf { it.isNotBlank() } ?: "Agent")
        else -> Icons.Rounded.Info to (message.metadata?.title ?: message.type.label())
    }
    Column(Modifier.fillMaxWidth().padding(top = if (header || request) 10.dp else 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (header || request) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            if (message.type in setOf("message", "content")) AgentBadge(model.session?.agentProfileId?.ifBlank { null } ?: model.task?.agentProfileId, model.task?.agentName, size = 22.dp)
            else Icon(icon, null, Modifier.size(15.dp), tint = if (request) status.warning else MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                color = if (request) status.warning else MaterialTheme.colorScheme.onSurface)
            Text(clockTime(message.createdAt), style = ForgeTheme.mono.meta, color = MaterialTheme.colorScheme.outline)
        }
        val body: @Composable () -> Unit = {
            MarkdownText(content, Modifier.fillMaxWidth(), if (long && !expanded) 8 else Int.MAX_VALUE,
                selectable = activePending == null,
                foldCode = message.author == "agent" && message.type in setOf("message", "content") && !message.requestsInput)
            if (long) ShowMore(expanded) { expanded = !expanded }
            MessageAttachments(message, model)
            if (request) RequestDetails(message, activePending)
            if (message.requestsInput && !request) InfoNotice("This input type is not supported yet. Respond in the Kandev web client.",
                icon = Icons.Rounded.OpenInBrowser)
        }
        if (request) {
            VeiledPanel(
                modifier = Modifier.fillMaxWidth(),
                shape = AuraShapes.panel,
                containerColor = ForgeTheme.reply.copy(alpha = 0.84f),
                borderColor = status.warning.copy(alpha = 0.50f),
                leftAccent = status.warning,
                onClick = activePending?.takeUnless { model.inputs.busy }?.let { pending -> { model.inputs.open(pending) } },
            ) {
                Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    body()
                }
            }
        } else {
            // Open full-width editorial prose directly on the atmospheric Aura canvas (no heavy card cage).
            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                body()
            }
        }
    }
}

@Composable
private fun RequestDetails(message: ChatMessage, activePending: PendingInput? = null) {
    val status = ForgeTheme.status
    if (message.type == "permission_request") (message.metadata?.actionDetails?.command ?: message.metadata?.actionDetails?.path)?.let {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.extraSmall) {
            SelectionContainer { Text(it, fontFamily = ForgeCodeFont, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().padding(8.dp), maxLines = 6, overflow = TextOverflow.Ellipsis) }
        }
    }
    message.metadata?.response?.let { answer ->
        val labels = answer.selected.map { id -> message.metadata.question?.options?.firstOrNull { it.id == id }?.label ?: id }
        MetaItem(Icons.AutoMirrored.Rounded.Reply, (labels + answer.text.takeIf { it.isNotBlank() }.let(::listOfNotNull)).joinToString(" · "))
    }
    val state = message.metadata?.status ?: "pending"
    val (color, icon) = when (state) {
        "approved", "answered", "allowed", "complete", "completed" -> status.success to Icons.Rounded.CheckCircle
        "rejected", "denied", "cancelled", "expired" -> MaterialTheme.colorScheme.error to Icons.Rounded.Cancel
        else -> status.warning to Icons.Rounded.Schedule
    }
    if (activePending != null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            MetaItem(icon, state.label(), color = color)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (activePending is PendingInput.Permission) "Review" else "Answer",
                    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = status.warning)
                Icon(Icons.Rounded.ChevronRight, null, Modifier.size(16.dp), tint = status.warning)
            }
        }
    } else {
        MetaItem(icon, state.label(), color = color)
    }
}

@Composable
private fun StepDetails(message: ChatMessage, model: ConnectionViewModel, approval: ChatMessage?, onClose: () -> Unit) {
    val shell = message.metadata?.normalized?.shell
    val command = shell?.command.orEmpty()
    val title = message.metadata?.title.orEmpty()
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (approval != null && !approval.isDeniedPermission()) MetaItem(Icons.Rounded.VerifiedUser,
            if (approval.isAutoApproved()) "Auto-approved by your provider settings" else "Approved")
        message.toolFilePath?.takeIf { isOpenableFilePath(it) }?.let { path ->
            TextButton(onClick = { onClose(); model.openFileFromChat(path) }) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open file", Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(path, style = ForgeTheme.mono.meta)
            }
        }
        if (title.isNotBlank() && title != command && title != message.content) {
            SelectionContainer { Text(title, style = MaterialTheme.typography.bodySmall) }
        }
        if (command.isNotBlank() && command != message.content) {
            SelectionContainer { Text(command, style = ForgeTheme.mono.code) }
        }
        if (message.content.isNotBlank()) {
            if (isToolMessage(message)) SelectionContainer { Text(message.content, style = ForgeTheme.mono.code) }
            else MarkdownText(message.content, Modifier.fillMaxWidth())
        }
        MessageAttachments(message, model)
        if (shell?.output?.hasOutput == true) {
            val loading = model.loadingOutputs.contains(message.id)
            FilledTonalButton(onClick = { model.loadToolOutput(message) }, enabled = !loading,
                shape = AuraShapes.action,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                Icon(if (model.toolOutputs.containsKey(message.id)) Icons.Rounded.Refresh else Icons.Rounded.Download, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (loading) "Loading output…" else if (model.toolOutputs.containsKey(message.id)) "Refresh output" else "Load output",
                    style = MaterialTheme.typography.labelMedium)
            }
            model.outputErrors[message.id]?.let { ErrorNotice(it) }
            model.toolOutputs[message.id]?.output?.let { output ->
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.extraSmall) {
                    CodeLines(output.stdout + if (output.stderr.isNotEmpty()) "\n" + output.stderr else "",
                        Modifier.fillMaxWidth().heightIn(min = 80.dp, max = 360.dp))
                }
            }
        }
    }
}

/** What the agent looked at, small and always in view; tap opens the full, zoomable preview. */
@Composable
private fun ChatImageThumbnail(message: ChatMessage, path: String, model: ConnectionViewModel) {
    // The file exists by the time the agent reads it, so loading needn't wait for the step to finish.
    var failed by remember(message.id) { mutableStateOf(false) }
    val bitmap by produceState(model.cachedChatImage(message.id), message.id, model.live) {
        if (value == null && model.live) { value = model.chatImage(message, path); failed = value == null }
    }
    val name = path.substringAfterLast('/')
    Box(Modifier.padding(start = 36.dp, end = 10.dp, bottom = 8.dp).clip(MaterialTheme.shapes.small)
        .background(MaterialTheme.colorScheme.surfaceContainerHighest).clickable { model.openFileFromChat(path) },
        contentAlignment = Alignment.Center) {
        val image = bitmap
        if (image != null) Image(image, "Preview of $name", contentScale = ContentScale.Fit,
            modifier = Modifier.height(160.dp).aspectRatio((image.width.toFloat() / image.height.coerceAtLeast(1)).coerceIn(0.4f, 2.4f)))
        else Box(Modifier.size(width = 120.dp, height = 90.dp), contentAlignment = Alignment.Center) {
            if (failed) Icon(Icons.Rounded.BrokenImage, "Preview unavailable", Modifier.size(22.dp), tint = MaterialTheme.colorScheme.outline)
            else if (model.live) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 1.5.dp)
            else Icon(Icons.Rounded.Image, name, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
private fun ShowMore(expanded: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 4.dp)) {
        Icon(if (expanded) Icons.Rounded.UnfoldLess else Icons.Rounded.UnfoldMore, null, Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(if (expanded) "Show less" else "Show more", style = MaterialTheme.typography.labelMedium)
    }
}
