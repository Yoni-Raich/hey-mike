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

import androidx.compose.ui.semantics.clearAndSetSemantics
import dev.androidagent.app.ui.theme.MikeColors
import dev.androidagent.app.ui.theme.MikeShapes
import dev.androidagent.app.ui.theme.MikeType
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.key
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.androidagent.uilogic.ChatEngines
import dev.androidagent.core.AgentCommand
import dev.androidagent.core.AgentSkill
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LimitPhase
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RunState
import dev.androidagent.core.VoicePhase
import dev.androidagent.core.capabilities
import dev.androidagent.uilogic.RLM
import dev.androidagent.uilogic.RecordingPhase
import dev.androidagent.uilogic.RunMoment
import dev.androidagent.uilogic.rtlLineStarts
import dev.androidagent.uilogic.runClock
import dev.androidagent.uilogic.runLine
import dev.androidagent.uilogic.ComposerAction
import dev.androidagent.uilogic.ChatWords
import dev.androidagent.uilogic.ComposerCommand
import dev.androidagent.uilogic.Delivery
import dev.androidagent.uilogic.brandArgb
import dev.androidagent.uilogic.composerAction
import dev.androidagent.uilogic.contextFill
import dev.androidagent.uilogic.deliveryOf
import dev.androidagent.uilogic.draft
import dev.androidagent.uilogic.draftAfterPicking
import dev.androidagent.uilogic.effectiveEffort
import dev.androidagent.uilogic.effortLabel
import dev.androidagent.uilogic.exactCommand
import dev.androidagent.uilogic.matchRange
import dev.androidagent.uilogic.matches
import dev.androidagent.uilogic.menuQuery
import dev.androidagent.uilogic.runsAtOnce
import dev.androidagent.uilogic.shortModelName
import dev.androidagent.uilogic.withSkill
import kotlinx.coroutines.delay

// The composer: one rounded field and one button that is voice while the
// field is empty, send once there is text, and stop while the agent works.
// Steering a running agent keeps a separate stop beside the send button, so
// Stop is never more than one tap away. Model and reasoning share one chip
// under the field, which opens a sheet.

