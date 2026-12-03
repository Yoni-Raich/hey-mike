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

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.androidagent.app.ChatEngines
import dev.androidagent.core.AgentCommand
import dev.androidagent.core.AgentSkill
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LimitPhase
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RunState
import dev.androidagent.core.VoicePhase
import dev.androidagent.core.capabilities

// The composer: one rounded field and one button that is voice while the
// field is empty, send once there is text, and stop while the agent works.
// Steering a running agent keeps a separate stop beside the send button, so
// Stop is never more than one tap away. Model and reasoning share one chip
// under the field, which opens a sheet.

// The field's outline is what marks it as a field, so it needs 3:1 against
// the black behind it (WCAG 1.4.11); the old #383838 measured 1.8. The chips
// under it carry no outline: a label and a chevron mark them, and only a chip
// that reports a state (Full access, Plan, a limit plan) is tinted.
private val FieldBorder = Color(0xFF5C5C5C)
private val FieldBorderFocused = Color(0xFF9A9A9A)
private val ChipBorder = Color(0xFF5C5C5C)
private val ChipInk = Color(0xFFCFCFCF)
internal val FullAccessInk = Color(0xFFF2B34C)
private val SheetFill = Color(0xFF1B1B1B)
private val OptionFill = Color(0xFF252525)
private val AttachmentFill = Color(0xFF2A2A2A)
private val MutedInk = Color(0xFF8F8F8F)

internal enum class ComposerAction { VOICE, SEND, STEER, QUEUE, STOP }

/**
 * Where a message typed while the chat runs goes: into the running turn now
 * (steer), or into the queue as the next turn of its own.
 */
internal enum class Delivery { STEER, QUEUE }

/**
 * The delivery a message typed while the chat runs actually gets. Files only
 * travel in a turn of their own, and a turn still starting cannot take an
 * instruction yet, so both queue whatever was chosen.
 */
internal fun deliveryOf(chosen: Delivery, hasAttachments: Boolean, starting: Boolean, supportsSteer: Boolean = true): Delivery =
    if (hasAttachments || starting || !supportsSteer) Delivery.QUEUE else chosen

/**
 * The composer's main button. Voice when idle, except in a chat whose engine
 * has no voice: there the button stays Send, disabled until there is text.
 */
