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


package dev.androidagent.desktop.status

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import dev.androidagent.desktop.app.AppActions
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.components.ToastStack
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.list.ListOrb
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.EngineState
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeState
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView

// The node's phases (ruling 12: one centred state, nothing of the shell) and no chat open
// (DESIGN §8, mockup 14). Each says what is true and offers the one next step there is.

/** The chats that need the user, as the window counts them: `needsYou`, and not a helper (its need shows on its parent). */
internal fun needyChats(node: NodeState): List<ChatSummary> = node.chats.filter { it.needsYou && it.parentChatId == null }

/** The chat that has waited longest, as the list's Needs you section orders them: its status's start, else its last activity. */
internal fun oldestNeed(chats: List<ChatSummary>): ChatSummary? = chats.minByOrNull { it.statusSince ?: it.lastActivityAt }

/** What the starting screen says of an engine's runtime: its stage, with the percent while it is prepared. */
internal fun stageText(runtime: RuntimeView, s: StatusStrings): String = when (runtime.stage) {
    RuntimeStage.MISSING -> s.stageMissing
    RuntimeStage.PREPARING -> percentOf(runtime.progress)?.let(s::stagePreparingPercent) ?: s.stagePreparing
    RuntimeStage.READY -> s.stageReady
    RuntimeStage.RUNNING -> s.stageRunning
    RuntimeStage.ERROR -> s.stageError
    RuntimeStage.UNKNOWN -> s.stageUnknown
}

/** The whole window while the node is not READY. */
@Composable
internal fun PhaseScreen(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    Box(modifier.fillMaxSize().background(colors.canvas).testTag(StatusTags.nodePhaseScreen)) {
        Column(
            Modifier
                .align(Alignment.Center)
                .verticalScroll(rememberScrollState())
                .widthIn(max = PHASE_WIDTH)
                .padding(MikeDimens.space24),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        ) {
            when (node.phase) {
                NodePhase.STARTING -> Starting(node)
                NodePhase.FAILED -> Failed(node, client, ui, env)
                // READY never comes here (the app draws the shell); drawn plain all the same.
                NodePhase.READY, NodePhase.UNKNOWN -> Unknown()
            }
        }
        // The shell's toasts are not drawn while the node is not ready: `Copied` shows here.
        ToastStack(ui.toasts, onAction = { ui.toasts.remove(it) }, Modifier.matchParentSize(), onExpire = { ui.toasts.remove(it) })
    }
}

@Composable
private fun Starting(node: NodeState) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.status
    ListOrb(ORB, colors.working)
    Title(s.startingMike, live = true)
    val engines = OFFERED_ENGINES.mapNotNull { kind -> node.engines.firstOrNull { it.kind == kind } }
    if (engines.isNotEmpty()) {
        Spacer(Modifier.height(MikeDimens.space8))
        val shape = RoundedCornerShape(MikeDimens.radius12)
        Column(
            Modifier
                .widthIn(max = STAGES_WIDTH)
                .fillMaxWidth()
                .background(colors.surface, shape)
                .border(MikeDimens.border, colors.line, shape)
                .padding(vertical = MikeDimens.space4),
        ) {
            for (engine in engines) EngineStage(engine)
        }
    }
}

/** One engine of the starting screen: its name, its stage, and a bar while it is prepared. */
@Composable
private fun EngineStage(engine: EngineState) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.status
    val runtime = engine.runtime
    val percent = if (runtime.stage == RuntimeStage.PREPARING) percentOf(runtime.progress) else null
    val ink = when (runtime.stage) {
        RuntimeStage.READY, RuntimeStage.RUNNING -> colors.done
        RuntimeStage.PREPARING -> colors.working
        RuntimeStage.ERROR -> colors.failed
        else -> colors.text3
    }
    Column(
        Modifier
            .testTag(StatusTags.phaseEngine(engine.kind.name))
            .fillMaxWidth()
            .heightIn(min = MikeDimens.optionRow)
            .padding(horizontal = MikeDimens.space12, vertical = MikeDimens.space8),
        verticalArrangement = Arrangement.spacedBy(MikeDimens.space4),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            StatusText(engineName(engine.kind).orEmpty(), MikeType.label, colors.text, Modifier.weight(1f))
            StatusText(stageText(runtime, s), MikeType.note, ink)
        }
        if (percent != null) ProgressLine(percent, colors.working, Modifier.fillMaxWidth().height(MikeDimens.space4))
    }
}

