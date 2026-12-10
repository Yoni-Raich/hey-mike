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


package dev.androidagent.desktop.testing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.MikeApp
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.components.OverlayHost
import dev.androidagent.desktop.env.AppControl
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.gallery.Frame
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.ThemeMode
import dev.androidagent.node.Intent
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CoroutineScope

/**
 * What a case or a test arranged before the first frame: the fake [node], the [client] on it,
 * the screen's [ui] state and the [env]. Change [ui] or [node] in `arrange`; nothing is drawn yet.
 */
class Arranged(val node: ScriptedNode, val client: NodeClient, val ui: AppState, val env: AppEnvironment)

/**
 * A case that shows the whole app, or one slot, on a fake node.
 *
 * - [node] makes the node: [SampleNodes.busy] unless given. Its clock stands at
 *   [SampleNodes.NOW], and so does the environment's, so every "x minutes ago" reads the same.
 * - [arrange] sets the state before the first frame: `ui.openChat(SampleIds.WORKING)`,
 *   `ui.side.open = true`, `ui.surface = Surface.ModelMenu(0)`, `node.setChat(…)`.
 * - With no [content], the picture is [MikeApp] in the picture's theme and language. With
 *   [content], it is that content alone, inside the overlay layer, on the canvas: one slot at its
 *   [frame]'s size, for a region or a card.
 *
 * The environment is [testEnvironment] with the system look of the picture (dark or light,
 * reduced motion as every picture has) and preferences whose language is the picture's.
 */
fun appCase(
    id: String,
    states: List<String>,
    look: List<String>,
    node: () -> ScriptedNode = SampleNodes::busy,
    frame: Frame = Frame.Window,
    control: () -> AppControl = { AppControl.None },
    arrange: Arranged.() -> Unit = {},
    content: (@Composable Arranged.() -> Unit)? = null,
): ScreenCase = ScreenCase(id, states, look, frame) {
    val mode = mode
    val language = language
    val scope = rememberCoroutineScope()
    val arranged = remember {
        val made = node()
        val env = testEnvironment(
            clock = { SampleNodes.NOW },
            look = FakeSystemLook(dark = mode == ThemeMode.DARK, reducedMotion = true, language = language),
            prefs = MemoryPrefsStore(UiPrefs(language = language)),
            control = control(),
        )
        Arranged(made, NodeClient(made, scope, env), AppState(env.prefs.load()), env).apply(arrange)
    }
    if (content == null) {
        // The language from the state (the preferences hold the picture's), as the real window has it.
        MikeApp(arranged.client, arranged.ui, arranged.env)
    } else {
        OverlayHost {
            Box(Modifier.fillMaxSize().background(LocalMikeColors.current.canvas)) { arranged.content() }
        }
    }
}

/**
 * A UI test on the whole app: [MikeApp] is on the screen when [block] starts, dark, in
 * [language] (the system's: a language picked in the app's preferences takes its place), on the node [node] makes on the test's node scope ([SampleNodes.live] unless
 * given; its time is the test's virtual time). The client runs on the UI's own scope, as in the
 * real window. The environment is [testEnvironment] with
 * [platform], [notifier], [control], the [clock] (at [SampleNodes.NOW] unless given) and the preferences [prefs]; the app's
 * state is made from them as a real start would make it. The rules of [UiTest] hold: after a
 * click, a key or a change, call `advance(0)` before asserting.
 */
fun appTest(
    node: (CoroutineScope) -> ScriptedNode = { SampleNodes.live(it) },
    language: Language = Language.ENGLISH,
    widthPx: Int = 1440,
    heightPx: Int = 900,
    density: Float = 1f,
    prefs: UiPrefs = UiPrefs(),
    control: AppControl = AppControl.None,
    clock: () -> Long = { SampleNodes.NOW },
    block: AppTest.() -> Unit,
) = uiTest(widthPx, heightPx, density) {
    val platform = FakePlatform()
    val notifier = RecordingNotifier()
    val env = testEnvironment(
        clock = clock,
        platform = platform,
        notifier = notifier,
        look = FakeSystemLook(language = language),
        prefs = MemoryPrefsStore(prefs),
        control = control,
    )
    val made = node(scope)
    val state = AppState(env.prefs.load())
    var uiClient: NodeClient? = null
    val test = object : AppTest, UiTest by this {
        override val node = made
        override val client: NodeClient get() = uiClient ?: error("the client is made with the content")
        override val ui = state
        override val env = env
        override val platform = platform
        override val notifier = notifier
        override fun sent(): List<Intent> = made.performed
    }
    test.setContent {
        // The client runs on the UI's scope, as in the real window: its callbacks may change the state.
        val uiScope = rememberCoroutineScope()
        val client = remember { NodeClient(made, uiScope, env).also { uiClient = it } }
        // The language from the state: [language] is the system's, and a test may pick another (task W, A8).
        // Dark: the fake system look is dark, and the preferences follow it until a test picks a theme.
        MikeApp(client, state, env)
    }
    test.block()
}

/** A test of the whole app: the node, the client, the state, the environment and its fakes. See [appTest]. */
interface AppTest : UiTest {
    val node: ScriptedNode
    val client: NodeClient
    val ui: AppState
    val env: AppEnvironment
    val platform: FakePlatform
    val notifier: RecordingNotifier

    /** Every intent the node received, in order (`ScriptedNode.performed`). */
    fun sent(): List<Intent>
}

/**
 * The last intent of type [T] the node received; fails, listing what was sent, when there is
 * none. An extension, not a member: an interface cannot hold an inline function.
 */
inline fun <reified T : Intent> AppTest.lastSent(): T =
    sent().filterIsInstance<T>().lastOrNull() ?: throw AssertionError("no ${T::class.simpleName} was sent; sent: ${sent()}")