internal fun composerAction(active: Boolean, hasDraft: Boolean, runActive: Boolean, voiceActive: Boolean, voiceAllowed: Boolean): ComposerAction = when {
    active && hasDraft -> ComposerAction.STEER
    active -> ComposerAction.STOP
    hasDraft -> ComposerAction.SEND
    voiceActive -> ComposerAction.VOICE
    !runActive && voiceAllowed -> ComposerAction.VOICE
    // Another chat is running, or this chat has no voice; a message typed
    // here is sent, or waits for that chat.
    else -> ComposerAction.SEND
}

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
    // A skill picked from the menu rides as a chip until the message is sent.
    var skill by remember(state.activeSessionId) { mutableStateOf<AgentSkill?>(null) }
    var renaming by remember(state.activeSessionId) { mutableStateOf(false) }
    // Steer or queue, for what is typed while this chat runs. Steer again once it is done.
    var chosenDelivery by rememberSaveable(state.activeSessionId) { mutableStateOf(Delivery.STEER) }
    val voiceActive = voiceHere(state)
    // The same answer that draws the chat's Working line.
    val active = chatRunView(state).statusLine
    LaunchedEffect(active) { if (!active) chosenDelivery = Delivery.STEER }
    val supportsSteer = state.activeEngine.capabilities.supportsSteer
    val steerBlocked = !supportsSteer || state.attachments.isNotEmpty() || state.runState.phase == RunPhase.STARTING
    val delivery = deliveryOf(chosenDelivery, state.attachments.isNotEmpty(), state.runState.phase == RunPhase.STARTING, supportsSteer)
    val stopping = state.runState.phase == RunPhase.STOPPING && !voiceActive
    val voiceStopping = state.voiceState.phase == VoicePhase.STOPPING
    val voiceBusy = state.voiceState.phase in setOf(VoicePhase.STARTING, VoicePhase.STOPPING)
    val hasDraft = draft.isNotBlank()
    val loading = state.isLoadingMessages || state.activeSessionId in state.pcChatLoading ||
        state.activeSessionId in state.pcSyncing || state.activeSessionId in state.pcDesktopOpening ||
        (state.activeEngine == EngineKind.CLAUDE && state.activeSessionId in state.pcBusyChats)
    val compacting = state.activeSessionId in state.compacting
    val canSend = state.activeSessionId != null && hasDraft && !loading && !stopping && !voiceStopping && !compacting
    // A queued message waits for the run, so it can be left while the run stops.
    val canQueue = state.activeSessionId != null && hasDraft && !loading && !voiceStopping && !compacting
    val action = composerAction(
        active = active,
        hasDraft = hasDraft,
        runActive = state.runState.active,
        voiceActive = voiceActive,
        voiceAllowed = !state.voiceState.active && ChatEngines.hasVoice(state.activeEngine, codexSignedIn = state.accountStatus?.signedIn == true),
    ).let { if (it == ComposerAction.STEER && delivery == Delivery.QUEUE) ComposerAction.QUEUE else it }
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
        when (command) {
            ComposerCommand.COMPACT -> !state.runState.active && !voiceActive && !compacting && state.activeEngine.capabilities.supportsCompact
            ComposerCommand.PLAN -> state.selectedEngine.capabilities.supportsPlanMode || state.planMode
            ComposerCommand.MODEL -> !voiceActive && !compacting
            ComposerCommand.RENAME -> state.activeSessionId != null
            ComposerCommand.LIMITS -> state.activeSessionId != null
            else -> true
        }
    }
    // The engine's commands answer between turns, never inside a running one.
    val engineCommandEnabled = !active && !voiceActive && state.activeSessionId != null && !loading &&
        state.activeSessionId !in state.compacting
    val submit: () -> Unit = {
        val text = draft
        val command = if (skill == null && !renaming) exactCommand(text.trim()) else null
        when {
            compacting -> Unit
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
                    !active -> actions.onSend(message, files)
                    delivery == Delivery.QUEUE -> actions.onQueue(message, files)
                    else -> actions.onSteer(message)
                }
            }
            else -> Unit
        }
    }
    val query = if (renaming) null else menuQuery(draft)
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
            RunStatusRow(state.runState, showStop = !voiceActive, onStop = actions.onStop)
        }
        if (state.queuedTurns.isNotEmpty()) QueuedTurns(state, actions)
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
        Surface(shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, border)) {
            Row(Modifier.padding(4.dp), verticalAlignment = Alignment.Bottom) {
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
                            renaming -> "New name for this chat"
                            skill != null -> "Add details…"
                            active -> "Add an instruction…"
                            else -> "Message, or type / for skills"
                        },
                        interaction = interaction,
                    )
                    AnimatedVisibility(visible = active && hasDraft && !renaming) {
                        DeliveryChoice(
                            delivery = delivery,
                            steerEnabled = !steerBlocked && !stopping,
                            queued = state.queuedTurns.count { it.sessionId == state.activeSessionId },
                            note = when {
                                state.attachments.isNotEmpty() -> "Files go in a turn of their own"
                                delivery == Delivery.QUEUE -> "Runs after this turn"
                                else -> "Joins the running turn"
                            },
                            onChoose = { chosenDelivery = it },
                        )
                    }
                }
                if (action == ComposerAction.STEER || action == ComposerAction.QUEUE) {
                    ComposerButton(ComposerAction.STOP, enabled = !stopping, onClick = actions.onStop, outlined = true)
                }
                ComposerButton(
                    action = action,
                    enabled = when (action) {
                        ComposerAction.VOICE -> state.activeSessionId != null && !loading && !voiceStopping && !compacting
                        ComposerAction.STOP -> !stopping
                        ComposerAction.SEND, ComposerAction.STEER -> canSend
                        ComposerAction.QUEUE -> canQueue
                    },
                    onClick = when (action) {
                        ComposerAction.VOICE -> actions.onVoiceToggle
                        ComposerAction.STOP -> actions.onStop
                        ComposerAction.SEND, ComposerAction.STEER, ComposerAction.QUEUE -> submit
                    },
                    busy = action == ComposerAction.VOICE && voiceBusy,
                    voiceActive = voiceActive,
                    modifier = Modifier.onGloballyPositioned { onVoiceButtonPlaced(it.boundsInRoot().center) },
                )
            }
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SkillsChip(enabled = state.activeSessionId != null && !voiceActive) { browsing = true }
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
            commandEnabled = commandEnabled,
            onSkill = { browsing = false; pickSkill(it) },
            onCommand = { browsing = false; runCommand(it) },
            onEngineCommand = { browsing = false; runEngineCommand(it) },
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
) {
    val style = MaterialTheme.typography.bodyLarge.copy(
        color = MaterialTheme.colorScheme.onSurface,
        lineHeight = 24.sp,
        // Each line takes its own direction, as in the chat; RtlLines makes
        // any line with a Hebrew letter read right to left.
        textDirection = TextDirection.Content,
    )
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        textStyle = style,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
        minLines = 1,
        maxLines = 6,
        interactionSource = interaction,
        visualTransformation = RtlLines,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Message input" },
        decorationBox = { field ->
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
                field()
            }
        },
    )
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