// The field's outline is what marks it as a field, so it needs 3:1 against
// the black behind it (WCAG 1.4.11); the old #383838 measured 1.8. The chips
// under it carry no outline: a label and a chevron mark them, and only a chip
// that reports a state (Full access, Plan, a limit plan) is tinted.
private val FieldBorder = MikeColors.lineStrong
private val FieldBorderFocused = MikeColors.lineFocus
private val ChipInk = MikeColors.text2
internal val FullAccessInk = MikeColors.full
private val SheetFill = MikeColors.surface
private val OptionFill = MikeColors.raised
private val AttachmentFill = MikeColors.line
private val MutedInk = MikeColors.text3

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AgentComposer(
    state: AgentUiState,
    actions: AgentUiActions,
    // Where the voice button sits, so voice mode can grow out of it.
    onVoiceButtonPlaced: (Offset) -> Unit = {},
) {
    var draft by rememberSaveable(state.activeSessionId) { mutableStateOf("") }
    var editedLocally by rememberSaveable(state.activeSessionId) { mutableStateOf(false) }
    var appliedDraftVersion by rememberSaveable(state.activeSessionId) { mutableStateOf(-1L) }
    // Stored per chat; reading a draft never consumes it.
    val seed = state.activeSessionId?.let(state.composerSeeds::get)
    val draftVersion = state.activeSessionId?.let(state.composerDraftVersions::get) ?: 0L
    LaunchedEffect(state.activeSessionId, seed, draftVersion) {
        // A delayed echo of local typing must never replace newer keystrokes.
        // Explicit incoming drafts still replace the field through their version.
        if (seed != null && (!editedLocally || draftVersion != appliedDraftVersion)) {
            draft = seed
            appliedDraftVersion = draftVersion
        }
    }
    fun updateDraft(text: String) {
        editedLocally = true
        appliedDraftVersion = draftVersion
        draft = text
        state.activeSessionId?.let { actions.onComposerDraftChanged(it, text) }
    }
    var choosingModel by remember { mutableStateOf(false) }
    var choosingPermission by remember { mutableStateOf(false) }
    var showingContext by remember { mutableStateOf(false) }
    var browsing by remember { mutableStateOf(false) }
    // The sheet sends the keyboard away; a skill picked while typing brings it back for the rest of the message.
    var wasTyping by remember { mutableStateOf(false) }
    // A skill picked from the menu rides as a chip until the message is sent.
    var skill by remember(state.activeSessionId) { mutableStateOf<AgentSkill?>(null) }
    var renaming by remember(state.activeSessionId) { mutableStateOf(false) }
    // Steer or queue, for what is typed while this chat runs. Steer again once it is done.
    var chosenDelivery by rememberSaveable(state.activeSessionId) { mutableStateOf(Delivery.STEER) }
    val voiceActive = voiceHere(state)
    // An earlier message is in the field: it is sent in its place, and nothing else can be sent meanwhile.
    val edited = state.activeSessionId?.let(state.editing::get)
    val focus = remember { FocusRequester() }
    LaunchedEffect(state.activeSessionId, edited?.messageId) {
        if (edited != null) { skill = null; renaming = false; focus.requestFocus() }
    }
    val running = remember(state.childAgents, state.activeSessionId) {
        state.activeSessionId?.let { id -> subagentsOf(id, state.childAgents).filter { it.live } }.orEmpty()
    }
    // The same answer that draws the chat's Working line.
    val active = chatRunView(state).statusLine
    LaunchedEffect(active) { if (!active) chosenDelivery = Delivery.STEER }
    val waiting = !active && state.limits.stop?.let {
        it.sessionId == state.activeSessionId && it.phase != LimitPhase.STOPPED
    } == true
    val supportsSteer = state.activeEngine.capabilities.supportsSteer
    // Text typed while a question waits is its answer, whatever was chosen for instructions.
    val answering = active && state.runState.pendingQuestion != null && state.attachments.isEmpty()
    val steerBlocked = !supportsSteer || state.attachments.isNotEmpty() || state.runState.phase == RunPhase.STARTING
    val delivery = deliveryOf(chosenDelivery, state.attachments.isNotEmpty(), state.runState.phase == RunPhase.STARTING, supportsSteer, answering)
    val stopping = state.runState.phase == RunPhase.STOPPING && !voiceActive
    val voiceStopping = state.voiceState.phase == VoicePhase.STOPPING
    val voiceBusy = state.voiceState.phase in setOf(VoicePhase.STARTING, VoicePhase.STOPPING)
    val hasDraft = draft.isNotBlank()
    val loading = state.isLoadingMessages || state.activeSessionId in state.pcChatLoading ||
        state.activeSessionId in state.pcSyncing || state.activeSessionId in state.pcDesktopOpening ||
        (state.activeEngine == EngineKind.CLAUDE && state.activeSessionId in state.pcBusyChats)
    val compacting = state.activeSessionId in state.compacting
    val importing = state.importing[state.activeSessionId] ?: 0
    val canSend = importing == 0 && state.activeSessionId != null && hasDraft && !loading && !stopping && !voiceStopping && !compacting
    // A queued message waits for the run, so it can be left while the run stops.
    val queueDuringSync = waiting && !state.isLoadingMessages &&
        state.activeSessionId !in state.pcChatLoading && state.activeSessionId !in state.pcDesktopOpening
    val canQueue = importing == 0 && state.activeSessionId != null && hasDraft && (!loading || queueDuringSync) &&
        !voiceStopping && !compacting
    // A voice message of this chat, being recorded or waiting to be sent.
    val recording = state.recording?.takeIf { it.sessionId == state.activeSessionId }
    val hold = remember(state.activeSessionId) { HoldState() }
    val action = if (recording != null) ComposerAction.VOICE else composerAction(
        active = active,
        hasDraft = hasDraft,
        runActive = state.runState.active,
        voiceActive = voiceActive,
        voiceAllowed = !state.voiceState.active && ChatEngines.hasVoice(state.activeEngine, codexSignedIn = state.accountStatus?.signedIn == true, geminiVoice = state.geminiVoice),
    ).let { if (edited != null) ComposerAction.SEND else if ((waiting && hasDraft) || (it == ComposerAction.STEER && delivery == Delivery.QUEUE)) ComposerAction.QUEUE else it }
    val runCommand: (ComposerCommand) -> Unit = { command ->
        updateDraft("")
        when (command) {
            ComposerCommand.NEW -> actions.onNewChat()
            ComposerCommand.COMPACT -> actions.onCompact()
            ComposerCommand.PLAN -> actions.onTogglePlanMode()
            ComposerCommand.MODEL -> if (state.availableModels.isEmpty()) actions.onOpenSettings() else choosingModel = true
            ComposerCommand.RENAME -> { skill = null; renaming = true }
            ComposerCommand.STATUS -> actions.onShowStatus()
            ComposerCommand.LIMITS -> actions.onOpenLimitPlan()
        }
    }
    val runEngineCommand: (AgentCommand) -> Unit = { command ->
        skill = null
        renaming = false
        if (command.runsAtOnce()) {
            updateDraft("")
            actions.onSend(command.draft(), emptyList())
        } else updateDraft(command.draft())
    }
    val pickSkill: (AgentSkill) -> Unit = { picked ->
        updateDraft(draftAfterPicking(picked, draft))
        skill = picked
        renaming = false
    }
    val commandEnabled: (ComposerCommand) -> Boolean = { command ->
        if (edited != null) command == ComposerCommand.MODEL && !compacting else when (command) {
            ComposerCommand.COMPACT -> !state.runState.active && !voiceActive && !compacting && state.activeEngine.capabilities.supportsCompact
            ComposerCommand.PLAN -> state.selectedEngine.capabilities.supportsPlanMode || state.planMode
            ComposerCommand.MODEL -> !voiceActive && !compacting
            ComposerCommand.RENAME -> state.activeSessionId != null
            ComposerCommand.LIMITS -> state.activeSessionId != null
            else -> true
        }
    }
    // The engine's commands answer between turns, never inside a running one.
    val engineCommandEnabled = edited == null && !active && !voiceActive && state.activeSessionId != null && !loading &&
        state.activeSessionId !in state.compacting
    val submit: () -> Unit = {
        val text = draft
        val command = if (skill == null && !renaming && edited == null) exactCommand(text.trim()) else null
        when {
            compacting || importing > 0 -> Unit
            renaming -> if (text.isNotEmpty()) {
                state.activeSessionId?.let { actions.onRenameSession(it, text) }
                renaming = false
                updateDraft("")
            }
            command != null -> if (commandEnabled(command)) runCommand(command)
            text.isNotBlank() -> {
                val message = withSkill(skill, text)
                val files = state.attachments
                // Cleared first, so a message that cannot go is put back in the field.
                updateDraft("")
                skill = null
                when {
                    edited != null -> actions.onSend(message, files)
                    waiting -> actions.onQueue(message, files)
                    !active -> actions.onSend(message, files)
                    delivery == Delivery.QUEUE -> actions.onQueue(message, files)
                    else -> actions.onSteer(message)
                }
            }
            else -> Unit
        }
    }
    // A card that waits for an answer and the keyboard leave little room: only the field stays.
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    val typing by remember(density, ime) { derivedStateOf { ime.getBottom(density) > 0 } }
    val tight = typing && (state.runState.pendingQuestion != null || state.runState.pendingApproval != null)
    val query = if (renaming || edited != null) null else menuQuery(draft)
    val menuSkills = remember(query, state.availableSkills) {
        query?.let { q -> state.availableSkills.filter { it.matches(q.text) } }.orEmpty()
    }
    val menuCommands = if (query == null || query.skillsOnly) emptyList() else ComposerCommand.values().filter { it.matches(query.text) }
    val offeredEngineCommands = remember(state.availableCommands) { engineCommands(state) }
    val menuEngineCommands = if (query == null || query.skillsOnly) emptyList() else offeredEngineCommands.filter { it.matches(query.text) }

    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // This chat's own run is shown in the chat, under its last line; only a
        // run somewhere else (another chat, a voice call) is reported here,
        // with its Stop.
        if (state.runState.active && !active) {
            val work = voiceActive && state.voiceBridged
            RunStatusRow(state, actions, showStop = !voiceActive || work, onStop = if (work) actions.onVoiceWorkStop else actions.onStop)
        }
        queueHeading(state)?.let { QueuedTurns(state, it, actions) }
        if (query != null) {
            SlashMenu(
                skills = menuSkills,
                commands = menuCommands,
                engineCommands = menuEngineCommands,
                engineLabel = engineLabel(state.activeEngine),
                engineCommandEnabled = engineCommandEnabled,
                query = query.text,
                commandEnabled = commandEnabled,
                onSkill = pickSkill,
                onCommand = runCommand,
                onEngineCommand = runEngineCommand,
            )
        }

        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        val border by animateColorAsState(if (focused) FieldBorderFocused else FieldBorder, tween(200), label = "composer-border")
        val held = recording?.phase == RecordingPhase.HOLDING
        // The field makes room for the recording, and comes back after it.
        val away by animateFloatAsState(if (recording != null) 1f else 0f, tween(if (recording != null) 100 else 80), label = "composer-field")
        // The held button and its lock stand out of the field, over the chat.
        Box(Modifier.zIndex(1f)) {
        Surface(shape = MikeShapes.sheet, color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, border)) {
            Column {
            // Per chat, so opening another one does not play the row in or out.
            key(state.activeSessionId) {
                // The row keeps its last words while it leaves.
                var shown by remember { mutableStateOf(running) }
                if (running.isNotEmpty()) shown = running
                AnimatedVisibility(visible = edited != null) {
                    Column {
                        EditingEarlier { state.activeSessionId?.let(actions.onCancelEdit) }
                        HorizontalDivider(color = MikeColors.lineRaised)
                    }
                }
                AnimatedVisibility(visible = running.isNotEmpty() && query == null && !tight && edited == null) {
                    Column {
                        RunningSubagents(shown) { actions.onOpenSubagents(state.activeSessionId) }
                        HorizontalDivider(color = MikeColors.lineRaised)
                    }
                }
            }
            if (recording != null && !held) RecordingPanel(recording, actions.recording)
            else Row(Modifier.padding(4.dp), verticalAlignment = Alignment.Bottom) {
                Box(Modifier.weight(1f)) {
                // Kept while the button is held: without the field the keyboard would close and move the button.
                Row(Modifier.graphicsLayer { alpha = 1f - away }.then(if (held) Modifier.clearAndSetSemantics {} else Modifier), verticalAlignment = Alignment.Bottom) {
                // While the chat runs, files go with a queued message.
                AttachMenu(
                    enabled = !voiceActive && state.activeSessionId != null,
                    onPhoto = actions.onAttachPhoto,
                    onCamera = actions.onTakePhoto,
                    onFile = actions.onAttach,
                )
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = 2.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (importing > 0) {
                        Text("Attaching files · $importing left", style = MaterialTheme.typography.labelMedium)
                        androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    if (state.attachments.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(state.attachments, key = { it.id }) { attachment ->
                                AttachmentChip(attachment.name) { actions.onRemoveAttachment(attachment.id) }
                            }
                        }
                    }
                    skill?.let { picked -> SkillChip(picked) { skill = null } }
                    if (renaming) RenameChip { renaming = false; updateDraft("") }
                    MessageField(
                        value = draft,
                        onValueChange = { updateDraft(it) },
                        enabled = state.activeSessionId != null,
                        placeholder = when {
                            edited != null -> "Your message"
                            renaming -> "New name for this chat"
                            skill != null -> "Add details…"
                            waiting -> "Queue after this task…"
                            answering -> "Type your answer…"
                            active -> "Add an instruction…"
                            else -> "Message, or type / for skills"
                        },
                        interaction = interaction,
                        focus = focus,
                    )
                    AnimatedVisibility(visible = (active || waiting) && hasDraft && !renaming && edited == null) {
                        DeliveryChoice(
                            delivery = if (waiting) Delivery.QUEUE else delivery,
                            steerEnabled = !waiting && !steerBlocked && !stopping,
                            canSwitch = !answering,
                            note = when {
                                answering -> "Answers the question"
                                waiting -> "Queued after the current task finishes"
                                state.attachments.isNotEmpty() -> "Files go in a turn of their own"
                                delivery == Delivery.QUEUE -> "Runs after this turn"
                                else -> "Joins this turn"
                            },
                            onChoose = { chosenDelivery = it },
                        )
                    }
                }
                }
                if (held || hold.leaving) RecordingStrip(
                    actions.recording.meter, hold,
                    Modifier.align(Alignment.BottomStart).fillMaxWidth().height(48.dp).graphicsLayer { if (!held) alpha = away },
                )
                }
                if (!waiting && (action == ComposerAction.STEER || action == ComposerAction.QUEUE || edited != null && active)) {
                    ComposerButton(ComposerAction.STOP, enabled = !stopping, onClick = actions.onStop, outlined = true)
                }
                QuickHold {
                ComposerButton(
                    action = action,
                    enabled = when (action) {
                        ComposerAction.VOICE -> state.activeSessionId != null && !loading && !voiceStopping && !compacting
                        ComposerAction.STOP -> !stopping
                        ComposerAction.SEND, ComposerAction.STEER -> canSend && (edited == null || !active && !waiting)
                        ComposerAction.QUEUE -> canQueue
                    },
                    onClick = when (action) {
                        ComposerAction.VOICE -> actions.onVoiceToggle
                        ComposerAction.STOP -> actions.onStop
                        ComposerAction.SEND, ComposerAction.STEER, ComposerAction.QUEUE -> submit
                    },
                    busy = action == ComposerAction.VOICE && voiceBusy,
                    answering = answering,
                    voiceActive = voiceActive,
                    onHold = { beginHold(hold, actions.recording) }.takeIf { action == ComposerAction.VOICE && !voiceActive && !voiceBusy && recording == null },
                    modifier = Modifier.onGloballyPositioned { onVoiceButtonPlaced(it.boundsInRoot().center) }.followHold(hold, actions.recording)
                        // The grown button is drawn in its place.
                        .alpha(if (held || hold.leaving && action == ComposerAction.VOICE) 0f else 1f),
                )
                }
            }
            }
        }
        if (held || hold.ended != null) HeldMicrophone(hold, held, button = action == ComposerAction.VOICE)
        var hint by remember(hold) { mutableStateOf(false) }
        LaunchedEffect(hold, hold.tooShort) {
            hint = hold.tooShort > 0
            delay(2_500)
            hint = false
        }
        if (hint && recording == null) HoldHint()
        }
        if (!tight) FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SkillsChip(enabled = state.activeSessionId != null && !voiceActive) {
                wasTyping = typing
                browsing = true
            }
            // The menu hangs off the chip it was opened from, and opens above it.
            Box {
                // While the chat runs, the pick is for the next message; the running turn keeps its model.
                ModelChip(state, enabled = !voiceActive && !compacting, next = active && state.nextModelPicked) {
                    if (state.availableModels.isEmpty()) actions.onOpenSettings() else choosingModel = true
                }
                ModelMenu(state, actions, expanded = choosingModel, onDismiss = { choosingModel = false }, forNextMessage = active)
            }
            Box {
                PermissionChip(state.fullAccess, enabled = state.activeSessionId != null) { choosingPermission = true }
                PermissionMenu(
                    fullAccess = state.fullAccess,
                    expanded = choosingPermission,
                    onDismiss = { choosingPermission = false },
                    onChoose = actions.onFullAccessChanged,
                )
            }
            if (state.planMode) PlanChip(onClick = actions.onTogglePlanMode)
            if (state.limits.plan.active || state.limits.stop?.phase == LimitPhase.WAITING) {
                LimitChip(state.limits, actions.onOpenLimitPlan)
            }
            contextFill(state.tokenUsage)?.let { fill ->
                // The details hang off the chip, as the model menu does.
                Box {
                    ContextChip(fill, onClick = { showingContext = true })
                    ContextMenu(
                        fill = fill,
                        usage = state.tokenUsage,
                        canCompact = commandEnabled(ComposerCommand.COMPACT),
                        expanded = showingContext,
                        onDismiss = { showingContext = false },
                        onCompact = actions.onCompact,
                    )
                }
            }
        }
    }
    if (state.isLimitPlanOpen) LimitPlanSheet(state.limits, actions.onSaveLimitPlan, actions.onCloseLimitPlan)
    if (browsing) {
        SkillsSheet(
            skills = state.availableSkills,
            engineCommands = offeredEngineCommands,
            engineLabel = engineLabel(state.activeEngine),
            engineCommandEnabled = engineCommandEnabled,
            loading = state.isLoadingSkills,
            failed = state.skillsFailed,
            onReload = actions.onReloadSkills,
            commandEnabled = commandEnabled,
            onSkill = { pickSkill(it); if (wasTyping) focus.requestFocus() },
            onCommand = runCommand,
            onEngineCommand = runEngineCommand,
            onDismiss = { browsing = false },
        )
    }
}

