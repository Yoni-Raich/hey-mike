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


package dev.androidagent.desktop.chips

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.Anchored
import dev.androidagent.desktop.composer.blockedText
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.node.ChatState
import dev.androidagent.node.NodeState
import dev.androidagent.node.SetPlanMode

/*
 * The slots of this group (task A7). Each signature is fixed: the shell calls it, and a phase-B
 * task fills the body but never changes the parameters. `act` in the brief is the three
 * parameters `client`, `ui`, `env`; a body that needs the shared actions makes
 * `AppActions(client, ui, env)`.
 */

/**
 * The chips under the composer's field (DESIGN §4.2, task B8): the picked skill, model and
 * effort, permission, Plan, the context, `/ Skills` ([ChipRow]). It also runs this pane's keys
 * Ctrl+M (the model menu) and Ctrl+Shift+P (plan mode, only when `canPlan`), and opens the slash
 * menu when `/` is typed at the start of an empty-of-slash field (`pane.composer`).
 */
@Composable
fun ComposerChips(node: NodeState, chat: ChatState, pane: PaneModel, paneIndex: Int, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val all = LocalStrings.current
    val strings = all.chips
    val model = remember(pane) { chipsModel(pane) }
    val current by rememberUpdatedState(chat)
    val formats = remember(all.language, env.zone) { Formats(all.language, env.zone) }

    // `/` typed at the start of the field opens the slash menu; the chips' own writes are not typing.
    LaunchedEffect(pane, paneIndex) {
        snapshotFlow { pane.composer.text }.collect { now ->
            val before = model.seenText
            model.seenText = now
            if (before != null && now != before && now.startsWith("/") && !before.startsWith("/") && ui.surface == null) {
                openSlash(pane, paneIndex, ui, fromField = true, query = now.drop(1).takeWhile { !it.isWhitespace() })
            }
        }
    }

    // Ctrl+M and Ctrl+Shift+P of this pane.
    LaunchedEffect(ui.offered) {
        ui.take(Command.MODEL_MENU, pane = paneIndex)?.let { toggle(ui, Surface.ModelMenu(paneIndex)) }
        ui.take(Command.PLAN_MODE, pane = paneIndex)?.let {
            val now = current
            if (now.composer.canPlan) client.perform(SetPlanMode(env.newId(), now.chatId, !now.planMode))
        }
    }

    val open = when (val surface = ui.surface) {
        Surface.ModelMenu(paneIndex) -> OpenMenu.MODEL
        Surface.PermissionMenu(paneIndex) -> OpenMenu.PERMISSION
        Surface.SlashMenu(paneIndex) -> OpenMenu.SLASH
        else -> if (surface is Surface.Dialog && surface.kind == FullAccessDialog(chat.chatId)) OpenMenu.PERMISSION else null
    }
    val usage = chat.usage
    val tooltip = if (usage?.context != null && usage.contextWindow != null) strings.contextOf(formats.tokens(usage.context!!), formats.tokens(usage.contextWindow!!)) else null
    ChipRow(
        chat = chat,
        paneIndex = paneIndex,
        openMenu = open,
        skill = chat.skills.firstOrNull { it.name == model.skill },
        skillName = model.skill,
        contextTooltip = tooltip,
        blockedReason = chat.composer.blocked?.let { blockedText(it, all.composer) },
        onModel = { toggle(ui, Surface.ModelMenu(paneIndex)) },
        onPermission = { toggle(ui, Surface.PermissionMenu(paneIndex)) },
        onPlan = { client.perform(SetPlanMode(env.newId(), chat.chatId, !chat.planMode)) },
        onSkills = { openSlash(pane, paneIndex, ui, fromField = false, query = "") },
        onRemoveSkill = { model.skill = null },
        strings = strings,
        core = all.core,
        modifier = modifier,
    )
}

private fun toggle(ui: AppState, surface: Surface) {
    if (ui.surface == surface) ui.closeSurface() else ui.open(surface)
}

/**
 * The model, permission and slash menus ([Surface.ModelMenu], [Surface.PermissionMenu],
 * [Surface.SlashMenu]) beside their chips, and the full-access dialog ([FullAccessDialog]),
 * through the overlay layer. Called whenever a surface is open; draws only its own. A menu whose
 * pane or chat is gone closes, and sends nothing.
 */
@Composable
fun ChipSurfaces(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val open = ui.surface
    if (open is Surface.Dialog) {
        val kind = open.kind
        if (kind is FullAccessDialog) FullAccessAsk(kind.chatId, client, ui, env)
        return
    }
    val paneIndex = when (open) {
        is Surface.ModelMenu -> open.pane
        is Surface.PermissionMenu -> open.pane
        is Surface.SlashMenu -> open.pane
        else -> return
    }
    val pane = ui.panes.getOrNull(paneIndex)
    if (pane == null) {
        LaunchedEffect(open) { if (ui.surface == open) ui.closeSurface() }
        return
    }
    val chat by remember(pane.chatId) { client.chat(pane.chatId) }.collectAsState()
    val ready = chat ?: return
    if (ready.gone) {
        LaunchedEffect(open) { if (ui.surface == open) ui.closeSurface() }
        return
    }
    fun close() {
        if (ui.surface == open) ui.closeSurface()
    }
    when (open) {
        is Surface.ModelMenu -> Anchored(ChipsTags.modelChip(paneIndex), onDismiss = ::close) {
            Box(modifier.testTag(ChipsTags.chipSurfaces)) { ModelMenu(node, ready, pane, client, ui, env) }
        }
        is Surface.PermissionMenu -> Anchored(ChipsTags.permissionChip(paneIndex), onDismiss = ::close) {
            Box(modifier.testTag(ChipsTags.chipSurfaces)) { PermissionMenu(ready, client, ui, env) }
        }
        is Surface.SlashMenu -> Anchored(ChipsTags.skillsChip(paneIndex), onDismiss = { if (ui.surface == open) dismissSlash(pane, client, ui, env) }) {
            Box(modifier.testTag(ChipsTags.chipSurfaces)) { SlashMenu(ready, pane, client, ui, env) }
        }
        else -> Unit
    }
}
