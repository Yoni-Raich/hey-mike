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

import dev.androidagent.core.AgentSkill
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.label
import dev.androidagent.node.Compact
import dev.androidagent.node.ComposerState
import dev.androidagent.node.Delivery
import dev.androidagent.node.Draft
import dev.androidagent.node.FileRef
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MessageRole
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.PostStatusNote
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.StageChatFile
import dev.androidagent.node.StageFiles
import dev.androidagent.node.Submit
import dev.androidagent.node.UnstageFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID

/**
 * Submit and the staged files, rows 11–14 and 17 of facts §1 (task 10).
 *
 * What this group adds to the state lives here, and `ChatStates` already reads it: [staged] is
 * each chat's `ChatState.staged`, and its size is `ChatFacts.staged` (the composer's
 * `ATTACHMENTS` rule). The built-in commands every chat lists are `BUILT_IN_COMMANDS`
 * (`ChatStates.kt`); a steered message is marked through `RunIntents.onSteered`.
 *
 * **Submit**, its checks in the fake's order: the skill is the chat's (`INVALID`) → the composer
 * can submit (`NOT_READY`) → the terms are accepted (`NOT_ALLOWED`) → with a card waiting for
 * text and nothing staged, the text answers it and nothing else happens → a listed command
 * (ruling 26) → the delivery is `AUTO` or one the composer offers (`INVALID`) → act:
 * - SEND starts the turn: through the queue, which starts a free chat's turn at once; a chat
 *   whose queue is held (ruling 9) starts it at once beside its held turns, never behind them.
 * - QUEUE puts it in the queue.
 * - STEER goes into the running turn with `trySteer`, never `steer`: a steer the run could not
 *   take (it began stopping, or the engine refused) becomes a queued turn, so no text is lost.
 *   A steer is offered only where ruling 10 lets it through (`composerOf`).
 * Engine, model, effort, plan mode and skill are read at submit and go into the `QueuedTurn`.
 * Every staged file goes in `imagePaths`, so the message and the queued item list each of
 * them; the turn's prompt is the user's own words, and when the turn starts the router names
 * the files that are not images by absolute path at its end ([withFiles]) and gives an engine
 * only the images ([onlyImages]). After an accepted submit that sent text, the staged list and the draft's
 * text are empty; a refused one gives its text back to an empty draft (or one that still holds
 * it) with a new version, and leaves the staged files.
 *
 * State: [staged] is written by [files] under its lock; intents run one at a time (the gate).
 */
internal class SubmitIntents(private val core: NodeCore) {
    /** The files that go with each chat's next message, in the order staged. */
    val staged = MutableStateFlow<Map<String, List<FileRef>>>(emptyMap())

    internal val files = StagedFiles(core, staged)

    /** Called once at start-up, after the node fixed the runs Mike closed under, before the first projection. */
    suspend fun start() {
        files.start()
    }

    /** Called once by `LocalMikeNode.close`, before the node's scope ends. */
    suspend fun close() = Unit

    /** The intent's answer; the node gives it once its projections show what it changed (`NodeCore`). */
    suspend fun perform(intent: Intent, origin: Origin): IntentResult = handle(intent, origin)

    private suspend fun handle(intent: Intent, origin: Origin): IntentResult = when (intent) {
        is Submit -> submit(intent, origin).also { if (it is IntentResult.Refused) restoreDraft(intent) }
        is StageFiles -> answer(intent, files.stage(intent.chatId, intent.paths))
        is StageChatFile -> answer(intent, files.stageChatFile(intent.chatId, intent.file))
        is UnstageFile -> {
            files.unstage(intent.chatId, intent.file)
            IntentResult.Accepted(intent.id)
        }
        is PostStatusNote -> {
            postStatusNote(intent.chatId)
            IntentResult.Accepted(intent.id)
        }
        else -> notThisGroup(intent)
    }

    private fun answer(intent: Intent, refusal: StagedFiles.Refusal?): IntentResult =
        if (refusal == null) IntentResult.Accepted(intent.id) else IntentResult.Refused(intent.id, refusal.code, refusal.message)

