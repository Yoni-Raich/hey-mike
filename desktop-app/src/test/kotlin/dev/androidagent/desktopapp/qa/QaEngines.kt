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

package dev.androidagent.desktopapp.qa

import dev.androidagent.core.AccountStatus
import dev.androidagent.core.AdbStatus
import dev.androidagent.core.AgentCommand
import dev.androidagent.core.AgentEngine
import dev.androidagent.core.AgentModel
import dev.androidagent.core.AgentSkill
import dev.androidagent.core.ChatContext
import dev.androidagent.core.CompactResult
import dev.androidagent.core.DeviceCapabilities
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.ToolDefinition
import dev.androidagent.core.ToolResult
import dev.androidagent.node.conformance.FakeAgentEngine
import dev.androidagent.node.testkit.ScriptedChat
import dev.androidagent.node.testkit.ScriptedRun
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A [FakeAgentEngine] for QA: each turn's script is chosen by the last line of its prompt that starts with `qa:` (see [scriptFor]); anything
 * else replies `ok: <first 40 characters>`. [connect] starts one [QaSleeper] child through [EngineProcesses]
 * (`QaProcesses`) and [close] stops it, so QA can see that quitting Mike leaves nothing behind.
 *
 * Signed out ([signedIn] false): the Codex sign-in answers a link and a code and signs in by itself 5 s later; Claude
 * reads signed out until [terminalSignInDone] was called (the terminal button) and the account is read again.
 *
 * State: [child], [signInJob] under [lock]; [stuck] and the request maps are concurrent. No lock is held across a
 * suspend call or a callback.
 */
