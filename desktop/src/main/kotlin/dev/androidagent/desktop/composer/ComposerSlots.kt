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

package dev.androidagent.desktop.composer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.KeyScope
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.PaneFocus
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.chips.submitWithSkill
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.KeyCap
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.pane.PaneActions
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.AcknowledgeRequest
import dev.androidagent.node.ChatState
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.Delivery
import dev.androidagent.node.DeliveryForce
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MessageRole
import dev.androidagent.node.NodeState
import dev.androidagent.node.SendQueuedNow
import dev.androidagent.node.StageFiles
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.UnstageFile
import java.util.WeakHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long the node's message of a refused send shows under the field (DESIGN §5.1). */
const val REFUSAL_MILLIS = 6_000L

/**
 * What only the composer of one pane shows beyond `PaneModel` (ruling 4: not in `remember`, so a
 * picture sets it): the Steer / Queue choice the user made ([chosen], null for the preference),
 * and whether files are dragged over it ([dropping]). Get it with [composerModel]; change it on
 * the UI thread.
 */
@Stable
class ComposerModel {
    var chosen: Delivery? by mutableStateOf(null)
    var dropping: Boolean by mutableStateOf(false)
}

private val models = WeakHashMap<PaneModel, ComposerModel>()

/** The [ComposerModel] of [pane]: one per pane, gone with it. */
fun composerModel(pane: PaneModel): ComposerModel = synchronized(models) { models.getOrPut(pane) { ComposerModel() } }

/** A press of Send: the text sent and `PaneModel.typedSince` at that moment. */
private class Press(val text: String, val typedMark: Long)

/**
 * The composer (DESIGN §4.2, §5.1, §5.2, §5.8): staged files, the field, the `+` button, the
 * Steer / Queue switch with its note, Stop, the primary button, and [chips] under the box (the
 * shell passes [dev.androidagent.desktop.chips.ComposerChips]). The text lives in
 * `pane.composer`. Its field carries [ComposerTags.field]: a letter typed there is the field's,
 * never a key command (`KeyRouterTest`).
 *
 * What the user may do comes from `chat.composer` only. Sending captures the turn at the key
 * press (text and delivery; the node keeps the staged files) and clears the field at once; a
 * refusal brings the text back only if nothing was typed since ([PaneModel.typedSince]). Drafts go
 * through [DraftSync]. `SeedDraft` requests of this chat (`AppState.seedDrafts`) are put in and
 * acknowledged. When the shell opens this pane's chat, the field takes the focus.
 */
