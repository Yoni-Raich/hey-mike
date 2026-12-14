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

package dev.androidagent.desktop.dock

import androidx.compose.ui.test.hasTestTag
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ApprovalKind
import dev.androidagent.node.Engine
import dev.androidagent.node.LimitStage
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.testkit.SampleIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DockUnknownTest {
    @Test
    fun `every enum's UNKNOWN and an unknown string draws the neutral branch`() = appTest(edge) {
        fun count(tag: String) = compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size

        // ApprovalKind.UNKNOWN and ApprovalChoice.UNKNOWN: the node's title and summary, Allow and Deny, nothing more.
        node.setChat(SampleIds.APPROVAL_OTHER) {
            it.copy(run = it.run.copy(approval = it.run.approval!!.copy(kind = ApprovalKind.UNKNOWN, choices = setOf(ApprovalChoice.ALLOW, ApprovalChoice.DENY, ApprovalChoice.UNKNOWN))))
        }
        open(SampleIds.APPROVAL_OTHER)
        assertEquals("Mike asks for your approval", compose.textOf(DockTags.approvalHeader))
        assertEquals(1, count(DockTags.approvalAllow))
        assertEquals(0, count(DockTags.approvalAllowForChat))

        // LimitStage.UNKNOWN: one neutral line. An option on Engine.UNKNOWN: no row.
        node.setChat(SampleIds.LIMIT) {
            val limit = it.limit!!
            it.copy(limit = limit.copy(options = limit.options.map { o -> o.copy(target = o.target.copy(engine = Engine.UNKNOWN)) }))
        }
        open(SampleIds.LIMIT)
        assertEquals(0, count(DockTags.limitOption(1)))
        assertEquals(0, count(DockTags.limitOption(2)))
        node.setChat(SampleIds.LIMIT) { it.copy(limit = it.limit!!.copy(stop = it.limit!!.stop!!.copy(stage = LimitStage.UNKNOWN))) }
        advance(0)
        assertEquals("This limit is in a state this version does not know.", compose.textOf(DockTags.limitTitle))

        // QueueHoldReason.UNKNOWN: the neutral sentence. An effort this build does not know: as the node wrote it.
        node.setChat(SampleIds.EDGE_QUEUE_RESTARTED) {
            it.copy(queueHoldReason = QueueHoldReason.UNKNOWN, queued = it.queued.map { q -> q.copy(effort = "turbo") })
        }
        open(SampleIds.EDGE_QUEUE_RESTARTED)
        assertEquals("2 messages are held. Resume runs them in order.", compose.textOf(DockTags.heldText))
        assertTrue(compose.textOf(DockTags.queueChip("${SampleIds.EDGE_QUEUE_RESTARTED}-q1")).contains("turbo"))
    }
}
