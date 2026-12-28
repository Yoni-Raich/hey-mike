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

import dev.androidagent.core.EngineKind
import dev.androidagent.core.QueuedTurn
import dev.androidagent.node.CreateChat
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.SetPermission
import dev.androidagent.remote.SecretBox
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID

/** `SetPermission` and the level a new chat starts with (task 9; rulings 15 and 16). */
@OptIn(ExperimentalCoroutinesApi::class)
class PermissionIntentsTest {
    @get:Rule val temp = TemporaryFolder()

    private var opened: LocalNodeHarness? = null

    private fun TestScope.harness(secrets: SecretBox = FakeSecretBox()): LocalNodeHarness =
        LocalNodeHarness(this, temp.root, secrets).also { opened = it }

    @After
    fun close() {
        opened?.close()
    }

    /** A box whose opening can fail for a while, as a system keystore that is locked for a moment. */
    private class FlakyBox(private val inner: SecretBox = FakeSecretBox()) : SecretBox {
        @Volatile var opens = true
        override fun seal(plain: ByteArray): ByteArray = inner.seal(plain)
        override fun open(sealed: ByteArray): ByteArray {
            check(opens) { "The box is locked." }
            return inner.open(sealed)
        }
    }

    private fun id() = UUID.randomUUID().toString()

    private suspend fun LocalNodeHarness.perform(intent: Intent, origin: Origin = Origin.Local): IntentResult =
        node.perform(intent, origin).also { quiet() }

    private suspend fun LocalNodeHarness.newChat(origin: Origin = Origin.Local, engine: dev.androidagent.node.Engine? = null): String =
        (perform(CreateChat(id(), engine), origin) as IntentResult.Accepted).value!!

    private suspend fun LocalNodeHarness.level(chatId: String) = node.chat(chatId).first().permission

    private suspend fun LocalNodeHarness.turn(chatId: String) {
        node.core.queue.submit(QueuedTurn(id(), chatId, "Go"))
        quiet()
    }

    private fun LocalNodeHarness.openedFor(chatId: String) = codex.opened.last { it.chat?.sessionId == chatId }.chat!!

    @Test
    fun `SetPermission FULL makes the next turn open with fullAccess true`() = runTest {
        val h = harness()
        h.quiet()
        val chatId = h.newChat()
        h.turn(chatId)
        assertFalse(h.openedFor(chatId).fullAccess)

        assertEquals(IntentResult.Accepted::class, h.perform(SetPermission("p1", chatId, PermissionLevel.FULL))::class)
        assertEquals(PermissionLevel.FULL, h.level(chatId))
        // The idle chat's thread is opened again with the new level, before any turn.
        assertTrue(h.openedFor(chatId).fullAccess)
        val turns = h.codex.turns.size
        assertEquals(turns, h.codex.turns.size)

        h.turn(chatId)
        assertTrue(h.openedFor(chatId).fullAccess)
        h.perform(SetPermission(id(), chatId, PermissionLevel.ASK))
        h.turn(chatId)
        assertFalse(h.openedFor(chatId).fullAccess)
    }

    @Test
    fun `a chat created locally takes the default level - one created by a remote origin is ASK though the default is FULL`() = runTest {
        val h = harness()
        h.quiet()
        h.node.core.settings.update { it.copy(defaultPermission = h.node.core.seal.signDefault(PermissionLevel.FULL)) }
        h.quiet()
        val local = h.newChat()
        val remote = h.newChat(Origin.Remote("phone-ui"))
        assertEquals(PermissionLevel.FULL, h.level(local))
        assertEquals(PermissionLevel.ASK, h.level(remote))
        h.turn(remote)
        assertFalse(h.openedFor(remote).fullAccess)

        h.node.core.settings.update { it.copy(defaultPermission = h.node.core.seal.signDefault(PermissionLevel.ASK)) }
        assertEquals(PermissionLevel.ASK, h.level(h.newChat()))
    }

    @Test
    fun `SetPermission from a remote origin is LOCAL_ONLY`() = runTest {
        val h = harness()
        h.quiet()
        val chatId = h.newChat()
        val result = h.perform(SetPermission(id(), chatId, PermissionLevel.FULL), Origin.Remote("phone-ui"))
        assertEquals(RefusalCode.LOCAL_ONLY, (result as IntentResult.Refused).code)
        assertEquals(PermissionLevel.ASK, h.level(chatId))
    }

    @Test
    fun `a permission value copied by hand from chat a's meta to chat b reads ASK in ChatState and at the engine`() = runTest {
        val h = harness()
        h.quiet()
        val a = h.newChat()
        val b = h.newChat()
        h.perform(SetPermission(id(), a, PermissionLevel.FULL))
        val copied = h.store.meta.value.getValue(a).permission
        h.store.update(b) { it.copy(permission = copied) }
        h.quiet()
        assertEquals(PermissionLevel.FULL, h.level(a))
        assertEquals(PermissionLevel.ASK, h.level(b))
        h.turn(b)
        assertFalse(h.openedFor(b).fullAccess)
    }

    @Test
    fun `a helper of a FULL chat opens with fullAccess true`() = runTest {
        val h = harness()
        h.quiet()
        val parent = h.newChat()
        h.perform(SetPermission(id(), parent, PermissionLevel.FULL))
        val helper = h.store.createChildSession(parent, EngineKind.CODEX, "Helper").id
        h.quiet()
        assertEquals(PermissionLevel.FULL, h.level(helper))
        h.turn(helper)
        assertTrue(h.openedFor(helper).fullAccess)
    }

    @Test
    fun `a level chosen while the key was lost makes a new key, reads back after a restart, and older FULL values read ASK`() = runTest {
        val box = FlakyBox()
        val h = harness(box)
        h.quiet()
        val older = h.newChat()
        h.store.append(dev.androidagent.core.ChatMessage(id(), older, "user", "Hello", h.now()))
        h.perform(SetPermission(id(), older, PermissionLevel.FULL))
        assertEquals(PermissionLevel.FULL, h.level(older))

        // The box cannot open the key at this start: the key is lost for this run.
        box.opens = false
        h.restart()
        h.quiet()
        box.opens = true
        assertTrue(h.node.core.seal.keyWasLost)
        assertEquals(PermissionLevel.ASK, h.level(older))

        val chosen = h.newChat()
        // A message, so the chat is not blank and stays after a restart.
        h.store.append(dev.androidagent.core.ChatMessage(id(), chosen, "user", "Hello", h.now()))
        assertTrue(h.perform(SetPermission(id(), chosen, PermissionLevel.FULL)) is IntentResult.Accepted)
        assertFalse(h.node.core.seal.keyWasLost)
        assertEquals(PermissionLevel.FULL, h.level(chosen))
        assertEquals(PermissionLevel.ASK, h.level(older))

        h.restart()
        h.quiet()
        assertFalse(h.node.core.seal.keyWasLost)
        assertEquals("The choice is kept", PermissionLevel.FULL, h.level(chosen))
        assertEquals("The value of the old key reads ASK for good", PermissionLevel.ASK, h.level(older))
    }

    @Test
    fun `with a readable key SetPermission replaces nothing`() = runTest {
        val h = harness()
        h.quiet()
        val key = File(h.dataRoot, "permission.key")
        val before = key.readBytes()
        val other = h.newChat()
        h.perform(SetPermission(id(), other, PermissionLevel.FULL))
        val chatId = h.newChat()
        h.perform(SetPermission(id(), chatId, PermissionLevel.FULL))
        assertArrayEquals(before, key.readBytes())
        assertEquals(PermissionLevel.FULL, h.level(other))
    }
}
