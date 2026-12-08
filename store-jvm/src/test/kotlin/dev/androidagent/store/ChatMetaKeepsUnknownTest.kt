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

package dev.androidagent.store

import dev.androidagent.core.ChatMeta
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LiveRun
import dev.androidagent.core.PendingPick
import dev.androidagent.core.RunOutcome
import dev.androidagent.core.SavedResult
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.sql.DriverManager

/** `update` lays the new fields over the saved payload: an older build never erases what a newer one wrote. */
class ChatMetaKeepsUnknownTest {
    private lateinit var parent: File
    private lateinit var root: File
    private var store: JvmSessionStore? = null
    private lateinit var chatId: String

    @Before fun makeChat() {
        parent = Files.createTempDirectory("chat-meta-unknown").toFile()
        root = File(parent, "שולחן העבודה").apply { mkdirs() }
        chatId = runBlocking { open().createSession().id }
    }

    @After fun removeFolders() {
        store?.close()
        parent.deleteRecursively()
    }

    private fun open(): JvmSessionStore { store?.close(); return JvmSessionStore(root).also { store = it } }

    /** Write [payload] straight into `chat_meta`, as a newer build would have, and open the store again. */
    private fun saveRaw(payload: String): JvmSessionStore {
        store?.close()
        store = null
        DriverManager.getConnection("jdbc:sqlite:" + File(root, "mike.db").path).use { db ->
            db.prepareStatement("INSERT OR REPLACE INTO chat_meta(session,payload) VALUES(?,?)").use {
                it.setString(1, chatId); it.setString(2, payload); it.executeUpdate()
            }
        }
        return open()
    }

    private fun saved(): JsonObject = DriverManager.getConnection("jdbc:sqlite:" + File(root, "mike.db").path).use { db ->
        db.prepareStatement("SELECT payload FROM chat_meta WHERE session=?").use { statement ->
            statement.setString(1, chatId)
            statement.executeQuery().use { it.next(); Json.parseToJsonElement(it.getString(1)).jsonObject }
        }
    }

    @Test fun `an update keeps a key it does not know`() = runBlocking {
        val store = saveRaw("""{"future":7}""")
        store.update(chatId) { it.copy(pinned = true) }
        val payload = saved()
        assertEquals(JsonPrimitive(7), payload["future"])
        assertEquals(JsonPrimitive(true), payload["pinned"])
        assertEquals(ChatMeta(pinned = true), store.meta.value[chatId])
    }

    @Test fun `two updates in a row keep it`() = runBlocking {
        val store = saveRaw("""{"future":7}""")
        store.update(chatId) { it.copy(pinned = true) }
        store.update(chatId) { it.copy(planMode = true) }
        val payload = saved()
        assertEquals(JsonPrimitive(7), payload["future"])
        assertEquals(JsonPrimitive(true), payload["pinned"])
        assertEquals(JsonPrimitive(true), payload["planMode"])
        assertEquals(ChatMeta(pinned = true, planMode = true), open().meta.value[chatId])
    }

    @Test fun `a field the change leaves alone is kept as saved`() = runBlocking {
        val store = saveRaw("""{"pendingPick":{"engine":"CLAUDE","future":{"x":1}}}""")
        store.update(chatId) { it.copy(pinned = true) }
        assertEquals(Json.parseToJsonElement("""{"engine":"CLAUDE","future":{"x":1}}"""), saved()["pendingPick"])
    }

    @Test fun `a field the change sets is written whole`() = runBlocking {
        val store = saveRaw("""{"pendingPick":{"engine":"CLAUDE","future":{"x":1}},"lastResult":{"outcome":"FAILED","at":1,"future":2}}""")
        store.update(chatId) { it.copy(pendingPick = it.pendingPick!!.copy(model = "opus")) }
        // The changed object does not inherit the old one's unknown keys.
        val pick = saved()["pendingPick"]!!.jsonObject
        assertNull(pick["future"])
        assertEquals(JsonPrimitive("opus"), pick["model"])
        assertEquals(PendingPick(EngineKind.CLAUDE, model = "opus"), open().meta.value.getValue(chatId).pendingPick)
        // A new result replaces the old one entirely; null removes it.
        val reopened = open()
        reopened.update(chatId) { it.copy(lastResult = SavedResult(RunOutcome.COMPLETED, at = 5)) }
        assertEquals(setOf("outcome", "at", "runId", "failure"), saved()["lastResult"]!!.jsonObject.keys)
        reopened.update(chatId) { it.copy(lastResult = null, pendingPick = null) }
        assertNull(saved()["lastResult"])
        assertNull(saved()["pendingPick"])
        assertEquals(ChatMeta(), open().meta.value[chatId])
    }

    @Test fun `a value it cannot read is kept while the change leaves it alone`() = runBlocking {
        val store = saveRaw("""{"pendingPick":{"engine":"GEMINI"}}""")
        assertNull(store.meta.value.getValue(chatId).pendingPick)
        store.update(chatId) { it.copy(pinned = true) }
        assertEquals(Json.parseToJsonElement("""{"engine":"GEMINI"}"""), saved()["pendingPick"])
        // A change of that field replaces it.
        store.update(chatId) { it.copy(pendingPick = PendingPick(EngineKind.CODEX)) }
        assertEquals(PendingPick(EngineKind.CODEX), open().meta.value.getValue(chatId).pendingPick)
    }

    @Test fun `a field set back to its default replaces the saved value`() = runBlocking {
        val store = open()
        store.update(chatId) { it.copy(pinned = true, steered = listOf("a", "b")) }
        store.update(chatId) { it.copy(pinned = false, steered = emptyList()) }
        assertEquals(JsonPrimitive(false), saved()["pinned"])
        assertEquals(ChatMeta(), open().meta.value[chatId])
    }

    @Test fun `new fields read with their defaults from an old payload`() = runBlocking {
        val store = saveRaw("""{"pinned":true,"seenUntil":5}""")
        val meta = store.meta.value.getValue(chatId)
        assertEquals(ChatMeta(pinned = true, seenUntil = 5), meta)
        assertEquals(false, meta.markedUnread)
        assertNull(meta.lastResult)
        assertNull(meta.liveRun)
        assertEquals(emptyList<String>(), meta.steered)
    }

    @Test fun `the new fields are saved and read back`() = runBlocking {
        val next = ChatMeta(
            markedUnread = true,
            lastResult = SavedResult(RunOutcome.UNKNOWN, at = 9, runId = "run", failure = "Mike closed while this ran"),
            liveRun = LiveRun("run-2", startedAt = 1_000),
            steered = listOf("m1", "m2"),
        )
        open().update(chatId) { next }
        assertEquals(next, open().meta.value[chatId])
    }
}
