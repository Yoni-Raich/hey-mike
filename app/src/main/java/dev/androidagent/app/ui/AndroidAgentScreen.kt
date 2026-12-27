/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 *
 * This file is part of Hey Mike, which is dual-licensed. You may use it under
 * the terms of the GNU Affero General Public License, version 3, as published
 * by the Free Software Foundation, or under a commercial license from the
 * copyright holder. See LICENSE, LICENSE-COMMERCIAL.md and NOTICE.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License
 * for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package dev.androidagent.app.ui


import dev.androidagent.app.ui.theme.MikeColors
import dev.androidagent.app.ui.theme.MikeShapes
import dev.androidagent.app.ui.theme.MikeType
import dev.androidagent.app.ui.theme.AndroidAgentTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TimerOff
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DividerDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.activity.compose.BackHandler
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.ConnectionPhase
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LimitPhase
import dev.androidagent.app.update.AppUpdateInfo
import dev.androidagent.app.update.UpdateStatus
import dev.androidagent.core.LiveCards
import dev.androidagent.core.RunPhase
import dev.androidagent.core.VoiceNote
import dev.androidagent.core.VoiceNotes
import dev.androidagent.core.SetupChecklist
import dev.androidagent.core.UsageSummary
import dev.androidagent.core.label
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import dev.androidagent.problems.Problems
import dev.androidagent.problems.Redactor
import dev.androidagent.uilogic.ActionsRow
import dev.androidagent.uilogic.ChatWords
import dev.androidagent.uilogic.bannerText
import dev.androidagent.uilogic.currentFailure
import dev.androidagent.uilogic.failedPrompt
import dev.androidagent.uilogic.failedRecording
import dev.androidagent.uilogic.isRunFailure
import dev.androidagent.uilogic.isStepFailure
import dev.androidagent.uilogic.limitResetNote
import dev.androidagent.uilogic.MessageRow
import dev.androidagent.uilogic.RemoteActivityRow
import dev.androidagent.uilogic.SUGGEST_WORKFLOWS_PROMPT
import dev.androidagent.uilogic.ChatRowCache
import dev.androidagent.uilogic.endsRtl
import dev.androidagent.uilogic.expiredPanelNote
import dev.androidagent.uilogic.expiredReceiptRtl
import dev.androidagent.uilogic.folderName
import dev.androidagent.uilogic.offersWorkflowSuggestion
import dev.androidagent.uilogic.outgoingKeys
import dev.androidagent.uilogic.summary
import dev.androidagent.uilogic.voiceNoteKeys
import dev.androidagent.uilogic.withOutgoing
import dev.androidagent.uilogic.withRtlLines
import dev.androidagent.uilogic.withVoiceNotes
import dev.androidagent.uilogic.parseContextUsage

