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


package dev.androidagent.desktop.side

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.Anchored
import dev.androidagent.desktop.components.Chip
import dev.androidagent.desktop.components.KeyCap
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.LocalOverlay
import dev.androidagent.desktop.components.LocalOverlayEntry
import dev.androidagent.desktop.components.Menu
import dev.androidagent.desktop.components.MenuItem
import dev.androidagent.desktop.components.OverlayEntryEffect
import dev.androidagent.desktop.components.OverlayKind
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.ScrollArea
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.components.control
import dev.androidagent.desktop.components.overlayAnchor
import dev.androidagent.desktop.components.raisedSurface
import dev.androidagent.desktop.components.washColor
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatFolder
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.CloseBlankChat
import dev.androidagent.node.CreateChat
import dev.androidagent.node.Engine
import dev.androidagent.node.IntentResult
import dev.androidagent.node.LocalNode
import dev.androidagent.node.NodeState
import dev.androidagent.node.RecentFolder
import dev.androidagent.node.SetChatFolder
import dev.androidagent.node.SignIn
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.launch

/** The engines a new chat may start on (ruling 12). */
val offeredEngines: List<Engine> = listOf(Engine.CODEX, Engine.CLAUDE)

/** The most recent folders the picker lists (DESIGN §4.4). */
private const val RECENT = 5

/** Mockup 08: the picker's column is at most 560 wide. Not a token of the theme ("Wanted in shared code"). */
private val PICKER_WIDTH = MikeDimens.placePicker

/** One row of the place picker. */
sealed interface Place {
    /** A general chat: no folder. */
    data object General : Place

    /** A recent folder; a [missing] one is shown and cannot be chosen. */
    data class Recent(val folder: RecentFolder, val missing: Boolean) : Place

    /** The folder dialog (Ctrl+O). */
    data object Choose : Place
}

private val Place.choosable: Boolean get() = !(this is Place.Recent && missing)

/**
 * The picker's rows: General chat, the [RECENT] folders used last (latest first, each path once;
 * a folder is missing when a chat in it says so), then Choose a folder….
 */
fun places(node: NodeState): List<Place> {
    val missing = node.chats.mapNotNull { it.folder }.filter { it.missing }.map { it.path }.toSet()
    val recent = node.recentFolders.sortedByDescending { it.lastUsedAt }.distinctBy { it.path }.take(RECENT)
    return listOf(Place.General) + recent.map { Place.Recent(it, it.path in missing) } + Place.Choose
}

/** The row chosen at first: the folder of the focused chat when it is listed and there, else General chat. */
fun defaultPlace(places: List<Place>, focused: ChatFolder?): Int {
    if (focused == null || focused.missing) return 0
    return places.indexOfFirst { it is Place.Recent && !it.missing && it.folder.path == focused.path }.coerceAtLeast(0)
}

/** The engine a new chat starts on when the user picks none: the node's default when it is offered, else Codex. */
fun defaultEngine(node: NodeState): Engine = node.settings.defaultEngine.takeIf { it in offeredEngines } ?: Engine.CODEX

/**
 * Send `CreateChat` for [engine] and [folder]. When the node takes it, its accepted value is the
 * new chat's id: the UI waits for that chat in the state ([SideScreen.awaiting], [AwaitNewChat])
 * and opens it then, never before; the choice becomes the last one (Ctrl+Shift+N). [onRefused]
 * gets the node's message; [onUnclear] runs when the node took it on without an id, or answered
 * with a result this build cannot read.
 */
internal fun startChat(
    client: NodeClient,
    ui: AppState,
    env: AppEnvironment,
    engine: Engine,
    folder: String?,
    onRefused: (String) -> Unit = {},
    onUnclear: () -> Unit = {},
    shownWhile: (() -> Boolean)? = null,
) {
    val screen = ui.sideScreen
    val intent = CreateChat(env.newId(), engine, folder)
    // A surface that shows the refusal itself gets no toast for it while it is open (task W, A7).
    if (shownWhile != null) ui.showsOwnRefusal(intent.id, shownWhile)
    client.perform(intent) { result ->
        when (result) {
            is IntentResult.Accepted -> {
                screen.last = NewChatChoice(engine, folder)
                val id = result.value
                if (id != null) screen.awaiting = id else onUnclear()
            }
            is IntentResult.Refused -> onRefused(result.message)
            is IntentResult.Unrecognized -> onUnclear()
        }
    }
}

