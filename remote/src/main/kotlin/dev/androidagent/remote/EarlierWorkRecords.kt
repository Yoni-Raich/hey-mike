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

package dev.androidagent.remote

import dev.androidagent.core.EarlierWork
import dev.androidagent.core.EarlierWorkSource
import dev.androidagent.core.SessionStore
import java.util.Base64
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** Reads how a turn ended from what the engines themselves saved on the computer. */
internal object EarlierWorkRecords {
    // The version is part of the name: two phones on different app versions share the folder.
    const val CODEX_SCRIPT = "codex-outcome-v1.ps1"

    fun codexScript(): String = checkNotNull(javaClass.getResourceAsStream("/dev/androidagent/remote/codex_outcome.ps1")) { "Codex outcome reader is missing" }
        .bufferedReader(Charsets.UTF_8).use { it.readText() }

    /** Enough of [message] to know it again, and short enough for a command line. */
    fun codexCommand(path: String, threadId: String, message: String): String {
        require(threadId.matches(LinuxHost.THREAD_ID)) { "Unexpected thread id" }
        require('\'' !in path) { "Unexpected quote in the reader path" }
        val start = squash(message).take(300).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
        return WindowsHost.powershell("& '$path' -ThreadId '$threadId' -Message '${Base64.getEncoder().encodeToString(start.toByteArray(Charsets.UTF_8))}'")
    }

    fun codex(row: JsonObject): EarlierWork {
        row.text("failure")?.let { error("The computer could not read the saved Codex session: $it") }
        val held = row.flag("held")
        return when (row.text("turn")) {
            "finished" -> EarlierWork.Finished(row.text("result").orEmpty())
            "failed" -> EarlierWork.Failed(row.text("error")?.takeIf { it.isNotBlank() } ?: "Codex reported a failure.")
            "stopped" -> EarlierWork.Stopped
            "open" -> if (held) EarlierWork.Running else EarlierWork.Stopped
            // The session is still open, so the message may yet be written to it.
            else -> if (held) EarlierWork.Running else EarlierWork.Unclear(NO_RECORD)
        }
    }

    /** [row] is the session reader's answer. An answer counts only when Claude marked it as its last word on [message]. */
    fun claude(row: JsonObject, message: String): EarlierWork {
        val held = row.flag("busy") || row.flag("mike")
        val messages = (row["messages"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val wanted = squash(message)
        val asked = messages.indexOfLast { it.text("role") == "user" && squash(it.text("text").orEmpty()).contains(wanted) }
        if (wanted.isEmpty() || asked < 0) return if (held) EarlierWork.Running else EarlierWork.Unclear(NO_RECORD)
        val after = messages.drop(asked + 1)
        val final = { it: JsonObject -> it.text("role") == "assistant" && it.text("stop") in FINAL }
        if (held && after.lastOrNull()?.let(final) != true) return EarlierWork.Running
        // Its own answer, or the one after a message that was added while it worked.
        val answer = after.takeWhile { it.text("role") != "user" }.lastOrNull(final) ?: after.firstOrNull(final)
        return answer?.let { EarlierWork.Finished(it.text("text").orEmpty()) } ?: EarlierWork.Stopped
    }

    private fun squash(text: String) = text.replace(Regex("\\s+"), " ").trim()
    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.flag(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull == true

    private val FINAL = setOf("end_turn", "stop_sequence")
    private const val NO_RECORD = "The computer has no record of this message, so it may not have started. Open the chat to look."
}

/** The chats that work on computers, as [SessionAgents][dev.androidagent.core.SessionAgents] and [ComputerTasks] ask about them. */
class ComputerEarlierWork(private val sessions: SessionStore, private val hub: RemoteHub) : EarlierWorkSource {
    override fun covers(sessionId: String) = hub.store.binding(sessionId) != null

    override suspend fun look(sessionId: String, message: String): EarlierWork {
        val binding = hub.store.binding(sessionId) ?: return EarlierWork.Unclear("This chat is no longer on a computer.")
        val chat = sessions.getSession(sessionId) ?: return EarlierWork.Unclear("This chat no longer exists.")
        return hub.lookAtEarlier(binding, chat.engine, message)
    }

    override suspend fun end(sessionId: String): Boolean {
        val binding = hub.store.binding(sessionId) ?: return false
        return hub.endEarlier(binding, sessions.getSession(sessionId)?.engine ?: return false)
    }

    override suspend fun settled(sessionId: String) { hub.store.binding(sessionId)?.let { hub.earlierWorkEnded(it.computerId) } }

    /** Whether starting [computerId]'s Codex anew would end the work of [sessionId]. */
    fun sharesCodex(sessionId: String, computerId: String): Boolean =
        hub.store.binding(sessionId)?.let { it.computerId == computerId && it.engine == dev.androidagent.core.EngineKind.CODEX } == true
}