/** Longest approval payload shown before it is folded behind "Show all". */
private const val APPROVAL_DETAIL_LIMIT = 600

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AndroidAgentScreen(
    state: AgentUiState,
    actions: AgentUiActions,
    // Read once per frame by the voice-mode sphere. A reader rather than a
    // field of [state], so a level change never recomposes the screen.
    voiceLevel: () -> Float = { 0f },
) {
    AndroidAgentTheme {
        val drawerState = rememberDrawerState(
            initialValue = if (state.isDrawerOpen) DrawerValue.Open else DrawerValue.Closed,
        )
        val scope = rememberCoroutineScope()

        LaunchedEffect(state.isDrawerOpen) {
            if (state.isDrawerOpen) {
                // The computers' own conversations, fresh for the panel.
                actions.onRefreshPcThreads()
                drawerState.open()
            } else {
                drawerState.close()
            }
        }
        LaunchedEffect(drawerState) {
            snapshotFlow { drawerState.currentValue }
                .collectLatest { actions.onDrawerChanged(it == DrawerValue.Open) }
        }

        val voiceMode = rememberVoiceModeMotion(voiceModeShown(state.shownVoice()) && !state.voiceBrowsing)
        val focusManager = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(state.voiceState.active, state.voiceBrowsing) {
            if (state.voiceState.active && !state.voiceBrowsing) {
                focusManager.clearFocus()
                keyboard?.hide()
            }
        }
        // A panel opens over the composer: the keyboard the composer had would
        // only push it up. A field in the panel brings the keyboard back.
        LaunchedEffect(state.runState.pendingPanel?.id) {
            if (state.runState.pendingPanel != null) {
                focusManager.clearFocus()
                keyboard?.hide()
            }
        }
        // The composer behind the drawer lets go too: with the focus still there, the keyboard came
        // up over the list each time a menu or a question of a row closed.
        LaunchedEffect(drawerState.targetValue) {
            if (drawerState.targetValue == DrawerValue.Open) {
                focusManager.clearFocus()
                keyboard?.hide()
            }
        }
        // The drawer does not close on Back by itself: without this, Back leaves the app with the drawer open.
        BackHandler(enabled = drawerState.targetValue == DrawerValue.Open) { scope.launch { drawerState.close() } }
        val drawerPush = rememberDrawerPush(drawerState)
        val layoutDirection = LocalLayoutDirection.current

        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = !voiceMode.shown,
            drawerContent = {
                ModalDrawerSheet(
                    modifier = Modifier
                        .fillMaxHeight()
                        .widthIn(max = 360.dp),
                    drawerContainerColor = LibraryGround,
                    // Named, because the drawer's own color is not in the scheme
                    // and Compose then cannot tell which text color goes on it.
                    drawerContentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    val drawerShown by remember(drawerState) {
                        derivedStateOf { drawerState.currentValue == DrawerValue.Open || drawerState.targetValue == DrawerValue.Open }
                    }
                    // Out of sight it waits for a quiet moment: rebuilding its rows for every change of a
                    // run or a chat being opened cost frames of the page that is in front.
                    // At start it is not built at all until then: its rows took a seventh of the time to the first page.
                    var drawn by remember { mutableStateOf<AgentUiState?>(null) }
                    if (drawerShown) drawn = state else LaunchedEffect(state) { delay(DRAWER_QUIET_MS); drawn = state }
                    val shown = if (drawerShown) state else drawn
                    // The panel's width decides how far it slides, so it is there from the start.
                    if (shown == null) Spacer(Modifier.fillMaxWidth()) else CompositionLocalProvider(LocalOnScreen provides drawerShown) {
                        ChatLibraryDrawer(
                            state = shown,
                            actions = actions,
                            close = { scope.launch { drawerState.close() } },
                        )
                    }
                }
            },
        ) {
            val snackbars = remember { SnackbarHostState() }
            // Progress and confirmations used to be list items, which the
            // follow-the-latest scroll pushed out of sight as soon as they
            // arrived. A snackbar also replaces itself, which a list cannot.
            LaunchedEffect(state.infoMessage) {
                val message = state.infoMessage ?: return@LaunchedEffect
                snackbars.showSnackbar(message)
                actions.onDismissInfo()
            }
            // The chat steps back on the drawer's own ground: the window behind it showed as grey patches.
            Box(Modifier.fillMaxSize().drawBehind { if (drawerPush.value > 0f) drawRect(LibraryGround) })
            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .drawerPushed(drawerPush, layoutDirection)
                    .imePadding()
                    // The chat stays composed under voice mode and under the
                    // browser page; keep it out of touch exploration then.
                    .then(if (voiceMode.shown || state.browserShown()) Modifier.clearAndSetSemantics { } else Modifier),
                contentWindowInsets = WindowInsets.safeDrawing,
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbars) },
                topBar = {
                    Box(Modifier.voiceStage(voiceMode.topBar, lift = (-8).dp)) {
                        ChatTopBar(
                            state = state,
                            actions = actions,
                            onOpenDrawer = { scope.launch { drawerState.open() } },
                        )
                    }
                },
                bottomBar = {
                    // Never taller than the space under the top bar: a tall panel with
                    // the keyboard up used to slide under the status bar and the clock.
                    BoxWithConstraints {
                    val topReserved = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + chatTopBarHeight()
                    Column(Modifier.heightIn(max = (maxHeight - topReserved).coerceAtLeast(0.dp))) {
                        state.activeSessionId?.let { id ->
                            val binding = state.remoteBindings[id]
                            // A problem that blocks sending has its own banner below.
                            val notice = state.pcSyncProblems[id].takeIf { id !in state.pcBusyChats }
                            // Its buttons do nothing during a run, so a card that waits for the person gets its room.
                            val waits = state.runState.pendingApproval != null || state.runState.pendingQuestion != null
                            if ((notice != null || id in state.pcSyncing || id in state.pcDesktopOpening) &&
                                (!waits || notice != null) && binding?.engine == EngineKind.CLAUDE && binding.threadId != null &&
                                state.sessions.firstOrNull { it.id == id }?.engine == EngineKind.CLAUDE) {
                                ClaudeSessionStrip(
                                    computer = state.computers.firstOrNull { it.id == binding.computerId }?.label ?: "the computer",
                                    syncing = id in state.pcSyncing,
                                    opening = id in state.pcDesktopOpening,
                                    notice = notice,
                                    enabled = !state.runState.active && id !in state.pcSyncing && id !in state.pcDesktopOpening,
                                    canOpenDesktop = id !in state.pcBusyChats,
                                    onRefresh = { actions.onSyncPcChat(id) },
                                    onOpenDesktop = { actions.onOpenClaudeDesktop(id) },
                                )
                            }
                        }
                        if (state.voiceState.active && state.voiceBrowsing) {
                            VoiceChatBanner(state, actions)
                        }
                        // Pinned above the composer, never in the chat list: the
                        // list follows the newest message, and a card placed in it
                        // sat above everything, out of sight in any long chat.
                        state.activeSessionId?.takeIf { it in state.pcBusyChats }?.let { id ->
                            // The engine the chat runs on now; the other one's thread may still be the binding's.
                            val claude = state.sessions.firstOrNull { it.id == id }?.engine == EngineKind.CLAUDE
                            PcBusyBanner(
                                claude = claude,
                                problem = state.pcSyncProblems[id],
                                checking = id in state.pcSyncing,
                                forking = id in state.pcForking,
                                onFork = { actions.onForkPcChat(id) },
                                onCheck = { if (claude) actions.onSyncPcChat(id) else actions.onCheckPcChatBusy(id) },
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        TransferBanner(state.fileTransfer, Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                        state.activeBrowserPage()?.let { page ->
                            BrowserPageCard(page, onOpen = actions.onOpenBrowser, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                        }
                        // These three are measured last (weight), so the composer always keeps its
                        // room. A question used to take it all, and the field was gone behind the keyboard.
                        val asker = state.runState.gateFrom?.let { id -> state.sessions.firstOrNull { it.id == id }?.title }
                        state.runState.pendingApproval?.let { approval ->
                            ApprovalCard(
                                approval = approval,
                                from = asker,
                                onApproval = actions.onApproval,
                                onApproveAlways = actions.onApproveAlways,
                                modifier = Modifier.weight(1f, fill = false).padding(start = 12.dp, end = 12.dp, top = 8.dp),
                            )
                        }
                        state.runState.pendingQuestion?.let { question ->
                            QuestionCard(
                                question = question,
                                from = asker,
                                onAnswer = actions.onAnswerQuestion,
                                modifier = Modifier.weight(1f, fill = false).padding(start = 12.dp, end = 12.dp, top = 8.dp),
                            )
                        }
                        state.runState.pendingPanel?.let { panel ->
                            AgentPanelCard(
                                panel = panel,
                                state = state,
                                actions = actions,
                                modifier = Modifier.weight(1f, fill = false).padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                        Box(Modifier.voiceStage(voiceMode.composer, lift = 56.dp)) {
                            AgentComposer(
                                state = state,
                                actions = actions,
                                onVoiceButtonPlaced = { voiceMode.dock.value = it },
                            )
                        }
                    }
                    }
                },
            ) { padding ->
                Column(Modifier.fillMaxSize().padding(padding)) {
                Box(Modifier.voiceStage(voiceMode.topBar)) { ParentChatBanner(state, actions) }
                // Above the list, not in it: a chat stands at its end, and a card at its start is never seen.
                if (state.errorMessage != null) {
                    Box(Modifier.voiceStage(voiceMode.chat).padding(horizontal = 12.dp, vertical = 8.dp)) {
                        ErrorBanner(
                            message = state.errorMessage,
                            onRetry = actions.onRetry,
                            onDismiss = actions.onDismissError,
                        )
                    }
                }
                ProvideChatMarkdown {
                    AgentChatContent(
                        state = state,
                        actions = actions,
                        modifier = Modifier
                            .fillMaxSize()
                            .voiceStage(voiceMode.chat, lift = (-32).dp, scaleFrom = 0.97f, blur = 10.dp),
                    )
                }
                }
            }
            VoiceModeLayer(motion = voiceMode, state = state, actions = actions, voiceLevel = voiceLevel)
        }

        // Sheets are windows of their own and would sit above first launch.
        val onboarding = state.onboardingStep() != dev.androidagent.core.OnboardingStep.DONE
        val page = state.activeBrowserPage()
        if (page != null && state.browserShown() && !onboarding) {
            BrowserPanel(
                page = page,
                running = state.runState.active,
                onBack = actions.onCloseBrowser,
                onTakeControl = actions.onBrowserTakeControl,
                onGiveBack = actions.onBrowserGiveBack,
                onClosePage = actions.onBrowserClosePage,
                onToggleLayout = actions.onBrowserToggleLayout,
                onStop = actions.onStop,
                attach = actions.onAttachBrowser,
                detach = actions.onDetachBrowser,
            )
        }
        if (state.isSettingsOpen && !onboarding) {
            AgentSettingsSheet(state = state, actions = actions)
        }
        if (state.isAutomationsOpen && !onboarding) {
            AutomationsSheet(state = state, actions = actions)
        }
        state.subagents?.takeIf { !onboarding }?.let { SubagentsSheet(it, state, actions) }
        if (state.isWorkspaceOpen && !onboarding) {
            WorkspaceFilesSheet(state = state, actions = actions)
        }
        if (state.isComputersOpen && !onboarding) {
            ComputersSheet(state = state, actions = actions)
        }
        OnboardingFlow(state = state, actions = actions)
        if (!onboarding) state.incomingShares.firstOrNull()?.let { ShareTargetSheet(it, state, actions) }
    }
}

private val DrawerRunning = MikeColors.working

/**
 * One chat in the library. Rename and delete are a long press on any row. The
 * open chat used to carry a visible menu button as well, which made its row
 * the tallest and widest in the list for an action used rarely.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun SessionRow(
    session: dev.androidagent.core.ChatSession,
    onComputer: Boolean,
    selected: Boolean,
    running: Boolean,
    onSelect: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    pinned: Boolean = false,
    onTogglePin: (() -> Unit)? = null,
    subtitle: String? = null,
    subtitleIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
    subtitleColor: Color? = null,
    state: ChatRowState? = null,
    time: String? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    var renameOpen by rememberSaveable(session.id) { mutableStateOf(false) }
    var deleteOpen by rememberSaveable(session.id) { mutableStateOf(false) }
    var renameText by rememberSaveable(session.id) { mutableStateOf(session.title) }
    val shape = MikeShapes.medium

    Box(Modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = shape,
            // The open chat is lifted, not coloured: colour is kept for "running".
            color = if (selected) MikeColors.selected else Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .combinedClickable(
                        onClick = onSelect,
                        onLongClick = { menuOpen = true },
                        onLongClickLabel = "Session actions",
                    )
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leading?.let { it(); Spacer(Modifier.width(12.dp)) }
                if (running && leading == null && state == null) {
                    StatusDot(color = MikeColors.warm, size = 8.dp, pulsing = true, modifier = Modifier.padding(end = 10.dp))
                }
                if (onComputer) {
                    Icon(
                        Icons.Outlined.Computer,
                        contentDescription = "Runs on a computer",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 10.dp).size(18.dp),
                    )
                }
                Column(Modifier.weight(1f).padding(vertical = if (subtitle != null) 6.dp else 0.dp)) {
                    Text(
                        session.title.ifBlank { "Untitled chat" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MikeType.bodyLg,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    subtitle?.let {
                        Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            val tint = subtitleColor ?: MikeColors.text3
                            subtitleIcon?.let { icon ->
                                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
                                Spacer(Modifier.width(5.dp))
                            }
                            Text(it, style = MikeType.caption, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (pinned) Icon(Icons.Outlined.PushPin, "Pinned", Modifier.padding(start = 8.dp).size(14.dp), tint = MikeColors.text3)
                ChatRowEnd(state, time)
            }
        }
        Box(Modifier.align(Alignment.TopEnd)) {
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                onTogglePin?.let { toggle ->
                    DropdownMenuItem(
                        text = { Text(if (pinned) "Unpin" else "Pin") },
                        leadingIcon = { Icon(Icons.Outlined.PushPin, contentDescription = null) },
                        onClick = { menuOpen = false; toggle() },
                    )
                }
                DropdownMenuItem(
                    text = { Text("Rename") },
                    leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                    onClick = {
                        menuOpen = false
                        renameText = session.title
                        renameOpen = true
                    },
                )
                DropdownMenuItem(
                    text = { Text("Copy chat ID") },
                    leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                    onClick = {
                        menuOpen = false
                        // Labelled, so a chat it is pasted into knows to read it with session_agents.
                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(chatIdText(session.id)))
                    },
                )
                DropdownMenuItem(
                    text = { Text("Delete") },
                    leadingIcon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                    onClick = {
                        menuOpen = false
                        deleteOpen = true
                    },
                )
            }
        }
    }

    if (renameOpen) {
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            title = { Text("Rename chat") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("Session name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameText.trim().isNotEmpty(),
                    onClick = {
                        renameOpen = false
                        onRename(renameText.trim())
                    },
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renameOpen = false }) { Text("Cancel") } },
        )
    }

    if (deleteOpen) {
        AlertDialog(
            onDismissRequest = { deleteOpen = false },
            title = { Text("Delete this chat?") },
            text = { Text("This removes the chat, its messages and the files in its workspace from this phone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteOpen = false
                        onDelete()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteOpen = false }) { Text("Cancel") } },
        )
    }
}

/** What "Copy chat ID" puts on the clipboard: the ID, named for the chat it is pasted into. */
internal fun chatIdText(sessionId: String) = "Mike chat ID: $sessionId"

/** How long nothing must change before the closed chat drawer is brought up to date. */
private const val DRAWER_QUIET_MS = 1_000L

/** How far from the end the chat must be scrolled before "Jump to latest" appears. */
private val JUMP_BUTTON_DISTANCE = 96.dp

/** More than the cards that can stand in the list beside the messages. */
private const val LIST_EXTRAS = 100

private data class ChatScrollSnapshot(
    val totalItemsCount: Int,
    val lastVisibleIndex: Int,
    val lastVisibleEnd: Int,
    val viewportEndOffset: Int,
    val canScrollForward: Boolean,
    val isScrollInProgress: Boolean,
    val followLatest: Boolean,
    val sentId: String?,
)

@Composable
internal fun AgentChatContent(
    state: AgentUiState,
    actions: AgentUiActions,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    var followLatest by remember(state.activeSessionId) { mutableStateOf(true) }
    var automaticScroll by remember(state.activeSessionId) { mutableStateOf(false) }
    val sendMotion = remember(state.activeSessionId) { SendMotion(state.outgoing.map { it.id } + state.voiceNotes.map { it.id }) }
    val lastSent = state.outgoing.lastOrNull { it.sessionId == state.activeSessionId }
    val lastNote = state.voiceNotes.lastOrNull { it.sessionId == state.activeSessionId }
    val sentId by rememberUpdatedState(if ((lastNote?.createdAt ?: 0) > (lastSent?.sentAt ?: 0)) lastNote?.id else lastSent?.id)
    LaunchedEffect(listState, state.activeSessionId) {
        snapshotFlow { Triple(listState.isScrollInProgress, listState.canScrollForward, automaticScroll) }
            .collect { (scrolling, hasMore, automatic) ->
                if (scrolling && !automatic) followLatest = !hasMore
            }
    }

    // Markdown can grow after composition. Follow its measured end with one
    // scroll writer instead of restarting an animation on every text update.
    LaunchedEffect(listState, state.activeSessionId) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            ChatScrollSnapshot(
                totalItemsCount = info.totalItemsCount,
                lastVisibleIndex = last?.index ?: -1,
                lastVisibleEnd = last?.let { it.offset + it.size } ?: 0,
                viewportEndOffset = info.viewportEndOffset,
                canScrollForward = listState.canScrollForward,
                isScrollInProgress = listState.isScrollInProgress,
                followLatest = followLatest,
                sentId = sentId,
            )
        }.collect { position ->
            // A message sent here is always brought into view, also from far up.
            val sent = sendMotion.isNewSend(position.sentId)
            if (sent) followLatest = true
            if (sent || sendMotion.active && position.followLatest && !position.isScrollInProgress && position.canScrollForward) {
                automaticScroll = true
                try {
                    listState.glideToEnd()
                } finally {
                    automaticScroll = false
                }
                return@collect
            }
            if (!position.followLatest || position.isScrollInProgress ||
                !position.canScrollForward || position.totalItemsCount == 0
            ) return@collect

            automaticScroll = true
            try {
                if (position.lastVisibleIndex == position.totalItemsCount - 1) {
                    val remaining = position.lastVisibleEnd - position.viewportEndOffset
                    if (remaining > 0) listState.scrollBy(remaining.toFloat())
                } else {
                    // A new item is below the viewport. Move to its true end once.
                    listState.scrollToItem(position.totalItemsCount - 1, Int.MAX_VALUE)
                }
            } finally {
                automaticScroll = false
            }
        }
    }

    val view = chatRunView(state)
    val rowCache = remember(state.activeSessionId) { ChatRowCache() }
    val messages = remember(state.messages, state.outgoing, state.voiceNotes, state.activeSessionId) {
        withVoiceNotes(withOutgoing(state.messages, state.outgoing, state.activeSessionId), state.voiceNotes, state.activeSessionId)
    }
    val rows = remember(rowCache, messages, view.ownRun) { rowCache.project(messages, view) }
    // A stored message keeps the row its bubble got at the tap.
    val sentKeys = remember(state.outgoing, state.messages) { outgoingKeys(state.outgoing) + voiceNoteKeys(state.messages) }
    // Recordings leave the state once they are stored; their rows stay what they were.
    val recorded = remember(state.activeSessionId) { HashSet<String>() }
    val sentIds = remember(state.outgoing, state.voiceNotes, recorded) {
        recorded += state.voiceNotes.map { it.id }
        state.outgoing.mapTo(HashSet(recorded)) { it.id }
    }
    val onlyEngine = remember(state.sessions, state.activeSessionId, state.activeEngine) {
        // A chat that has changed engine does not say which one ran an older turn.
        state.activeEngine.label.takeIf { state.sessions.none { it.id == state.activeSessionId && it.parked.isNotEmpty() } }
    }
    val failure = remember(messages, view.ownRun) { currentFailure(messages, view.ownRun) }

    // The message being changed stays in view when the keyboard and the field's own rows take its place.
    val edited = state.activeSessionId?.let(state.editing::get)
    val editedRow = if (edited == null) -1 else rows.indexOfFirst { it is MessageRow && it.message.id == edited.messageId }
    val shownRows by rememberUpdatedState(rows)
    LaunchedEffect(listState, edited?.messageId, editedRow >= 0) {
        if (editedRow < 0) return@LaunchedEffect
        followLatest = false
        snapshotFlow { listState.layoutInfo.viewportEndOffset }.collect { end ->
            val seen = listState.layoutInfo.visibleItemsInfo
            val row = shownRows.indexOfFirst { it is MessageRow && it.message.id == edited?.messageId }
            // Cards may stand above the messages: any row in view tells how many.
            val above = seen.firstNotNullOfOrNull { item ->
                shownRows.indexOfFirst { it.key == item.key }.takeIf { it >= 0 }?.let { item.index - it }
            } ?: ((seen.lastOrNull()?.index ?: -1) + 1)
            val item = seen.firstOrNull { it.index == above + row }
            automaticScroll = true
            try {
                if (item == null || item.offset < 0 || item.size > end) listState.scrollToItem(above + row)
                else if (item.offset + item.size > end) listState.scrollBy((item.offset + item.size - end).toFloat())
            } finally {
                automaticScroll = false
            }
        }
    }

    // A chat opens on its end. Without this the list was built from the top and then a second time at the end.
    val opened = remember(listState, state.activeSessionId) { booleanArrayOf(false) }
    SideEffect {
        if (!opened[0] && messages.isNotEmpty() && !state.isLoadingMessages) {
            opened[0] = true
            // Past the last item: the list stops there, whatever stands above the messages.
            // The first message of a new chat glides in instead.
            if (followLatest && state.messages.isNotEmpty()) listState.requestScrollToItem(messages.size + LIST_EXTRAS)
        }
    }

    Box(modifier = modifier) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(22.dp),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 24.dp),
    ) {
        val outstanding = SetupChecklist.outstanding(state.setupRows())
        if (outstanding > 0) {
            item(key = "setup-prompt") { SetupPrompt(outstanding, actions.onOpenSettings) }
        }
        val updateInfo = state.updateInfo
        if (updateInfo?.isUpdateAvailable == true && state.isUpdateBannerVisible) {
            item(key = "update-banner") {
                UpdateBanner(
                    info = updateInfo,
                    status = state.updateStatus,
                    onDownload = actions.onDownloadUpdate,
                    onInstall = actions.onInstallUpdate,
                    onDismiss = actions.onDismissUpdateBanner,
                )
            }
        }

        if (state.statusCards.isNotEmpty()) {
            items(state.statusCards, key = { "status-${it.id}" }) { card -> StatusCard(card) }
        }
        if (state.toolCards.isNotEmpty()) {
            items(state.toolCards, key = { "tool-${it.id}" }) { card -> ToolCard(card) }
        }

        // A conversation opened from a computer fills in from there; say so
        // instead of showing an empty chat that looks finished.
        val pcLoading = state.activeSessionId?.let(state.pcChatLoading::get)
        if (pcLoading != null) {
            item(key = "pc-loading") { PcConversationLoading(pcLoading) }
        } else if (state.isLoadingMessages) {
            item(key = "loading-messages") {
                LoadingMessagesCard()
            }
        } else if (messages.isEmpty()) {
            item(key = "empty-chat") {
                EmptyChatCard(state, actions)
            }
        } else {
            // Back-to-back device actions fold into one row, and so do a
            // computer's steps: seven identical rows hid the answer.
            // While this chat's own run works, one status line sits under the
            // last line, always; the composer shows Stop on the same answer.
            val running = view.busy
            val computerLabel = state.activeSessionId?.let(state.remoteBindings::get)
                ?.let { binding -> state.computers.firstOrNull { it.id == binding.computerId }?.label }
            itemsIndexed(rows, key = { _, row -> sentKeys[row.key] ?: row.key }, contentType = { _, row -> row.javaClass }) { index, row ->
                // What sending the changed message will delete steps back while it is being changed.
                Box(if (editedRow in 0 until index) Modifier.alpha(0.38f) else Modifier) { when (row) {
                    is MessageRow -> {
                        val child = state.childAgents.firstOrNull { it.id == row.message.id }
                        val key = sentKeys[row.key] ?: row.key
                        if (child != null) ChildAgentLine(child, actions)
                        else if (row.message.id == failure?.id) {
                            val again = remember(failure, messages) { failedPrompt(messages, failure) }
                            val spoken = remember(failure, messages) { failedRecording(messages, failure) }
                            val uncertain = state.runState.outcomeUnknown && state.runState.sessionId == state.activeSessionId
                            ProblemCard(
                                remember(failure, uncertain) { Problems.ofRun(failure.text, state.activeEngine.label, uncertain = uncertain) },
                                key = failure.id,
                                onUseAgain = again?.let { text -> { actions.onUseAgain(failure.sessionId, text) } },
                                onSendAgain = spoken?.let { path -> { actions.recording.sendAgain(failure.sessionId, path) } },
                            )
                        }
                        else {
                            val message = row.message
                            // Not before the chat has stored it.
                            val note = state.voiceNotes.firstOrNull { it.id == message.id }
                            val placed = note == null && state.outgoing.none { it.pending && it.id == message.id }
                            val bubble = @Composable {
                                MessageBubble(message, row.copyText, row.showCopyAction, onlyEngine,
                                    onEdit = { actions.onEditMessage(message.sessionId, message.id) }.takeIf { placed },
                                    onContinue = { actions.onContinueFrom(message.sessionId, message.id) }.takeIf { placed },
                                    note = note, controls = actions.recording)
                            }
                            if (key in sentIds) SentEntrance(key, listState, sendMotion, grows = key in recorded) { bubble() } else bubble()
                        }
                    }
                    is ActionsRow -> DeviceActionsRow(row)
                    is RemoteActivityRow -> RemoteActivityGroup(row, computerLabel)
                } }
            }
            if (view.statusLine) {
                item(key = "run-status", contentType = "run-status") {
                    // Fades in, but leaves at once: a line that fades out is
                    // drawn on after the run has ended.
                    RunStatusLine(
                        state.runState, Modifier.fillMaxWidth().animateItem(fadeOutSpec = null),
                        writing = state.messages.lastOrNull()?.let { it.role.equals("assistant", true) && it.state.equals("streaming", true) && it.text.isNotBlank() } == true,
                    )
                }
            }
            // A compaction takes a while and sends nothing meanwhile: this card is the proof it is alive.
            state.activeSessionId?.let(state.compacting::get)?.let { startedAt ->
                item(key = "compacting", contentType = "compacting") {
                    CompactingCard(startedAt, Modifier.animateItem(fadeOutSpec = null))
                }
            }
            // A chat stopped by a usage limit says so, with what it can do next.
            state.limits.stop
                ?.takeIf { it.sessionId == state.activeSessionId && it.phase != LimitPhase.CONTINUING && !running }
                ?.let { stop ->
                    item(key = "limit-${stop.stoppedAt}", contentType = "limit") {
                        // Without a fade out: the card was drawn on over the next chat that was opened.
                        LimitCard(stop, state.limits, actions, Modifier.animateItem(fadeOutSpec = null))
                    }
                }
            if (offersWorkflowSuggestion(messages, running)) {
                item(key = "suggest-workflows-${messages.last().id}") {
                    AssistChip(
                        onClick = { actions.onSend(SUGGEST_WORKFLOWS_PROMPT, emptyList()) },
                        label = { Text("Suggest workflows") },
                        leadingIcon = { Icon(Icons.Outlined.AutoAwesome, contentDescription = null) },
                    )
                }
            }
        }
    }
    // Shown once the user has scrolled a real distance up; tapping it resumes
    // following the reply. "Can scroll forward" alone was true for the padding
    // under the last line, so a nudge of a few pixels raised a button that
    // promised more below where there was none.
    val jumpDistance = with(LocalDensity.current) { JUMP_BUTTON_DISTANCE.toPx() }
    val farFromEnd by remember(listState, jumpDistance) {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            last != null && (last.index < info.totalItemsCount - 1 ||
                last.offset + last.size - info.viewportEndOffset > jumpDistance)
        }
    }
    // In a corner, on the side the text ends, so it stays off the column being read: a Hebrew reply starts at the right.
    val lastText = messages.lastOrNull()?.text
    val textEndsRtl = remember(lastText) { lastText?.let(::endsRtl) == true }
    androidx.compose.animation.AnimatedVisibility(
        visible = !followLatest && farFromEnd,
        modifier = Modifier
            .align(if (textEndsRtl) Alignment.BottomStart else Alignment.BottomEnd)
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        enter = androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.fadeOut(),
    ) {
        androidx.compose.material3.SmallFloatingActionButton(
            onClick = {
                followLatest = true
            },
            shape = CircleShape,
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Icon(Icons.Outlined.ExpandMore, contentDescription = "Jump to latest")
        }
    }
    }
}