    // ---- Submit ----

    private suspend fun submit(intent: Submit, origin: Origin): IntentResult {
        val chatId = intent.chatId
        fun refused(code: RefusalCode, message: String) = IntentResult.Refused(intent.id, code, message)
        val skillName = intent.skill
        if (skillName != null && core.engineIntents.skills.value[chatId].orEmpty().none { it.name == skillName }) {
            return refused(RefusalCode.INVALID, "This chat has no such skill.")
        }
        // A project folder deleted outside Mike since the last look is noticed here, before any turn (FOLDER_MISSING).
        core.chatIntents.refreshFolder(chatId)
        val facts = core.states.factsNow(chatId) ?: return refused(RefusalCode.NOT_FOUND, "This chat does not exist.")
        // A folder saved before the rule about the engines' settings: no turn runs in it.
        core.chatIntents.folderRefusal(chatId)?.let { return refused(RefusalCode.INVALID, it) }
        // First: before the terms no engine is read, so no chat is ready either; the terms are the reason.
        if (!core.consented()) return refused(RefusalCode.NOT_ALLOWED, ACCEPT_TERMS_FIRST)
        val composer = composerOf(facts)
        if (!composer.canSubmit) return refused(RefusalCode.NOT_READY, "This chat cannot take a message now.")

        // A card that waits for typed text takes it, and nothing else happens (contract: no message is added).
        if (composer.answersRequest) {
            val card = core.runs.stateOf(chatId)?.let { it.pendingApproval?.requestId ?: it.pendingQuestion?.id ?: it.pendingPanel?.id }
            val answered = core.runs.answerApprovalByReply(intent.text, record = false, sessionId = chatId) ||
                core.runs.answerQuestionByReply(intent.text, chatId)
            if (answered) {
                // The run clears its card a moment later: the answer waits for that (task 11).
                core.runIntents.awaitCardGone(chatId, card)
                return accepted(intent, sentText = true, used = emptyList())
            }
            // Never steered past the card: a run that waits on it would not read it.
            return refused(RefusalCode.INVALID, "Answer the card first: yes or no, or use its buttons.")
        }

        commandOf(intent.text, chatId)?.let { command -> return runCommand(intent, origin, command, composer) }

        if (intent.delivery != Delivery.AUTO && intent.delivery !in composer.choices) {
            return refused(RefusalCode.INVALID, "This chat does not offer that delivery now.")
        }
        val delivery = if (intent.delivery == Delivery.AUTO) composer.delivery else intent.delivery
        return deliver(intent, delivery, intent.text)
    }