@Composable
private fun MessageField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    placeholder: String,
    interaction: MutableInteractionSource,
    focus: FocusRequester,
) {
    // Text that was not typed here (a draft, an earlier message) is continued at its end.
    var typed by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    val field = if (typed.text == value) typed else TextFieldValue(value, TextRange(value.length))
    val style = MikeType.bodyLg.copy(
        color = MaterialTheme.colorScheme.onSurface,
        // Each line takes its own direction, as in the chat; RtlLines makes
        // any line with a Hebrew letter read right to left.
        textDirection = TextDirection.Content,
    )
    BasicTextField(
        value = field,
        onValueChange = { typed = it; if (it.text != value) onValueChange(it.text) },
        enabled = enabled,
        textStyle = style,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
        minLines = 1,
        maxLines = 6,
        interactionSource = interaction,
        visualTransformation = RtlLines,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focus)
            .semantics { contentDescription = "Message input" },
        decorationBox = { input ->
            // Full width, and handed down to the text itself: a Box otherwise
            // lets the text shrink to its own width, so a right-to-left line
            // would end mid-field instead of at the field's edge.
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart, propagateMinConstraints = true) {
                if (value.isEmpty()) {
                    Text(
                        placeholder,
                        style = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant, textDirection = TextDirection.Content),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                input()
            }
        },
    )
}