/**
 * Opens the chat a `CreateChat` was accepted with once it is in [node]'s chats, in the focused
 * pane, and closes the picker. Drawn by the picker and by [SideEffects]; the first to see it acts.
 */
@Composable
internal fun AwaitNewChat(node: NodeState, ui: AppState) {
    val screen = ui.sideScreen
    val waiting = screen.awaiting
    val here = waiting != null && node.chats.any { it.id == waiting }
    LaunchedEffect(waiting, here) {
        val id = screen.awaiting ?: return@LaunchedEffect
        if (!here || id != waiting) return@LaunchedEffect
        screen.awaiting = null
        if (ui.surface == Surface.NewChat) ui.closeSurface()
        // Ctrl+N works in Settings too, and the chat must not open behind it.
        ui.screen = Screen.Main
        ui.openChat(id)
    }
}

/**
 * What this group does while none of its slots is on the screen. The shell draws it once, beside
 * the app ("Wanted in shared code" of task B9):
 * - Ctrl+Shift+N makes a chat at once with the last choices (else the focused chat's folder and
 *   the default engine), with no picker;
 * - Ctrl+O, with the picker closed, opens the folder dialog and makes a chat in the folder picked;
 * - a chat a `CreateChat` made opens when it arrives ([AwaitNewChat]);
 * - a blank chat whose pane closes, or is replaced, is left: `CloseBlankChat` (the phone's rule H).
 *   A started chat's pane closes with nothing sent.
 */
@Composable
fun SideEffects(client: NodeClient, ui: AppState, env: AppEnvironment) {
    val node by client.state.collectAsState()
    val scope = rememberCoroutineScope()
    AwaitNewChat(node, ui)
    LaunchedEffect(ui.offered) {
        if (ui.take(Command.NEW_CHAT_HERE) != null) {
            val state = client.state.value
            val focused = ui.focused?.chatId?.let { id -> state.chats.firstOrNull { it.id == id }?.folder }
            val choice = ui.sideScreen.last ?: NewChatChoice(defaultEngine(state), focused?.takeUnless { it.missing }?.path)
            startChat(client, ui, env, choice.engine, choice.folder)
        } else if (ui.surface != Surface.NewChat && ui.take(Command.NEW_CHAT_IN_FOLDER) != null) {
            scope.launch {
                val folder = env.platform.pickFolder(null) ?: return@launch
                startChat(client, ui, env, ui.sideScreen.last?.engine ?: defaultEngine(client.state.value), folder)
            }
        }
    }
    LaunchedEffect(Unit) {
        var before = ui.panes.map { it.chatId }.toSet()
        snapshotFlow { ui.panes.map { it.chatId }.toSet() }.collect { now ->
            for (left in before - now) {
                val summary = client.state.value.chats.firstOrNull { it.id == left }
                // Only the node's own UI leaves a blank chat (the intent is LOCAL_ONLY).
                if (summary?.blank == true && client.node is LocalNode) client.perform(CloseBlankChat(env.newId(), left))
            }
            before = now
        }
    }
}

/**
 * The new-chat picker (DESIGN §4.4, mockup 08) as a dialog over the window: `Where should Mike
 * work?`, General chat, the recent folders (name, the path left to right and shortened in the
 * middle, when it was used; a missing one greyed and not choosable), Choose a folder… (Ctrl+O),
 * and the engine with the model new chats get. ↑/↓ move the choice, Enter on a row starts the
 * chat there, Esc closes. A refusal keeps it open with the node's message.
 */
