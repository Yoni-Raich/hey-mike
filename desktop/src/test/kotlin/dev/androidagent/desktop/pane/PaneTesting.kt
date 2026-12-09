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

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.MikeApp
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.components.OverlayHost
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.FakePlatform
import dev.androidagent.desktop.testing.FakeSystemLook
import dev.androidagent.desktop.testing.MemoryPrefsStore
import dev.androidagent.desktop.testing.RecordingNotifier
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.testing.testEnvironment
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.theme.MikeTheme
import dev.androidagent.desktop.theme.ThemeMode
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.Intent
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CoroutineScope

/** An [AppTest] whose clock is [now], which the test moves. */
interface PaneTest : AppTest {
    var now: Long
}

/** The tag of the stand-in composer of [paneTest] with `alone`: a focusable that sends Esc to [PaneActions.handleEscape], as the composer will. */
const val COMPOSER_STAND_IN = "paneTest:composer"

/**
 * A UI test of the pane, as `appTest` (dark, [language], the node made on the test's node scope,
 * [SampleNodes.busy] unless given) with a clock the test moves ([PaneTest.now], starting at
 * [SampleNodes.NOW]).
 *
 * With [alone], only that chat's pane is drawn, in the theme and the overlay layer: its header,
 * its states, and a focusable stand-in for the composer ([COMPOSER_STAND_IN]) that hands Esc to
 * [PaneActions.handleEscape], with the pane's surfaces above. The chat is open in pane 0. The
 * pane keeps showing the chat's last summary after the chat is gone, so a gone chat can be seen.
 */
fun paneTest(
    node: (CoroutineScope) -> ScriptedNode = { SampleNodes.busy() },
    language: Language = Language.ENGLISH,
    widthPx: Int = 1440,
    heightPx: Int = 900,
    alone: String? = null,
    block: PaneTest.() -> Unit,
) = uiTest(widthPx, heightPx) {
    val platform = FakePlatform()
    val notifier = RecordingNotifier()
    var clock = SampleNodes.NOW
    val env = testEnvironment(
        clock = { clock },
        platform = platform,
        notifier = notifier,
        look = FakeSystemLook(language = language),
        prefs = MemoryPrefsStore(UiPrefs(language = language)),
    )
    val made = node(scope)
    val state = AppState(env.prefs.load())
    if (alone != null) state.openChat(alone)
    var uiClient: NodeClient? = null
    val test = object : PaneTest, UiTest by this {
        override val node = made
        override val client: NodeClient get() = uiClient ?: error("the client is made with the content")
        override val ui = state
        override val env: AppEnvironment = env
        override val platform = platform
        override val notifier = notifier
        override fun sent(): List<Intent> = made.performed
        override var now: Long
            get() = clock
            set(value) {
                clock = value
            }
    }
    test.setContent {
        val uiScope = rememberCoroutineScope()
        val client = remember { NodeClient(made, uiScope, env).also { uiClient = it } }
        if (alone == null) {
            MikeApp(client, state, env, ThemeMode.DARK, language)
        } else {
            MikeTheme(ThemeMode.DARK, language) {
                OverlayHost {
                    val nodeState by client.state.collectAsState()
                    var last by remember { mutableStateOf<ChatSummary?>(null) }
                    val summary = nodeState.chats.firstOrNull { it.id == alone }?.also { last = it } ?: last
                    val chat by remember { client.chat(alone) }.collectAsState()
                    val pane = state.panes.firstOrNull()
                    if (summary != null && pane != null) {
                        Column(Modifier.fillMaxSize()) {
                            PaneHeader(summary, chat, pane, 0, client, state, env)
                            PaneState(summary, chat, pane, client, state, env)
                            val actions = remember { PaneActions(client, state, env) }
                            Box(
                                Modifier
                                    .testTag(COMPOSER_STAND_IN)
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .onKeyEvent { actions.handleEscape(it, pane, chat) }
                                    .focusable(),
                            )
                        }
                    }
                    PaneSurfaces(nodeState, client, state, env)
                }
            }
        }
    }
    test.block()
}

/** Press [key] on the focused node, with Ctrl or Shift held when asked; then settle. */
fun PaneTest.press(key: Key, ctrl: Boolean = false, shift: Boolean = false) {
    compose.onRoot().performKeyInput {
        when {
            ctrl && shift -> withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(key) } }
            ctrl -> withKeyDown(Key.CtrlLeft) { pressKey(key) }
            shift -> withKeyDown(Key.ShiftLeft) { pressKey(key) }
            else -> pressKey(key)
        }
    }
    advance(0)
}
