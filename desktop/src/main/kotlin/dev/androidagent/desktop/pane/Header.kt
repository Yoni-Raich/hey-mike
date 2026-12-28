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


package dev.androidagent.desktop.pane

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.lerp
import dev.androidagent.desktop.chips.Ring
import dev.androidagent.desktop.components.AgentOrb
import dev.androidagent.desktop.status.usageLine
import dev.androidagent.desktop.status.usageWindows
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.node.RunView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.DrawerButton
import dev.androidagent.desktop.app.FoldedPaneChips
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.MikeTextField
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.components.overlayAnchor
import dev.androidagent.desktop.components.tooltip
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.Engine
import dev.androidagent.node.ModelSelection
import dev.androidagent.node.RunStage
import kotlinx.coroutines.delay

/**
 * The pane header (DESIGN §4.2, mockup 01 `.ph`): 56 high, padding 20/10, a `line` under it.
 * At its start the shell's list button and folded-pane chips; then the title over the place
 * line; then the run pill (or the Esc hint), Stop, the side-area button, the split button and ⋯.
 *
 * Narrower than [COMPACT_BELOW] it drops the split button (the menu still has Open in new pane)
 * and the pill's word; narrower than [TIGHT_BELOW], Stop keeps only its icon.
 */
@Composable
internal fun HeaderView(
    summary: ChatSummary,
    chat: ChatState?,
    pane: PaneModel,
    paneIndex: Int,
    client: NodeClient,
    ui: AppState,
    env: AppEnvironment,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val s = strings.pane
    val actions = remember(client, ui, env) { PaneActions(client, ui, env) }
    val live = chat?.takeUnless { it.gone }
    HeaderCommands(summary, live, pane, paneIndex, ui, actions)

    val run = live?.run
    val formats = remember(env, ui.prefs) { Formats(env.zone) }
    val now = rememberNow(env, ticking = run?.active == true)
    val pill = run?.let { runPill(it, now, strings.core, s, formats) }
    val armed = pane.escArmedAt
    LaunchedEffect(armed) {
        if (armed == null) return@LaunchedEffect
        val left = PaneActions.ESC_WINDOW_MILLIS - (env.clock() - armed)
        if (left > 0) delay(left)
        if (pane.escArmedAt == armed) pane.escArmedAt = null
    }
    val stopShown = live != null && (live.run.active || live.composer.canStop)

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(MikeDimens.paneHeader)
            .drawBehind {
                val y = size.height - MikeDimens.border.toPx() / 2
                drawLine(colors.line, Offset(0f, y), Offset(size.width, y), MikeDimens.border.toPx())
            },
    ) {
        val compact = maxWidth < COMPACT_BELOW
        val tight = maxWidth < TIGHT_BELOW
        Row(
            Modifier
                .fillMaxWidth()
                .height(MikeDimens.paneHeader)
                .padding(start = MikeDimens.paneHeaderPaddingStart, end = MikeDimens.paneHeaderPaddingEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText),
        ) {
            DrawerButton(paneIndex = paneIndex, client = client, ui = ui)
            FoldedPaneChips(paneIndex = paneIndex, client = client, ui = ui)
            if (!tight && !pane.screen.renaming) {
                val pick = live?.selection
                val engine = pick?.pending?.takeUnless { it.waitsForIdle }?.engine ?: pick?.engine ?: summary.engine
                PaneOrb(client, engine, run, pill?.tone)
            }
            Column(Modifier.weight(1f)) {
                if (pane.screen.renaming) {
                    RenameField(pane, paneIndex, actions)
                } else {
                    Title(summary, pane, paneIndex, actions)
                }
                PlaceLine(summary, live?.selection, paneIndex, actions)
            }
            when {
                armed != null && actions.escArmed(pane, env.clock()) -> EscHint(s.pressEscAgain, Modifier.testTag(PaneTags.escHint(paneIndex)))
                pill != null -> {
                    val started = run?.startedAt
                    val shown = if (compact && pill.glyph == ChatStatus.WORKING && started != null) pill.copy(text = formats.elapsed(now - started)) else pill
                    RunPillView(shown, actions::showActivity, Modifier.testTag(PaneTags.pill(paneIndex)).tooltip(pill.text))
                }
            }
            if (stopShown) {
                val reason = if (live?.run?.stage == RunStage.STOPPING) strings.core.stopping else null
                if (tight) {
                    IconButton(
                        MikeIcons.stop, strings.core.stop, { actions.stop(live) },
                        Modifier.testTag(PaneTags.stop(paneIndex)), enabled = live?.composer?.canStop == true, key = "Ctrl .", reason = reason,
                    )
                } else {
                    SecondaryButton(
                        strings.core.stop, { actions.stop(live) },
                        Modifier.tooltip(s.stopTooltip, "Ctrl .").testTag(PaneTags.stop(paneIndex)),
                        enabled = live?.composer?.canStop == true, icon = MikeIcons.stop, small = true, reason = reason,
                    )
                }
            }
            IconButton(
                MikeIcons.sideArea, s.sideArea, { ui.side.open = !ui.side.open },
                Modifier.testTag(PaneTags.sideButton(paneIndex)), selected = ui.side.open, key = "Ctrl J",
            )
            if (!compact) {
                IconButton(
                    MikeIcons.add, s.openBeside, actions::openBeside,
                    Modifier.testTag(PaneTags.splitButton(paneIndex)), enabled = ui.canOpenPane, key = "Ctrl \\", reason = s.threePanesOpen,
                )
            }
            IconButton(
                MikeIcons.more, s.moreActions, { ui.open(Surface.PaneMenu(paneIndex)) },
                Modifier.overlayAnchor(PaneTags.menuButton(paneIndex)), selected = (ui.surface as? Surface.PaneMenu)?.pane == paneIndex,
            )
        }
    }
}