@Composable
private fun ComposerButton(
    action: ComposerAction,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    outlined: Boolean = false,
    busy: Boolean = false,
    voiceActive: Boolean = false,
) {
    val voice = action == ComposerAction.VOICE
    val fill by animateColorAsState(
        when {
            outlined -> Color.Transparent
            !enabled -> DisabledFill
            voice -> VoiceButtonBlue
            else -> Color.White
        },
        tween(220),
        label = "composer-button-fill",
    )
    val ink by animateColorAsState(
        when {
            !enabled -> DisabledInk
            outlined || voice -> Color.White
            else -> Color.Black
        },
        tween(220),
        label = "composer-button-ink",
    )
    val description = when (action) {
        ComposerAction.VOICE -> if (voiceActive) "End voice conversation" else "Start voice conversation"
        ComposerAction.SEND -> "Send message"
        ComposerAction.STEER -> "Steer agent"
        ComposerAction.QUEUE -> "Queue message"
        ComposerAction.STOP -> "Stop agent"
    }
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .size(48.dp)
            .padding(4.dp)
            .then(if (outlined) Modifier.border(1.dp, if (enabled) FieldBorderFocused else DisabledFill, CircleShape) else Modifier)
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
                        ComposerAction.VOICE -> Icons.Default.GraphicEq
                        ComposerAction.STOP -> Icons.Default.Stop
                        ComposerAction.SEND, ComposerAction.STEER -> Icons.Default.ArrowUpward
                        ComposerAction.QUEUE -> Icons.AutoMirrored.Outlined.PlaylistAdd
                    },
                    contentDescription = null,
                    tint = ink,
                    modifier = if (shown == ComposerAction.STOP) Modifier.size(20.dp) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun RunStatusRow(runState: RunState, showStop: Boolean, onStop: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        RunStatusLine(runState, Modifier.weight(1f))
        if (showStop) TextButton(onClick = onStop) { Text("Stop active task") }
    }
}

/** The agent's orb and what it is doing, "Working" or the tool it is on. */
@Composable
internal fun RunStatusLine(runState: RunState, modifier: Modifier = Modifier) {
    Row(
        modifier
            .heightIn(min = 32.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AgentOrb(Modifier.size(24.dp), phase = runState.phase, controlling = runState.controlling)
        Text(
            runStatusText(runState),
            Modifier.weight(1f),
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun runStatusText(runState: RunState): String {
    val status = runState.status.trim()
    return if (status.isEmpty() || status == "Ready") readableRunPhase(runState.phase) else runStatusLabel(status)
}

/**
 * Steer or queue, under what is typed while the chat runs. The send button
 * follows the choice; files and a turn still starting always queue.
 */
@Composable
private fun DeliveryChoice(delivery: Delivery, steerEnabled: Boolean, queued: Int, note: String, onChoose: (Delivery) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(OptionFill)
                .padding(2.dp)
                .selectableGroup(),
        ) {
            DeliveryOption("Steer", Icons.Outlined.Bolt, selected = delivery == Delivery.STEER, enabled = steerEnabled) {
                onChoose(Delivery.STEER)
            }
            DeliveryOption(if (queued > 0) "Queue · $queued" else "Queue", Icons.AutoMirrored.Outlined.PlaylistAdd,
                selected = delivery == Delivery.QUEUE, enabled = true) { onChoose(Delivery.QUEUE) }
        }
        Text(
            note,
            Modifier.weight(1f),
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = MutedInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DeliveryOption(label: String, icon: ImageVector, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val fill by animateColorAsState(if (selected) Color.White else Color.Transparent, tween(180), label = "delivery-fill")
    val ink by animateColorAsState(
        when {
            selected -> Color.Black
            !enabled -> DisabledInk
            else -> ChipInk
        },
        tween(180),
        label = "delivery-ink",
    )
    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(fill)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 32.dp)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp), tint = ink)
        Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = ink, maxLines = 1)
    }
}