    /** Build the turn of [text] with what is staged and send it as [delivery]. */
    private suspend fun deliver(intent: Submit, delivery: Delivery, text: String): IntentResult {
        val chatId = intent.chatId
        val used = files.of(chatId)
        if (text.isBlank() && used.isEmpty()) return IntentResult.Refused(intent.id, RefusalCode.INVALID, "Type a message first.")
        val turn = when (val built = turnOf(intent, text, used)) {
            is Built.Turn -> built.turn
            is Built.No -> return IntentResult.Refused(intent.id, built.code, built.message)
        }
        try {
            when (delivery) {
                Delivery.SEND -> send(turn)
                Delivery.QUEUE -> core.queue.enqueue(turn)
                // A steer the run does not take is not lost: it waits as a turn of its own.
                Delivery.STEER -> if (!core.runs.trySteer(chatId, text)) core.queue.enqueue(turn)
                Delivery.AUTO, Delivery.UNKNOWN -> return IntentResult.Refused(intent.id, RefusalCode.INVALID, "This chat does not offer that delivery now.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            // The queue's own refusals are short sentences for the user ("The queue is full…").
            val message = e.message?.takeIf { it.length <= 120 && File.separatorChar !in it && '/' !in it } ?: "Mike could not send this message."
            return IntentResult.Refused(intent.id, RefusalCode.BUSY, message)
        }
        return accepted(intent, sentText = true, used = used)
    }

    /**
     * Start [turn] now. A free chat's turn goes through the queue, which starts it at once and
     * never steers (`enqueue`, unlike `submit`, cannot turn it into a steer if the chat began a
     * run meanwhile). A chat whose queue is held starts it beside its held turns; should the
     * chat have started a run meanwhile, the turn waits in its queue.
     */
    private suspend fun send(turn: QueuedTurn) {
        if (core.queue.holds.value[turn.sessionId] != null && core.runs.start(turn)) return
        core.queue.enqueue(turn)
    }

    private sealed interface Built {
        class Turn(val turn: QueuedTurn) : Built
        class No(val code: RefusalCode, val message: String) : Built
    }

    /** The turn of [text], with the engine, model, effort, plan mode and skill of this moment. */
    private suspend fun turnOf(intent: Submit, text: String, used: List<StagedFiles.Entry>): Built {
        val chatId = intent.chatId
        val session = core.platform.sessions.getSession(chatId) ?: return Built.No(RefusalCode.NOT_FOUND, "This chat does not exist.")
        val planMode = core.platform.meta.meta.value[chatId]?.planMode == true
        val catalog = core.engineIntents.engines.value.firstOrNull { it.kind == session.engine.toEngine() }?.models.orEmpty()
        // Plan mode rides on a model name, so with none picked it takes the engine's first.
        val model = session.model ?: if (planMode) catalog.firstOrNull()?.id else null
        if (planMode && model == null) return Built.No(RefusalCode.NOT_READY, "Pick a model before you use plan mode.")
        val skill = intent.skill?.let { name ->
            val catalog = skillsOf(chatId, session.engine) ?: return Built.No(RefusalCode.NOT_READY, SKILLS_TOO_SLOW)
            catalog.firstOrNull { it.name == name } ?: return Built.No(RefusalCode.INVALID, "This chat has no such skill.")
        }
        val paths = used.map { it.file.absolutePath }
        return Built.Turn(
            QueuedTurn(
                sessionId = chatId,
                // The user's words only: the router names the files that are not images when the turn starts.
                prompt = text,
                imagePaths = paths,
                model = model,
                effort = session.reasoningEffort,
                skill = skill,
                planMode = planMode,
                engine = session.engine,
            ),
        )
    }

    /**
     * The engine's own skills for [chatId], as the engine needs them (their paths); empty when it
     * has none or could not list them; null when it did not answer within [SKILLS_WAIT_MILLIS]: an
     * engine that hangs must not hold the node's other intents.
     */
    private suspend fun skillsOf(chatId: String, kind: dev.androidagent.core.EngineKind): List<AgentSkill>? {
        val engine = core.router.engineOf(kind) ?: return emptyList()
        return withTimeoutOrNull(SKILLS_WAIT_MILLIS) {
            try {
                engine.skillCatalog(core.platform.sessions.workspace(chatId), false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    // ---- Commands (ruling 26) ----

    private class Command(val name: String, val builtIn: Boolean, val argument: String)

    /** The listed command [text] begins with; null when its first word is not one (it is plain text). */
    private fun commandOf(text: String, chatId: String): Command? {
        val trimmed = text.trimStart()
        if (!trimmed.startsWith("/")) return null
        val word = trimmed.substringBefore(' ').substringBefore('\n')
        val name = word.removePrefix("/")
        val listed = BUILT_IN_COMMANDS + core.engineIntents.commands.value[chatId].orEmpty()
        val command = listed.firstOrNull { it.name.removePrefix("/") == name } ?: return null
        return Command(name, command.builtIn, trimmed.removePrefix(word).trim())
    }

    private suspend fun runCommand(intent: Submit, origin: Origin, command: Command, composer: ComposerState): IntentResult {
        val chatId = intent.chatId
        if (!command.builtIn) {
            // An engine's command is the turn's text, for an engine that is not running a turn.
            if (!composer.canRunEngineCommands) {
                return IntentResult.Refused(intent.id, RefusalCode.BUSY, "Wait for the run to end to use /${command.name}.")
            }
            return deliver(intent, Delivery.SEND, intent.text.trim())
        }
        when (command.name) {
            "compact" -> {
                // Compacting is task 11's: the same intent, so the same rules (BUSY while running).
                val result = core.runIntents.perform(Compact(intent.id, chatId), origin)
                if (result is IntentResult.Accepted) clearDraft(chatId)
                return result
            }
            "plan" -> core.editMeta(chatId) { it.copy(planMode = !it.planMode) }
            "rename" -> {
                if (command.argument.isEmpty()) return IntentResult.Refused(intent.id, RefusalCode.INVALID, "Type the new name after /rename.")
                core.titles.rename(chatId, command.argument)
            }
            "status" -> postStatusNote(chatId)
            // `/limits`, `/new` and `/model` are the UI's: accepted, with no effect here.
        }
        return accepted(intent, sentText = command.name != "limits" && command.name != "new" && command.name != "model", used = emptyList())
    }

    // ---- After the answer ----

    /** Accepted: the files used are off the staged list, and, when the text went somewhere, the draft's text is empty. */
    private suspend fun accepted(intent: Submit, sentText: Boolean, used: List<StagedFiles.Entry>): IntentResult {
        files.taken(intent.chatId, used)
        if (sentText) clearDraft(intent.chatId)
        return IntentResult.Accepted(intent.id)
    }

    private suspend fun clearDraft(chatId: String) {
        val drafts = core.chatIntents.drafts.value
        val draft = drafts[chatId] ?: return
        if (draft.text.isEmpty()) return
        core.chatIntents.drafts.value = drafts + (chatId to draft.copy(text = ""))
        saveDraft(chatId, "")
    }

    /**
     * A refused submit gives its text back as the draft, with a new version (the node set it):
     * when the draft is empty, or still holds that very text (the UI saved it, then sent it).
     * Something else the user typed since is theirs and stays.
     */
    private suspend fun restoreDraft(intent: Submit) {
        val drafts = core.chatIntents.drafts.value
        val draft = drafts[intent.chatId] ?: Draft()
        if (intent.text.isBlank() || (draft.text.isNotBlank() && draft.text != intent.text)) return
        core.chatIntents.drafts.value = drafts + (intent.chatId to Draft(text = intent.text, version = draft.version + 1))
        saveDraft(intent.chatId, intent.text)
    }

    private suspend fun saveDraft(chatId: String, text: String) {
        try {
            core.platform.sessions.saveComposerDraft(chatId, text)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The draft in memory is what the UI shows; a failed write loses only its copy on disk.
        }
    }

    // ---- The status note ----

    /** Append a note: engine, model, effort, permission, folder, plan mode, turns waiting, context use. */
    private suspend fun postStatusNote(chatId: String) {
        val session = core.platform.sessions.getSession(chatId) ?: return
        val meta = core.platform.meta.meta.value[chatId]
        val waiting = core.queue.turns.value.count { it.sessionId == chatId }
        val usage = core.engineIntents.usage.value[chatId]
        val context = run {
            val used = usage?.context
            val window = usage?.contextWindow
            if (used != null && window != null && window > 0) "${(used * 100 / window).coerceIn(0, 100)}% used" else "not known yet"
        }
        val folder = meta?.folder?.let { File(it).name.ifEmpty { it } } ?: "none"
        val permission = if (core.permissionOf(chatId) == PermissionLevel.FULL) "full access" else "asks before it acts"
        val text = listOf(
            "Engine: ${session.engine.label}",
            "Model: ${session.model ?: "default"}",
            "Effort: ${session.reasoningEffort ?: "default"}",
            "Permission: $permission",
            "Folder: $folder",
            "Plan mode: ${if (meta?.planMode == true) "on" else "off"}",
            "Turns waiting: $waiting",
            "Context: $context",
        ).joinToString(" · ")
        core.platform.sessions.append(ChatMessage(UUID.randomUUID().toString(), chatId, MessageRole.NOTE, text, core.clock()))
    }

    internal companion object {
        /** How long a message with a skill waits for the engine to list its skills. */
        const val SKILLS_WAIT_MILLIS = 5_000L
        const val SKILLS_TOO_SLOW = "The engine did not list its skills in time, so nothing was sent. Try again."
    }
}
