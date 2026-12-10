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

package dev.androidagent.desktopapp.shell

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runDesktopComposeUiTest
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.status.StatusStringsEn
import dev.androidagent.desktop.status.StatusStringsHe
import dev.androidagent.desktop.status.StatusTags
import dev.androidagent.desktop.text.Language
import dev.androidagent.node.CONTRACT_VERSION
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeKind
import dev.androidagent.node.MikeNode
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MainWindowContentTest {
    private val info = NodeInfo("", NodeKind.DESKTOP, "0.17.0", CONTRACT_VERSION)
    private val root = TestRoots.make()

    private fun env(language: Language = Language.ENGLISH): AppEnvironment = WindowsEnvironment.create(
        platform = ShellPlatform(), look = ShellLook(language = language), notifier = ShellNotifier(),
        prefs = ShellPrefs(), tempDir = File(root, "pastes"),
    )

    private fun show(node: MikeNode, check: androidx.compose.ui.test.ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(1280, 800) {
            val env = env()
            val ui = AppState(UiPrefs())
            setContent { MainWindowContent(node, ui, env) }
            mainClock.advanceTimeBy(1_000)
            check()
        }

    @Test
    fun `while the node starts the phase screen shows`() = show(StartingNode(info)) {
        onNodeWithTag(StatusTags.nodePhaseScreen).assertExists()
        onNodeWithText("Starting Mike…", substring = true).assertExists()
    }

    @Test
    fun `a failed node shows its problem`() = show(FailedNode(info, "Mike could not read or write its folder.")) {
        onNodeWithTag(StatusTags.nodePhaseScreen).assertExists()
        onNodeWithText("Mike could not read or write its folder.", substring = true).assertExists()
    }

    @Test
    fun `the window follows a language picked in the preferences at once`() = runDesktopComposeUiTest(1280, 800) {
        val env = env()
        val ui = AppState(UiPrefs())
        setContent { MainWindowContent(StartingNode(info), ui, env) }
        mainClock.advanceTimeBy(1_000)
        onNodeWithText(StatusStringsEn.startingMike, substring = true).assertExists()
        // The product passes no language of its own: the app reads it from the preferences.
        ui.prefs = ui.prefs.copy(language = Language.HEBREW)
        mainClock.advanceTimeBy(1_000)
        onNodeWithText(StatusStringsHe.startingMike, substring = true).assertExists()
    }

    @Test
    fun `the title follows the needs-you count`() {
        val env = env()
        val prefs = UiPrefs()
        val node = SampleNodes.empty()
        val quiet = mainWindowTitle(node.state.value, env, prefs)
        assertEquals("Mike", quiet)
        val busy = SampleNodes.busy().state.value
        val needing = busy.chats.count { it.parentChatId == null && it.needsYou }
        assertTrue(needing > 0)
        val title = mainWindowTitle(busy, env, prefs)
        assertNotEquals(quiet, title)
        assertTrue(title, title.contains(needing.toString()))
        assertNotEquals(title, mainWindowTitle(busy, env, prefs.copy(language = Language.HEBREW)))
    }
}
