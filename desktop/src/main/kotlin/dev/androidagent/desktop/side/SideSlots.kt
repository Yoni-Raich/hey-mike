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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.app.SideTab
import dev.androidagent.desktop.components.Choice
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.Tabs
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.node.ChatState
import dev.androidagent.node.NodeState

/*
 * The slots of this group (task A7). Each signature is fixed: the shell calls it, and a phase-B
 * task fills the body but never changes the parameters. `act` in the brief is the three
 * parameters `client`, `ui`, `env`; a body that needs the shared actions makes
 * `AppActions(client, ui, env)`.
 */

/**
 * The side area (DESIGN §4.3): Activity, Files, Details and Subagents of the focused pane's chat. [chat] and
 * [pane] are null when no pane is open, [chat] also until the state arrives. The shell docks it
 * or lays it over the panes; its tab and width are in `ui.side`.
 *
 * On `chrome`: the tab row (44, the tabs and Close at the end edge), then the tab. The tab is
 * remembered per pane: when the focused pane changes, the side area shows the tab that pane's
 * chat showed last ([SideScreen.tabs]); Ctrl+Shift+1/2/3/4 and a click change it for that pane.
 */
@Composable
fun SideArea(node: NodeState, chat: ChatState?, pane: PaneModel?, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val screen = ui.sideScreen
    val chatId = pane?.chatId
    LaunchedEffect(chatId) {
        if (chatId != null) screen.tabs[chatId]?.let { ui.side.tab = it }
    }
    LaunchedEffect(chatId, ui.side.tab) {
        // Read now, not the key: the effect above may just have changed it.
        if (chatId != null) screen.tabs[chatId] = ui.side.tab
    }
    val shown = chat?.takeUnless { it.gone || it.chatId != chatId }
    Column(modifier.testTag(SideTags.sideArea).background(colors.chrome)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(MikeDimens.sideTabs)
                .drawBehind {
                    val y = size.height - MikeDimens.border.toPx() / 2
                    drawLine(colors.line, Offset(0f, y), Offset(size.width, y), MikeDimens.border.toPx())
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tabs(
                listOf(Choice(strings.core.activity), Choice(strings.core.files), Choice(strings.core.details), Choice(strings.side.subagents)),
                selected = ui.side.tab.ordinal,
                onSelect = { ui.side.tab = SideTab.entries[it] },
                modifier = Modifier.weight(1f),
                tag = SideTags.tabs,
            )
            IconButton(
                MikeIcons.close,
                strings.side.closeSideArea,
                { ui.side.open = false },
                Modifier.testTag(SideTags.close).padding(end = MikeDimens.space8),
                key = ui.keyMap.chord(Command.TOGGLE_SIDE).label,
            )
        }
        val body = Modifier.weight(1f).fillMaxWidth()
        when (ui.side.tab) {
            SideTab.ACTIVITY -> ActivityTab(shown, client, ui, env, body)
            SideTab.FILES -> FilesTab(shown, client, ui, env, body)
            SideTab.DETAILS -> DetailsTab(node, shown, client, ui, env, body)
            SideTab.SUBAGENTS -> SubagentsTab(node, chatId, client, ui, env, body)
        }
    }
}

/** New chat, the place picker (DESIGN §4.4), while `ui.surface` is `Surface.NewChat`. The shell calls it only then. */
@Composable
fun NewChatPicker(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    NewChatSurface(node, client, ui, env, modifier)
}