@Composable
fun Composer(node: NodeState, chat: ChatState, pane: PaneModel, paneIndex: Int, chips: @Composable () -> Unit, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val strings = LocalStrings.current
    val colors = LocalMikeColors.current
    val model = remember(pane) { composerModel(pane) }
    val scope = rememberCoroutineScope()
    val sync = remember(pane) { DraftSync(scope, pane.chatId, env.newId, { intent, onResult -> client.perform(intent, onResult) }) }
    val drop = remember(client, env) { FileDrop(client, env) }
    val focus = pane.composerFocus
    val escapes = remember(client, ui, env) { PaneActions(client, ui, env) }
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val press = remember(pane) { arrayOfNulls<Press>(1) }
    val composer = chat.composer
    val view = deliveryView(composer, model.chosen, ui.prefs.enterSteers)
    val ctrlSends = ui.prefs.sendWithCtrlEnter

    // Leaving the pane, or showing another chat in it, sends the waiting save at once.
    DisposableEffect(sync) { onDispose { sync.flush() } }

    // The choice goes back to the preference when the run ends.
    val both = Delivery.STEER in composer.choices && Delivery.QUEUE in composer.choices
    LaunchedEffect(both) { if (!both) model.chosen = null }

    // The node's draft: when the pane opens, and whenever its version changes.
    LaunchedEffect(sync, chat.draft) {
        val text = sync.arrived(chat.draft, pane.composer.text.isEmpty()) ?: return@LaunchedEffect
        val last = press[0]
        // A refused send the node gave back as the draft: only if nothing was typed since.
        if (last != null && last.text == text && pane.typedSince != last.typedMark) return@LaunchedEffect
        pane.composer = TextFieldValue(text, TextRange(text.length))
    }

    // The node's SeedDraft requests for this chat.
    val seeds = ui.seedDrafts.filter { it.chatId == pane.chatId }
    LaunchedEffect(seeds) {
        for (seed in seeds) {
            sync.drop()
            pane.composer = TextFieldValue(seed.text, TextRange(seed.text.length))
            ui.seedDrafts.remove(seed)
            client.perform(AcknowledgeRequest(env.newId(), seed.id))
        }
    }

    // The node's message of a refusal stays 6 s.
    val refusal = pane.refusal
    LaunchedEffect(refusal) {
        if (refusal == null) return@LaunchedEffect
        delay(REFUSAL_MILLIS)
        if (pane.refusal == refusal) pane.refusal = null
    }

    fun attach() {
        scope.launch {
            val paths = env.platform.pickFiles()
            if (paths.isNotEmpty()) client.perform(StageFiles(env.newId(), pane.chatId, paths))
        }
    }

    fun edit(value: TextFieldValue) {
        val old = pane.composer
        if (value.text == old.text) {
            pane.composer = value
            return
        }
        val inserted = insertedText(old.text, value.text)
        if (isLargePaste(inserted)) {
            val path = runCatching { writePasteFile(env.tempDir, env.newId(), inserted) }.getOrNull()
            if (path != null) {
                client.perform(StageFiles(env.newId(), pane.chatId, listOf(path)))
                return
            }
        }
        pane.composer = value
        // Never the same mark twice, even when the clock stands still.
        pane.typedSince = maxOf(env.clock(), pane.typedSince + 1)
        sync.changed(value.text)
    }

    fun send(delivery: Delivery) {
        val text = pane.composer.text
        if (!chat.composer.canSubmit || text.isBlank()) return
        // The skill picked in the chips goes with this message, and its chip clears (task B8).
        val intent = submitWithSkill(pane, Submit(env.newId(), pane.chatId, text, delivery))
        val mark = pane.typedSince
        press[0] = Press(text, mark)
        pane.composer = TextFieldValue("")
        sync.submit(intent) { result ->
            if (result is IntentResult.Refused && pane.typedSince == mark && pane.composer.text.isEmpty()) {
                pane.composer = TextFieldValue(text, TextRange(text.length))
            }
        }
    }

    fun sendOldestQueued(): Boolean {
        val oldest = chat.queued.firstOrNull() ?: return false
        client.perform(SendQueuedNow(env.newId(), pane.chatId, oldest.id))
        return true
    }

    fun onKey(event: KeyEvent): Boolean {
        val empty = pane.composer.text.isEmpty()
        val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
        if (enter && event.isShiftPressed && !event.isCtrlPressed && !event.isAltPressed) {
            edit(pane.composer.inserting("\n"))
            return true
        }
        return when (ui.keyMap.commandFor(event, KeyScope.COMPOSER)) {
            Command.SEND -> {
                if (ctrlSends) edit(pane.composer.inserting("\n")) else send(view.primary)
                true
            }
            Command.SEND_OTHER -> {
                if (empty && sendOldestQueued()) return true
                send(if (ctrlSends) view.primary else view.other ?: view.primary)
                true
            }
            Command.RECALL_LAST -> {
                if (!empty) return false
                val last = chat.messages.lastOrNull { it.role == MessageRole.USER }?.text ?: return false
                edit(TextFieldValue(last, TextRange(last.length)))
                true
            }
            Command.EDIT_LAST_QUEUED -> {
                val last = chat.queued.lastOrNull()
                if (!empty || last == null) return false
                pane.editingQueued = last.id
                true
            }
            // Esc, Esc in an empty composer stops the chat (DESIGN §5.4); otherwise the Esc goes on.
            Command.STOP_BY_ESCAPE -> escapes.escape(pane, chat)
            else -> false
        }
    }

    // Ctrl+L and Ctrl+U of this pane. The field takes the focus at start, on F6 and when its chat
    // opens through the pane region, which hands it on (`Shell`, task W).
    LaunchedEffect(ui.offered) {
        ui.take(Command.FOCUS_COMPOSER, pane = paneIndex)?.let { pane.focusComposer() }
        ui.take(Command.ATTACH_FILES, pane = paneIndex)?.let { attach() }
    }

    BoxWithConstraints(modifier.fillMaxWidth().testTag(ComposerTags.composer(paneIndex)), contentAlignment = Alignment.TopCenter) {
        val side = if (maxWidth < MikeDimens.messageColumnNarrowBelow) MikeDimens.messageColumnPaddingNarrow else MikeDimens.messageColumnPadding
        val roomForHint = maxWidth - side * 2 >= HINT_FROM
        Column(
            Modifier
                .padding(start = side, end = side, bottom = MikeDimens.space16)
                .widthIn(max = MikeDimens.messageColumnMax - MikeDimens.messageColumnPadding * 2)
                .fillMaxWidth()
                .fileDropTarget(onActive = { model.dropping = it }, onDrop = { drop.dropped(it, pane.chatId) }),
        ) {
            val shape = RoundedCornerShape(MikeDimens.composerRadius)
            Box {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.field, shape)
                        .border(MikeDimens.border, if (focused) colors.lineFocus else colors.lineStrong, shape)
                        .padding(
                            start = MikeDimens.composerPaddingStart, top = MikeDimens.composerPaddingTop,
                            end = MikeDimens.composerPaddingEnd, bottom = MikeDimens.composerPaddingBottom,
                        ),
                ) {
                    val formats = remember(strings.language, env.zone) { Formats(strings.language, env.zone) }
                    StagedFiles(chat.staged, formats, paneIndex, onRemove = { client.perform(UnstageFile(env.newId(), pane.chatId, it)) })
                    val message = refusal?.message
                    ComposerField(
                        value = pane.composer,
                        onValueChange = ::edit,
                        placeholder = if (view.switch) strings.composer.placeholderRunning else strings.composer.placeholder,
                        paneIndex = paneIndex,
                        focus = focus,
                        source = source,
                        error = message,
                        onKey = ::onKey,
                        modifier = Modifier.onFocusChanged { pane.noteFocus(PaneFocus.COMPOSER, it.isFocused) },
                    )
                    if (message != null) {
                        Text(
                            Bidi.ltr(message), style = MikeType.caption, color = colors.failed,
                            modifier = Modifier
                                .testTag(ComposerTags.refusal(paneIndex))
                                .semantics { liveRegion = LiveRegionMode.Polite }
                                .padding(top = MikeDimens.space4),
                        )
                    }
                    ComposerBar(
                        chat = chat, view = view, paneIndex = paneIndex, ui = ui,
                        roomForHint = roomForHint,
                        hasText = pane.composer.text.isNotBlank(),
                        onAttach = ::attach,
                        onChoose = { model.chosen = it },
                        onStop = { client.perform(StopChat(env.newId(), pane.chatId)) },
                        onSend = {
                            send(view.primary)
                            runCatching { focus.requestFocus() }
                        },
                    )
                }
                if (model.dropping) DropZone(paneIndex, shape, Modifier.matchParentSize())
            }
            Box(Modifier.padding(top = MikeDimens.space8, start = MikeDimens.space4, end = MikeDimens.space4)) { chips() }
        }
    }
}