@Composable
internal fun NewChatSurface(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val model = ui.sideScreen.picker
    val scope = rememberCoroutineScope()
    DisposableEffect(model) { onDispose { model.reset() } }
    AwaitNewChat(node, ui)
    val engine = model.engine ?: defaultEngine(node)

    fun send(folder: String?) {
        if (model.sending) return
        model.sending = true
        model.refusal = null
        startChat(
            client, ui, env, engine, folder,
            onRefused = {
                model.sending = false
                model.refusal = it
            },
            onUnclear = { model.sending = false },
            shownWhile = { ui.surface == Surface.NewChat },
        )
    }

    fun choose() {
        if (model.sending) return
        scope.launch { env.platform.pickFolder(null)?.let(::send) }
    }

    fun start(place: Place) {
        when (place) {
            Place.General -> send(null)
            is Place.Recent -> if (!place.missing) send(place.folder.path)
            Place.Choose -> choose()
        }
    }

    LaunchedEffect(ui.offered) {
        if (ui.take(Command.NEW_CHAT_IN_FOLDER) != null) choose()
    }
    OverlayEntryEffect(OverlayKind.DIALOG, anchor = { null }, onDismiss = { ui.closeSurface() }) {
        PickerCard(node, ui, env, engine, ::start, ::choose, modifier)
    }
}

@Composable
private fun PickerCard(
    node: NodeState,
    ui: AppState,
    env: AppEnvironment,
    engine: Engine,
    start: (Place) -> Unit,
    choose: () -> Unit,
    modifier: Modifier,
) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val model = ui.sideScreen.picker
    val focusManager = LocalFocusManager.current
    val state = LocalOverlay.current
    val entry = LocalOverlayEntry.current
    val places = places(node)
    val focusedFolder = ui.focused?.chatId?.let { id -> node.chats.firstOrNull { it.id == id }?.folder }
    val selected = model.selected.takeIf { it in places.indices && places[it].choosable && places[it] != Place.Choose }
        ?: defaultPlace(places, focusedFolder)
    val requesters = remember(places.size) { List(places.size) { FocusRequester() } }
    var focusedRow by remember { mutableIntStateOf(-1) }
    LaunchedEffect(Unit) { requesters[selected].requestFocus() }

    fun move(by: Int) {
        val choosable = places.indices.filter { places[it].choosable }
        if (choosable.isEmpty()) return
        val from = choosable.indexOf(if (focusedRow >= 0) focusedRow else selected).coerceAtLeast(0)
        val to = choosable[(from + by + choosable.size) % choosable.size]
        if (places[to] != Place.Choose) model.selected = to
        requesters[to].requestFocus()
    }

    Column(
        modifier
            .padding(MikeDimens.space16)
            .widthIn(max = PICKER_WIDTH)
            .fillMaxWidth()
            .testTag(SideTags.newChatPicker)
            .semantics {
                dialog()
                paneTitle = strings.side.whereShouldMikeWork
            }
            .raisedSurface(RoundedCornerShape(MikeDimens.radius16))
            .onPreviewKeyEvent { event -> handlePreview(event, focusManager, focusedRow, ::move) }
            .onKeyEvent {
                if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) {
                    ui.closeSurface()
                    true
                } else {
                    false
                }
            }
            .focusProperties {
                onExit = {
                    val open = entry != null && state != null && (entry.leaving || state.hasOpenChild(entry))
                    if (!open) cancelFocusChange()
                }
            }
            .focusGroup()
            .padding(
                start = MikeDimens.dialogPaddingInline,
                end = MikeDimens.dialogPaddingInline,
                top = MikeDimens.dialogPaddingTop,
                bottom = MikeDimens.dialogPaddingBottom,
            ),
    ) {
        Text(
            strings.side.whereShouldMikeWork,
            Modifier.fillMaxWidth().semantics { heading() },
            style = MikeType.titleLg,
            color = colors.text,
            textAlign = TextAlign.Center,
        )
        Text(
            strings.side.youCanChangeThis,
            Modifier.fillMaxWidth().padding(top = MikeDimens.space4, bottom = MikeDimens.space12),
            style = MikeType.body,
            color = colors.text2,
            textAlign = TextAlign.Center,
        )
        ScrollArea(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            Column(
                Modifier.fillMaxWidth().padding(MikeDimens.space4).selectableGroup().semantics { contentDescription = strings.side.places },
                verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
            ) {
                val formats = remember(env.zone) { Formats(env.zone) }
                places.forEachIndexed { index, place ->
                    PlaceRow(
                        place, index == selected, requesters[index], strings, formats, env.clock(), ui,
                        onFocus = { if (it) focusedRow = index else if (focusedRow == index) focusedRow = -1 },
                        onPick = { if (place == Place.Choose) choose() else if (place.choosable) model.selected = index },
                        onStart = { start(place) },
                    )
                }
            }
        }
        EngineLine(node, engine, model, strings)
        model.refusal?.let {
            Text(
                it,
                Modifier.testTag(SideTags.pickerRefusal).fillMaxWidth().padding(top = MikeDimens.space12),
                style = MikeType.caption,
                color = colors.failed,
                textAlign = TextAlign.Center,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = MikeDimens.space16),
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8, Alignment.End),
        ) {
            SecondaryButton(strings.core.cancel, { ui.closeSurface() }, Modifier.testTag(SideTags.pickerCancel))
            PrimaryButton(
                if (model.sending) strings.core.starting else strings.side.startChat,
                { start(places[selected]) },
                Modifier.testTag(SideTags.pickerStart),
                enabled = !model.sending,
                key = "Enter",
            )
        }
    }
}