/** The top line of the field while an earlier message is in it: what sending will do, and the way out. */
@Composable
private fun EditingEarlier(onCancel: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 18.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(PulseIcons.Edit, contentDescription = null, modifier = Modifier.size(18.dp), tint = MikeColors.text2)
        Column(Modifier.weight(1f)) {
            Text(ChatWords.EDITING, style = MikeType.body, color = MikeColors.text)
            Text(ChatWords.EDITING_NOTE, style = MikeType.caption, color = MikeColors.text2)
        }
        IconButton(onClick = onCancel) {
            Icon(PulseIcons.Close, ChatWords.CANCEL_EDITING, Modifier.size(18.dp), tint = MikeColors.text2)
        }
    }
}

/**
 * Shows a right-to-left mark before each line that holds a Hebrew or Arabic
 * letter, so the line lays out right to left, without changing the draft.
 */
private object RtlLines : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val marks = rtlLineStarts(text.text)
        if (marks.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val shown = buildAnnotatedString {
            var from = 0
            for (at in marks) {
                append(text.subSequence(from, at))
                append(RLM)
                from = at
            }
            append(text.subSequence(from, text.length))
        }
        val mapping = object : OffsetMapping {
            // A caret at the start of a marked line sits after its mark.
            override fun originalToTransformed(offset: Int): Int = offset + marks.count { it <= offset }

            override fun transformedToOriginal(offset: Int): Int {
                val passed = marks.withIndex().count { (index, at) -> at + index < offset }
                return (offset - passed).coerceIn(0, text.length)
            }
        }
        return TransformedText(shown, mapping)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ComposerButton(
    action: ComposerAction,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    outlined: Boolean = false,
    busy: Boolean = false,
    voiceActive: Boolean = false,
    answering: Boolean = false,
    /** A long press, on the voice button only. */
    onHold: (() -> Unit)? = null,
) {
    val voice = action == ComposerAction.VOICE
    val fill by animateColorAsState(
        when {
            outlined -> Color.Transparent
            !enabled -> MikeColors.lineRaised
            voice -> VoiceButtonBlue
            else -> MikeColors.primary
        },
        tween(220),
        label = "composer-button-fill",
    )
    val ink by animateColorAsState(
        when {
            !enabled -> MikeColors.text3
            outlined || voice -> MikeColors.primary
            else -> MikeColors.onPrimary
        },
        tween(220),
        label = "composer-button-ink",
    )
    val description = when (action) {
        ComposerAction.VOICE -> if (voiceActive) "End voice conversation" else "Start voice conversation"
        ComposerAction.SEND -> "Send message"
        ComposerAction.STEER -> if (answering) "Send answer" else "Steer agent"
        ComposerAction.QUEUE -> "Queue message"
        ComposerAction.STOP -> "Stop agent"
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = 24.dp),
                enabled = enabled,
                role = Role.Button,
                onLongClickLabel = "Record a voice message".takeIf { onHold != null },
                onLongClick = onHold,
                onClick = onClick,
            )
            .padding(4.dp)
            .then(if (outlined) Modifier.border(1.dp, if (enabled) FieldBorderFocused else MikeColors.lineRaised, CircleShape) else Modifier)
            .background(fill, CircleShape)
            .semantics { contentDescription = description },
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
        } else {
            AnimatedContent(
                targetState = action,
                transitionSpec = {
                    (fadeIn(tween(160)) + scaleIn(tween(200), initialScale = 0.6f)) togetherWith
                        (fadeOut(tween(120)) + scaleOut(tween(160), targetScale = 0.6f))
                },
                label = "composer-button-icon",
            ) { shown ->
                Icon(
                    imageVector = when (shown) {
                        ComposerAction.VOICE -> PulseIcons.Voice
                        ComposerAction.STOP -> PulseIcons.Stop
                        ComposerAction.SEND, ComposerAction.STEER -> if (outlined) PulseIcons.Send else PulseIcons.SendOnLight
                        ComposerAction.QUEUE -> PulseIcons.PlaylistAdd
                    },
                    contentDescription = null,
                    tint = when {
                        !enabled || shown == ComposerAction.STOP || shown == ComposerAction.QUEUE -> ink
                        else -> Color.Unspecified
                    },
                    modifier = if (shown == ComposerAction.STOP) Modifier.size(20.dp) else Modifier,
                )
            }
        }
    }
}

