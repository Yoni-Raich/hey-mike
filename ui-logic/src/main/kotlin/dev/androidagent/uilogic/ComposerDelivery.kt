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

enum class ComposerAction { VOICE, SEND, STEER, QUEUE, STOP }

/**
 * Where a message typed while the chat runs goes: into the running turn now
 * (steer), or into the queue as the next turn of its own.
 */
enum class Delivery { STEER, QUEUE }

/**
 * The delivery a message typed while the chat runs actually gets. Files only
 * travel in a turn of their own, and a turn still starting cannot take an
 * instruction yet, so both queue whatever was chosen. While Mike waits for an
 * answer ([answering]), text is that answer on every engine: queued behind the
 * question, it would wait for the turn that waits for it.
 */
fun deliveryOf(chosen: Delivery, hasAttachments: Boolean, starting: Boolean, supportsSteer: Boolean = true, answering: Boolean = false): Delivery = when {
    hasAttachments -> Delivery.QUEUE
    answering -> Delivery.STEER
    starting || !supportsSteer -> Delivery.QUEUE
    else -> chosen
}

/**
 * The composer's main button. Voice when idle, except in a chat whose engine
 * has no voice: there the button stays Send, disabled until there is text.
 */
fun composerAction(active: Boolean, hasDraft: Boolean, runActive: Boolean, voiceActive: Boolean, voiceAllowed: Boolean): ComposerAction = when {
    active && hasDraft -> ComposerAction.STEER
    active -> ComposerAction.STOP
    hasDraft -> ComposerAction.SEND
    voiceActive -> ComposerAction.VOICE
    !runActive && voiceAllowed -> ComposerAction.VOICE
    // Another chat is running, or this chat has no voice; a message typed
    // here is sent, or waits for that chat.
    else -> ComposerAction.SEND
}
