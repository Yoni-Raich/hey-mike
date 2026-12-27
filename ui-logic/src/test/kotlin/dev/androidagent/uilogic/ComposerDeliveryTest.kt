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

package dev.androidagent.uilogic

import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerDeliveryTest {
    @Test fun aMessageTypedDuringARunSteersUnlessQueueIsChosen() {
        assertEquals(Delivery.STEER, deliveryOf(Delivery.STEER, hasAttachments = false, starting = false))
        assertEquals(Delivery.QUEUE, deliveryOf(Delivery.QUEUE, hasAttachments = false, starting = false))
    }

    @Test fun filesAndATurnStillStartingAlwaysQueue() {
        // Steering carries text only, and a turn that has not started cannot take it yet.
        assertEquals(Delivery.QUEUE, deliveryOf(Delivery.STEER, hasAttachments = true, starting = false))
        assertEquals(Delivery.QUEUE, deliveryOf(Delivery.STEER, hasAttachments = false, starting = true))
    }

    @Test fun textAnswersAWaitingQuestionOnEveryEngine() {
        assertEquals(Delivery.STEER, deliveryOf(Delivery.STEER, hasAttachments = false, starting = false, supportsSteer = false, answering = true))
        assertEquals(Delivery.STEER, deliveryOf(Delivery.QUEUE, hasAttachments = false, starting = false, answering = true))
        // An answer is text only: a message with files still goes in a turn of its own.
        assertEquals(Delivery.QUEUE, deliveryOf(Delivery.STEER, hasAttachments = true, starting = false, answering = true))
    }
}