/** "Opus 4.7 · High · 2 pictures": what a queued message will run with. */
internal fun queuedTurnDetail(state: AgentUiState, turn: dev.androidagent.core.QueuedTurn): String = buildList {
    turn.model?.let { add(displayModelName(state, it) ?: shortModelName(it)) }
    turn.effort?.let { add(effortLabel(it)) }
    if (turn.planMode) add("Plan")
    val pictures = turn.imagePaths.size
    if (pictures > 0) add(if (pictures == 1) "1 picture" else "$pictures pictures")
}.joinToString(" · ")

/**
 * The open chat's queued messages, in the order they will run, each with its
 * model and a cancel. Other chats' queues show as one line, so Resume after a
 * Stop is reachable from anywhere.
 */
@Composable
private fun QueuedTurns(state: AgentUiState, actions: AgentUiActions) {
    val here = state.queuedTurns.filter { it.sessionId == state.activeSessionId }
    val elsewhere = state.queuedTurns.size - here.size
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = SheetFill,
        border = BorderStroke(1.dp, MenuBorder),
    ) {
        Column(Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 6.dp)) {
            Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp), tint = MutedInk)
                Text(
                    when {
                        here.isEmpty() -> "$elsewhere queued in other chats"
                        here.size == 1 -> "Up next"
                        else -> "Up next · ${here.size}"
                    },
                    Modifier.weight(1f).padding(start = 8.dp),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ChipInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (state.queuePaused) {
                    Text(
                        "Paused",
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(PausedFill)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SkillsAccent,
                    )
                    TextButton(onClick = actions.onResumeQueue) { Text("Resume queue", fontSize = 13.sp) }
                }
            }
            if (here.isNotEmpty()) {
                if (state.queuePaused) {
                    Text(
                        "Stop held these. Resume runs them in order.",
                        Modifier.padding(end = 12.dp, bottom = 4.dp),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = MutedInk,
                    )
                }
                Column(Modifier.heightIn(max = 176.dp).verticalScroll(rememberScrollState())) {
                    here.forEachIndexed { index, queued -> QueuedTurnRow(index + 1, queued, queuedTurnDetail(state, queued)) {
                        actions.onCancelQueued(queued.id)
                    } }
                }
                if (elsewhere > 0) {
                    Text(
                        "+ $elsewhere in other chats",
                        Modifier.padding(top = 2.dp, bottom = 2.dp),
                        fontSize = 12.sp,
                        color = TagInk,
                    )
                }
            }
        }
    }
}

@Composable
private fun QueuedTurnRow(position: Int, turn: dev.androidagent.core.QueuedTurn, detail: String, onCancel: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(22.dp).background(OptionFill, CircleShape), contentAlignment = Alignment.Center) {
            Text("$position", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = ChipInk)
        }
        Column(Modifier.weight(1f).padding(start = 10.dp, end = 4.dp)) {
            Text(
                (turn.displayPrompt ?: turn.prompt).lineSequence().firstOrNull { it.isNotBlank() }.orEmpty(),
                fontSize = 14.sp,
                lineHeight = 19.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail.isNotEmpty()) {
                Text(detail, fontSize = 12.sp, lineHeight = 16.sp, color = MutedInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = onCancel, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.Close, contentDescription = "Cancel task", modifier = Modifier.size(18.dp), tint = MutedInk)
        }
    }
}

private val PausedFill = Color(0xFF3A2E1A)

private val MenuBorder = Color(0xFF2E2E2E)
private val TileFill = Color(0xFF262626)
private val TileInk = Color(0xFFE6E6E6)
private val TagInk = Color(0xFF6B6B6B)
private val NoteRule = Color(0xFF262626)
private val SkillsAccent = Color(0xFFF2B155)
private val PlanBorder = Color(0xFF2F5F57)
private val SkillFallback = Color(0xFFB9B9B9)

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
        shape = RoundedCornerShape(20.dp),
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
            ) { SkillTile(skill) }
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
            ) { CommandTile(command) }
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
            ) { EngineCommandTile() }
        }
    }
    if (skills.isEmpty() && commands.isEmpty() && engineCommands.isEmpty()) {
        item(key = "empty") { Text(empty, Modifier.padding(16.dp), fontSize = 14.sp, lineHeight = 20.sp, color = MutedInk) }
    }
}

