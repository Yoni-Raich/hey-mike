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
import dev.androidagent.core.LimitReached
import dev.androidagent.core.ReasoningEffortOption
import dev.androidagent.core.ToolDefinition
import dev.androidagent.core.ToolResult
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * An [AgentEngine] that plays scripts. No process, no network, no file.
 *
 * Each turn plays one [ScriptedRun] in [scope], on that scope's scheduler, so under `runTest`
 * its delays are virtual time. Every turn begins with `TurnStarted`. The steps become:
 * - `thinking` → `Activity("Thinking")`, then its delay;
 * - `step` → `ItemActivity` with the step's text as the title, then its delay;
 * - `approval` → `Approval` in the form of the engine's [kind], then the turn waits for
 *   [answerApproval]. A deny ends the turn (`TurnFinished("completed")`). Codex (and any kind but
 *   Claude): `item/commandExecution/requestApproval` with `command` and `reason` for a command,
 *   `item/fileChange/requestApproval` with `reason` otherwise. Claude: `claude/can_use_tool` with
 *   the details its engine gives (`tool`, `kind` `command` or `file`, `command`, `reason`,
 *   `cwd`). The script's choices are not sent: neither engine's approval carries a choice, and
 *   both are answered yes or no, so what a card offers is the node's mapping of the kind;
 * - `question` → `ToolCall` of `ask_user` with `question` and `options`, then the turn waits for
 *   [answerTool];
 * - `reply` → one `TextDelta` per chunk and `MessageCompleted`, all with one item id;
 * - `fail` → `Failure`, which ends the turn;
 * - `limitReached` → `TurnFinished("failed")` with `limitReached`, its reset in epoch seconds.
 * A script that ends without `fail` or `limitReached` sends `TurnFinished("completed")`.
 *
 * [interrupt] with [confirmsInterrupt] ends the turn with `TurnFinished("interrupted")`.
 * Without it the turn stays open and stuck: its script plays no further step and nothing
 * follows, as with an engine that does not answer; a later [interrupt] once [confirmsInterrupt]
 * is true ends it, and [endProcess] ends it with a `Failure` marked uncertain.
 *
 * The lists record every call, in order, and are snapshots.
 */
