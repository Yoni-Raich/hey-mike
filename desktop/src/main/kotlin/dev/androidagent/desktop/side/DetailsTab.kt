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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.AppActions
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.ScrollArea
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatState
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.HelperStatus
import dev.androidagent.node.HelperView
import dev.androidagent.node.LocalNode
import dev.androidagent.node.NodeKind
import dev.androidagent.node.NodeState
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.SignIn
import dev.androidagent.node.StopChat
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt

/** Where the node runs, in words: `This computer · Desk`. A kind no build knows gives the name alone. */
fun nodeLine(kind: NodeKind, local: Boolean, name: String, strings: MikeStrings): String = when (kind) {
    NodeKind.DESKTOP -> if (local) strings.side.thisComputer(name) else strings.side.computer(name)
    NodeKind.PHONE -> strings.side.phone(name)
    NodeKind.SERVER -> strings.side.server(name)
    NodeKind.UNKNOWN -> name
}

/** An engine's name: Codex and Claude as products; another engine by its contract name (ruling 12); one no build knows in words. */
fun engineName(engine: Engine, strings: MikeStrings): String = when (engine) {
    Engine.CODEX -> "Codex"
    Engine.CLAUDE -> "Claude"
    Engine.ANTIGRAVITY -> engine.name.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
    Engine.UNKNOWN -> strings.side.engineUnknown
}

/**
 * Why a chat cannot start on [state]'s engine now, or null when it can (`EngineState.ready`). An
 * engine the node does not list is not installed; a stage or a sign-in no build knows is `Not ready`.
 */
fun engineReason(state: EngineState?, strings: MikeStrings): String? {
    val s = strings.side
    if (state == null) return s.notInstalled
    if (state.ready) return null
    return when (state.runtime.stage) {
        RuntimeStage.MISSING -> s.notInstalled
        RuntimeStage.PREPARING -> s.preparing(((state.runtime.progress ?: 0f) * 100).roundToInt().coerceIn(0, 100))
        RuntimeStage.ERROR -> s.setupFailed
        RuntimeStage.UNKNOWN -> s.notReady
        RuntimeStage.READY, RuntimeStage.RUNNING -> when (state.signIn) {
            SignIn.SignedOut -> s.signedOut
            is SignIn.InProgress -> s.signingIn
            is SignIn.Failed -> s.signInFailed
            is SignIn.SignedIn, SignIn.Unknown, SignIn.Unrecognized -> s.notReady
        }
    }
}

/** A helper's status in words; a value no build knows is `Status unknown`. */
fun helperStatusText(status: String, strings: MikeStrings): String = when (status) {
    HelperStatus.QUEUED -> strings.side.queued
    HelperStatus.STARTING -> strings.core.starting
    HelperStatus.RUNNING -> strings.side.running
    HelperStatus.WAITING_FOR_USER -> strings.side.waitingForYou
    HelperStatus.STOPPING -> strings.core.stopping
    HelperStatus.COMPLETED -> strings.core.done
    HelperStatus.FAILED -> strings.core.failed
    HelperStatus.CANCELLED -> strings.core.stopped
    else -> strings.side.statusUnknown
}

/** A helper still in progress, with a chat to stop: it offers Stop. A status no build knows offers nothing. */
private fun HelperView.canStop(): Boolean =
    chatId != null && status in setOf(HelperStatus.QUEUED, HelperStatus.STARTING, HelperStatus.RUNNING, HelperStatus.WAITING_FOR_USER)

private fun helperColor(status: String, colors: MikeColors): Color = when (status) {
    HelperStatus.QUEUED, HelperStatus.STARTING, HelperStatus.RUNNING -> colors.working
    HelperStatus.WAITING_FOR_USER -> colors.needs
    HelperStatus.COMPLETED -> colors.done
    HelperStatus.FAILED -> colors.failed
    else -> colors.text3
}