/** The narrowest composer that shows the `Ctrl Enter` hint; narrower, the note beside the switch keeps the room. */
private val HINT_FROM = MikeDimens.messageColumnMax - MikeDimens.messageColumnPadding * 2 - MikeDimens.space56 * 2

/** The row under the field (mockup `.cbar`): `+`, the switch and its note, why sending is off, the hint, Stop, the primary button. */
@Composable
private fun ComposerBar(
    chat: ChatState,
    view: DeliveryView,
    paneIndex: Int,
    ui: AppState,
    hasText: Boolean,
    roomForHint: Boolean,
    onAttach: () -> Unit,
    onChoose: (Delivery) -> Unit,
    onStop: () -> Unit,
    onSend: () -> Unit,
) {
    val strings = LocalStrings.current
    val colors = LocalMikeColors.current
    val composer = chat.composer
    val keys = ui.keyMap
    val ctrlSends = ui.prefs.sendWithCtrlEnter
    val note = deliveryNote(view, strings.core, strings.composer)
    val blocked = composer.blocked
    val blockedText = blocked?.let { blockedText(it, strings.composer) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = MikeDimens.space8)
            .overhangStart(MikeDimens.space4 + MikeDimens.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        IconButton(
            MikeIcons.add, strings.composer.attachFiles, onClick = onAttach,
            modifier = Modifier.testTag(ComposerTags.attach(paneIndex)),
            key = keys.chord(Command.ATTACH_FILES).text.replace('+', ' '),
        )
        if (view.switch) DeliverySwitch(view, chat.queued.size, note, paneIndex, onChoose)
        if (note != null) {
            Text(
                note, style = MikeType.caption, color = colors.text3, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).testTag(ComposerTags.note(paneIndex)),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (blockedText != null) {
            Text(
                blockedText, style = MikeType.caption, color = if (blocked.urgent) colors.needs else colors.text3,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).testTag(ComposerTags.blocked(paneIndex)),
            )
        }
        val other = view.other
        if (other != null && hasText && roomForHint && !ctrlSends && blocked == null) {
            Row(
                Modifier.testTag(ComposerTags.hint(paneIndex)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4),
            ) {
                KeyCap(keys.chord(Command.SEND_OTHER).text.replace('+', ' '))
                Text(
                    if (other == Delivery.QUEUE) strings.composer.queueInstead else strings.composer.steerInstead,
                    style = MikeType.caption, color = colors.text3, maxLines = 1,
                )
            }
        }
        val stopping = view.forced == DeliveryForce.STOPPING
        if (composer.canStop || stopping) {
            StopButton(
                label = strings.core.stop, key = keys.chord(Command.STOP_CHAT).text.replace('+', ' '),
                enabled = composer.canStop, reason = strings.core.stopping.takeIf { !composer.canStop },
                paneIndex = paneIndex, onClick = onStop,
            )
        }
        SendButton(
            label = sendLabel(view.primary, composer.answersRequest, strings.core, strings.composer),
            icon = sendIcon(view.primary, composer.answersRequest),
            key = sendKey(keys, ctrlSends),
            enabled = composer.canSubmit && hasText,
            reason = blockedText,
            paneIndex = paneIndex,
            onClick = onSend,
        )
    }
}

