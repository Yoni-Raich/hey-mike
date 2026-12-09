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

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import dev.androidagent.desktop.app.ShellTags
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.ApprovalCard
import dev.androidagent.node.ApprovalKind
import dev.androidagent.node.Engine
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.testkit.SampleIds
import org.junit.Assert.assertTrue
import org.junit.Test

class DockOrderTest {
    @Test
    fun `with a stop card, an approval and a queue, they stack in the order above`() = appTest(busy, heightPx = 1200) {
        node.setChat(SampleIds.STOP_UNCONFIRMED) {
            it.copy(
                run = it.run.copy(approval = ApprovalCard("approval-x", ApprovalKind.COMMAND, "Run a command", "List the photos", command = "dir")),
                queued = listOf(QueuedItem("q-x", SampleIds.STOP_UNCONFIRMED, "Then sort them by date.", engine = Engine.CODEX)),
            )
        }
        open(SampleIds.STOP_UNCONFIRMED)
        val stop = compose.boundsOf(DockTags.stopCard)
        val approval = compose.boundsOf(DockTags.approvalCard)
        val queue = compose.boundsOf(DockTags.queue)
        assertTrue("stop $stop approval $approval", stop.bottom <= approval.top)
        assertTrue("approval $approval queue $queue", approval.bottom <= queue.top)
    }

    @Test
    fun `the dock never grows over half the pane's height - the queue scrolls`() = appTest(busy, heightPx = 800) {
        node.setChat(SampleIds.WORKING) {
            it.copy(queued = (1..30).map { n -> QueuedItem("q-$n", SampleIds.WORKING, "Queued message number $n, with enough words to fill a line.", engine = Engine.CODEX) })
        }
        open(SampleIds.WORKING)
        val dock = compose.boundsOf(DockTags.dock(0))
        val pane = compose.boundsOf(ShellTags.pane(0))
        assertTrue("dock $dock pane $pane", dock.height <= pane.height / 2 + 1f)
        // The last item is reached by scrolling the list.
        compose.onNodeWithTag(DockTags.queueItem("q-1")).performMouseInput { moveTo(center); scroll(20000f) }
        advance(1000)
        val last = compose.boundsOf(DockTags.queueItem("q-30"))
        assertTrue("last $last dock $dock", last.bottom <= dock.bottom + 1f && last.top >= dock.top)
    }
}
