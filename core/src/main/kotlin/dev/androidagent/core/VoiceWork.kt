// Hey Mike. Copyright (C) 2025-2026 Yoni Raich. SPDX-License-Identifier: AGPL-3.0-only
package dev.androidagent.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A live call in a chat whose own agent does the work, whichever engine that is.
 *
 * The voice talks and passes requests on ([VoiceEvent.Delegated]). Each becomes an ordinary turn of the chat:
 * it starts a run, or joins the one that is running. So Stop, approvals, the phone's screen and the
 * chat's model work as for a typed message. The agent reads what was really said, not only the
 * voice's wording of it, and what it answers is given to the voice to say.
 *
 * Hanging up ends the call and leaves the work. Stopping the work ([cancel]) leaves the call.
 */
class VoiceWork(
    private val sessionId: String,
    private val scope: CoroutineScope,
    private val sessions: SessionStore,
    private val runs: AgentRuns,
    /** Decides when the voice may speak a result. */
    private val updates: VoiceChildUpdates,
    /** Say what an approval is about. */
    private val describe: (EngineEvent.Approval) -> String,
    /** Something the voice should know but not say. */
    private val note: suspend (String) -> Unit = {},
    /** What the call opened with that the agent has not seen, such as the screen the user called Mike over. */
    private var opening: String? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Request(val text: String, val at: Long)

    private val lock = Any()
    /** Said in the call and not yet given to the agent. */
    private val untold = mutableListOf<ChatMessage>()
    private val requests = mutableListOf<Request>()
    private val seen = mutableSetOf<String>()
    /** Every line of the call, so the voice's words are never taken for the agent's answer. */
    private val own = mutableSetOf<String>()
    private val began = now()
    private var answeredAt: Long? = null
    private var firstTold: Long? = null
    @Volatile private var ended = false
    @Volatile private var cancels = 0
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val watching: List<Job>
    private val dispatching: Job

    init {
        val before = runs.outcomes.value[sessionId]?.runId
        watching = listOf(scope.launch { watch(before) }, scope.launch { follow() })
        dispatching = scope.launch { dispatch() }
    }

    /** A line of the call, as it was stored. [answered]: it settled what the agent was waiting for. */
    fun heard(line: ChatMessage, answered: Boolean = false): Unit = synchronized(lock) {
        own += line.id
        if (answered) {
            // The voice passes the answer on as well; the agent has it already.
            answeredAt = now()
            requests.removeAll { now() - it.at < ANSWER_ECHO_MS }
            return
        }
        untold += line
        if (line.role == "user") answeredAt = null
        wake.trySend(Unit)
    }

    /** The voice passed [request] on. The same [id] counts once. */
    fun delegated(id: String, request: String) {
        synchronized(lock) {
            if (ended || !seen.add(id)) return
            if (answeredAt?.let { now() - it < ANSWER_ECHO_MS } == true) return
            requests += Request(request.trim(), now())
        }
        updates.handedOver()
        wake.trySend(Unit)
    }

    /** What the call was given to go by, for the agent to read with the next request. */
    fun know(text: String): Unit = synchronized(lock) { opening = listOfNotNull(opening, text).joinToString("\n\n") }

    /** The user stopped the chat's work: nothing asked for until now is given to the agent any more. */
    fun cancel(): Unit = synchronized(lock) { cancels++; requests.clear() }

    /** The call ended. What was asked for still goes to the agent, and it is owed the rest of what was said. */
    fun hangUp() {
        synchronized(lock) {
            if (ended) return
            ended = true
        }
        watching.forEach { it.cancel() }
        wake.trySend(Unit)
        scope.launch {
            withTimeoutOrNull(LAST_REQUEST_MS) { dispatching.join() } ?: dispatching.cancel()
            synchronized(lock) { untold.firstOrNull()?.createdAt }?.let { sessions.oweFrom(sessionId, it - 1) }
        }
    }

    private suspend fun dispatch() {
        var refusedSince: Long? = null
        while (true) {
            if (synchronized(lock) { requests.isEmpty() }) {
                if (ended) return
                wake.receive()
                continue
            }
            // The voice can pass a request on before the user's own words are written out.
            withTimeoutOrNull(TRANSCRIPT_MS) { while (synchronized(lock) { untold.none { it.role == "user" } }) wake.receive() }
            val asked = synchronized(lock) { requests.toList() }
            val lines = synchronized(lock) { untold.toList() }
            val given = synchronized(lock) { opening }
            val round = cancels
            if (asked.isEmpty()) continue
            val session = sessions.getSession(sessionId) ?: return
            val turn = QueuedTurn(
                sessionId = sessionId, prompt = prompt(given, lines, asked.map { it.text }),
                model = session.model, effort = session.reasoningEffort,
                spokenSince = lines.firstOrNull()?.createdAt ?: Long.MAX_VALUE,
                requiresLiveGuard = true, dispatchGuard = { cancels == round },
            )
            val taken = try { runs.deliverSpoken(turn) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { false }
            if (cancels != round) continue
            if (!taken) {
                val since = refusedSince ?: now().also { refusedSince = it }
                if (now() - since >= GIVE_UP_MS) {
                    refusedSince = null
                    synchronized(lock) { requests.removeAll(asked) }
                    updates.offer(announcement(AgentTaskStatus.FAILED, RunState(sessionId = sessionId),
                        "This chat could not take the request. It may still be busy with something else.") { !ended })
                } else delay(RETRY_MS)
                continue
            }
            refusedSince = null
            synchronized(lock) {
                requests.removeAll(asked)
                untold.removeAll(lines)
                if (firstTold == null) firstTold = lines.firstOrNull()?.createdAt
                if (opening == given) opening = null
            }
        }
    }

    /** Tell the voice how a run ended and what one waits for. */
    private suspend fun watch(before: String?) {
        var told = before
        var gate: String? = null
        var last: String? = null
        combine(runs.sessionStates.map { it[sessionId] }, runs.outcomes.map { it[sessionId] }) { live, over -> live to over }
            .distinctUntilChanged()
            .collect { (live, over) ->
                val waiting = live?.takeIf { it.waitingForUser }?.let(::gateOf)
                if (waiting != null && waiting != gate) {
                    val approval = live.pendingApproval
                    updates.offer(announcement(AgentTaskStatus.WAITING_FOR_USER, live,
                        text = approval?.let(describe).orEmpty(),
                        question = live.pendingQuestion?.let { asked -> asked.question + asked.options.joinToString("") { "\n- $it" } }
                            ?: "Something to choose from is on the screen.".takeIf { live.pendingPanel != null },
                        approval = approval != null) { runs.stateOf(sessionId)?.let(::gateOf) == waiting })
                }
                gate = waiting
                val outcome = over?.outcome ?: return@collect
                if (over.runId == null || over.runId == told) return@collect
                told = over.runId
                val status = when (outcome) {
                    // The user ended it and knows.
                    RunOutcome.STOPPED -> return@collect
                    RunOutcome.COMPLETED -> AgentTaskStatus.COMPLETED
                    RunOutcome.FAILED -> AgentTaskStatus.FAILED
                    RunOutcome.UNKNOWN -> AgentTaskStatus.UNKNOWN
                }
                // A run that failed may never have read what it was given.
                if (outcome == RunOutcome.FAILED) synchronized(lock) { firstTold }?.let { sessions.oweFrom(sessionId, it - 1) }
                val answer = if (outcome != RunOutcome.COMPLETED) over.status
                    else answers().lastOrNull()?.takeIf { it.id != last }?.also { last = it.id }?.text.orEmpty()
                updates.offer(announcement(status, over, answer.ifBlank { "The work ended without a written answer." }) { !ended })
            }
    }

    /** What the agent writes on the way, so the voice can answer "how is it going" without asking. */
    private suspend fun follow() {
        val noted = mutableSetOf<String>()
        sessions.messages(sessionId).collectLatest {
            // Longer than it takes a run to end after its last words: those are its answer.
            delay(PROGRESS_MS)
            if (runs.phaseOf(sessionId) == null) return@collectLatest
            answers().filter { noted.add(it.id) }.lastOrNull()?.let {
                try { note(PROGRESS + clip(it.text, PROGRESS_CHARS)) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { /* The call may just have ended; the answer itself is told on its own. */ }
            }
        }
    }

    private suspend fun answers(): List<ChatMessage> {
        val voice = synchronized(lock) { own.toSet() }
        return sessions.messages(sessionId).first().filter {
            it.role == "assistant" && it.createdAt >= began && it.id !in voice && it.state == "complete" && it.text.isNotBlank()
        }
    }

    private fun gateOf(state: RunState): String? =
        state.pendingApproval?.requestId ?: state.pendingQuestion?.id ?: state.pendingPanel?.id

    private fun announcement(status: AgentTaskStatus, run: RunState, text: String, question: String? = null, approval: Boolean = false,
        allowed: () -> Boolean) = VoiceChildAnnouncement(
        SessionAgentTask(id = TASK_ID, requestId = TASK_ID, parentSessionId = sessionId, title = "This chat", task = "",
            engine = EngineKind.CODEX, createdAt = began, status = status.wire, runId = run.runId, question = question, approvalPending = approval),
        clip(text, ANSWER_CHARS),
    ) { source -> source == sessionId && allowed() }

    companion object {
        /** Marks the chat's own work among the updates the voice speaks. */
        const val TASK_ID = "voice-work"
        /** How soon after an answered approval or question a request is only the voice passing that answer on. */
        internal const val ANSWER_ECHO_MS = 4_000L
        internal const val TRANSCRIPT_MS = 1_500L
        internal const val RETRY_MS = 250L
        private const val GIVE_UP_MS = 30_000L
        internal const val PROGRESS_MS = 1_500L
        private const val LAST_REQUEST_MS = 60_000L
        private const val ANSWER_CHARS = 4_000
        private const val PROGRESS_CHARS = 600
        private const val PROGRESS = "[BACKEND] Still working. Progress for your information; say nothing about it unless the user asks:\n"

        /** For the thread that only carries the call. */
        const val LISTENER =
            "You are the silent line behind a live voice call. Another agent receives every request and does the work. " +
                "Never do anything, use no tools and answer every message with exactly: OK"

        internal fun prompt(opening: String?, lines: List<ChatMessage>, requests: List<String>): String = buildString {
            append("[Live voice call]\n")
            append("The user is talking with you through Mike's voice. Both of you are Mike to them. The words below come from speech recognition, so a name or a term may be written wrong.\n")
            opening?.trim()?.takeIf { it.isNotEmpty() }?.let { append("\n").append(it).append('\n') }
            if (lines.isNotEmpty()) {
                append("\nSaid since your last update:\n")
                lines.forEach { append(if (it.role == "user") "User: " else "Mike's voice: ").append(it.text.trim()).append('\n') }
            }
            requests.filter { it.isNotEmpty() }.distinct().takeIf { it.isNotEmpty() }?.let { asked ->
                append("\nThe voice passed this on to you:\n")
                asked.forEach { append(it).append('\n') }
                append("Where it differs from the user's own words, the user's words count.\n")
            }
            append("\nDo what the user asked. Your final answer is shown in the chat and the voice tells the user its main point, so put the result in the first sentences, in the user's language.")
        }

        /** What the voice is given to say about the chat's own work. */
        internal fun report(update: VoiceChildAnnouncement): String {
            val task = update.task
            val lead = when {
                task.approvalPending -> "The work waits for the user's approval. Say in one sentence what would happen and ask for a clear yes or no. Never answer it yourself."
                task.question != null -> "The work waits for the user's answer. Ask the user this now, briefly."
                task.state == AgentTaskStatus.COMPLETED -> "The work is done. Tell the user the main point now, in one or two short sentences in their language."
                task.state == AgentTaskStatus.UNKNOWN -> "It is not known whether the work was finished. Tell the user so, and that the chat shows what happened. Do not start it again."
                else -> "The work failed. Tell the user briefly why, in their language, without technical detail."
            }
            return "[BACKEND] $lead\n" + listOfNotNull(update.text.takeIf { it.isNotBlank() }, task.question).joinToString("\n")
        }

        private fun clip(text: String, max: Int): String = if (text.length <= max) text.trim() else text.take(max).trimEnd() + "… (the rest is on the screen)"
    }
}