/** Why sending is off, in words (task B7); a value this build does not know gets the neutral line. */
fun blockedText(blocked: ComposerBlock, strings: ComposerStrings): String = when (blocked) {
    ComposerBlock.LOADING -> strings.loading
    ComposerBlock.COMPACTING -> strings.compacting
    ComposerBlock.NO_ENGINE_READY -> strings.signInToSend
    ComposerBlock.HOME_NOT_REACHABLE -> strings.waitsForOtherDevice
    ComposerBlock.FOLDER_MISSING -> strings.folderGone
    ComposerBlock.UNKNOWN -> strings.cannotSendNow
}

/** A block the user can do something about is drawn in `needs`; a wait and the unknown in `text-3`. */
private val ComposerBlock.urgent: Boolean
    get() = this == ComposerBlock.NO_ENGINE_READY || this == ComposerBlock.HOME_NOT_REACHABLE || this == ComposerBlock.FOLDER_MISSING

/** The drop zone (DESIGN §4.2): the composer's box outlined in `accent` on `field`, with `Drop to attach to this chat`. */
@Composable
private fun DropZone(paneIndex: Int, shape: RoundedCornerShape, modifier: Modifier) {
    val colors = LocalMikeColors.current
    Row(
        modifier
            .testTag(ComposerTags.dropZone(paneIndex))
            .background(colors.field, shape)
            .background(colors.tint, shape)
            .border(MikeDimens.focusRing, colors.accent, shape),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8, Alignment.CenterHorizontally),
    ) {
        Icon(MikeIcons.attach, contentDescription = null, tint = colors.accent, modifier = Modifier.size(MikeDimens.iconButton))
        Text(LocalStrings.current.composer.dropToAttach, style = MikeType.label, color = colors.accent, maxLines = 1)
    }
}

/** This node reaches [by] past its start edge (mockup `.cbar`, `margin-inline-start: -6px`), in either direction. */
private fun Modifier.overhangStart(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx()
    val wider = if (constraints.hasBoundedWidth) constraints.copy(maxWidth = constraints.maxWidth + extra, minWidth = constraints.minWidth + extra) else constraints
    val placeable = measurable.measure(wider)
    val width = (placeable.width - extra).coerceAtLeast(0)
    layout(width, placeable.height) { placeable.placeRelative(-extra, 0) }
}