/** Tab goes round inside the picker; ↑/↓ move the choice while a row has the focus. */
private fun handlePreview(event: KeyEvent, focusManager: FocusManager, focusedRow: Int, move: (Int) -> Unit): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    if (event.key == Key.Tab) {
        val direction = if (event.isShiftPressed) FocusDirection.Previous else FocusDirection.Next
        if (!focusManager.moveFocus(direction)) {
            val back = if (direction == FocusDirection.Next) FocusDirection.Previous else FocusDirection.Next
            var steps = 0
            while (steps < MAX_CONTROLS && focusManager.moveFocus(back)) steps++
        }
        return true
    }
    if (focusedRow < 0 || event.isCtrlPressed || event.isAltPressed) return false
    return when (event.key) {
        Key.DirectionDown -> { move(1); true }
        Key.DirectionUp -> { move(-1); true }
        else -> false
    }
}

/** More controls than the picker has; stops the walk round of Tab. */
private const val MAX_CONTROLS = 64

/**
 * A place (mockup 08 `.opt`): min 52 (two lines and padding 8/12), radius 10, a `line` border;
 * chosen: the `accent` border, the `tint` fill and the radio's dot. The name 14/20 Medium, under it
 * the path (left to right, shortened in the middle) or the note, and at the end edge when it was
 * used or the key. A missing folder is faded, says `Folder missing`, and cannot be chosen.
 */
@Composable
private fun PlaceRow(
    place: Place,
    selected: Boolean,
    requester: FocusRequester,
    strings: MikeStrings,
    formats: Formats,
    now: Long,
    ui: AppState,
    onFocus: (Boolean) -> Unit,
    onPick: () -> Unit,
    onStart: () -> Unit,
) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.optionRowRadius)
    val source = remember { MutableInteractionSource() }
    val enabled = place.choosable
    val wash by washColor(source, base = if (selected) colors.tint else Color.Transparent)
    val tag = when (place) {
        Place.General -> SideTags.placeGeneral
        is Place.Recent -> SideTags.place(place.folder.path)
        Place.Choose -> SideTags.placeChoose
    }
    Row(
        Modifier
            .testTag(tag)
            .fillMaxWidth()
            .defaultMinSize(minHeight = MikeDimens.optionRow)
            .alpha(if (enabled) 1f else MikeColors.disabledAlpha)
            .focusRequester(requester)
            .onFocusChanged { onFocus(it.isFocused) }
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown && (it.key == Key.Enter || it.key == Key.NumPadEnter)) {
                    if (enabled) onStart()
                    true
                } else {
                    false
                }
            }
            .control(
                shape, enabled,
                Modifier.selectable(selected, source, null, enabled, Role.RadioButton, onPick),
                reason = if (enabled) null else strings.side.folderMissing,
            )
            .background(wash, shape)
            .border(MikeDimens.border, if (selected) colors.accent else colors.line, shape)
            .padding(horizontal = MikeDimens.space12, vertical = MikeDimens.space8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space12),
    ) {
        if (place == Place.Choose) {
            Box(Modifier.size(MikeDimens.radio), contentAlignment = Alignment.Center) {
                MikeIcon(MikeIcons.folder, contentDescription = null, tint = colors.text2, modifier = Modifier.size(MikeDimens.iconRow))
            }
        } else {
            Radio(selected, colors)
        }
        Column(Modifier.weight(1f)) {
            when (place) {
                Place.General -> {
                    Label(strings.core.generalChat, MikeType.listTitle, colors.text)
                    Label(strings.side.generalChatNote, MikeType.caption, colors.text3)
                }
                is Place.Recent -> {
                    Label(place.folder.name, MikeType.listTitle, colors.text)
                    MiddleText(place.folder.path, MikeType.caption, colors.text3, ltr = true)
                }
                Place.Choose -> Label(strings.side.chooseFolder, MikeType.listTitle, colors.text)
            }
        }
        when (place) {
            is Place.Recent -> Label(
                if (place.missing) strings.side.folderMissing else usedWhen(place.folder.lastUsedAt, now, formats, strings),
                MikeType.caption,
                if (place.missing) colors.failed else colors.text3,
            )
            Place.Choose -> KeyCap(ui.keyMap.chord(Command.NEW_CHAT_IN_FOLDER).label)
            Place.General -> Unit
        }
    }
}

