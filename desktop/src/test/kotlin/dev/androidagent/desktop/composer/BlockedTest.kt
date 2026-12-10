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

package dev.androidagent.desktop.composer

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.Submit
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockedTest {
    private val busy: (CoroutineScope) -> ScriptedNode = { SampleNodes.busy() }

    /** [blocked] on the idle chat: the line says [words], typing works and is saved, Enter sends nothing. */
    private fun blockedShows(blocked: ComposerBlock, words: String) = appTest(busy) {
        node.setChat(SampleIds.IDLE) { it.copy(composer = it.composer.copy(canSubmit = false, blocked = blocked)) }
        open(SampleIds.IDLE)
        compose.onNodeWithTag(ComposerTags.blocked(0)).assertTextEquals(words)
        typedAndSaved()
        compose.onNodeWithTag(ComposerTags.send(0)).assertIsNotEnabled()
        press(Key.Enter)
        advance(0)
        assertTrue("Enter sends nothing", sent().none { it is Submit })
        assertEquals("the text stays", "still typing", text())
    }

    private fun AppTest.typedAndSaved() {
        type("still typing")
        assertEquals("still typing", text())
        advance(DraftSync.WAIT_MILLIS)
        assertEquals("still typing", sent().filterIsInstance<SaveDraft>().last().text)
    }

    @Test
    fun `LOADING shows Loading`() = blockedShows(ComposerBlock.LOADING, "Loading…")

    @Test
    fun `COMPACTING shows Compacting`() = blockedShows(ComposerBlock.COMPACTING, "Compacting…")

    @Test
    fun `NO_ENGINE_READY shows Sign in to send`() = blockedShows(ComposerBlock.NO_ENGINE_READY, "Sign in to send")

    @Test
    fun `HOME_NOT_REACHABLE shows Waits for the other device`() = blockedShows(ComposerBlock.HOME_NOT_REACHABLE, "Waits for the other device")

    @Test
    fun `FOLDER_MISSING shows This chat's folder is gone`() = blockedShows(ComposerBlock.FOLDER_MISSING, "This chat's folder is gone")

    @Test
    fun `UNKNOWN shows the neutral line`() = blockedShows(ComposerBlock.UNKNOWN, "Cannot send right now")

    @Test
    fun `the sample chats that are blocked show their line`() = appTest(busy) {
        open(SampleIds.NO_ENGINE)
        compose.onNodeWithTag(ComposerTags.blocked(0)).assertTextEquals("Sign in to send")
        open(SampleIds.FOLDER_MISSING)
        compose.onNodeWithTag(ComposerTags.blocked(0)).assertTextEquals("This chat's folder is gone")
    }
}
