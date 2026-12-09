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

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.MikeApp
import dev.androidagent.desktop.app.NodeClient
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
import dev.androidagent.desktop.theme.ThemeMode
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.FileChange
import dev.androidagent.node.FileEntry
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.Intent
import dev.androidagent.node.MessageState
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope

/**
 * [dev.androidagent.desktop.testing.appTest] with the preferences' language left as the system's:
 * the app with this group's always-on part, [SideEffects], which `MikeApp` draws (task W, A4):
 * Ctrl+Shift+N, Ctrl+O with the picker closed, the new chat that opens when it arrives, and a
 * blank chat's pane that closes.
 */
fun sideAppTest(
    node: (CoroutineScope) -> ScriptedNode = { SampleNodes.live(it) },
    language: Language = Language.ENGLISH,
    widthPx: Int = 1440,
    heightPx: Int = 900,
    block: AppTest.() -> Unit,
) = uiTest(widthPx, heightPx) {
    val platform = FakePlatform()
    val notifier = RecordingNotifier()
    val env: AppEnvironment = testEnvironment(
        clock = { SampleNodes.NOW },
        platform = platform,
        notifier = notifier,
        look = FakeSystemLook(language = language),
        prefs = MemoryPrefsStore(UiPrefs()),
    )
    val made = node(scope)
    val state = AppState(env.prefs.load())
    var uiClient: NodeClient? = null
    val harness: UiTest = this
    val test = object : AppTest, UiTest by harness {
        override val node = made
        override val client: NodeClient get() = uiClient ?: error("the client is made with the content")
        override val ui = state
        override val env = env
        override val platform = platform
        override val notifier = notifier
        override fun sent(): List<Intent> = made.performed
    }
    test.setContent {
        val uiScope = rememberCoroutineScope()
        val client = remember { NodeClient(made, uiScope, env).also { uiClient = it } }
        // MikeApp draws SideEffects itself now (task W, A4).
        MikeApp(client, state, env, ThemeMode.DARK)
    }
    test.block()
}

/** A message of [role] for a test chat. */
fun message(id: String, role: String, text: String, state: String = MessageState.COMPLETE): ChatMessageView =
    ChatMessageView(id = id, role = role, text = text, createdAt = SampleNodes.NOW, state = state)

/** A listing entry of the chat [chatId]. */
fun entry(path: String, directory: Boolean = false, change: FileChange? = null, chatId: String = "chat"): FileEntry =
    FileEntry(
        ref = FileRef(chatId = chatId, root = FileRoot.PROJECT, path = path, name = path.substringAfterLast('/'), sizeBytes = if (directory) 0 else 10),
        isDirectory = directory,
        modifiedAt = SampleNodes.NOW,
        change = change,
    )

/** A fresh folder for `SampleFiles.install`. */
fun sampleFolder(): File = Files.createTempDirectory("mike side files").toFile().also { it.deleteOnExit() }

/** The bounds of the node tagged [tag], in the root's dp. */
fun AppTest.bounds(tag: String): DpRect = compose.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()

/** True when [a] and [b] are within one dp. */
fun near(a: Dp, b: Dp): Boolean = abs((a - b).value) <= 1f
