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

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import dev.androidagent.desktop.theme.LocalReducedMotion
import dev.androidagent.desktop.theme.MikeMotion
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.KeyScope
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.PaneFocus
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.chips.submitWithSkill
import dev.androidagent.desktop.components.Anchored
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.KeyCap
import dev.androidagent.desktop.components.Menu
import dev.androidagent.desktop.components.MenuItem
import dev.androidagent.desktop.components.overlayAnchor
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long the node's message of a refused send shows under the field (DESIGN §5.1). */
const val REFUSAL_MILLIS = 6_000L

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
 * through [DraftSync], which follows every change of `pane.composer`, whoever made it (the field,
 * the chips, Quote in reply). `SeedDraft` requests of this chat (`AppState.seedDrafts`) are put in
 * and acknowledged. The screen-only state is the pane's (`PaneModel.delivery`, `ctrlHeld`). The
 * `+` button opens [Surface.ComposerMenu]: Attach files… and Paste from clipboard.
 */
@Composable
fun Composer(node: NodeState, chat: ChatState, pane: PaneModel, paneIndex: Int, chips: @Composable () -> Unit, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val strings = LocalStrings.current
    val colors = LocalMikeColors.current
    val scope = rememberCoroutineScope()
    val sync = remember(pane) { DraftSync(scope, pane.chatId, env.newId, { intent, onResult -> client.perform(intent, onResult) }) }
    // The text the node has, or is sent: a change of `pane.composer` to anything else is saved (B4).
    val known = remember(pane) { arrayOf(pane.composer.text) }
    val focus = pane.composerFocus
    val escapes = remember(client, ui, env) { PaneActions(client, ui, env) }
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val press = remember(pane) { arrayOfNulls<Press>(1) }
    val composer = chat.composer
    val view = deliveryView(composer, pane.delivery, ui.prefs.enterSteers)
    val ctrlSends = ui.prefs.sendWithCtrlEnter

    // Leaving the pane, or showing another chat in it, sends the waiting save at once; a chat that is gone gets none.
    DisposableEffect(sync) { onDispose { if (client.state.value.chats.any { it.id == pane.chatId }) sync.flush() else sync.drop() } }

    // The choice goes back to the preference when the run ends.
    val both = Delivery.STEER in composer.choices && Delivery.QUEUE in composer.choices
    LaunchedEffect(both) { if (!both) pane.delivery = null }

    // Any change of the text, by the field or by another group, is a draft to save (B4): one
    // save, 150 ms after the last change, so a later write is never overtaken by an older one.
    LaunchedEffect(sync) {
        snapshotFlow { pane.composer.text }.collect { text ->
            if (text != known[0]) {
                known[0] = text
                sync.changed(text)
            }
        }
    }

    // The node's draft: when the pane opens, and whenever its version changes.
    LaunchedEffect(sync, chat.draft) {
        val text = sync.arrived(chat.draft, pane.composer.text.isEmpty()) ?: return@LaunchedEffect
        val last = press[0]
        // A refused send the node gave back as the draft: only if nothing was typed since.
        if (last != null && last.text == text && pane.typedSince != last.typedMark) return@LaunchedEffect
        known[0] = text
        pane.composer = TextFieldValue(text, TextRange(text.length))
    }

    // The node's SeedDraft requests for this chat.
    val seeds = ui.seedDrafts.filter { it.chatId == pane.chatId }
    LaunchedEffect(seeds) {
        for (seed in seeds) {
            sync.drop()
            known[0] = seed.text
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
        // Never the same mark twice, even when the clock stands still. The draft follows the text (B4).
        pane.typedSince = maxOf(env.clock(), pane.typedSince + 1)
    }

    fun paste() {
        val text = env.platform.clipboardText()?.takeIf { it.isNotEmpty() } ?: return
        edit(pane.composer.inserting(text))
        pane.focusComposer()
    }

    fun send(delivery: Delivery) {
        val text = pane.composer.text
        if (!chat.composer.canSubmit || text.isBlank()) return
        // The skill picked in the chips goes with this message, and its chip clears (task B8).
        val intent = submitWithSkill(pane, Submit(env.newId(), pane.chatId, text, delivery))
        val mark = pane.typedSince
        press[0] = Press(text, mark)
        known[0] = ""
        pane.composer = TextFieldValue("")
        sync.submit(intent) { result ->
            if (result is IntentResult.Refused && pane.typedSince == mark && pane.composer.text.isEmpty()) {
                // The node keeps the refused text as the draft: nothing to save.
                known[0] = text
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
        // With Ctrl+Enter sending, Ctrl+Shift+Enter is the other choice, once (the key map's Ctrl+Enter, moved by the setting).
        if (ctrlSends && enter && event.isCtrlPressed && event.isShiftPressed && !event.isAltPressed) {
            if (empty && sendOldestQueued()) return true
            send(view.other ?: view.primary)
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

    // The `+` menu (DESIGN §4.2), beside its button.
    if (ui.surface == Surface.ComposerMenu(paneIndex)) {
        val close = ui::closeSurface
        Anchored(ComposerTags.attach(paneIndex), close) {
            Menu(
                listOf(
                    MenuItem(strings.composer.attachFilesMenu, { close(); attach() }, key = ui.keyMap.chord(Command.ATTACH_FILES).label, icon = MikeIcons.attach),
                    MenuItem(strings.composer.pasteFromClipboard, { close(); paste() }, icon = MikeIcons.paste),
                ),
                close,
                tag = ComposerTags.attachMenu(paneIndex),
            )
        }
    }

    BoxWithConstraints(modifier.fillMaxWidth().testTag(ComposerTags.composer(paneIndex)), contentAlignment = Alignment.TopCenter) {
        val side = if (maxWidth < MikeDimens.messageColumnNarrowBelow) MikeDimens.messageColumnPaddingNarrow else MikeDimens.messageColumnPadding
        Column(
            Modifier
                .padding(start = side, end = side, bottom = MikeDimens.space16)
                .widthIn(max = MikeDimens.messageColumnMax - MikeDimens.messageColumnPadding * 2)
                .fillMaxWidth(),
        ) {
            val shape = RoundedCornerShape(MikeDimens.composerRadius)
            val outline by animateColorAsState(
                if (focused) colors.lineFocus else colors.lineStrong,
                tween(MikeMotion.duration(200, LocalReducedMotion.current)),
                label = "composer-border",
            )
            ComposerBar(
                chat = chat, view = view, paneIndex = paneIndex, ui = ui,
                ctrlHeld = pane.ctrlHeld,
                hasText = pane.composer.text.isNotBlank(),
                onAdd = { ui.open(Surface.ComposerMenu(paneIndex)) },
                onChoose = { pane.delivery = it },
                onStop = { client.perform(StopChat(env.newId(), pane.chatId)) },
                onSend = {
                    send(view.primary)
                    runCatching { focus.requestFocus() }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.field, shape)
                    .border(MikeDimens.border, outline, shape)
                    .padding(MikeDimens.space8),
            ) {
                val formats = remember(env.zone) { Formats(env.zone) }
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
                    modifier = Modifier
                        .onFocusChanged {
                            // Ctrl is forgotten when the field loses the focus it had (not on the first call, so a picture keeps it).
                            if (!it.isFocused && pane.focusIn == PaneFocus.COMPOSER) pane.ctrlHeld = false
                            pane.noteFocus(PaneFocus.COMPOSER, it.isFocused)
                        }
                        // Ctrl held or let go: the note says what Ctrl+Enter does instead while it is held.
                        .onPreviewKeyEvent {
                            pane.ctrlHeld = it.isCtrlPressed && it.type == KeyEventType.KeyDown
                            false
                        },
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
            }
            Box(Modifier.padding(top = MikeDimens.space8, start = MikeDimens.space4, end = MikeDimens.space4)) { chips() }
            if (node.nodes.isNotEmpty()) {
                val homeId = chat.summary?.homeNodeId
                val hostName = node.nodes.firstOrNull { it.id == homeId }?.name
                    ?: node.settings.nodeName.ifBlank { strings.composer.thisComputer }
                Text(
                    strings.composer.hostLabel(hostName),
                    style = MikeType.caption,
                    color = colors.text3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(top = MikeDimens.space4, start = MikeDimens.space4, end = MikeDimens.space4)
                        .testTag(ComposerTags.host(paneIndex)),
                )
            }
        }
    }
}

/** Keep the field between the attach and send buttons, even as the draft grows. */
@Composable
private fun ComposerBar(
    chat: ChatState,
    view: DeliveryView,
    paneIndex: Int,
    ui: AppState,
    hasText: Boolean,
    ctrlHeld: Boolean,
    onAdd: () -> Unit,
    onChoose: (Delivery) -> Unit,
    onStop: () -> Unit,
    onSend: () -> Unit,
    modifier: Modifier,
    editor: @Composable () -> Unit,
) {
    val strings = LocalStrings.current
    val colors = LocalMikeColors.current
    val composer = chat.composer
    val keys = ui.keyMap
    val ctrlSends = ui.prefs.sendWithCtrlEnter
    val note = deliveryNote(view, strings.core, strings.composer)
    val blocked = composer.blocked
    val blockedText = blocked?.let { blockedText(it, strings.composer) }
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        ) {
            IconButton(
                MikeIcons.add, strings.composer.addFilesOrText, onClick = onAdd,
                modifier = Modifier.overlayAnchor(ComposerTags.attach(paneIndex)),
            )
            Column(Modifier.weight(1f).padding(vertical = MikeDimens.gapIconText)) { editor() }
            val stopping = view.forced == DeliveryForce.STOPPING
            if (composer.canStop || stopping) {
                StopButton(
                    label = strings.core.stop, key = keys.chord(Command.STOP_CHAT).label,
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
        if (view.switch || note != null || blockedText != null) {
            Row(
                Modifier.fillMaxWidth().padding(start = MikeDimens.space8, end = MikeDimens.space8, top = MikeDimens.space4),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
            ) {
                if (view.switch) DeliverySwitch(view, chat.queued.size, note, paneIndex, onChoose)
                val other = view.other
                if (other != null && hasText && ctrlHeld && blocked == null) {
                    // While Ctrl is held the note says what Ctrl+Enter does instead (DESIGN §5.2); in a
                    // narrow composer it is shortened with `…`, never hidden.
                    Row(
                        Modifier.weight(1f).testTag(ComposerTags.hint(paneIndex)),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4),
                    ) {
                        KeyCap(if (ctrlSends) OTHER_WITH_CTRL_SENDING else keys.chord(Command.SEND_OTHER).label)
                        Text(
                            if (other == Delivery.QUEUE) strings.composer.queueInstead else strings.composer.steerInstead,
                            style = MikeType.caption, color = colors.text3, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else if (note != null) {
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
            }
        }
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

/**
 * The drop zone (DESIGN §4.2, §5.8): over the whole pane while files are dragged over it, outlined
 * in `accent` on a `tint` wash, with `Drop to attach to this chat`. The shell draws it over the
 * pane at [paneIndex] (task W, B3).
 */
@Composable
fun PaneDropZone(paneIndex: Int, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.radius12)
    Row(
        modifier
            .testTag(ComposerTags.dropZone(paneIndex))
            .padding(MikeDimens.space8)
            .background(colors.canvas.copy(alpha = DROP_VEIL), shape)
            .background(colors.tint, shape)
            .border(MikeDimens.focusRing, colors.accent, shape),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8, Alignment.CenterHorizontally),
    ) {
        Icon(MikeIcons.attach, contentDescription = null, tint = colors.accent, modifier = Modifier.size(MikeDimens.iconButton))
        Text(LocalStrings.current.composer.dropToAttach, style = MikeType.label, color = colors.accent, maxLines = 1)
    }
}

/** How much of the pane shows through its drop zone. */
private const val DROP_VEIL = 0.85f

/** The hint's key with "send with Ctrl+Enter" on: the other choice moves to Ctrl+Shift+Enter. */
private const val OTHER_WITH_CTRL_SENDING = "Ctrl Shift Enter"