class QaEngines(
    private val kind: EngineKind,
    private val scope: CoroutineScope,
    signedIn: Boolean,
    private val now: () -> Long = System::currentTimeMillis,
) : AgentEngine {
    private val fake = FakeAgentEngine(kind, scope, threads = "${kind.name.lowercase()}-${System.currentTimeMillis().toString(36)}").also { it.signedIn = signedIn }
    private val lock = Any()
    private var child: Process? = null
    private var signInJob: Job? = null
    @Volatile private var terminalDone = false
    private val stuck: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** Request id to the thread and turn that asked: the answer's own reply goes to that turn. */
    private val asked = ConcurrentHashMap<String, Pair<String, String>>()
    private val items = AtomicInteger()

    init {
        // Subscribed before any turn can start: the shared flow keeps nothing for a late collector.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            fake.events.collect { event ->
                when (event) {
                    is EngineEvent.Approval -> remember(event.requestId, event.threadId, event.turnId)
                    is EngineEvent.ToolCall -> remember(event.requestId, event.threadId, event.turnId)
                    else -> Unit
                }
            }
        }
    }

    private fun remember(requestId: String, thread: String?, turn: String?) {
        if (thread != null && turn != null) asked[requestId] = thread to turn
    }

    override val events: Flow<EngineEvent> get() = fake.events

    // ---- Sign-in ----

    /** The terminal sign-in of Claude was opened (and finished, as far as QA pretends): the next account read is signed in. */
    fun terminalSignInDone() {
        terminalDone = true
    }

    override suspend fun account(): AccountStatus {
        if (terminalDone && kind == EngineKind.CLAUDE) {
            terminalDone = false
            fake.signedIn = true
        }
        return fake.account()
    }

    override suspend fun login(): AccountStatus {
        if (fake.signedIn) return fake.login()
        if (kind != EngineKind.CODEX) return fake.account()
        synchronized(lock) {
            signInJob?.cancel()
            signInJob = scope.launch {
                delay(SIGN_IN_MILLIS)
                fake.signedIn = true
            }
        }
        return AccountStatus(signedIn = false, label = "", loginUrl = SIGN_IN_URL, userCode = SIGN_IN_CODE)
    }

    override suspend fun logout() {
        synchronized(lock) { signInJob?.cancel() }
        fake.logout()
    }

    override suspend fun completeLogin(code: String): AccountStatus = fake.completeLogin(code)

    // ---- The child ----

    override suspend fun connect() {
        val started = withContext(Dispatchers.IO) {
            synchronized(lock) {
                if (child?.isAlive == true) null else QaProcesses.startSleeper().also { child = it }
            }
        }
        if (started != null) fake.connect()
    }

    override suspend fun close() {
        fake.close()
        val process = synchronized(lock) { child.also { child = null } }
        if (process != null) withContext(Dispatchers.IO) { QaProcesses.stop(process) }
    }

    // ---- Plain forwarding ----

    override suspend fun models(): List<String> = fake.models()
    override suspend fun modelCatalog(): List<AgentModel> = fake.modelCatalog()
    override suspend fun skillCatalog(workspace: File, forceReload: Boolean): List<AgentSkill> = fake.skillCatalog(workspace, forceReload)
    override suspend fun commandCatalog(workspace: File, forceReload: Boolean): List<AgentCommand> = fake.commandCatalog(workspace, forceReload)

    override suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String =
        fake.openSession(workspace, threadId, model, tools)

    override suspend fun openSession(chat: ChatContext, workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String =
        fake.openSession(chat, workspace, threadId, model, tools)

    override suspend fun compact(threadId: String): CompactResult? = fake.compact(threadId)
    override suspend fun steer(threadId: String, turnId: String, prompt: String) = fake.steer(threadId, turnId, prompt)

    // ---- Turns ----

    override suspend fun startTurn(threadId: String, prompt: String, images: List<File>): String {
        queue(threadId, prompt)
        return fake.startTurn(threadId, prompt, images)
    }

    override suspend fun startTurn(threadId: String, prompt: String, images: List<File>, reasoningEffort: String?): String {
        queue(threadId, prompt)
        return fake.startTurn(threadId, prompt, images, reasoningEffort)
    }

    override suspend fun startTurn(threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?): String {
        queue(threadId, prompt)
        return fake.startTurn(threadId, prompt, images, reasoningEffort, skill)
    }

    override suspend fun startTurn(
        threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?, adbStatus: AdbStatus,
    ): String {
        queue(threadId, prompt)
        return fake.startTurn(threadId, prompt, images, reasoningEffort, skill, adbStatus)
    }

    override suspend fun startTurn(
        threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?, capabilities: DeviceCapabilities,
    ): String {
        queue(threadId, prompt)
        return fake.startTurn(threadId, prompt, images, reasoningEffort, skill, capabilities)
    }

    override suspend fun startTurn(
        threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?,
        capabilities: DeviceCapabilities, planModel: String?,
    ): String {
        queue(threadId, prompt)
        return fake.startTurn(threadId, prompt, images, reasoningEffort, skill, capabilities, planModel)
    }

    /** Queues the script of [prompt] for the turn that starts next on [threadId]. */
    private fun queue(threadId: String, prompt: String) {
        if (scriptLine(prompt).startsWith(STUCK)) stuck += threadId
        fake.script(threadId, scriptFor(prompt, now()))
    }

    override suspend fun interrupt(threadId: String, turnId: String) {
        // A stuck turn never confirms: the engine keeps it open until endProcess, and the call gets
        // no answer. One that returned would be read as a confirmed stop.
        val silent = threadId in stuck
        fake.confirmsInterrupt = !silent
        fake.interrupt(threadId, turnId)
        if (silent) awaitCancellation()
    }

    override suspend fun endProcess(threadId: String) {
        stuck -= threadId
        fake.endProcess(threadId)
    }

    override suspend fun answerApproval(requestId: String, allow: Boolean) {
        if (!allow) say(requestId, "denied")
        fake.answerApproval(requestId, allow)
    }

    override suspend fun answerTool(requestId: String, result: ToolResult) {
        say(requestId, result.text)
        fake.answerTool(requestId, result)
    }

    /** The reply of a turn that waited on [requestId], sent before the fake lets the turn go on or end. */
    private fun say(requestId: String, text: String) {
        val (thread, turn) = asked.remove(requestId) ?: return
        val item = "qa-answer-${items.incrementAndGet()}"
        fake.emit(EngineEvent.TextDelta(text, thread, turn, item))
        fake.emit(EngineEvent.MessageCompleted(text, thread, turn, item))
    }

    companion object {
        const val SIGN_IN_URL = "https://example.invalid/qa-sign-in"
        const val SIGN_IN_CODE = "QA12-3456"
        const val SIGN_IN_MILLIS = 5_000L
        private const val STUCK = "qa:stuck"
        private const val DAY = 24L * 60 * 60 * 1000

        /** The line of [message] that names a script, as on the phone: a message may say something before it. Else the message. */
        private fun scriptLine(message: String): String =
            message.lines().map { it.trim() }.lastOrNull { it.startsWith("qa:") } ?: message.trimStart()

        /** The script a turn with [message] plays; [now] is epoch milliseconds (for the usage limit). */
        internal fun scriptFor(message: String, now: Long): ScriptedRun = ScriptedRun.build {
            val prompt = scriptLine(message)
            when {
                // The chat both apps play.
                prompt == ScriptedChat.PROMPT -> {
                    thinking(ScriptedChat.THINKING_MILLIS)
                    for (it in ScriptedChat.steps) step(it.title, it.millis, it.detail, it.failed)
                    reply(ScriptedChat.reply, chunks = ScriptedChat.REPLY_CHUNKS)
                }
                prompt.startsWith("qa:approval") -> {
                    approval("Create a release tag", "git tag -a v9.9.9 -m \"QA\"")
                    reply("approved")
                }
                prompt.startsWith("qa:question") ->
                    question("Which module should own the cache?", listOf("core", "node", "store"))
                prompt.startsWith("qa:slow") -> {
                    for (i in 1..10) step("QA step $i of 10", 2_000)
                    reply("The slow QA turn is done.")
                }
                prompt.startsWith("qa:fail") -> fail("QA failure")
                prompt.startsWith("qa:limit") -> limitReached(now + 120_000)
                prompt.startsWith(STUCK) -> {
                    step("QA is working and will not stop by itself")
                    thinking(DAY)
                }
                prompt.startsWith("qa:long") -> reply(longText(), chunks = 40)
                else -> reply("ok: " + prompt.take(40))
            }
        }

        /** About 3,000 words: headings, a table, a code block, and a Hebrew paragraph with a path. */
        internal fun longText(): String = buildString {
            append("# A long QA answer\n\n")
            for (section in 1..13) {
                append("## Section $section\n\n")
                repeat(4) { paragraph ->
                    append(
                        "This is paragraph ${paragraph + 1} of section $section. It holds ordinary sentences so the chat has real " +
                            "text to lay out, to wrap, to scroll and to select. The cache module keeps small values near the code " +
                            "that reads them, the store keeps every chat on disk, and the node tells the window what changed. " +
                            "Nothing here is real work: every word comes from a script.\n\n",
                    )
                }
                if (section == 3) {
                    append("| Module | Owns | Size |\n|---|---|---|\n")
                    append("| core | contracts | small |\n| node | the chat server | large |\n| store | sessions | medium |\n\n")
                }
                if (section == 5) {
                    append("```kotlin\nfun cacheKey(chat: String, turn: Int): String = \"\$chat/\$turn\"\n\nfun main() {\n    println(cacheKey(\"qa\", 1))\n}\n```\n\n")
                }
                if (section == 8) {
                    append("זו פסקה בעברית עם נתיב בתוכה: C:\\Users\\qa\\מסמכים\\דוח.txt וגם מילים נוספות כדי לבדוק יישור וכיוון כתיבה.\n\n")
                }
            }
        }
    }
}