/** Quiet reminder that the agent cannot run yet. It disappears when nothing is outstanding. */
@Composable
private fun SetupPrompt(outstanding: Int, onOpenSettings: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenSettings),
        shape = MikeShapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StatusDot(color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                if (outstanding == 1) "1 thing to finish before the agent can run" else
                    "$outstanding things to finish before the agent can run",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("Open settings", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun EmptyChatCard(state: AgentUiState, actions: AgentUiActions) {
    val hasSession = state.activeSessionId != null
    val binding = state.activeSessionId?.let(state.remoteBindings::get)
    val computer = binding?.let { b -> state.computers.firstOrNull { it.id == b.computerId } }
    // Where this chat runs can change until its first message: with computers
    // to choose from, that choice is the screen.
    if (hasSession && state.computers.isNotEmpty() && !state.runState.active) {
        WhereMikeWorks(state, binding, actions)
        return
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 72.dp, bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("What can I help with?", style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(
            when {
                !hasSession -> "Create a chat to get started."
                computer != null -> "Mike works in ${folderName(binding.cwd)} on ${computer.label}, and can still use this phone."
                else -> "Ask, plan, or do something on your phone."
            },
            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * One quiet line above the composer of a Claude session that lives on a
 * computer: where it is, what Mike is doing with it, and the two things the
 * user can do. It is always there, so it is small; trouble that stops
 * sending gets [PcBusyBanner] instead.
 */
@Composable
internal fun ClaudeSessionStrip(
    computer: String,
    syncing: Boolean,
    opening: Boolean,
    notice: String?,
    enabled: Boolean,
    canOpenDesktop: Boolean,
    onRefresh: () -> Unit,
    onOpenDesktop: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp).heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (syncing || opening) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = muted)
        } else {
            Icon(
                if (notice != null) Icons.Outlined.ErrorOutline else Icons.Outlined.Computer,
                contentDescription = null,
                tint = if (notice != null) MaterialTheme.colorScheme.error else muted,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            when {
                opening -> "Opening in Claude Desktop…"
                syncing -> "Syncing with $computer…"
                notice != null -> notice
                else -> "Claude session on $computer"
            },
            style = MaterialTheme.typography.labelMedium,
            color = muted,
            maxLines = if (notice != null && !syncing && !opening) 3 else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(vertical = 6.dp),
        )
        IconButton(onClick = onRefresh, enabled = enabled) {
            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh history", modifier = Modifier.size(20.dp))
        }
        IconButton(onClick = onOpenDesktop, enabled = enabled && canOpenDesktop) {
            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open in Claude Desktop", modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * Mike cannot write to the conversation: another client on the computer
 * holds it open, or (Claude only) [problem] says why that could not be
 * checked. A Codex conversation can go on in a copy right away.
 */
@Composable
private fun PcBusyBanner(
    forking: Boolean,
    onFork: () -> Unit,
    onCheck: () -> Unit,
    modifier: Modifier = Modifier,
    claude: Boolean = false,
    problem: String? = null,
    checking: Boolean = false,
) {
    Surface(
        shape = MikeShapes.large,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (problem != null) Icons.Outlined.ErrorOutline else Icons.Outlined.Computer, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Text(
                    when {
                        problem != null -> "Can't check this session"
                        claude -> "Open in Claude on the computer"
                        else -> "Open in Codex on the computer"
                    },
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                when {
                    problem != null -> "$problem Sending waits until Mike can see that nothing else is writing to it."
                    claude -> "Mike can't add to this session while another Claude has it open. Close it there, then check again."
                    else -> "Mike can't add to this conversation while the Codex app holds it. Continue in a copy with the whole history, or close it in Codex on the computer."
                },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 32.dp, top = 6.dp),
            )
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onCheck, enabled = !forking && !checking) {
                    Text(if (checking) "Checking…" else if (problem != null) "Try again" else "Check again", color = MaterialTheme.colorScheme.onTertiaryContainer)
                }
                Spacer(Modifier.width(4.dp))
                if (!claude) Button(
                    onClick = onFork,
                    enabled = !forking,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary, contentColor = MaterialTheme.colorScheme.onSecondary),
                ) {
                    if (forking) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSecondary)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (forking) "Copying" else "Continue in a copy", maxLines = 1)
                }
            }
        }
    }
}