@Composable
internal fun RunStatusRow(state: AgentUiState, actions: AgentUiActions, showStop: Boolean, onStop: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RunStatusLine(state.runState, Modifier.weight(1f))
            if (showStop) TextButton(onClick = onStop) { Text("Stop active task") }
        }
        ScreenInUse(state.runState, state.sessions, actions.onUseScreen)
    }
}

/** While the run's call waits for the screen: the chat that has it, and the button that takes it from there. */
@Composable
internal fun ScreenInUse(runState: RunState, sessions: List<dev.androidagent.core.ChatSession>, onUseScreen: (String) -> Unit) {
    val holder = runState.waitingFor ?: return
    val waiting = runState.sessionId ?: return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            ChatWords.screenUsedBy(sessions.firstOrNull { it.id == holder }?.title),
            Modifier.weight(1f).padding(start = 32.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MikeType.caption, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        TextButton(onClick = { onUseScreen(waiting) }) { Text(ChatWords.USE_SCREEN) }
    }
}

/** The agent's orb, what it is doing and for how long. [writing]: its reply is being written right above. */
@Composable
internal fun RunStatusLine(runState: RunState, modifier: Modifier = Modifier, writing: Boolean = false) {
    Row(
        modifier.heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AgentOrb(Modifier.size(24.dp), phase = runState.phase, controlling = runState.controlling)
        Text(
            runStatusText(runState, writing),
            // Only the words are read out when they change: the clock beside them changes each second.
            Modifier.weight(1f, fill = false).semantics { liveRegion = LiveRegionMode.Polite },
            style = MikeType.body,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        runState.startedAt?.let { RunClock(it) }
    }
}

/** The run's time. It ticks alone, so nothing around it is drawn again each second. */
@Composable
private fun RunClock(startedAt: Long) {
    var now by remember(startedAt) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startedAt) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000 - (now - startedAt).mod(1_000L))
        }
    }
    Text(
        runClock(now - startedAt), Modifier.clearAndSetSemantics { },
        style = MikeType.caption, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
    )
}

private fun runStatusText(runState: RunState, writing: Boolean): String = runLine(
    when (runState.phase) {
        RunPhase.STARTING -> RunMoment.STARTING
        RunPhase.STOPPING -> RunMoment.STOPPING
        else -> RunMoment.WORKING
    },
    runState.status, writing,
)

/**
 * Steer or queue, under what is typed while the chat runs: one muted line
 * that says where the message goes, and the other way as its only action.
 * The send button's icon follows the choice. Files, a turn still starting and
 * an engine that cannot steer always queue, so then only the reason shows.
 * A two-option toggle with a white segment repeated the send button's white
 * and offered a dead Steer on engines that never steer.
 */
@Composable
private fun DeliveryChoice(delivery: Delivery, steerEnabled: Boolean, canSwitch: Boolean, note: String, onChoose: (Delivery) -> Unit) {
    val switchTo = when {
        !canSwitch -> null
        delivery == Delivery.STEER -> Delivery.QUEUE
        steerEnabled -> Delivery.STEER
        else -> null
    }
    Row(
        Modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The field is narrow beside Stop and Send: the note gives way, the action does not.
        Text(note, Modifier.weight(1f, fill = false), style = MikeType.caption, color = MutedInk, maxLines = 3, overflow = TextOverflow.Ellipsis)
        switchTo?.let { other ->
            Text(" · ", style = MikeType.caption, color = MutedInk)
            Text(
                if (other == Delivery.QUEUE) "Queue instead" else "Steer instead",
                Modifier
                    .clip(MikeShapes.small)
                    .clickable(role = Role.Button) { onChoose(other) }
                    .heightIn(min = 32.dp)
                    .wrapContentHeight(Alignment.CenterVertically)
                    .padding(horizontal = 4.dp),
                style = MikeType.caption,
                fontWeight = FontWeight.Medium,
                color = ChipInk,
                maxLines = 1,
            )
        }
    }
}

/** "Opus 4.7 · High · 2 pictures": what a queued message will run with. */
internal fun queuedTurnDetail(state: AgentUiState, turn: dev.androidagent.core.QueuedTurn): String = buildList {
    if (turn.afterLimit) add("After this task finishes")
    turn.model?.let { add(displayModelName(state, it) ?: shortModelName(it)) }
    turn.effort?.let { add(effortLabel(it)) }
    if (turn.planMode) add("Plan")
    if (turn.recording != null) add("Voice message")
    val pictures = turn.imagePaths.size
    if (pictures > 0) add(if (pictures == 1) "1 picture" else "$pictures pictures")
}.joinToString(" · ")

