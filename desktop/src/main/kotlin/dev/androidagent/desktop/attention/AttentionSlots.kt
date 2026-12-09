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


package dev.androidagent.desktop.attention

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.node.NodeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * The slots of this group (task A7). Each signature is fixed: the shell calls it, and a phase-B
 * task fills the body but never changes the parameters. `act` in the brief is the three
 * parameters `client`, `ui`, `env`; a body that needs the shared actions makes
 * `AppActions(client, ui, env)`.
 *
 * The rest of the group is plain logic with no Compose, for plan 2E to call from plain code:
 * `NotificationPlanner`, `TrayModel`, `TrayActions`, `TrayNotice`, `LiveAnnouncer`.
 */

/**
 * The window title (DESIGN §3.1): `Mike` when nothing waits, `Mike — 2 need you` when something
 * does, counting the chats whose parent is null that need the user. In Hebrew the line starts
 * with a right-to-left mark, so it reads right to left wherever the system draws it.
 */
fun windowTitle(node: NodeState, strings: MikeStrings): String = titleWithCount(needYouCount(node), strings)

/**
 * The live regions a screen reader hears (DESIGN §12), drawing nothing visible: a polite region
 * for run status (at most once per 5 s per chat, the latest) and for a chat opened in the
 * focused pane, and an assertive one for approvals and questions. What to say comes from
 * [LiveAnnouncer]; each region holds the last thing said.
 */
@Composable
fun Announcer(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val strings = LocalStrings.current
    val live = remember(strings) { LiveAnnouncer(strings) }
    // Not a picture's state (ruling 4): the regions draw nothing.
    var polite by remember { mutableStateOf("") }
    var assertive by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val timed = remember(live) { HashSet<String>() }

    LaunchedEffect(live, node) {
        val now = env.clock()
        val said = live.observe(node, now)
        if (said.isNotEmpty()) assertive = said.joinToString(" · ") { it.text }
        // Each chat's 5 s are timed from its first change, by a delay of their own, so a change
        // in another chat never pushes them back.
        for (chatId in live.waiting()) {
            if (!timed.add(chatId)) continue
            scope.launch {
                delay(POLITE_MILLIS)
                timed.remove(chatId)
                live.take(chatId)?.let { polite = it.text }
            }
        }
    }

    val opened = ui.opened
    val start = remember { OpenCount(opened) }
    LaunchedEffect(live, opened) {
        if (opened == start.seen) return@LaunchedEffect
        start.seen = opened
        val chatId = ui.focused?.chatId ?: return@LaunchedEffect
        live.opened(client.state.value, chatId)?.let { polite = it.text }
    }

    Box(modifier.testTag(AttentionTags.announcer)) {
        Box(
            Modifier.size(1.dp).testTag(AttentionTags.polite).semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = polite
            },
        )
        Box(
            Modifier.size(1.dp).testTag(AttentionTags.assertive).semantics {
                liveRegion = LiveRegionMode.Assertive
                contentDescription = assertive
            },
        )
    }
}

/** The `AppState.opened` count already seen, so the first composition says nothing. */
private class OpenCount(var seen: Long)

private const val POLITE_MILLIS = 5_000L