@Composable
private fun Failed(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val s = strings.status
    Icon(MikeIcons.warning, contentDescription = null, tint = colors.failed, modifier = Modifier.size(ICON))
    Title(s.couldNotStart, live = true)
    val problem = node.problem?.let { nodeParagraph(it) }?.takeIf { it.isNotEmpty() }
    if (problem == null) {
        Text(s.noProblemGiven, style = MikeType.body.copy(textAlign = TextAlign.Center), color = colors.text2)
    } else {
        // The node's words, English, kept left to right whatever the window's direction (constraints).
        Text(
            problem,
            modifier = Modifier.testTag(StatusTags.phaseProblem),
            style = MikeType.body.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Center),
            color = colors.text2,
        )
        Spacer(Modifier.height(MikeDimens.space8))
        SecondaryButton(
            strings.core.copyDetails,
            onClick = { AppActions(client, ui, env).copy(problem) },
            modifier = Modifier.testTag(StatusTags.phaseCopy),
            icon = MikeIcons.copy,
        )
    }
}

@Composable
private fun Unknown() {
    val colors = LocalMikeColors.current
    ListOrb(ORB, colors.text3)
    Title(LocalStrings.current.status.unknownPhase, live = true)
}

@Composable
private fun Title(text: String, live: Boolean = false) {
    StatusText(
        text,
        MikeType.title.copy(textAlign = TextAlign.Center),
        LocalMikeColors.current.text,
        Modifier.semantics {
            heading()
            if (live) liveRegion = LiveRegionMode.Polite
        },
        maxLines = 3,
    )
}

/**
 * No chat open (DESIGN §8, mockup 14 "No chat open"): the orb at rest, `Pick a chat or start a
 * new one`, `2 chats need you.` as a link to the one that has waited longest, `New chat` (the
 * place picker, Ctrl+N) and `Open folder` (Ctrl+O).
 */
@Composable
internal fun NoChat(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val s = strings.status
    val needy = needyChats(node)
    Box(modifier.fillMaxSize().testTag(StatusTags.noChatScreen), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = PHASE_WIDTH).padding(MikeDimens.space24),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        ) {
            ListOrb(ORB, colors.text3)
            Title(s.pickAChat)
            val oldest = oldestNeed(needy)
            if (oldest != null) NeedsLink(s.chatsNeedYou(needy.size)) { ui.openChat(oldest.id) }
            Row(Modifier.padding(top = MikeDimens.space12), horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
                PrimaryButton(
                    strings.core.newChat,
                    onClick = { AppActions(client, ui, env).newChat() },
                    modifier = Modifier.testTag(StatusTags.noChatNewChat),
                    icon = MikeIcons.newChat,
                    key = keys(ui, Command.NEW_CHAT),
                    small = true,
                )
                SecondaryButton(
                    strings.core.openFolder,
                    onClick = { ui.offer(Command.NEW_CHAT_IN_FOLDER) },
                    modifier = Modifier.testTag(StatusTags.noChatOpenFolder),
                    icon = MikeIcons.folder,
                    key = keys(ui, Command.NEW_CHAT_IN_FOLDER),
                    small = true,
                )
            }
        }
    }
}

/** `2 chats need you.` in `needs`, a link: underlined on hover, a focus ring, role Button. */
@Composable
private fun NeedsLink(text: String, onClick: () -> Unit) {
    val colors = LocalMikeColors.current
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val shape = RoundedCornerShape(MikeDimens.radius6)
    StatusText(
        text,
        MikeType.label.copy(textDecoration = if (hovered) TextDecoration.Underline else TextDecoration.None),
        colors.needs,
        Modifier
            .testTag(StatusTags.noChatNeedsLink)
            .focusRing(shape)
            .clickable(source, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = MikeDimens.space4, vertical = MikeDimens.space2),
    )
}

/** The chord of [command] as a key cap shows it (`Ctrl N`), from the user's keys. */
private fun keys(ui: AppState, command: Command): String = ui.keyMap.chord(command).text.replace('+', ' ')

private val ORB = MikeDimens.space56 + MikeDimens.space8
private val ICON = MikeDimens.space40
private val PHASE_WIDTH = MikeDimens.messageColumnMax
private val STAGES_WIDTH = MikeDimens.space40 * 9