/** The words over the open chat's queue, and whether they tell of a hold that Resume ends. */
internal data class QueueHeading(val title: String, val held: Boolean)

/** Null when nothing waits in the open chat. Another chat's messages are a state on its row in the list. */
internal fun queueHeading(state: AgentUiState): QueueHeading? {
    val here = state.queuedTurns.count { it.sessionId == state.activeSessionId }
    if (here == 0) return null
    val hold = state.queueHolds[state.activeSessionId]
    val title = when (hold) {
        dev.androidagent.core.QueueHold.STOPPED -> "Held by Stop"
        dev.androidagent.core.QueueHold.RESTARTED -> "Waiting since Mike restarted"
        null -> "Up next"
    } + if (here > 1) " · $here" else ""
    return QueueHeading(title, hold != null)
}

/**
 * The open chat's queued messages, in the order they will run, each with its
 * model and a cancel. A section on the canvas, not a bordered card; the prompts
 * are a shade dimmer than sent messages, as they are not sent yet. A held queue
 * is the one state marked, in amber.
 */
@Composable
private fun QueuedTurns(state: AgentUiState, heading: QueueHeading, actions: AgentUiActions) {
    val here = state.queuedTurns.filter { it.sessionId == state.activeSessionId }
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 0.dp)) {
        Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                heading.title,
                Modifier.weight(1f).semantics { heading() },
                style = MikeType.body,
                fontWeight = FontWeight.Medium,
                color = if (heading.held) SkillsAccent else MutedInk,
            )
            if (heading.held) TextButton(onClick = actions.onResumeQueue) { Text("Resume queue", style = MikeType.body, color = ChipInk) }
        }
        Column(Modifier.heightIn(max = 176.dp).verticalScroll(rememberScrollState())) {
            here.forEachIndexed { index, queued -> QueuedTurnRow(index + 1, queued, queuedTurnDetail(state, queued)) {
                actions.onCancelQueued(queued.id)
            } }
        }
    }
}

@Composable
private fun QueuedTurnRow(position: Int, turn: dev.androidagent.core.QueuedTurn, detail: String, onCancel: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$position", Modifier.width(16.dp), style = MikeType.body, fontWeight = FontWeight.Medium, color = MutedInk)
        Column(Modifier.weight(1f).padding(start = 6.dp, end = 4.dp)) {
            Text(
                (turn.displayPrompt ?: turn.prompt).lineSequence().firstOrNull { it.isNotBlank() }
                    ?: if (turn.sendRecording) dev.androidagent.core.VoiceNotes.TITLE else "",
                style = MikeType.body,
                color = ChipInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail.isNotEmpty()) {
                Text(detail, style = MikeType.caption, color = MutedInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = onCancel, modifier = Modifier.size(48.dp)) {
            Icon(PulseIcons.Close, contentDescription = "Cancel task", modifier = Modifier.size(18.dp), tint = MutedInk)
        }
    }
}

private val MenuBorder = MikeColors.line
private val TileInk = MikeColors.text
private val TagInk = MikeColors.text3
private val NoteRule = MikeColors.raised
private val SkillsAccent = MikeColors.needs
private val PlanBorder = MikeColors.accent.copy(alpha = 0.4f)
private val SkillFallback = MikeColors.text2

private fun AgentSkill.brand(): Color = brandArgb(brandColor)?.let(::Color) ?: SkillFallback

/** The list a leading `/` (skills and commands) or `$` (skills only) opens above the field. */
@Composable
private fun SlashMenu(
    skills: List<AgentSkill>,
    commands: List<ComposerCommand>,
    engineCommands: List<AgentCommand>,
    engineLabel: String,
    engineCommandEnabled: Boolean,
    query: String,
    commandEnabled: (ComposerCommand) -> Boolean,
    onSkill: (AgentSkill) -> Unit,
    onCommand: (ComposerCommand) -> Unit,
    onEngineCommand: (AgentCommand) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Skills and commands list" },
        shape = MikeShapes.bubble,
        color = SheetFill,
        border = BorderStroke(1.dp, MenuBorder),
        shadowElevation = 8.dp,
    ) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 336.dp), contentPadding = PaddingValues(top = 2.dp, bottom = 8.dp)) {
            menuItems(
                skills, commands, engineCommands, engineLabel, engineCommandEnabled, query, commandEnabled, onSkill, onCommand, onEngineCommand,
                empty = "Nothing matches. Keep typing to send it as a message.",
            )
        }
    }
}

private fun LazyListScope.menuItems(
    skills: List<AgentSkill>,
    commands: List<ComposerCommand>,
    engineCommands: List<AgentCommand>,
    engineLabel: String,
    engineCommandEnabled: Boolean,
    query: String,
    commandEnabled: (ComposerCommand) -> Boolean,
    onSkill: (AgentSkill) -> Unit,
    onCommand: (ComposerCommand) -> Unit,
    onEngineCommand: (AgentCommand) -> Unit,
    empty: String,
) {
    if (skills.isNotEmpty()) {
        item(key = "skills-label") { MenuLabel("Skills") }
        items(skills, key = { "skill:${it.path}" }) { skill ->
            MenuRow(
                title = skill.label,
                query = query,
                description = skill.summary,
                tag = if (skill.scope.equals("system", ignoreCase = true)) "System" else "",
                enabled = true,
                onClick = { onSkill(skill) },
            )
        }
    }
    if (commands.isNotEmpty()) {
        item(key = "commands-label") { MenuLabel("Commands") }
        items(commands, key = { "command:${it.id}" }) { command ->
            MenuRow(
                title = command.label,
                query = query,
                description = command.description,
                tag = "/${command.id}",
                enabled = commandEnabled(command),
                onClick = { onCommand(command) },
            )
        }
    }
    if (engineCommands.isNotEmpty()) {
        item(key = "engine-commands-label") { MenuLabel(engineLabel) }
        items(engineCommands, key = { "engine-command:${it.name}" }) { command ->
            MenuRow(
                title = "/${command.name}",
                query = query,
                description = command.description,
                tag = command.argumentHint,
                enabled = engineCommandEnabled,
                onClick = { onEngineCommand(command) },
            )
        }
    }
    if (skills.isEmpty() && commands.isEmpty() && engineCommands.isEmpty()) {
        item(key = "empty") { Text(empty, Modifier.padding(16.dp), style = MikeType.body, color = MutedInk) }
    }
}

