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

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.androidagent.desktop.app.SideTab
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ComposerState
import dev.androidagent.node.Draft
import dev.androidagent.node.FileChange
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.RunView
import dev.androidagent.node.testkit.SampleFiles
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FilesTabTest {
    private val withFiles: (CoroutineScope) -> ScriptedNode = { SampleNodes.busy().also { SampleFiles.install(it, sampleFolder()) } }

    private val entries = listOf(
        entry("src", directory = true),
        entry("src/Zeta.kt", change = FileChange.MODIFIED),
        entry("src/alpha.kt", change = FileChange.ADDED),
        entry("docs", directory = true),
        entry("docs/Guide.md"),
        entry("README.md", change = FileChange.MODIFIED),
        entry("about.txt"),
        // A file whose folders the listing does not name.
        entry("lib/x/y.kt", change = FileChange.DELETED),
    )

    private fun AppTest.showFiles(chatId: String = SampleIds.WORKING) {
        ui.openChat(chatId)
        ui.side.open = true
        ui.side.tab = SideTab.FILES
        advance(0)
    }

    @Test
    fun `fileTree groups by folder, folders first, names sorted without regard to case`() {
        val rows = fileTree(entries, "")
        assertEquals(
            listOf(
                "docs" to 0, "docs/Guide.md" to 1,
                "lib" to 0, "lib/x" to 1, "lib/x/y.kt" to 2,
                "src" to 0, "src/alpha.kt" to 1, "src/Zeta.kt" to 1,
                "about.txt" to 0, "README.md" to 0,
            ),
            rows.map { it.path to it.depth },
        )
        assertEquals(listOf(true, false, true, true, false, true, false, false, false, false), rows.map { it.isDirectory })
        assertEquals("Zeta.kt", rows.first { it.path == "src/Zeta.kt" }.name)
        assertEquals(FileChange.MODIFIED, rows.first { it.path == "src/Zeta.kt" }.change)
        assertEquals(emptyList<TreeRow>(), fileTree(emptyList(), ""))
    }

    @Test
    fun `the filter keeps matching files and their folders`() {
        assertEquals(listOf("src", "src/Zeta.kt"), fileTree(entries, "zeta").map { it.path })
        assertEquals(listOf("docs", "docs/Guide.md"), fileTree(entries, "GUIDE").map { it.path })
        assertEquals(listOf("lib", "lib/x", "lib/x/y.kt", "src", "src/Zeta.kt", "src/alpha.kt").sorted(), fileTree(entries, ".kt").map { it.path }.sorted())
        assertEquals(emptyList<String>(), fileTree(entries, "nothing like it").map { it.path })
        assertEquals("blank is no filter", fileTree(entries, "").size, fileTree(entries, "   ").size)
    }

    @Test
    fun `each change value has its mark and UNKNOWN has none`() = appTest(withFiles) {
        assertEquals("A", changeMark(FileChange.ADDED))
        assertEquals("M", changeMark(FileChange.MODIFIED))
        assertEquals("D", changeMark(FileChange.DELETED))
        assertEquals(null, changeMark(FileChange.UNKNOWN))
        assertEquals(null, changeMark(null))

        showFiles()
        compose.onNodeWithTag(SideTags.fileMark("README.md"), useUnmergedTree = true).assertTextEquals("M")
        compose.onNodeWithTag(SideTags.fileMark("רשימת משימות.md"), useUnmergedTree = true).assertTextEquals("A")
        compose.onNodeWithTag(SideTags.fileMark("src/OldAgeParser.kt"), useUnmergedTree = true).assertTextEquals("D")
        compose.onNodeWithTag(SideTags.fileRow("release notes draft.txt")).assertIsDisplayed()
        compose.onNodeWithTag(SideTags.fileMark("release notes draft.txt"), useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag(SideTags.fileMark("docs/test-run.log"), useUnmergedTree = true).assertDoesNotExist()
        // A click shows a file in its folder on this computer; a deleted one has nothing to show.
        compose.onNodeWithTag(SideTags.fileRow("README.md")).performClick()
        compose.onNodeWithTag(SideTags.fileRow("src/OldAgeParser.kt")).performClick()
        advance(0)
        assertEquals(1, platform.shown.size)
        assertTrue(platform.shown.single().endsWith("README.md"))
        // The filter field narrows the tree, and the count says so.
        compose.onNodeWithTag(SideTags.filesFilter).performTextInput("age")
        advance(0)
        compose.onNodeWithTag(SideTags.fileRow("README.md")).assertDoesNotExist()
        compose.onNodeWithTag(SideTags.fileRow("src/AgeField.kt")).assertIsDisplayed()
        compose.onNodeWithText("3 of 8 files").assertIsDisplayed()
    }

    @Test
    fun `the query is asked once on open and again when the run ends, not on every state change`() {
        var asked = 0
        appTest({ SampleNodes.busy().also { n -> n.onQuery { q -> if (q is Query.Files && q.folder == "") asked++; null } } }) {
            ui.openChat(SampleIds.HELPER_A)
            ui.side.open = true
            advance(0)
            assertEquals("not asked while another tab shows", 0, asked)
            ui.side.tab = SideTab.FILES
            advance(0)
            assertEquals(1, asked)
            node.setChat(SampleIds.HELPER_A) { it.copy(draft = Draft("a draft")) }
            advance(0)
            node.setState { it.copy(settings = it.settings.copy(nodeName = "Desk 2")) }
            advance(0)
            assertEquals("a change that is not the end of the run asks nothing", 1, asked)
            node.setChat(SampleIds.HELPER_A) { chat ->
                chat.copy(
                    run = RunView(stage = RunStage.IDLE, status = "Done", result = RunResult.COMPLETED),
                    composer = ComposerState(),
                    summary = chat.summary!!.copy(status = ChatStatus.DONE, statusSince = SampleNodes.NOW),
                )
            }
            advance(0)
            assertEquals("the run ended", 2, asked)
            node.setChat(SampleIds.HELPER_A) { it.copy(draft = Draft("another")) }
            advance(0)
            assertEquals(2, asked)
        }
    }

    @Test
    fun `a Hebrew file name and a name with spaces show whole`() = appTest(withFiles, language = Language.HEBREW) {
        showFiles()
        compose.onNodeWithText("רשימת משימות.md", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("release notes draft.txt", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("form screenshot.png", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `a refused or failed query shows Try again, which asks again`() {
        var asked = 0
        val node: (CoroutineScope) -> ScriptedNode = {
            SampleNodes.busy().also { n ->
                n.onQuery { q ->
                    if (q !is Query.Files || q.folder != "") return@onQuery null
                    asked++
                    if (asked == 1) QueryResult.Failed(RefusalCode.FAILED, "The folder could not be read.") else null
                }
                SampleFiles.install(n, sampleFolder())
            }
        }
        appTest(node) {
            showFiles()
            assertEquals(1, asked)
            compose.onNodeWithText("The folder could not be read.").assertIsDisplayed()
            compose.onNodeWithTag(SideTags.fileRow("README.md")).assertDoesNotExist()
            compose.onNodeWithTag(SideTags.filesRetry).performClick()
            advance(0)
            assertEquals(2, asked)
            compose.onNodeWithText("The folder could not be read.").assertDoesNotExist()
            compose.onNodeWithTag(SideTags.fileRow("README.md")).assertIsDisplayed()
        }
    }

    @Test
    fun `an empty folder says No files changed`() = appTest({ SampleNodes.busy() }) {
        showFiles(SampleIds.IDLE)
        compose.onNodeWithText("No files changed").assertIsDisplayed()
    }
}