class FakeAgentEngine(
    val kind: EngineKind,
    private val scope: CoroutineScope,
    /** Begins the name of every new thread. An app started again on the same data needs a new one, else a new chat gets an old chat's thread. */
    private val threads: String = kind.name.lowercase(),
) : AgentEngine {
    /**
     * One [openSession]: the thread id asked for (null for a new one) and the one [answered].
     * [chat] is the chat it was opened for, with its permission level; null when the caller used
     * the call that names no chat.
     */
    data class Opened(
        val workspace: File,
        val threadId: String?,
        val model: String?,
        val tools: List<String>,
        val answered: String,
        val chat: ChatContext? = null,
    )

    /**
     * One [startTurn]. [model] is the plan model when [planMode] is on, else the model of the
     * thread's last [openSession]. [skill] is the skill's name.
     */
    data class Turn(
        val threadId: String,
        val turnId: String,
        val prompt: String,
        val images: List<File>,
        val model: String?,
        val effort: String?,
        val planMode: Boolean,
        val skill: String?,
    )

    private class OpenTurn(val threadId: String, val turnId: String) {
        lateinit var job: Job
        /** An interrupt that was not confirmed stopped the script; the turn stays open. */
        var stuck = false
    }

    private val lock = Any()
    private val stream = MutableSharedFlow<EngineEvent>(extraBufferCapacity = Int.MAX_VALUE)
    private val prefix = kind.name.lowercase()
    private val scripts = HashMap<String?, ArrayDeque<ScriptedRun>>()
    private val threadModels = HashMap<String, String?>()
    private val threadFolders = HashMap<String, File>()
    private val open = LinkedHashMap<String, OpenTurn>()
    private val approvalWaits = HashMap<String, CompletableDeferred<Boolean>>()
    private val toolWaits = HashMap<String, CompletableDeferred<ToolResult>>()
    private val openedList = mutableListOf<Opened>()
    private val turnList = mutableListOf<Turn>()
    private val steerList = mutableListOf<Pair<String, String>>()
    private val interruptList = mutableListOf<String>()
    private val endedList = mutableListOf<String>()
    private val approvalList = mutableListOf<Pair<String, Boolean>>()
    private val toolList = mutableListOf<Pair<String, ToolResult>>()
    private val compactList = mutableListOf<String>()
    private var loginCount = 0
    private var logoutCount = 0
    private var sequence = 0

    override val events: Flow<EngineEvent> = stream.asSharedFlow()

    /** The script of the next turn of [threadId]; null is the next turn of any thread that has none of its own. With none queued a turn replies "ok". */
    fun script(threadId: String?, run: ScriptedRun) {
        synchronized(lock) { scripts.getOrPut(threadId) { ArrayDeque() }.addLast(run) }
    }

    /** Whether the engine is signed in. [account] follows it, and a change sends `AccountChanged`. */
    @Volatile
    var signedIn: Boolean = true
        set(value) {
            val changed = synchronized(lock) { (field != value).also { field = value } }
            if (changed) stream.tryEmit(EngineEvent.AccountChanged(status()))
        }

    /** False: [interrupt] returns and no `TurnFinished` follows; the turn stays open. */
    @Volatile
    var confirmsInterrupt: Boolean = true

    /** False: [steer] is refused with [UnsupportedOperationException]. */
    @Volatile
    var canSteer: Boolean = true

    /** What [modelCatalog] answers: at first [defaultModels] of [kind]. */
    @Volatile
    var models: List<AgentModel> = defaultModels(kind)

    /** What [skillCatalog] answers. */
    @Volatile
    var skills: List<AgentSkill> = emptyList()

    /** What [commandCatalog] answers. */
    @Volatile
    var commands: List<AgentCommand> = emptyList()

    val opened: List<Opened> get() = synchronized(lock) { openedList.toList() }
    val turns: List<Turn> get() = synchronized(lock) { turnList.toList() }
    /** Thread id to text, for every steer taken. A refused steer is not listed. */
    val steers: List<Pair<String, String>> get() = synchronized(lock) { steerList.toList() }
    /** The thread id of every [interrupt]. */
    val interrupts: List<String> get() = synchronized(lock) { interruptList.toList() }
    /** The thread id of every [endProcess]. */
    val ended: List<String> get() = synchronized(lock) { endedList.toList() }
    /** Request id to allow, for every [answerApproval]. */
    val approvalAnswers: List<Pair<String, Boolean>> get() = synchronized(lock) { approvalList.toList() }
    /** Request id to result, for every [answerTool]. */
    val toolAnswers: List<Pair<String, ToolResult>> get() = synchronized(lock) { toolList.toList() }
    /** The thread id of every [compact]. */
    val compacts: List<String> get() = synchronized(lock) { compactList.toList() }
    val logins: Int get() = synchronized(lock) { loginCount }
    val logouts: Int get() = synchronized(lock) { logoutCount }
    /** The ids of the turns that have not ended. */
    val openTurns: List<String> get() = synchronized(lock) { open.keys.toList() }

    /** Send [event] as if the engine had: anything a script cannot say. */
    fun emit(event: EngineEvent) {
        stream.tryEmit(event)
    }

    /**
     * End the process that runs [threadId], without waiting: every open turn of that thread ends
     * with a `Failure` marked uncertain. Other threads go on.
     */
    override suspend fun endProcess(threadId: String) {
        val ended = synchronized(lock) {
            endedList += threadId
            open.values.filter { it.threadId == threadId }.onEach { end(it) }
        }
        for (turn in ended) {
            stream.tryEmit(EngineEvent.Failure("The engine process ended.", turn.threadId, turn.turnId, uncertain = true))
        }
    }

    override suspend fun connect() = Unit

    override suspend fun account(): AccountStatus = status()

    override suspend fun login(): AccountStatus {
        synchronized(lock) { loginCount++ }
        signedIn = true
        return status()
    }

    override suspend fun logout() {
        synchronized(lock) { logoutCount++ }
        signedIn = false
    }

    override suspend fun completeLogin(code: String): AccountStatus {
        signedIn = true
        return status()
    }

    override suspend fun models(): List<String> = models.map { it.id }

    override suspend fun modelCatalog(): List<AgentModel> = models

    override suspend fun skillCatalog(workspace: File, forceReload: Boolean): List<AgentSkill> = skills

    override suspend fun commandCatalog(workspace: File, forceReload: Boolean): List<AgentCommand> = commands

    override suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String =
        open(null, workspace, threadId, model, tools)

    override suspend fun openSession(chat: ChatContext, workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String =
        open(chat, workspace, threadId, model, tools)

    private fun open(chat: ChatContext?, workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String =
        synchronized(lock) {
            val answered = threadId ?: "$threads-thread-${++sequence}"
            openedList += Opened(workspace, threadId, model, tools.map { it.name }, answered, chat)
            threadModels[answered] = model
            threadFolders[answered] = workspace
            answered
        }

    override suspend fun startTurn(threadId: String, prompt: String, images: List<File>): String =
        begin(threadId, prompt, images, effort = null, skill = null, planModel = null)

    override suspend fun startTurn(threadId: String, prompt: String, images: List<File>, reasoningEffort: String?): String =
        begin(threadId, prompt, images, reasoningEffort, skill = null, planModel = null)

    override suspend fun startTurn(threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?): String =
        begin(threadId, prompt, images, reasoningEffort, skill, planModel = null)

    override suspend fun startTurn(
        threadId: String,
        prompt: String,
        images: List<File>,
        reasoningEffort: String?,
        skill: AgentSkill?,
        adbStatus: AdbStatus,
    ): String = begin(threadId, prompt, images, reasoningEffort, skill, planModel = null)

    override suspend fun startTurn(
        threadId: String,
        prompt: String,
        images: List<File>,
        reasoningEffort: String?,
        skill: AgentSkill?,
        capabilities: DeviceCapabilities,
    ): String = begin(threadId, prompt, images, reasoningEffort, skill, planModel = null)

    override suspend fun startTurn(
        threadId: String,
        prompt: String,
        images: List<File>,
        reasoningEffort: String?,
        skill: AgentSkill?,
        capabilities: DeviceCapabilities,
        planModel: String?,
    ): String = begin(threadId, prompt, images, reasoningEffort, skill, planModel)

    override suspend fun compact(threadId: String): CompactResult? {
        synchronized(lock) { compactList += threadId }
        return CompactResult()
    }

    /** Takes the steer when a turn of [threadId] with [turnId] is open; refused when [canSteer] is false or no such turn runs. */
    override suspend fun steer(threadId: String, turnId: String, prompt: String) {
        if (!canSteer) throw UnsupportedOperationException("This engine cannot steer a running turn.")
        synchronized(lock) {
            val turn = open[turnId]
            check(turn != null && turn.threadId == threadId && !turn.stuck) { "No turn of that thread is running." }
            steerList += threadId to prompt
        }
    }

    override suspend fun interrupt(threadId: String, turnId: String) {
        val ended = synchronized(lock) {
            interruptList += threadId
            val turn = open[turnId]?.takeIf { it.threadId == threadId } ?: return
            if (confirmsInterrupt) {
                end(turn)
                turn
            } else {
                turn.stuck = true
                turn.job.cancel()
                null
            }
        }
        if (ended != null) stream.tryEmit(EngineEvent.TurnFinished("interrupted", threadId = threadId, turnId = turnId))
    }

    override suspend fun answerTool(requestId: String, result: ToolResult) {
        val wait = synchronized(lock) {
            toolList += requestId to result
            toolWaits.remove(requestId)
        }
        wait?.complete(result)
    }

    override suspend fun answerApproval(requestId: String, allow: Boolean) {
        val wait = synchronized(lock) {
            approvalList += requestId to allow
            approvalWaits.remove(requestId)
        }
        wait?.complete(allow)
    }

    /** Ends every open turn without a word. */
    override suspend fun close() {
        synchronized(lock) { open.values.toList().forEach { end(it) } }
    }

    // ---- Turns ----

    private fun status(): AccountStatus = AccountStatus(signedIn = signedIn, label = if (signedIn) "$prefix-test-account" else "")

    private fun begin(threadId: String, prompt: String, images: List<File>, effort: String?, skill: AgentSkill?, planModel: String?): String {
        val turn = synchronized(lock) {
            val turnId = "$prefix-turn-${++sequence}"
            val script = next(threadId) ?: ScriptedRun.build { reply("ok") }
            turnList += Turn(threadId, turnId, prompt, images, planModel ?: threadModels[threadId], effort, planModel != null, skill?.name)
            OpenTurn(threadId, turnId).also { turn ->
                turn.job = scope.launch(start = CoroutineStart.LAZY) { play(turn, script) }
                open[turnId] = turn
            }
        }
        turn.job.start()
        return turn.turnId
    }

    private fun next(threadId: String): ScriptedRun? {
        for (key in listOf(threadId, null)) {
            val queue = scripts[key] ?: continue
            val run = queue.removeFirstOrNull()
            if (queue.isEmpty()) scripts.remove(key)
            if (run != null) return run
        }
        return null
    }

    /** Under the lock: the turn is over; its script stops and whatever it waited on is dropped. */
    private fun end(turn: OpenTurn) {
        open.remove(turn.turnId)
        turn.job.cancel()
    }

    /** Send [event] for [turn] while it still plays; else stop the script. */
    private fun say(turn: OpenTurn, event: EngineEvent) {
        synchronized(lock) {
            if (open[turn.turnId] !== turn || turn.stuck) throw CancellationException("The turn ${turn.turnId} no longer plays")
            stream.tryEmit(event)
        }
    }

    /** Send the turn's last event and close it. */
    private fun finish(turn: OpenTurn, event: EngineEvent) {
        synchronized(lock) {
            say(turn, event)
            open.remove(turn.turnId)
        }
    }

    private suspend fun play(turn: OpenTurn, script: ScriptedRun) {
        val thread = turn.threadId
        val id = turn.turnId
        say(turn, EngineEvent.TurnStarted(thread, id))
        for (step in script.steps) {
            when (step) {
                is ScriptedRun.Step.Thinking -> {
                    say(turn, EngineEvent.Activity("Thinking", thread, id))
                    delay(step.millis)
                }
                is ScriptedRun.Step.Activity -> {
                    // As the engines report it: a step that takes time says so when it starts, and again when it ends.
                    val item = itemId()
                    if (step.millis > 0) say(turn, EngineEvent.ItemActivity(item, step.text, step.detail, "streaming", thread, id))
                    delay(step.millis)
                    say(turn, EngineEvent.ItemActivity(item, step.text, step.detail, if (step.failed) "failed" else "completed", thread, id))
                }
                is ScriptedRun.Step.Approval -> {
                    val requestId = requestId()
                    val answer = CompletableDeferred<Boolean>()
                    synchronized(lock) { approvalWaits[requestId] = answer }
                    val (method, details) = approvalOf(step, thread)
                    say(turn, EngineEvent.Approval(requestId, method, details, thread, id))
                    if (!answer.await()) {
                        finish(turn, EngineEvent.TurnFinished("completed", threadId = thread, turnId = id))
                        return
                    }
                }
                is ScriptedRun.Step.Question -> {
                    val requestId = requestId()
                    val answer = CompletableDeferred<ToolResult>()
                    synchronized(lock) { toolWaits[requestId] = answer }
                    val arguments = buildJsonObject {
                        put("question", step.question)
                        put("options", JsonArray(step.options.map(::JsonPrimitive)))
                    }
                    say(turn, EngineEvent.ToolCall(requestId, "ask_user", arguments, thread, id))
                    answer.await()
                }
                is ScriptedRun.Step.Reply -> {
                    val item = itemId()
                    val text = step.text
                    for (part in 1..step.chunks) {
                        val from = text.length * (part - 1) / step.chunks
                        val to = text.length * part / step.chunks
                        say(turn, EngineEvent.TextDelta(text.substring(from, to), thread, id, item))
                    }
                    say(turn, EngineEvent.MessageCompleted(text, thread, id, item))
                }
                is ScriptedRun.Step.Fail -> {
                    finish(turn, EngineEvent.Failure(step.message, thread, id))
                    return
                }
                is ScriptedRun.Step.LimitReached -> {
                    val reached = LimitReached(resetsAt = step.resetsAt / 1000, engine = kind)
                    finish(turn, EngineEvent.TurnFinished("failed", "You've hit your usage limit.", thread, id, limitReached = reached))
                    return
                }
            }
        }
        finish(turn, EngineEvent.TurnFinished("completed", threadId = thread, turnId = id))
    }

    /** The approval of [step] as an engine of [kind] sends it. */
    private fun approvalOf(step: ScriptedRun.Step.Approval, thread: String): Pair<String, JsonObject> =
        if (kind == EngineKind.CLAUDE) {
            "claude/can_use_tool" to buildJsonObject {
                put("tool", if (step.command != null) "Bash" else "Edit")
                put("kind", if (step.command != null) "command" else "file")
                if (step.command != null) put("command", step.command)
                put("reason", step.title)
                synchronized(lock) { threadFolders[thread] }?.let { put("cwd", it.path) }
            }
        } else {
            val method = if (step.command != null) "item/commandExecution/requestApproval" else "item/fileChange/requestApproval"
            method to buildJsonObject {
                put("itemId", itemId())
                if (step.command != null) put("command", step.command)
                put("reason", step.title)
            }
        }

    private fun itemId(): String = synchronized(lock) { "$prefix-item-${++sequence}" }

    private fun requestId(): String = synchronized(lock) { "$prefix-request-${++sequence}" }

    companion object {
        /**
         * The models a new engine of [kind] lists: `<kind>-large` and `<kind>-small`, each with
         * low, medium and high effort, medium the default. A harness that shows models without
         * an engine shows these, so the suites see the same choices on every node.
         */
        fun defaultModels(kind: EngineKind): List<AgentModel> {
            val prefix = kind.name.lowercase()
            return listOf("large", "small").map { size ->
                AgentModel(
                    id = "$prefix-$size",
                    displayName = "${prefix.replaceFirstChar { it.uppercase() }} ${size.replaceFirstChar { it.uppercase() }}",
                    reasoningEfforts = listOf("low", "medium", "high").map { ReasoningEffortOption(it) },
                    defaultReasoningEffort = "medium",
                    engine = kind,
                )
            }
        }
    }
}