/**
 * The pane keys the key router offers this pane: Ctrl+. stops, Ctrl+F opens the find bar, F3 and
 * Shift+F3 step through its matches, F2 renames.
 */
@Composable
private fun HeaderCommands(summary: ChatSummary, chat: ChatState?, pane: PaneModel, paneIndex: Int, ui: AppState, actions: PaneActions) {
    val offered = ui.offered
    LaunchedEffect(offered) {
        if (offered == null || offered.pane != paneIndex) return@LaunchedEffect
        when (offered.command) {
            Command.STOP_CHAT -> ui.take(Command.STOP_CHAT, paneIndex)?.let { actions.stop(chat) }
            Command.FIND -> ui.take(Command.FIND, paneIndex)?.let { actions.openFind(pane) }
            Command.FIND_NEXT, Command.FIND_PREVIOUS -> ui.take(offered.command, paneIndex)?.let {
                val count = pane.find?.let { findMatches(chat?.messages.orEmpty(), it.query.text).size } ?: 0
                actions.stepFind(pane, count, if (offered.command == Command.FIND_NEXT) 1 else -1)
            }
            Command.RENAME_CHAT -> ui.take(Command.RENAME_CHAT, paneIndex)?.let { actions.startRename(pane, summary) }
            else -> Unit
        }
    }
}

/** The title: 16/24 SemiBold, one line with an end ellipsis and the whole title as its tooltip; a double click renames. */
@Composable
private fun Title(summary: ChatSummary, pane: PaneModel, paneIndex: Int, actions: PaneActions) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.pane
    Label(
        summary.title,
        MikeType.title,
        if (summary.titlePending) colors.text2 else colors.text,
        Modifier
            .testTag(PaneTags.title(paneIndex))
            .tooltip(summary.title)
            .semantics {
                heading()
                contentDescription = s.titleHint
            }
            .pointerInput(summary.id) { detectTapGestures(onDoubleTap = { actions.startRename(pane, summary) }) },
    )
}

