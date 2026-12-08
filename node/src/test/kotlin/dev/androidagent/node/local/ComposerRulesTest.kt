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

package dev.androidagent.node.local

import dev.androidagent.core.ChatMeta
import dev.androidagent.core.QueueHold
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RunState
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.ComposerState
import dev.androidagent.node.Delivery
import dev.androidagent.node.DeliveryForce
import dev.androidagent.node.testkit.chatViolations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposerRulesTest {
    private val idle = chatFacts()
    private val thinking = idle.copy(run = live(RunPhase.THINKING))

    private fun assertDelivery(composer: ComposerState, choices: Set<Delivery>, delivery: Delivery, forced: DeliveryForce?) {
        assertEquals(choices, composer.choices)
        assertEquals(delivery, composer.delivery)
        assertEquals(forced, composer.forced)
    }

    @Test
    fun `blocked in order - LOADING, COMPACTING, FOLDER_MISSING, NO_ENGINE_READY`() {
        val all = idle.copy(
            loading = true, compactingSince = 50, folderMissing = true, engineReady = false,
            meta = ChatMeta(folder = "C:\\projects\\האתר שלי"),
        )
        assertEquals(ComposerBlock.LOADING, composerOf(all).blocked)
        assertEquals(ComposerBlock.COMPACTING, composerOf(all.copy(loading = false)).blocked)
        assertEquals(ComposerBlock.FOLDER_MISSING, composerOf(all.copy(loading = false, compactingSince = null)).blocked)
        assertEquals(ComposerBlock.NO_ENGINE_READY, composerOf(all.copy(loading = false, compactingSince = null, folderMissing = false)).blocked)
        for (facts in listOf(all, all.copy(loading = false), all.copy(engineReady = true, loading = false, compactingSince = null))) {
            assertFalse(composerOf(facts).canSubmit)
        }
        val free = composerOf(idle)
        assertNull(free.blocked)
        assertTrue(free.canSubmit)
    }

    @Test
    fun `not live - SEND only`() {
        for (facts in listOf(idle, idle.copy(outcome = completed()), idle.copy(run = failed()), idle.copy(run = stopped()))) {
            assertDelivery(composerOf(facts), setOf(Delivery.SEND), Delivery.SEND, null)
        }
    }

    @Test
    fun `STARTING - QUEUE only, forced RUN_STARTING`() {
        val starting = idle.copy(run = live(RunPhase.STARTING))
        assertDelivery(composerOf(starting), setOf(Delivery.QUEUE), Delivery.QUEUE, DeliveryForce.RUN_STARTING)
        // Files or an engine that cannot steer change nothing: the run is starting first.
        assertDelivery(composerOf(starting.copy(staged = 2, engineCanSteer = false)), setOf(Delivery.QUEUE), Delivery.QUEUE, DeliveryForce.RUN_STARTING)
    }

    @Test
    fun `running - STEER and QUEUE, STEER by default`() {
        for (phase in listOf(RunPhase.THINKING, RunPhase.TOOL, RunPhase.CONTROLLING)) {
            assertDelivery(composerOf(idle.copy(run = live(phase))), setOf(Delivery.STEER, Delivery.QUEUE), Delivery.STEER, null)
        }
        assertDelivery(composerOf(idle.copy(run = live(RunPhase.TOOL).copy(controlling = true))), setOf(Delivery.STEER, Delivery.QUEUE), Delivery.STEER, null)
    }

    @Test
    fun `running with files staged - forced QUEUE by ATTACHMENTS`() {
        assertDelivery(composerOf(thinking.copy(staged = 2)), setOf(Delivery.QUEUE), Delivery.QUEUE, DeliveryForce.ATTACHMENTS)
        assertDelivery(composerOf(thinking.copy(staged = 2, engineCanSteer = false)), setOf(Delivery.QUEUE), Delivery.QUEUE, DeliveryForce.ATTACHMENTS)
    }

    @Test
    fun `running on an engine that cannot steer - forced QUEUE by ENGINE_CANNOT_STEER`() {
        assertDelivery(composerOf(thinking.copy(engineCanSteer = false)), setOf(Delivery.QUEUE), Delivery.QUEUE, DeliveryForce.ENGINE_CANNOT_STEER)
    }

    @Test
    fun `STOPPING confirmed or not - QUEUE only, forced STOPPING`() {
        for (confirmed in listOf(null, true, false)) {
            val composer = composerOf(idle.copy(run = live(RunPhase.STOPPING, stopConfirmed = confirmed)))
            assertDelivery(composer, setOf(Delivery.QUEUE), Delivery.QUEUE, DeliveryForce.STOPPING)
            assertFalse(composer.canStop)
        }
    }

    @Test
    fun `answersRequest when an approval or a question waits and nothing is staged`() {
        assertTrue(composerOf(thinking.copy(cards = Cards(approval = APPROVAL))).answersRequest)
        assertTrue(composerOf(thinking.copy(cards = Cards(question = QUESTION))).answersRequest)
        assertFalse(composerOf(thinking.copy(cards = Cards(question = QUESTION), staged = 1)).answersRequest)
        assertFalse(composerOf(thinking.copy(cards = Cards(panel = PANEL))).answersRequest)
        assertFalse(composerOf(thinking).answersRequest)
        // A card left on a run that is stopping or over waits for nobody.
        assertFalse(composerOf(idle.copy(run = live(RunPhase.STOPPING), cards = Cards(approval = APPROVAL))).answersRequest)
        assertFalse(composerOf(idle.copy(cards = Cards(question = QUESTION))).answersRequest)
    }

    @Test
    fun `canStop while live and not STOPPING`() {
        assertTrue(composerOf(idle.copy(run = live(RunPhase.STARTING))).canStop)
        assertTrue(composerOf(thinking).canStop)
        assertTrue(composerOf(idle.copy(run = live(RunPhase.TOOL))).canStop)
        assertFalse(composerOf(idle.copy(run = live(RunPhase.STOPPING))).canStop)
        assertFalse(composerOf(idle).canStop)
        assertFalse(composerOf(idle.copy(run = failed())).canStop)
    }

    @Test
    fun `canCompact when not live, a thread exists and the engine can`() {
        val threaded = idle.copy(session = idle.session.copy(engineThreadId = "thread-1"))
        assertTrue(composerOf(threaded).canCompact)
        assertFalse(composerOf(idle).canCompact)
        assertFalse(composerOf(threaded.copy(engineCanCompact = false)).canCompact)
        assertFalse(composerOf(threaded.copy(run = live(RunPhase.THINKING))).canCompact)
    }

    @Test
    fun `canPlan from the engine`() {
        assertTrue(composerOf(idle).canPlan)
        assertFalse(composerOf(idle.copy(engineCanPlan = false)).canPlan)
        assertTrue(composerOf(thinking).canPlan)
    }

    @Test
    fun `canRunEngineCommands when not live`() {
        assertTrue(composerOf(idle).canRunEngineCommands)
        assertFalse(composerOf(thinking).canRunEngineCommands)
        assertFalse(composerOf(idle.copy(run = live(RunPhase.STOPPING))).canRunEngineCommands)
    }

    @Test
    fun `canChangeFolder while the chat has no message`() {
        assertTrue(composerOf(idle).canChangeFolder)
        assertFalse(composerOf(idle.copy(hasMessages = true)).canChangeFolder)
    }

    @Test
    fun `a queue hold blocks nothing - an idle held chat still offers SEND`() {
        val held = idle.copy(queued = listOf(turn("t1")), hold = QueueHold.RESTARTED)
        val composer = composerOf(held)
        assertTrue(composer.canSubmit)
        assertNull(composer.blocked)
        assertDelivery(composer, setOf(Delivery.SEND), Delivery.SEND, null)
    }

    @Test
    fun `every combination is consistent`() {
        val runs: List<Pair<String, RunState?>> = listOf(
            "idle" to null,
            "STARTING" to live(RunPhase.STARTING),
            "THINKING" to live(RunPhase.THINKING),
            "TOOL" to live(RunPhase.TOOL, tool = "shell"),
            "STOPPING confirmed" to live(RunPhase.STOPPING, stopConfirmed = true),
            "STOPPING unconfirmed" to live(RunPhase.STOPPING, stopConfirmed = false),
        )
        val cards = listOf("none" to Cards(), "approval" to Cards(approval = APPROVAL), "question" to Cards(question = QUESTION))
        var checked = 0
        for ((runName, run) in runs) for (staged in listOf(0, 2)) for (steer in listOf(true, false)) for ((cardName, card) in cards)
            for (held in listOf(true, false)) for (ready in listOf(true, false)) for (compacting in listOf(true, false)) {
                val facts = idle.copy(
                    run = run, staged = staged, engineCanSteer = steer, cards = card, engineReady = ready,
                    queued = listOf(turn("t1")), hold = QueueHold.STOPPED.takeIf { held },
                    compactingSince = 40L.takeIf { compacting },
                )
                val violations = chatViolations(chatStateOf(facts))
                assertTrue(
                    "$runName, staged $staged, steer $steer, card $cardName, held $held, ready $ready, compacting $compacting: $violations",
                    violations.isEmpty(),
                )
                checked++
            }
        assertEquals(6 * 2 * 2 * 3 * 2 * 2 * 2, checked)
    }
}
