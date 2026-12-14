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

import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.ChipTone
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.SetPermission
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionTest {
    private val busy = { _: CoroutineScope -> SampleNodes.busy() }

    private fun dialogTag(part: (String) -> String) = part(ChipsTags.fullAccessDialog)

    @Test
    fun `Ask first sends SetPermission at once, Full access asks first, and sends only on confirm`() = appTest(busy) {
        // chat-stopped has full access.
        openChat(SampleIds.STOPPED)
        tagged(ChipsTags.permissionChip(0)).performClick()
        advance(0)
        assertEquals(Surface.PermissionMenu(0), ui.surface)
        assertTrue(tagged(ChipsTags.permissionFull).isSelected())
        tagged(ChipsTags.permissionAsk).performClick()
        advance(0)
        val ask = lastSent<SetPermission>()
        assertEquals(SetPermission(ask.id, SampleIds.STOPPED, PermissionLevel.ASK), ask)
        afterMenuOut()

        // Full access: the dialog first, and Cancel sends nothing.
        val before = sent().filterIsInstance<SetPermission>().size
        tagged(ChipsTags.permissionChip(0)).performClick()
        advance(0)
        tagged(ChipsTags.permissionFull).performClick()
        advance(0)
        assertTrue(shows(ChipsTags.fullAccessDialog))
        assertEquals(before, sent().filterIsInstance<SetPermission>().size)
        tagged(dialogTag(ComponentTags::dialogSecondary)).performClick()
        advance(0)
        afterMenuOut()
        assertNull(ui.surface)
        assertEquals(before, sent().filterIsInstance<SetPermission>().size)
        assertTrue(tagged(ChipsTags.permissionChip(0)).allText().contains("Ask first"))

        // Confirmed, it is sent.
        tagged(ChipsTags.permissionChip(0)).performClick()
        advance(0)
        tagged(ChipsTags.permissionFull).performClick()
        advance(0)
        tagged(dialogTag(ComponentTags::dialogPrimary)).performClick()
        advance(0)
        afterMenuOut()
        assertEquals(PermissionLevel.FULL, lastSent<SetPermission>().level)
        assertEquals(SampleIds.STOPPED, lastSent<SetPermission>().chatId)
        assertNull(ui.surface)
    }

    @Test
    fun `the chip shows the chat's permission and the caution colour for full access`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        assertTrue(tagged(ChipsTags.permissionChip(0)).allText().contains("Ask first"))
        openChat(SampleIds.STOPPED)
        assertTrue(tagged(ChipsTags.permissionChip(0)).allText().contains("Full access"))
        assertEquals(ChipTone.FULL, permissionLook(PermissionLevel.FULL).tone)
        assertEquals(ChipTone.NEUTRAL, permissionLook(PermissionLevel.ASK).tone)
        assertTrue("Full access has its own icon, not only its own colour", permissionLook(PermissionLevel.FULL).icon != permissionLook(PermissionLevel.ASK).icon)

        // The chip follows the node, never the pick: a refused change leaves it as it was.
        node.onIntent { if (it is SetPermission) IntentResult.Refused(it.id, dev.androidagent.node.RefusalCode.BUSY, "No") else null }
        tagged(ChipsTags.permissionChip(0)).performClick()
        advance(0)
        tagged(ChipsTags.permissionAsk).performClick()
        advance(0)
        afterMenuOut()
        assertEquals(PermissionLevel.ASK, lastSent<SetPermission>().level)
        assertTrue(tagged(ChipsTags.permissionChip(0)).allText().contains("Full access"))
    }

    @Test
    fun `an unknown permission value shows a neutral chip and the menu still offers the two known ones`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        node.setChat(SampleIds.IDLE) { it.copy(permission = PermissionLevel.UNKNOWN) }
        advance(0)
        assertTrue(tagged(ChipsTags.permissionChip(0)).allText().contains("Permission unknown"))
        assertEquals(ChipTone.NEUTRAL, permissionLook(PermissionLevel.UNKNOWN).tone)
        tagged(ChipsTags.permissionChip(0)).performClick()
        advance(0)
        assertTrue(shows(ChipsTags.permissionAsk))
        assertTrue(shows(ChipsTags.permissionFull))
        assertFalse(tagged(ChipsTags.permissionAsk).isSelected())
        assertFalse(tagged(ChipsTags.permissionFull).isSelected())
    }
}