/** `2 h ago` today, else `Yesterday` or `3 Dec` (mockup 08). */
private fun usedWhen(at: Long, now: Long, formats: Formats, strings: MikeStrings): String {
    val text = formats.ago(at, now)
    val sameDay = Instant.ofEpochMilli(at).atZone(formats.zone).toLocalDate() == Instant.ofEpochMilli(now).atZone(formats.zone).toLocalDate()
    return if (sameDay && now - at >= MINUTE) strings.side.ago(text) else text
}

private const val MINUTE = 60_000L

/** Makes each picker's engine anchor tag its own. */
private val anchors = AtomicInteger()

/** The 18 radio of mockup 08: a 2 border, `accent` with an 8 dot when chosen, `line-strong` otherwise. */
@Composable
private fun Radio(selected: Boolean, colors: MikeColors) {
    Box(
        Modifier
            .size(MikeDimens.radio)
            .border(MikeDimens.radioBorder, if (selected) colors.accent else colors.lineStrong, MikeDimens.radiusFull),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Box(Modifier.size(MikeDimens.radioDot).background(colors.accent, MikeDimens.radiusFull))
    }
}

/**
 * `Engine [Codex ▾]  Model [Codex standard · High]` (mockup 08). The engine chip opens the same
 * choices as the model menu's left column: Codex and Claude, each with its state; one that cannot
 * run a chat now is greyed with the reason and cannot be picked. The model is the one new chats on
 * that engine get (`NodeSettings.engineDefaults`), shown when the node names one.
 */
@Composable
private fun EngineLine(node: NodeState, engine: Engine, model: NewChatModel, strings: MikeStrings) {
    val colors = LocalMikeColors.current
    val name = engineName(engine, strings)
    // The anchor's tag is this picker's own: a picker that is still fading out must not share it.
    val anchor = remember { SideTags.pickerEngineAnchor(anchors.incrementAndGet()) }
    Row(
        Modifier.fillMaxWidth().padding(top = MikeDimens.space16),
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(strings.side.engine, style = MikeType.caption, color = colors.text3)
        Box(Modifier.testTag(SideTags.pickerEngine)) {
            Chip(
                name,
                onClick = { model.engineMenuOpen = !model.engineMenuOpen },
                modifier = Modifier
                    .overlayAnchor(anchor)
                    .semantics {
                        contentDescription = strings.side.engine
                        stateDescription = name
                    },
                selected = model.engineMenuOpen,
                trailing = MikeIcons.expand,
            )
        }
        val defaults = node.settings.engineDefaults[engine]
        val modelId = defaults?.model
        if (modelId != null) {
            val label = node.engines.firstOrNull { it.kind == engine }?.models?.firstOrNull { it.id == modelId }?.displayName ?: modelId
            Spacer(Modifier.size(MikeDimens.space4))
            Text(strings.side.model, style = MikeType.caption, color = colors.text3)
            Chip(listOfNotNull(label, defaults.effort?.let { strings.side.effort(it) }).joinToString(" · "), onClick = null)
        }
    }
    if (model.engineMenuOpen) {
        val close = { model.engineMenuOpen = false }
        Anchored(anchor, onDismiss = close) {
            Menu(
                items = offeredEngines.map { kind ->
                    val state = node.engines.firstOrNull { it.kind == kind }
                    val reason = engineReason(state, strings)
                    MenuItem(
                        engineName(kind, strings),
                        { model.engine = kind },
                        checked = kind == engine,
                        enabled = reason == null,
                        reason = reason,
                        note = reason ?: (state?.signIn as? SignIn.SignedIn)?.label,
                    )
                },
                onDismiss = close,
                tag = SideTags.pickerEngineMenu,
            )
        }
    }
}