@Composable
private fun MenuLabel(text: String) {
    // Sentence case, the same heading as the app's sheets.
    Text(
        text,
        fontSize = 13.sp,
        lineHeight = 18.sp,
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
    tile: @Composable () -> Unit,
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
        tile()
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
                fontSize = 15.sp,
                lineHeight = 20.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (description.isNotBlank()) {
                Text(description, fontSize = 12.5.sp, lineHeight = 17.sp, color = MutedInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // An engine's argument hint can be a whole line of options; it must not squeeze the name.
        if (tag.isNotEmpty()) Text(tag, Modifier.widthIn(max = 110.dp), fontSize = 12.sp, lineHeight = 16.sp, color = TagInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// Codex hands skill icons over as file paths that may be SVG, so the tile
// uses the skill's own colour and initial instead.
@Composable
private fun SkillTile(skill: AgentSkill) {
    val brand = skill.brand()
    Box(
        Modifier.size(34.dp).background(brand.copy(alpha = 0.16f), RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(skill.label.take(1).uppercase(), color = brand, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun EngineCommandTile() {
    Box(
        Modifier.size(34.dp).background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f), RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text("/", color = MaterialTheme.colorScheme.secondary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** The menu heading for the commands the chat's own engine lists. */
private fun engineLabel(engine: EngineKind): String = when (engine) {
    EngineKind.CODEX -> "Codex commands"
    EngineKind.CLAUDE -> "Claude Code commands"
    EngineKind.ANTIGRAVITY -> "Antigravity commands"
}

@Composable
private fun CommandTile(command: ComposerCommand) {
    Box(Modifier.size(34.dp).background(TileFill, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
        Icon(command.icon(), contentDescription = null, modifier = Modifier.size(18.dp), tint = TileInk)
    }
}

private fun ComposerCommand.icon(): ImageVector = when (this) {
    ComposerCommand.NEW -> Icons.Outlined.AddComment
    ComposerCommand.COMPACT -> Icons.Outlined.Compress
    ComposerCommand.PLAN -> Icons.Outlined.Checklist
    ComposerCommand.MODEL -> Icons.Outlined.Tune
    ComposerCommand.RENAME -> Icons.Outlined.DriveFileRenameOutline
    ComposerCommand.STATUS -> Icons.Outlined.Info
    ComposerCommand.LIMITS -> Icons.Outlined.Autorenew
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
    commandEnabled: (ComposerCommand) -> Boolean,
    onSkill: (AgentSkill) -> Unit,
    onCommand: (ComposerCommand) -> Unit,
    onEngineCommand: (AgentCommand) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var search by remember { mutableStateOf("") }
    val query = search.trim()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = SheetFill) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchField(search, { search = it }, Modifier.padding(horizontal = 16.dp))
            if (skills.isEmpty() && query.isEmpty()) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (loading) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        if (loading) "Loading skills…" else "No skills in this chat yet. Skills you add for this chat's agent show up here.",
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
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
                    onSkill = onSkill,
                    onCommand = onCommand,
                    onEngineCommand = onEngineCommand,
                    empty = "Nothing matches your search.",
                )
            }
        }
    }
}

@Composable
private fun SearchField(value: String, onValueChange: (String) -> Unit, modifier: Modifier) {
    val style = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp)
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(23.dp), color = OptionFill) {
        Row(
            Modifier.heightIn(min = 46.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp), tint = MutedInk)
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
    val ink = if (enabled) ChipInk else DisabledInk
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        modifier = Modifier.semantics { contentDescription = "Skills and commands" },
    ) {
        Row(
            Modifier.heightIn(min = 32.dp).padding(start = 9.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Amber in this row means Full access; Skills at rest stays neutral.
            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp), tint = if (enabled) ChipInk else DisabledInk)
            Text("Skills", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = ink, maxLines = 1)
        }
    }
}

@Composable
private fun PlanChip(onClick: () -> Unit) {
    val teal = MaterialTheme.colorScheme.secondary
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = teal.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, PlanBorder),
        modifier = Modifier.semantics { contentDescription = "Turn plan mode off" },
    ) {
        Row(
            Modifier.heightIn(min = 32.dp).padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Outlined.Checklist, contentDescription = null, modifier = Modifier.size(16.dp), tint = teal)
            Text("Plan", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = teal, maxLines = 1)
            Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(12.dp), tint = teal)
        }
    }
}

@Composable
private fun SkillChip(skill: AgentSkill, onRemove: () -> Unit) {
    val brand = skill.brand()
    TokenChip(skill.label, brand, brand.copy(alpha = 0.12f), Icons.Outlined.AutoAwesome, "Remove ${skill.label}", onRemove)
}