/** The title in place as a field (DESIGN §4.2): Enter saves, Esc leaves; the focus leaving saves too, as in the list. */
@Composable
private fun RenameField(pane: PaneModel, paneIndex: Int, actions: PaneActions) {
    val s = LocalStrings.current.pane
    val screen = pane.screen
    val requester = remember { FocusRequester() }
    var hadFocus by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
    MikeTextField(
        value = screen.renameText,
        onValueChange = { screen.renameText = it },
        placeholder = s.renameField,
        label = s.renameField,
        modifier = Modifier
            .testTag(PaneTags.renameField(paneIndex))
            .fillMaxWidth()
            .focusRequester(requester)
            .onFocusChanged {
                if (it.hasFocus) {
                    hadFocus = true
                } else if (hadFocus && screen.renaming) {
                    actions.commitRename(pane)
                }
            }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                    actions.cancelRename(pane)
                    pane.focusComposer() // the field goes; the focus stays in the pane
                    true
                } else {
                    false
                }
            },
        textStyle = MikeType.title,
        minHeight = MikeDimens.buttonSmall,
        contentPadding = PaddingValues(horizontal = MikeDimens.space4),
        onSubmit = {
            actions.commitRename(pane)
            pane.focusComposer()
        },
    )
}

/**
 * The place line (12/16 `text-3`): the folder icon and the path, left to right and shortened in
 * the middle to fit, the whole path as its tooltip, a click opening the Files tab; or
 * `General chat`. Then the engine, and the model and effort of the next message.
 */
@Composable
private fun PlaceLine(summary: ChatSummary, selection: ModelSelection?, paneIndex: Int, actions: PaneActions) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val s = strings.pane
    val style = MikeType.caption
    val parts = placeParts(summary, selection, strings.core.generalChat, s, false)
    Row(
        Modifier.testTag(PaneTags.place(paneIndex)).fillMaxWidth().height(PLACE_HEIGHT),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PLACE_GAP),
    ) {
        val folder = summary.folder
        if (folder != null) {
            MikeIcon(
                if (folder.missing) MikeIcons.warning else MikeIcons.folder,
                contentDescription = null,
                tint = if (folder.missing) colors.needs else colors.text3,
                modifier = Modifier.size(MikeDimens.iconChip),
            )
            MiddleText(
                folder.path,
                style.copy(color = if (folder.missing) colors.needs else colors.text3),
                Modifier
                    .weight(1f, fill = false)
                    .tooltip(folder.path)
                    .focusRing(RoundedCornerShape(MikeDimens.radius6))
                    .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClickLabel = strings.core.files) { actions.showFiles() },
                description = s.folder(Bidi.ltr(folder.path)),
                textTag = PaneTags.path(paneIndex),
            )
        } else {
            Label(strings.core.generalChat, style, colors.text3)
        }
        for (part in parts) {
            Text(DOT, style = style, color = colors.text3, maxLines = 1, modifier = Modifier.clearAndSetSemantics { })
            Label(part, style, colors.text3)
        }
    }
}

/**
 * The words after the folder on the place line: the engine's name (ruling 12: another engine's
 * name as the contract gives it; an unknown one in plain words), then the model and its effort
 * when the chat names a model. A pick that applies to the next message (`pending`, not waiting
 * for the chat to be free) is what the next message uses, so it is shown. A model's name before
 * its effort keeps its own direction in a line that reads right to left when [rtl]. Pure.
 */
internal fun placeParts(summary: ChatSummary, selection: ModelSelection?, generalChat: String, s: PaneStrings, rtl: Boolean = false): List<String> {
    val pending = selection?.pending?.takeUnless { it.waitsForIdle }
    val engine = pending?.engine ?: selection?.engine ?: summary.engine
    val model = (if (pending != null) pending.model else selection?.model)
    val effort = (if (pending != null) pending.effort else selection?.effort)
    val parts = mutableListOf(engineName(engine, s))
    if (model != null) {
        val name = selection?.catalog?.firstOrNull { it.id == model && it.engine == engine }?.displayName ?: model
        parts += if (effort != null) "${Bidi.auto(name, rtl)} · ${effortName(effort, s)}" else name
    }
    return parts
}

/** Codex and Claude by name; another engine of the contract by its own name; an unknown one plainly. */
internal fun engineName(engine: Engine, s: PaneStrings): String = when (engine) {
    Engine.CODEX -> "Codex"
    Engine.CLAUDE -> "Claude"
    Engine.ANTIGRAVITY -> "Antigravity"
    Engine.UNKNOWN -> s.unknownEngine
}

