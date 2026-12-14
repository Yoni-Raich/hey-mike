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


package dev.androidagent.desktop.settings

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.node.ClearMemory
import dev.androidagent.node.MemoryBackup
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.SetMemoryEnabled
import dev.androidagent.node.WriteMemoryProfile
import dev.androidagent.node.testkit.SampleNodes
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryPageTest {
    private val asks = AtomicInteger()

    private val memoryNode: (kotlinx.coroutines.CoroutineScope) -> dev.androidagent.node.testkit.ScriptedNode = {
        SampleNodes.busy().apply {
            onQuery { query ->
                if (query == Query.MemoryProfile) {
                    asks.incrementAndGet()
                    QueryResult.MemoryProfile("I like tea.", listOf(MemoryBackup("backup-1", SampleNodes.NOW - 86_400_000L)))
                } else {
                    null
                }
            }
        }
    }

    @Test
    fun `the profile is asked once when the page opens`() = appTest(memoryNode) {
        openSettings(SettingsTab.MEMORY)
        advance(0)
        assertEquals(1, asks.get())
        assertEquals("I like tea.", textOf(SettingsTags.memoryProfile))
        // Changes on the page redraw it; they do not ask again.
        click(SettingsTags.memoryEnabled)
        assertTrue(sent().any { it is SetMemoryEnabled })
        node.setState { it.copy(memory = it.memory.copy(enabled = true, autoLearn = true)) }
        advance(0)
        advance(0)
        assertEquals(1, asks.get())
    }

    @Test
    fun `Save sends WriteMemoryProfile with the edited text, an unchanged text sends nothing`() = appTest(memoryNode) {
        openSettings(SettingsTab.MEMORY)
        click(SettingsTags.memorySave)
        assertTrue("an unchanged text sends nothing", sent().none { it is WriteMemoryProfile })
        compose.onNodeWithTag(SettingsTags.memoryProfile).performTextInput(" And coffee.")
        advance(0)
        click(SettingsTags.memorySave)
        assertEquals("I like tea. And coffee.", lastSent<WriteMemoryProfile>().text)
        assertEquals(1, sent().count { it is WriteMemoryProfile })
    }

    @Test
    fun `Clear memory sends only after the confirmation`() = appTest(memoryNode) {
        openSettings(SettingsTab.MEMORY)
        click(SettingsTags.memoryClear)
        assertTrue(exists(ComponentTags.dialogPrimary(SettingsTags.dialog)))
        assertTrue(sent().none { it is ClearMemory })
        click(ComponentTags.dialogSecondary(SettingsTags.dialog))
        settle()
        assertTrue(sent().none { it is ClearMemory })
        click(SettingsTags.memoryClear)
        click(ComponentTags.dialogPrimary(SettingsTags.dialog))
        lastSent<ClearMemory>()
        assertEquals(1, sent().count { it is ClearMemory })
    }
}