@Composable
private fun MenuLabel(text: String) {
    // Sentence case, the same heading as the app's sheets.
    Text(
        text,
        style = MikeType.body,
        fontWeight = FontWeight.Medium,
        color = MutedInk,
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

@Composable
private fun MenuRow(
    title: String,
    query: String,
    description: String,
    tag: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.secondary
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Text only, on the headings' column. The tiles were a column of
        // grey initials (A, A, A, B, C) that told nothing the name did not.
        Column(Modifier.weight(1f)) {
            Text(
                buildAnnotatedString {
                    val hit = matchRange(title, query)
                    if (hit == null) append(title) else {
                        append(title.substring(0, hit.first))
                        withStyle(SpanStyle(color = accent)) { append(title.substring(hit.first, hit.last + 1)) }
                        append(title.substring(hit.last + 1))
                    }
                },
                style = MikeType.bodyLg,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (description.isNotBlank()) {
                Text(description, style = MikeType.caption, color = MutedInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // An engine's argument hint can be a whole line of options; it must not squeeze the name.
        if (tag.isNotEmpty()) Text(tag, Modifier.widthIn(max = 110.dp), style = MikeType.caption, color = TagInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The menu heading for the commands the chat's own engine lists. */
private fun engineLabel(engine: EngineKind): String = when (engine) {
    EngineKind.CODEX -> "Codex commands"
    EngineKind.CLAUDE -> "Claude Code commands"
    EngineKind.ANTIGRAVITY -> "Antigravity commands"
}

@Composable
internal fun SkillsFailed(onReload: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text("Some skills or commands could not be loaded.", Modifier.weight(1f), style = MikeType.body, color = MutedInk)
    TextButton(onClick = onReload) { Text("Try again") }
}

/** Every skill and command, with search; opened from the Skills chip. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SkillsSheet(
    skills: List<AgentSkill>,
    engineCommands: List<AgentCommand>,
    engineLabel: String,
    engineCommandEnabled: Boolean,
    loading: Boolean,
    failed: Boolean,
    onReload: () -> Unit,
    commandEnabled: (ComposerCommand) -> Boolean,
    onSkill: (AgentSkill) -> Unit,
    onCommand: (ComposerCommand) -> Unit,
    onEngineCommand: (AgentCommand) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val after = pickAfterClosing(sheet, onDismiss)
    var search by remember { mutableStateOf("") }
    val query = search.trim()
    MikeSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = SheetFill) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchField(search, { search = it }, Modifier.padding(horizontal = 16.dp))
            if (failed && !loading && query.isEmpty()) SkillsFailed(onReload)
            else if (skills.isEmpty() && query.isEmpty()) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (loading) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        if (loading) "Loading skills…" else "No skills in this chat yet. Skills you add for this chat's agent show up here.",
                        style = MikeType.body,
                        color = MutedInk,
                    )
                }
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                menuItems(
                    skills = skills.filter { it.matches(query) },
                    commands = ComposerCommand.values().filter { it.matches(query) },
                    engineCommands = engineCommands.filter { it.matches(query) },
                    engineLabel = engineLabel,
                    engineCommandEnabled = engineCommandEnabled,
                    query = query,
                    commandEnabled = commandEnabled,
                    onSkill = { after { onSkill(it) } },
                    onCommand = { after { onCommand(it) } },
                    onEngineCommand = { after { onEngineCommand(it) } },
                    empty = "Nothing matches your search.",
                )
            }
        }
    }
}

@Composable
private fun SearchField(value: String, onValueChange: (String) -> Unit, modifier: Modifier) {
    val style = MikeType.bodyLg.copy(color = MaterialTheme.colorScheme.onSurface)
    Surface(modifier.fillMaxWidth(), shape = MikeShapes.sheet, color = OptionFill) {
        Row(
            Modifier.heightIn(min = 46.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(PulseIcons.Search, contentDescription = null, modifier = Modifier.size(18.dp), tint = MutedInk)
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = style,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.weight(1f).semantics { contentDescription = "Search skills and commands" },
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) Text("Search skills and commands", style = style.copy(color = MutedInk))
                        field()
                    }
                },
            )
        }
    }
}

@Composable
private fun SkillsChip(enabled: Boolean, onClick: () -> Unit) {
    val ink = if (enabled) ChipInk else MikeColors.text3
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MikeShapes.large,
        color = Color.Transparent,
        modifier = Modifier.semantics { contentDescription = "Skills and commands" },
    ) {
        Row(
            Modifier.heightIn(min = 32.dp).padding(start = 9.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Amber in this row means Full access; Skills at rest stays neutral.
            Icon(PulseIcons.Sparkle, contentDescription = null, modifier = Modifier.size(16.dp), tint = if (enabled) ChipInk else MikeColors.text3)
            Text("Skills", style = MikeType.caption, fontWeight = FontWeight.Medium, color = ink, maxLines = 1)
        }
    }
}

@Composable
private fun PlanChip(onClick: () -> Unit) {
    val teal = MaterialTheme.colorScheme.secondary
    Surface(
        onClick = onClick,
        shape = MikeShapes.large,
        color = teal.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, PlanBorder),
        modifier = Modifier.semantics { contentDescription = "Turn plan mode off" },
    ) {
        Row(
            Modifier.heightIn(min = 32.dp).padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(PulseIcons.Checklist, contentDescription = null, modifier = Modifier.size(16.dp), tint = teal)
            Text("Plan", style = MikeType.caption, fontWeight = FontWeight.Medium, color = teal, maxLines = 1)
            Icon(PulseIcons.Close, contentDescription = null, modifier = Modifier.size(12.dp), tint = teal)
        }
    }
}

@Composable
private fun SkillChip(skill: AgentSkill, onRemove: () -> Unit) {
    val brand = skill.brand()
    TokenChip(skill.label, brand, brand.copy(alpha = 0.12f), PulseIcons.Sparkle, "Remove ${skill.label}", onRemove)
}

@Composable
private fun RenameChip(onCancel: () -> Unit) {
    TokenChip("Rename chat", TileInk, AttachmentFill, PulseIcons.Rename, "Cancel rename", onCancel)
}

@Composable
private fun TokenChip(label: String, ink: Color, fill: Color, icon: ImageVector, removeLabel: String, onRemove: () -> Unit) {
    Surface(shape = MikeShapes.medium, color = fill) {
        Row(
            Modifier.heightIn(min = 32.dp).padding(start = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = ink)
            Text(
                label,
                style = MikeType.body,
                fontWeight = FontWeight.Medium,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 200.dp),
            )
            IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
                Icon(PulseIcons.Close, removeLabel, Modifier.size(14.dp), tint = ink)
            }
        }
    }
}

/** A line in the chat recording what a command did, between two rules. */
@Composable
internal fun CommandNote(text: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HorizontalDivider(Modifier.weight(1f), color = NoteRule)
        Text(
            text,
            style = MikeType.body,
            color = MutedInk,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 300.dp),
        )
        HorizontalDivider(Modifier.weight(1f), color = NoteRule)
    }
}

/**
 * The plus opens "Add context": the three things worth attaching as three
 * equal choices, each with its picture, in a sheet like the app's other sheets.
 * A single "Attach file" button sent everyone through the system file browser,
 * where a photo from the gallery is three taps deep and the camera is not
 * offered at all.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AttachMenu(enabled: Boolean, onPhoto: () -> Unit, onCamera: () -> Unit, onFile: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, enabled = enabled) {
        Icon(PulseIcons.Add, "Add a photo, video or file",
            tint = if (enabled) Color.Unspecified else LocalContentColor.current)
    }
    if (!open) return
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val after = pickAfterClosing(sheet) { open = false }
    MikeSheet(onDismissRequest = { open = false }, sheetState = sheet, containerColor = SheetFill) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // The handle and the scrim already close the sheet, so no X.
            Text(
                "Add context",
                Modifier.padding(start = 4.dp).semantics { heading() },
                style = MikeType.titleLg,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            AttachmentChoices(
                onCamera = { after(onCamera) },
                onPhoto = { after(onPhoto) },
                onFile = { after(onFile) },
            )
        }
    }
}

@Composable
internal fun AttachmentChoices(onCamera: () -> Unit, onPhoto: () -> Unit, onFile: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AttachTile("Camera", PulseIcons.Camera, Modifier.weight(1f), onCamera)
        AttachTile("Media", PulseIcons.Media, Modifier.weight(1f), onPhoto)
        AttachTile("Files", PulseIcons.Files, Modifier.weight(1f), onFile)
    }
}

@Composable
private fun AttachTile(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    // A round icon and its name, as in the system share sheet; no outlined box.
    Surface(
        onClick = onClick,
        shape = MikeShapes.bubble,
        color = Color.Transparent,
        modifier = modifier.heightIn(min = 104.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        ) {
            Box(Modifier.size(60.dp).background(OptionFill, CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(26.dp), tint = Color.Unspecified)
            }
            Text(label, style = MikeType.bodyLg, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        }
    }
}

@Composable
private fun AttachmentChip(name: String, onRemove: () -> Unit) {
    Surface(shape = MikeShapes.medium, color = AttachmentFill) {
        Row(
            Modifier.heightIn(min = 36.dp).padding(start = 12.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(PulseIcons.Attach, contentDescription = null, modifier = Modifier.size(16.dp), tint = ChipInk)
            Text(
                name,
                style = MikeType.body,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 180.dp),
            )
            IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
                Icon(PulseIcons.Close, "Remove $name", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** What Mike may do without asking, in this chat. Amber while it is everything. */
@Composable
private fun PermissionChip(fullAccess: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val ink = if (!enabled) MikeColors.text3 else if (fullAccess) FullAccessInk else ChipInk
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MikeShapes.large,
        color = if (fullAccess && enabled) FullAccessInk.copy(alpha = 0.12f) else Color.Transparent,
        border = if (fullAccess && enabled) BorderStroke(1.dp, FullAccessInk.copy(alpha = 0.7f)) else null,
        modifier = Modifier.semantics {
            contentDescription = "Permissions: " + if (fullAccess) "full access" else "ask first"
        },
    ) {
        Row(
            Modifier.heightIn(min = 32.dp).padding(start = 10.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                if (fullAccess) PulseIcons.LockOpen else PulseIcons.Lock,
                contentDescription = null, modifier = Modifier.size(14.dp), tint = ink,
            )
            Text(
                if (fullAccess) "Full access" else "Ask",
                style = MikeType.caption, fontWeight = FontWeight.Medium, color = ink, maxLines = 1,
            )
            Icon(PulseIcons.ExpandMore, contentDescription = null, modifier = Modifier.size(16.dp), tint = ink)
        }
    }
}

@Composable
private fun ModelChip(state: AgentUiState, enabled: Boolean, next: Boolean = false, onClick: () -> Unit) {
    val ink = if (enabled) ChipInk else MikeColors.text3
    // "6 Luna Extra High": the model in bold, then the level it will run at.
    // "Next" in front when it was changed during the run, for the message after it.
    val effort = effectiveEffort(
        state.modelCatalog.firstOrNull { it.id == state.selectedModel && it.engine == state.selectedEngine }
            ?: state.modelCatalog.firstOrNull { it.id == state.selectedModel },
        state.selectedReasoningEffort,
    )
    val label = state.selectedModel?.let { id ->
        buildAnnotatedString {
            if (next) withStyle(SpanStyle(color = ChipInk, fontWeight = FontWeight.SemiBold)) { append("Next  ") }
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(displayModelName(state, id) ?: shortModelName(id)) }
            effort?.let { append(" " + effortLabel(it)) }
        }
    } ?: AnnotatedString("Choose model")
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MikeShapes.large,
        color = Color.Transparent,
        modifier = Modifier.semantics { contentDescription = "Choose model and reasoning" },
    ) {
        Row(
            Modifier.heightIn(min = 32.dp).padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                label,
                style = MikeType.caption,
                fontWeight = FontWeight.Medium,
                color = ink,
                // Two lines, for large text: the model's name is the point of the chip.
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp),
            )
            Icon(PulseIcons.ExpandMore, contentDescription = null, modifier = Modifier.size(16.dp), tint = ink)
        }
    }
}