/**
 * A blank chat's place (DESIGN §4.4; inventory N03), drawn in its pane in place of the messages:
 * `New chat · not started`, the folder (name, and the path left to right) or General chat, and
 * `Change folder` (the folder dialog, then `SetChatFolder`) and `No folder` while the node allows a
 * change (`ComposerState.canChangeFolder`, or a missing folder). A refusal shows the node's message.
 * The pane draws it ("Wanted in shared code" of task B9).
 */
@Composable
fun BlankChatPane(summary: ChatSummary, chat: ChatState?, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()
    val screen = ui.sideScreen
    val folder = summary.folder
    val missing = folder?.missing == true
    val canChange = chat?.composer?.canChangeFolder == true || missing

    fun set(path: String?) {
        val intent = SetChatFolder(env.newId(), summary.id, path)
        // The line under the buttons shows a refusal while the pane shows this chat (task W, A7).
        ui.showsOwnRefusal(intent.id) { ui.paneOf(summary.id) >= 0 }
        client.perform(intent) { result ->
            if (result is IntentResult.Refused) screen.folderRefusals[summary.id] = result.message else screen.folderRefusals.remove(summary.id)
        }
    }

    Column(
        modifier.testTag(SideTags.blank(summary.id)).fillMaxWidth().padding(horizontal = MikeDimens.space32, vertical = MikeDimens.space56),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = PICKER_WIDTH).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(MikeDimens.space40).background(colors.surface, MikeDimens.radiusFull),
                contentAlignment = Alignment.Center,
            ) {
                MikeIcon(if (folder == null) MikeIcons.newChat else MikeIcons.folder, contentDescription = null, tint = colors.text2, modifier = Modifier.size(MikeDimens.iconButton))
            }
            Spacer(Modifier.height(MikeDimens.space12))
            Text(strings.side.newChatNotStarted, style = MikeType.title, color = colors.text, textAlign = TextAlign.Center)
            Spacer(Modifier.height(MikeDimens.space8))
            if (folder == null) {
                Label(strings.core.generalChat, MikeType.body, colors.text)
                Label(strings.side.generalChatNote, MikeType.caption, colors.text3)
            } else {
                Label(folder.name, MikeType.body, if (missing) colors.failed else colors.text)
                MiddleText(folder.path, MikeType.caption, colors.text3, ltr = true)
                if (missing) Label(strings.side.folderMissing, MikeType.caption, colors.failed)
            }
            if (canChange) {
                Row(
                    Modifier.padding(top = MikeDimens.space16),
                    horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
                ) {
                    SecondaryButton(
                        if (missing) strings.side.chooseNewFolder else strings.side.changeFolder,
                        { scope.launch { env.platform.pickFolder(folder?.path)?.let(::set) } },
                        Modifier.testTag(SideTags.changeFolder(summary.id)),
                        icon = MikeIcons.folder,
                        small = true,
                    )
                    if (folder != null) {
                        QuietButton(strings.side.useNoFolder, { set(null) }, Modifier.testTag(SideTags.noFolder(summary.id)), small = true)
                    }
                }
                Text(
                    strings.side.youCanChangeThis,
                    Modifier.padding(top = MikeDimens.space12),
                    style = MikeType.caption,
                    color = colors.text3,
                    textAlign = TextAlign.Center,
                )
            }
            screen.folderRefusals[summary.id]?.let {
                Text(it, Modifier.padding(top = MikeDimens.space8), style = MikeType.caption, color = colors.failed, textAlign = TextAlign.Center)
            }
        }
    }
}