@Composable
private fun RenameChip(onCancel: () -> Unit) {
    TokenChip("Rename chat", TileInk, AttachmentFill, Icons.Outlined.DriveFileRenameOutline, "Cancel rename", onCancel)
}

@Composable
private fun TokenChip(label: String, ink: Color, fill: Color, icon: ImageVector, removeLabel: String, onRemove: () -> Unit) {
    Surface(shape = RoundedCornerShape(10.dp), color = fill) {
        Row(
            Modifier.heightIn(min = 32.dp).padding(start = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = ink)
            Text(
                label,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 200.dp),
            )
            IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.Close, removeLabel, Modifier.size(14.dp), tint = ink)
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
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = MutedInk,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 300.dp),
        )
        HorizontalDivider(Modifier.weight(1f), color = NoteRule)
    }
}

/**
 * The plus opens "Add context": the three things worth attaching as three
 * equal tiles, each with its picture, in a sheet like the app's other sheets.
 * A single "Attach file" button sent everyone through the system file browser,
 * where a photo from the gallery is three taps deep and the camera is not
 * offered at all.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AttachMenu(enabled: Boolean, onPhoto: () -> Unit, onCamera: () -> Unit, onFile: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, enabled = enabled) {
        Icon(Icons.Outlined.Add, "Add a photo, a camera shot or a file")
    }
    if (!open) return
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = { open = false }, sheetState = sheet, containerColor = SheetFill) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                IconButton(onClick = { open = false }, modifier = Modifier.align(Alignment.CenterStart)) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close")
                }
                Text("Add context", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AttachTile("Camera", Icons.Outlined.PhotoCamera, Modifier.weight(1f)) { open = false; onCamera() }
                AttachTile("Photos", Icons.Outlined.Image, Modifier.weight(1f)) { open = false; onPhoto() }
                AttachTile("Files", Icons.Outlined.UploadFile, Modifier.weight(1f)) { open = false; onFile() }
            }
        }
    }
}

@Composable
private fun AttachTile(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, ChipBorder),
        modifier = modifier.heightIn(min = 104.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(28.dp), tint = ChipInk)
            Text(label, fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        }
    }
}

@Composable
private fun AttachmentChip(name: String, onRemove: () -> Unit) {
    Surface(shape = RoundedCornerShape(12.dp), color = AttachmentFill) {
        Row(
            Modifier.heightIn(min = 36.dp).padding(start = 12.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Outlined.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp), tint = ChipInk)
            Text(
                name,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 180.dp),
            )
            IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.Close, "Remove $name", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** What Mike may do without asking, in this chat. Amber while it is everything. */
@Composable
private fun PermissionChip(fullAccess: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val ink = if (!enabled) DisabledInk else if (fullAccess) FullAccessInk else ChipInk
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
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
                if (fullAccess) Icons.Outlined.LockOpen else Icons.Outlined.Lock,
                contentDescription = null, modifier = Modifier.size(14.dp), tint = ink,
            )
            Text(
                if (fullAccess) "Full access" else "Ask",
                fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = ink, maxLines = 1,
            )
            Icon(Icons.Outlined.ExpandMore, contentDescription = null, modifier = Modifier.size(16.dp), tint = ink)
        }
    }
}

@Composable
private fun ModelChip(state: AgentUiState, enabled: Boolean, next: Boolean = false, onClick: () -> Unit) {
    val ink = if (enabled) ChipInk else DisabledInk
    // "6 Luna Extra High": the model in bold, then the level it will run at.
    // "Next" in front when it was changed during the run, for the message after it.
    val effort = effectiveEffort(
        state.modelCatalog.firstOrNull { it.id == state.selectedModel && it.engine == state.selectedEngine }
            ?: state.modelCatalog.firstOrNull { it.id == state.selectedModel },
        state.selectedReasoningEffort,
    )
    val label = state.selectedModel?.let { id ->
        buildAnnotatedString {
            if (next) withStyle(SpanStyle(color = SkillsAccent, fontWeight = FontWeight.SemiBold)) { append("Next  ") }
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(displayModelName(state, id) ?: shortModelName(id)) }
            effort?.let { append(" " + effortLabel(it)) }
        }
    } ?: AnnotatedString("Choose model")
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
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
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp),
            )
            Icon(Icons.Outlined.ExpandMore, contentDescription = null, modifier = Modifier.size(16.dp), tint = ink)
        }
    }
}