/** The earlier messages of a computer's conversation on their way, with placeholders where they will land. */
@Composable
private fun PcConversationLoading(computer: String) {
    val pulse by androidx.compose.animation.core.rememberInfiniteTransition(label = "pc-loading").animateFloat(
        initialValue = 0.45f,
        targetValue = 0.9f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(700),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "pc-loading-alpha",
    )
    val bar = MikeColors.surface
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth().height(3.dp).clip(MikeShapes.small),
            color = MaterialTheme.colorScheme.secondary,
            trackColor = MikeColors.line,
        )
        Surface(shape = MikeShapes.bubble, color = MikeColors.surface, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.width(10.dp))
                Text("Loading the conversation from $computer", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(Modifier.fillMaxWidth().graphicsLayer { alpha = pulse }, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Box(Modifier.align(Alignment.End).width(220.dp).height(44.dp).background(bar, MikeShapes.bubble))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth(0.9f).height(12.dp).background(bar, MikeShapes.small))
                Box(Modifier.fillMaxWidth(0.8f).height(12.dp).background(bar, MikeShapes.small))
                Box(Modifier.fillMaxWidth(0.55f).height(12.dp).background(bar, MikeShapes.small))
            }
            Box(Modifier.align(Alignment.End).width(160.dp).height(44.dp).background(bar, MikeShapes.bubble))
        }
    }
}

