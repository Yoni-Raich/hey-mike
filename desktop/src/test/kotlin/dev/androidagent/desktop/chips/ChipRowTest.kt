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

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.node.SetPlanMode
import dev.androidagent.node.TokenUsageView
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChipRowTest {
    private val busy = { _: kotlinx.coroutines.CoroutineScope -> SampleNodes.busy() }

    @Test
    fun `the context chip's percent is context over context window, absent when either is missing`() {
        assertEquals(93, contextPercent(TokenUsageView(total = 1, input = 1, output = 0, contextWindow = 258_000, context = 241_000)))
        assertEquals(94, contextPercent(TokenUsageView(total = 1, input = 1, output = 0, contextWindow = 258_000, context = 242_600)))
        assertEquals(0, contextPercent(TokenUsageView(total = 1, input = 1, output = 0, contextWindow = 258_000, context = 0)))
        assertEquals("never more than all of it", 100, contextPercent(TokenUsageView(total = 1, input = 1, output = 0, contextWindow = 100, context = 130)))
        assertNull(contextPercent(TokenUsageView(total = 1, input = 1, output = 0, contextWindow = null, context = 241_000)))
        assertNull(contextPercent(TokenUsageView(total = 1, input = 1, output = 0, contextWindow = 258_000, context = null)))
        assertNull(contextPercent(TokenUsageView(total = 1, input = 1, output = 0, contextWindow = 0, context = 0)))
        assertNull(contextPercent(null))
        assertEquals(ContextLevel.CALM, contextLevel(79))
        assertEquals(ContextLevel.CAUTION, contextLevel(80))
        assertEquals(ContextLevel.CAUTION, contextLevel(94))
        assertEquals(ContextLevel.FULL, contextLevel(95))
    }

    @Test
    fun `the context chip shows on a chat with usage and not on one without`() = appTest(busy) {
        openChat(SampleIds.DONE)
        assertTrue(tagged(ChipsTags.contextChip(0)).allText().contains("93%"))
        assertTrue(tagged(ChipsTags.contextChip(0)).allText().contains("241k of 258k"))
        openChat(SampleIds.IDLE)
        assertFalse(shows(ChipsTags.contextChip(0)))
    }

    @Test
    fun `Ctrl+Shift+P sends SetPlanMode with the other value, and nothing when the composer state forbids it`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        chord(Key.P, shift = true)
        val sent = lastSent<SetPlanMode>()
        assertEquals(SampleIds.IDLE, sent.chatId)
        assertTrue(sent.on)
        advance(0)
        chord(Key.P, shift = true)
        assertFalse("the other value of the state that came back", lastSent<SetPlanMode>().on)
        val before = sent().size
        // chat-stopped has plan mode on and canPlan false.
        openChat(SampleIds.STOPPED)
        chord(Key.P, shift = true)
        assertEquals(before, sent().size)
        assertNull("the key was taken, not left for someone else", ui.offered)
    }

    @Test
    fun `each chip is disabled by its own composer flag`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        tagged(ChipsTags.planChip(0)).assertIsEnabled()
        tagged(ChipsTags.skillsChip(0)).assertIsEnabled()
        node.setChat(SampleIds.IDLE) { it.copy(composer = it.composer.copy(canPlan = false)) }
        advance(0)
        tagged(ChipsTags.planChip(0)).assertIsNotEnabled()
        tagged(ChipsTags.skillsChip(0)).assertIsEnabled()
        tagged(ChipsTags.modelChip(0)).assertIsEnabled()
        tagged(ChipsTags.permissionChip(0)).assertIsEnabled()
        node.setChat(SampleIds.IDLE) { it.copy(composer = it.composer.copy(canPlan = true, canSubmit = false)) }
        advance(0)
        tagged(ChipsTags.planChip(0)).assertIsEnabled()
        tagged(ChipsTags.skillsChip(0)).assertIsNotEnabled()
        tagged(ChipsTags.modelChip(0)).assertIsEnabled()
        tagged(ChipsTags.permissionChip(0)).assertIsEnabled()
    }
}