/** `Today 14:20`, else `5 Dec, 14:20`. */
private fun whenText(at: Long, now: Long, formats: Formats, strings: MikeStrings): String {
    val day = Instant.ofEpochMilli(at).atZone(formats.zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(formats.zone).toLocalDate()
    return if (day == today) strings.side.todayAt(formats.clock(at)) else formats.resetTime(at, now)
}

/**
 * The Details tab (DESIGN §4.3): where the chat runs (`This computer · Desk`), its folder, its
 * engine and model, the engine's thread id, the chat id, when it was made and last active, and its
 * helpers with their status and Stop for one in progress. Ids are mono and left to right, each
 * with Copy.
 */
@Composable
internal fun DetailsTab(node: NodeState, chat: ChatState?, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val strings = LocalStrings.current
    val colors = LocalMikeColors.current
    val summary = chat?.summary
    if (chat == null || summary == null) {
        EmptyNote(strings.side.nothingYet, modifier, tag = SideTags.details)
        return
    }
    val formats = remember(strings.language, env.zone) { Formats(strings.language, env.zone) }
    val now = env.clock()
    val actions = AppActions(client, ui, env)
    val info = client.node.info
    val name = node.settings.nodeName.ifBlank { info.id }
    ScrollArea(modifier.testTag(SideTags.details)) {
        Column(Modifier.fillMaxWidth().padding(MikeDimens.space12), verticalArrangement = Arrangement.spacedBy(MikeDimens.space12)) {
            Card {
                Field(strings.side.runsOn) {
                    Value(nodeLine(info.kind, client.node is LocalNode, name, strings), Modifier.weight(1f))
                    CopyButton(strings.side.copyName, SideTags.copyNodeName) { actions.copy(name) }
                }
                Field(strings.side.folder) {
                    val folder = summary.folder
                    Column(Modifier.weight(1f)) {
                        if (folder == null) {
                            Value(strings.core.generalChat)
                            Text(strings.side.noFolderGeneral, style = MikeType.caption, color = colors.text3)
                        } else {
                            Value(folder.name)
                            MiddleText(folder.path, MikeType.caption, colors.text3, ltr = true)
                            if (folder.missing) Text(strings.side.folderMissing, style = MikeType.caption, color = colors.failed)
                        }
                    }
                }
                Field(strings.side.engine) {
                    val engine = chat.selection.engine
                    val known = engine == Engine.CODEX || engine == Engine.CLAUDE
                    Column(Modifier.weight(1f)) {
                        Value(engineName(engine, strings), color = if (known) colors.text else colors.text2)
                        Text(Bidi.auto(modelText(chat, node, strings), strings.language), style = MikeType.caption, color = colors.text3)
                    }
                }
                Field(strings.side.threadId) {
                    val thread = chat.engineThreadId
                    if (thread == null) {
                        Value(strings.side.notStartedYet, Modifier.weight(1f), color = colors.text3)
                    } else {
                        MiddleText(thread, MikeType.codeSm, colors.text, Modifier.weight(1f), ltr = true)
                        CopyButton(strings.side.copyThreadId, SideTags.copyThreadId) { actions.copy(thread) }
                    }
                }
                Field(strings.side.chatId) {
                    MiddleText(chat.chatId, MikeType.codeSm, colors.text, Modifier.weight(1f), ltr = true)
                    CopyButton(strings.core.copyChatId, SideTags.copyChatId) { actions.copy(chat.chatId) }
                }
                Field(strings.side.created) { Value(whenText(summary.createdAt, now, formats, strings), Modifier.weight(1f)) }
                Field(strings.side.lastActive, last = true) { Value(whenText(summary.lastActivityAt, now, formats, strings), Modifier.weight(1f)) }
            }
            if (chat.helpers.isNotEmpty()) {
                Card {
                    Overline(strings.side.helpers, Modifier.padding(bottom = MikeDimens.space4))
                    for (helper in chat.helpers) {
                        HelperRow(helper) { helper.chatId?.let { client.perform(StopChat(env.newId(), it)) } }
                    }
                }
            }
        }
    }
}

/** The chat's model and effort (`Codex standard · High`), or the engine's default. */
private fun modelText(chat: ChatState, node: NodeState, strings: MikeStrings): String {
    val selection = chat.selection
    val id = selection.model ?: return strings.side.defaultModel
    val models = selection.catalog + node.engines.flatMap { it.models }
    val label = models.firstOrNull { it.id == id && it.engine == selection.engine }?.displayName ?: id
    return listOfNotNull(label, selection.effort?.let { strings.side.effort(it) }).joinToString(" · ")
}

/** A block of the tab (mockup `.det`): on the canvas, a `line` border, radius 12, padding 12. */
@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.radius12)
    Column(
        Modifier.fillMaxWidth().background(colors.canvas, shape).border(MikeDimens.border, colors.line, shape).padding(MikeDimens.space12),
        content = content,
    )
}

/** A label (overline) over its value row; 10 apart from the next (mockup `.dl`). */
@Composable
private fun Field(label: String, last: Boolean = false, value: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = if (last) 0.dp else MikeDimens.space12)) {
        Overline(label, Modifier.padding(bottom = MikeDimens.space2))
        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = MikeDimens.denseTarget), verticalAlignment = Alignment.CenterVertically, content = value)
    }
}

/** A value: 13/18, `text`, one line, in its own direction. */
@Composable
private fun Value(text: String, modifier: Modifier = Modifier, color: Color? = null) {
    Text(
        Bidi.auto(text, LocalStrings.current.language),
        modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(text) },
        style = MikeType.body,
        color = color ?: LocalMikeColors.current.text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun CopyButton(label: String, tag: String, onClick: () -> Unit) {
    IconButton(MikeIcons.copy, label, onClick, Modifier.testTag(tag), size = MikeDimens.buttonSmall)
}

/** A helper: a status dot, its title, its status and progress, and Stop while it is in progress. */
@Composable
private fun HelperRow(helper: HelperView, onStop: () -> Unit) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    Row(
        Modifier.testTag(SideTags.helper(helper.id)).fillMaxWidth().padding(vertical = MikeDimens.space4),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        Box(Modifier.size(MikeDimens.space8).background(helperColor(helper.status, colors), MikeDimens.radiusFull))
        Column(Modifier.weight(1f)) {
            Text(Bidi.auto(helper.title, strings.language), style = MikeType.label, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val line = listOfNotNull(helperStatusText(helper.status, strings), helper.progress?.let { Bidi.auto(it, strings.language) }).joinToString(" · ")
            Text(line, style = MikeType.caption, color = colors.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (helper.canStop()) {
            SecondaryButton(strings.core.stop, onStop, Modifier.testTag(SideTags.helperStop(helper.id)), icon = MikeIcons.stop, small = true)
        }
    }
}
