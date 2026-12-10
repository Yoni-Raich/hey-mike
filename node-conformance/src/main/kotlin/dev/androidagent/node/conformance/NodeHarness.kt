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

package dev.androidagent.node.conformance

import dev.androidagent.node.LocalNode
import dev.androidagent.node.testkit.ScriptedRun

/**
 * What a conformance test needs from a node, whichever node it is. A suite makes one per test,
 * under `runTest`, and closes it after the test.
 *
 * What a harness may assume:
 * - It is made inside the test's scope. The first call after that is [quiet], and the node must
 *   be READY when it returns: a node that starts its engines or loads its store does that
 *   there.
 * - [quiet], [advance], [restart], [script] and every read of [node] happen inside the test's
 *   scope, while the work of the node can still run, the end check included.
 * - [close] is called from an `@After`, once the test's scope has ended and its work is
 *   cancelled. It must not need the scheduler or wait for the node's work.
 *
 * The suites call [script] for a chat just before the `Submit` (or the queue or resume) that
 * starts that turn, and let one chat's turn start before they script the next chat's. A node
 * that cannot tell chats apart before their first turn, such as one driven by
 * [FakeAgentEngine.script] with a null thread, may rely on that order.
 */
interface NodeHarness : AutoCloseable {
    /** The node under test. After [restart] it is the new node. */
    val node: LocalNode

    /** The node's clock, epoch milliseconds: the test's virtual time. */
    fun now(): Long

    /** Move virtual time on by [millis] and run what is due. */
    fun advance(millis: Long)

    /** The next turn of [chatId] plays [run]. With none given a turn replies "ok". */
    fun script(chatId: String, run: ScriptedRun)

    /** Whether the engine confirms a stop. False: a stop stays unconfirmed until it is true and the user checks again. */
    var stopConfirms: Boolean

    /**
     * Nothing is in flight; values read now were true at one instant. A turn that waits for the
     * user stays waiting. Called only inside the test's scope: first right after the harness is
     * made, last for the end check of every test, also of one whose body failed.
     */
    suspend fun quiet()

    /** Close the node and open it again on the same storage. False when this node cannot. */
    suspend fun restart(): Boolean
}