@Composable
private fun LoadingMessagesCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MikeShapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Text("Loading messages…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun MessageBubble(
    message: ChatMessage, copyText: String? = null, showCopyAction: Boolean = false, engine: String? = null,
    onEdit: (() -> Unit)? = null, onContinue: (() -> Unit)? = null,
    /** The recording this is, while it is not a stored message yet. */
    note: VoiceNote? = null, controls: RecordingControls = RecordingControls.None,
) {
    val role = message.role.lowercase()
    val user = role == "user"
    val system = role == "system" || role == "tool"
    if (role == "note") {
        CommandNote(message.text)
        return
    }
    if (message.isRunFailure) {
        val problem = remember(message.id, engine) { Problems.ofRun(message.text, engine) }
        ProblemLine(problem.title, problem.detail, message.id)
        return
    }
    if (message.isStepFailure) {
        val text = remember(message.id) { Redactor.redact(message.text) }
        ProblemLine(text.substringBefore('\n'), text.substringAfter('\n', ""), message.id)
        return
    }
    if (system) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ActivityDetail(
                title = if (role == "tool") "Device activity" else "Run details",
                detail = dev.androidagent.core.SecretRedactor.redact(message.text),
                key = message.id,
            )
            InlineMedia(message.attachmentPaths)
        }
        return
    }
    expiredPanelNote(message)?.let { note ->
        ExpiredPanelReceipt(message.text, note)
        return
    }
    // What `/context` answers is shown as a gauge, not as the CLI's table.
    val contextUsage = remember(message.id, message.text) { if (user) null else parseContextUsage(message.text) }
    if (contextUsage != null) {
        ContextUsageCard(contextUsage)
        return
    }
    val bubbleColor = when {
        user -> MaterialTheme.colorScheme.primaryContainer
        system -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.62f)
        else -> Color.Transparent
    }
    val textColor = when {
        user -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (user) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            modifier = if (user) Modifier.fillMaxWidth(0.88f).widthIn(max = 520.dp) else Modifier.fillMaxWidth(),
            shape = MikeShapes.bubble,
            color = bubbleColor,
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = if (user || system) 16.dp else 0.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!user && message.state.lowercase() in setOf("error", "failed")) {
                    Text(
                        text = "Failed",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                val recording = remember(message) { VoiceNotes.of(message) }
                if (recording != null) {
                    MessageActions(message.id, message.text, showCopyAction = false, onEdit, onContinue) { open ->
                        val onLongPress = { if (message.text.isNotBlank() || onEdit != null || onContinue != null) open() }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            VoiceMessagePlayer(recording, onLongPress)
                            // The words are what the agent got, so they are shown as they were written down.
                            if (message.text.isNotBlank()) Text(
                                withRtlLines(message.text),
                                modifier = Modifier.fillMaxWidth().combinedClickable(onClick = {}, onLongClickLabel = "Message actions", onLongClick = onLongPress),
                                color = textColor,
                                style = MikeType.body,
                            )
                        }
                    }
                    note?.let { VoiceNoteProgress(it, controls) }
                } else if (message.text.isNotBlank()) {
                    // A live card copies as its lines, never as its JSON.
                    val blockText = if (user) message.text else copyText ?: message.text.let { if (LiveCards.mayHold(it)) LiveCards.plain(it) else it }
                    MessageActions(message.id, blockText, showCopyAction = !user && showCopyAction, onEdit.takeIf { user }, onContinue) { onLongPress ->
                        if (user) {
                            Text(
                                withRtlLines(message.text),
                                modifier = Modifier.fillMaxWidth().combinedClickable(
                                    onClick = {},
                                    onLongClickLabel = "Message actions",
                                    onLongClick = onLongPress,
                                ),
                                color = textColor,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        } else {
                            AssistantText(message, textColor, onLongPress = onLongPress)
                        }
                    }
                } else if (message.state.equals("streaming", ignoreCase = true)) {
                    // An empty reply still streaming is not drawn (see chatListRows):
                    // the Working line under the chat is the only "working".
                } else if (message.attachmentPaths.none(::isMediaPath)) {
                    // Media shown without a caption speaks for itself.
                    Text("No text returned.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!user && isCutOff(message)) {
                    Text(
                        text = "Interrupted",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                InlineMedia(message.attachmentPaths)
                // Pictures open when pressed, so a message without words has a button for its menu.
                if (recording == null && message.text.isBlank() && message.attachmentPaths.isNotEmpty() && (onEdit ?: onContinue) != null) {
                    MessageActions(message.id, "", showCopyAction = false, onEdit.takeIf { user }, onContinue) { open ->
                        IconButton(onClick = open) {
                            Icon(Icons.Outlined.MoreHoriz, contentDescription = "Message actions", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                val files = message.attachmentPaths.filterNot { isMediaPath(it) || it == recording }
                if (files.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(files, key = { it }) { path ->
                            AssistChip(
                                onClick = {},
                                label = { Text(path.substringAfterLast('/').substringAfterLast('\\'), maxLines = 1) },
                                leadingIcon = { Icon(Icons.Outlined.AttachFile, contentDescription = null) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The end of a chat's row: what is open there, else when it was last active. */
@Composable
internal fun ChatRowEnd(state: ChatRowState?, time: String?) {
    if (state != null) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusDot(color = state.color, size = 8.dp, pulsing = state == ChatRowState.WORKING)
            Text(state.word, style = MikeType.caption, color = state.color, maxLines = 1)
        }
    } else if (time != null) {
        Text(time, Modifier.padding(start = 12.dp), style = MikeType.caption, color = MikeColors.text3, maxLines = 1)
    }
}

/**
 * A reply that was stopped, or cut off when the app ended, before it was whole. The store keeps
 * what had arrived; without a word under it, half an answer reads as a finished one.
 */
internal fun isCutOff(message: ChatMessage): Boolean =
    message.state.equals("interrupted", ignoreCase = true) && message.text.isNotBlank() && message.text != dev.androidagent.core.STOPPED_REPLY

/**
 * A chat panel that closed with no answer: its title and one line, collapsed
 * and inert. A Hebrew or Arabic title mirrors the row, icon on the right and
 * both lines against it, like the reply beside it. The note stays English:
 * the app ships no translations.
 */
@Composable
private fun ExpiredPanelReceipt(title: String, note: String) {
    val rtl = expiredReceiptRtl(title)
    val align = if (rtl) TextAlign.Right else TextAlign.Left
    Surface(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        shape = MikeShapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    Icons.Outlined.TimerOff,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = align,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        note,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = align,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ApprovalCard(
    approval: EngineEvent.Approval,
    onApproval: (String, Boolean) -> Unit,
    onApproveAlways: (String, dev.androidagent.core.ApprovalScope) -> Unit,
    modifier: Modifier = Modifier,
    /** The subagent that asks, by its title; null for the chat itself. */
    from: String? = null,
) {
    val summary = remember(approval) { approval.summary() }
    NeedsYouCard(
        label = if (from == null) "Needs your approval" else "Subagent · $from",
        modifier = modifier,
        footer = {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onApproval(approval.requestId, false) }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Deny") }
                Button(onClick = { onApproval(approval.requestId, true) }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Allow") }
            }
        },
    ) {
        // Nothing else in the app is assertive: this one blocks the run
        // until the user answers, so it has to interrupt a screen reader.
        Text(
            summary.headline,
            style = MikeType.title,
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Assertive },
        )
        val targetDevice = remember(approval) {
            (approval.details["targetDevice"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
        }
        if (targetDevice != null) Text("Target: $targetDevice", style = MikeType.label)
        var showAll by rememberSaveable(approval.requestId) { mutableStateOf(false) }
        summary.lines.forEach { (label, value) ->
            val long = value.length > APPROVAL_DETAIL_LIMIT
            SelectionContainer {
                Text(
                    "$label: " + if (long && !showAll) value.take(APPROVAL_DETAIL_LIMIT) + "…" else value,
                    style = MikeType.body,
                    color = MikeColors.text2,
                )
            }
            if (long) {
                TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Show less" else "Show all") }
            }
        }
        // Standing permissions only for a send, and only by a tap: a spoken
        // "yes" always answers this one message.
        summary.sendApp?.let { app ->
            summary.sendRecipient?.let { recipient ->
                TextButton(onClick = { onApproveAlways(approval.requestId, dev.androidagent.core.ApprovalScope.CONTACT) }) {
                    Text("Always allow for $recipient")
                }
            }
            TextButton(onClick = { onApproveAlways(approval.requestId, dev.androidagent.core.ApprovalScope.APP) }) {
                Text("Always allow sending in $app")
            }
        }
        Text("Or say “yes” or “no”", style = MikeType.caption, color = MikeColors.text3)
    }
}

@Composable
private fun ActivityDetail(title: String, detail: String, failed: Boolean = false, key: Any = title) {
    var expanded by rememberSaveable(key) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.clickable(enabled = detail.isNotBlank()) { expanded = !expanded }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (failed) Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
            Text(title, color = if (failed) MaterialTheme.colorScheme.error else MikeColors.text3, style = MikeType.caption)
            if (detail.isNotBlank()) Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                if (expanded) "Hide activity details" else "Show activity details", Modifier.size(14.dp), tint = MikeColors.text3)
        }
        if (expanded && detail.isNotBlank()) SelectionContainer {
            Text(detail, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 10.dp))
        }
    }
}

@Composable
private fun ToolCard(card: ToolStatusCard) {
    ActivityDetail(card.title, card.detail, card.state == AgentCardState.ERROR, key = card.id)
}

@Composable
private fun StatusCard(card: AgentStatusCard) {
    ActivityDetail(card.title, card.detail, card.state == AgentCardState.ERROR, key = card.id)
}


/**
 * Something outside a run did not work. It is as small as the words allow and can always be closed.
 * The raw text opens under it, in a height of its own, so the buttons stay in view.
 */
@Composable
private fun ErrorBanner(message: String, onRetry: () -> Unit, onDismiss: () -> Unit) {
    val shown = remember(message) { bannerText(message) }
    var expanded by rememberSaveable(message) { mutableStateOf(false) }
    // A headline too long for the card opens in full under Details, like the raw text.
    var cut by remember(message) { mutableStateOf(false) }
    val detail = shown.detail ?: shown.headline.takeIf { cut }
    val clipboard = LocalClipboardManager.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Assertive },
        shape = MikeShapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (shown.limit) Icons.Outlined.HourglassTop else Icons.Outlined.ErrorOutline, null,
                    tint = if (shown.limit) MikeColors.needs else MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                // The weight is on a plain column: a selection container drops it, and the close button was pushed out.
                Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(shown.headline, style = MikeType.body, fontWeight = FontWeight.Medium, maxLines = 3,
                        overflow = TextOverflow.Ellipsis, onTextLayout = { cut = it.hasVisualOverflow })
                    val next = shown.resetsAt?.let { at -> limitResetNote(at, rememberNow()).replaceFirstChar(Char::uppercase) } ?: shown.next
                    if (next != null) Text(next, style = MikeType.caption, color = muted)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, "Dismiss error", tint = muted, modifier = Modifier.size(18.dp))
                }
            }
            if (shown.canPrepare || detail != null) Row(Modifier.padding(start = 20.dp)) {
                // It sets the engine up again, so it is offered only where that can help.
                if (shown.canPrepare) TextButton(onClick = onRetry) { Text("Try again") }
                if (detail != null) {
                    TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) ChatWords.HIDE_DETAILS else ChatWords.DETAILS) }
                    if (expanded) TextButton(onClick = { clipboard.setText(AnnotatedString(detail)) }) { Text(ChatWords.COPY_DETAILS) }
                }
            }
            if (expanded && detail != null) {
                Box(Modifier.padding(start = 32.dp, end = 12.dp, bottom = 10.dp).heightIn(max = 140.dp).verticalScroll(rememberScrollState())) {
                    SelectionContainer { Text(detail, style = MikeType.caption, color = muted) }
                }
            }
        }
    }
}

@Composable
private fun UpdateBanner(
    info: AppUpdateInfo,
    status: UpdateStatus,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MikeShapes.bubble,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.88f),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Download, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Update available: v${info.latestVersionName}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = "Dismiss update", tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(16.dp))
                }
            }
            if (info.releaseNotes.isNotBlank()) {
                Text(
                    info.releaseNotes.take(150) + if (info.releaseNotes.length > 150) "…" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            when (status) {
                is UpdateStatus.Downloading -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(
                            progress = { status.progress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "Downloading: ${(status.progress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                is UpdateStatus.ReadyToInstall -> {
                    Button(
                        onClick = onInstall,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Install update")
                    }
                }
                else -> {
                    Button(
                        onClick = onDownload,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val sizeStr = if (info.apkSize > 0) " (${info.apkSize / (1024 * 1024)} MB)" else ""
                        Text("Update now$sizeStr")
                    }
                }
            }
        }
    }
}

internal fun formatBytes(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
    bytes < 1024L * 1024L * 1024L -> "${bytes / (1024L * 1024L)} MB"
    else -> "${bytes / (1024L * 1024L * 1024L)} GB"
}