/** The effort words of the model menu (facts §4.4); a value this build does not know as it is. */
internal fun effortName(effort: String, s: PaneStrings): String = when (effort) {
    "low" -> s.effortLow
    "medium" -> s.effortMedium
    "high" -> s.effortHigh
    "xhigh" -> s.effortExtraHigh
    else -> effort
}

/**
 * [text] on one line, left to right (wrapped with `Bidi.ltr`), shortened in the middle
 * (`C:\Users\…\hey-mike`) to the longest form that fits the width it gets. Its text node holds
 * the text as drawn, tagged [textTag]; [description] is read to a screen reader.
 */
@Composable
internal fun MiddleText(text: String, style: TextStyle, modifier: Modifier = Modifier, description: String? = null, textTag: String? = null) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val rtl = false
    BoxWithConstraints(modifier) {
        val max = constraints.maxWidth
        val shown = remember(text, style, max, density, rtl) {
            shortenToFit(text) { candidate ->
                max == Constraints.Infinity ||
                    measurer.measure(Bidi.ltr(Bidi.path(candidate), rtl), style, maxLines = 1, softWrap = false).size.width <= max
            }
        }
        BasicText(
            Bidi.ltr(Bidi.path(shown), rtl),
            style = style,
            maxLines = 1,
            overflow = TextOverflow.Clip,
            modifier = Modifier
                .then(if (textTag != null) Modifier.testTag(textTag) else Modifier)
                .semantics { if (description != null) contentDescription = description },
        )
    }
}

/** The longest middle-shortened form of [text] ([Bidi.middle]) for which [fits] holds; `…` when none does. Pure. */
internal fun shortenToFit(text: String, fits: (String) -> Boolean): String {
    if (fits(text)) return text
    var low = 1
    var high = text.length - 1
    var best = Bidi.middle(text, 1)
    while (low <= high) {
        val mid = (low + high) / 2
        val candidate = Bidi.middle(text, mid)
        if (fits(candidate)) {
            best = candidate
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return best
}

private const val DOT = "·"

/** DESIGN §4.2: the place line is 12/16. Mockup `.place`: gap 5 (the 4 of the theme here). */
private val PLACE_HEIGHT: Dp = 16.dp
private val PLACE_GAP: Dp = MikeDimens.space4

/** Same meter as the phone: the arc shows usage of the shortest reported window. */
@Composable
private fun PaneOrb(client: NodeClient, engine: Engine, run: RunView?, tone: PillTone?) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current.status
    val state = client.state.collectAsState().value
    val limits = state.engines.firstOrNull { it.kind == engine }?.usage.orEmpty()
    val windows = remember(limits) { usageWindows(limits) }
    val used = windows.firstOrNull()?.let { (100 - it.left) / 100f } ?: 0f
    val meter = if (used <= 0.5f) lerp(colors.accent, colors.needs, used * 2)
        else lerp(colors.needs, colors.failed, used * 2 - 1)
    val busy = tone == PillTone.WORKING
    val tint = when {
        tone == PillTone.NEEDS -> colors.needs
        run?.stage == RunStage.ERROR -> colors.failed
        run?.stage == RunStage.CONTROLLING -> colors.working
        tone == PillTone.NEUTRAL -> colors.text3
        else -> colors.accent
    }
    val level = when {
        !busy -> 0.08f
        run?.stage == RunStage.CONTROLLING -> 0.42f
        run?.stage == RunStage.TOOL -> 0.34f
        else -> 0.26f
    }
    Box(
        Modifier.size(MikeDimens.space40).tooltip(usageLine(windows, strings) ?: strings.usageNotRead),
        contentAlignment = Alignment.Center,
    ) {
        Ring(used, meter, colors.line, Modifier.size(MikeDimens.space40))
        AgentOrb(tint, Modifier.size(MikeDimens.space32), activity = level, running = busy)
    }
}

/** Below these widths the header makes room (see [HeaderView]). */
private val COMPACT_BELOW: Dp = 720.dp
private val TIGHT_BELOW: Dp = 420.dp
