package dev.androidagent.remote

import dev.androidagent.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Durable receipt. A dispatch with an uncertain outcome is never replayed. */
data class ComputerTask(
    val id: String,
    val requestId: String,
    val originSessionId: String,
    val computerId: String,
    val project: String,
    val message: String,
    val model: String? = null,
    val sessionId: String? = null,
    val threadId: String? = null,
    /** [AgentTaskStatus.wire]. Read it through [state]. */
    val status: String = AgentTaskStatus.QUEUED.wire,
    val progress: String = "Preparing the computer task",
    val result: String? = null,
    /** Last child activity is sealed too, so source progress survives restart. */
    val activity: String? = null,
    /** The outcome is unknown so far, and the computer is being asked. */
    val checking: Boolean = false,
) {
    val state: AgentTaskStatus get() = AgentTaskStatus.of(status)
    val terminal: Boolean get() = state.terminal
    // Keep the computer receipt's existing wire name; shared code reads it as STOPPING.
    fun at(state: AgentTaskStatus, progress: String = this.progress): ComputerTask =
        copy(status = if (state == AgentTaskStatus.STOPPING) "cancelling" else state.wire, progress = progress)
    fun toJson(): JsonObject = buildJsonObject {
        put("taskId", id); put("requestId", requestId); put("originSessionId", originSessionId)
        put("kind", "computer_subagent"); put("parentSessionId", originSessionId)
        put("computerId", computerId); put("project", project); put("message", message)
        model?.let { put("model", it) }; sessionId?.let { put("sessionId", it) }
        threadId?.let { put("threadId", it) }; put("status", status); put("progress", progress)
        result?.let { put("result", it) }
        activity?.let { put("activity", it) }; if (checking) put("checkingOutcome", true)
    }
    companion object {
        fun fromJson(j: JsonObject): ComputerTask {
            fun text(k: String) = (j[k] as? JsonPrimitive)?.contentOrNull
            return ComputerTask(text("taskId")!!, text("requestId")!!, text("originSessionId")!!,
                text("computerId")!!, text("project")!!, text("message")!!, text("model"),
                text("sessionId"), text("threadId"), text("status")!!, text("progress")!!, text("result"), text("activity"),
                text("checkingOutcome") == "true")
        }
    }
}

/** Uses the ordinary coordinators, including their tool and approval gates. */
interface ComputerTaskRunner {
    val states: StateFlow<Map<String, RunState>>
    val outcomes: StateFlow<Map<String, RunState>>
    fun send(sessionId: String, originSessionId: String, message: String, model: String?, allowed: () -> Boolean): Boolean
    fun stop(sessionId: String)
    fun childrenOf(originSessionId: String): List<String> = emptyList()
}

class RunsComputerTaskRunner(private val runs: AgentRuns) : ComputerTaskRunner {
    override val states get() = runs.sessionStates
    override val outcomes get() = runs.outcomes
    override fun send(sessionId: String, originSessionId: String, message: String, model: String?, allowed: () -> Boolean) =
        runs.sendChild(sessionId, originSessionId, message, model, allowed)
    override fun stop(sessionId: String) = runs.stop(sessionId)
    override fun childrenOf(originSessionId: String) = runs.childrenOf(originSessionId)
}

class ComputerTasks(
    private val store: RemoteStore,
    private val sessions: SessionStore,
    private val scope: CoroutineScope,
    private val runner: () -> ComputerTaskRunner,
    /** The computers' own records of work this app lost sight of. */
    private val earlier: EarlierWorkSource? = null,
    /** Existing SSH, pinned host key, phone account and no automatic install. */
    private val prepare: suspend (String, String) -> Unit,
) {
    private val lock = Mutex()
    private val jobs = mutableMapOf<String, Job>()
    // Stop's callback cannot suspend or take this manager's mutex: AgentRuns
    // calls it inside its dispatch fence. A synchronous mark closes setup races.
    private val stopRequested = ConcurrentHashMap.newKeySet<String>()
    private val originStops = ConcurrentHashMap<String, AtomicLong>()
    private val globalStops = AtomicLong()
    val state: StateFlow<RemoteState> get() = store.state

    init {
        // A process loss may occur after turn/start reached the PC. Keep the
        // retry receipt, but never claim it finished or start another turn.
        store.state.value.tasks.values.filter { !it.terminal }.forEach {
            // The chat is on record before anything is sent to it.
            val recovered = (if (it.sessionId == null) it.at(AgentTaskStatus.FAILED, "Mike was closed before this started. Nothing was sent.")
                else lost(it.at(AgentTaskStatus.UNKNOWN, "App restarted. Remote outcome is unknown; do not retry with a new key."))).copy(
                threadId = it.threadId ?: it.sessionId?.let(store::binding)?.threadId)
            store.saveTask(recovered)
        }
        val restored = store.state.value.tasks.values.toList()
        scope.launch { lock.withLock { restored.forEach { task ->
            if (sessions.getSession(task.originSessionId) != null && task.sessionId?.let { sessions.getSession(it) } != null) {
                sessions.setParent(task.sessionId!!, task.originSessionId)
            }
            publish(task)
        } } }
        scope.launch {
            val watched = mutableMapOf<String, Job>()
            store.state.collect { state ->
                watched.keys.retainAll { id -> state.tasks[id]?.checking == true }
                state.tasks.values.filter { it.checking && it.id !in watched }
                    .forEach { task -> watched[task.id] = launch { watch(task.id) } }
            }
        }
        // Removing a saved computer must not leave its old live coordinator
        // dispatching. Source removal likewise stops setup and its child.
        scope.launch {
            combine(store.state, sessions.sessions) { state, chats ->
                val sources = chats.map { it.id }.toSet()
                state.tasks.values.filter { it.computerId !in state.computers.map { c -> c.id } || it.originSessionId !in sources }
            }.collect { unavailable ->
                lock.withLock {
                    unavailable.forEach { task ->
                        val job = jobs[task.id] ?: return@forEach
                        stopRequested.add(task.id)
                        task.sessionId?.let { runner().stop(it) }
                        job.cancel()
                        val current = store.state.value.tasks[task.id] ?: return@forEach
                        if (!current.terminal) update(current.at(if (current.sessionId == null) AgentTaskStatus.CANCELLED else AgentTaskStatus.UNKNOWN,
                            "Source chat or computer removed; no further local dispatch. Remote outcome is unknown."))
                        else publish(current)
                    }
                }
            }
        }
    }

    suspend fun start(origin: String, requestId: String, computer: RemoteComputer, project: String,
                      message: String, model: String?, allowed: () -> Boolean): ComputerTask = lock.withLock {
        require(requestId.isNotBlank() && requestId.length <= 200) { "Give a stable requestId (up to 200 characters). Reuse it on retries." }
        store.state.value.tasks.values.firstOrNull { it.originSessionId == origin && it.requestId == requestId }?.let {
            require(it.computerId == computer.id && ComputerToolGateway.pathKey(it.project) == ComputerToolGateway.pathKey(project) &&
                it.message == message && it.model == model) { "This requestId already belongs to a different task." }
            return@withLock it
        }
        val stopEpoch = originStops.getOrPut(origin) { AtomicLong() }.get()
        val globalStopEpoch = globalStops.get()
        check(allowed()) { "Run stopped. Nothing was started." }
        check(sessions.getSession(origin) != null) { "The source chat no longer exists." }
        val task = ComputerTask(UUID.randomUUID().toString(), requestId, origin, computer.id, project, message, model)
        store.saveTask(task) // Before creating a session or sending anything.
        try {
            sessions.append(ChatMessage(task.id, origin, "note", display(task), System.currentTimeMillis(), "streaming"))
        } catch (error: Exception) {
            store.saveTask(task.at(if (error is CancellationException) AgentTaskStatus.CANCELLED else AgentTaskStatus.FAILED,
                "Could not prepare the source chat. Nothing was dispatched."))
            throw error
        }
        if (!allowed() || originStops[origin]?.get() != stopEpoch || globalStops.get() != globalStopEpoch) {
            stopRequested.add(task.id)
            val cancelled = task.at(AgentTaskStatus.CANCELLED, "Stopped before dispatch")
            update(cancelled)
            return@withLock cancelled
        }
        val job = scope.launch(start = CoroutineStart.LAZY) { execute(task.id, stopEpoch, globalStopEpoch) }
        jobs[task.id] = job
        job.start()
        task
    }

    fun find(origin: String, taskId: String?, requestId: String?): ComputerTask? =
        store.state.value.tasks.values.firstOrNull {
            it.originSessionId == origin && (if (taskId != null) it.id == taskId else requestId != null && it.requestId == requestId)
        }

    suspend fun cancel(origin: String, taskId: String?, requestId: String?): ComputerTask {
        val lost = find(origin, taskId, requestId)?.takeIf { it.checking } ?: return cancelOwn(origin, taskId, requestId)
        // It may have ended meanwhile, and then its result counts.
        lookAt(lost.id)
        if (store.state.value.tasks[lost.id]?.checking != true) return store.state.value.tasks[lost.id] ?: lost
        val child = checkNotNull(lost.sessionId)
        check(checkNotNull(earlier).end(child)) { "The computer did not confirm the stop. This may still be working there. Try again when the computer is connected." }
        lock.withLock {
            store.state.value.tasks[lost.id]?.takeIf { it.checking }?.let {
                update(it.at(AgentTaskStatus.CANCELLED, "Stopped. Completed actions are not undone.").copy(checking = false))
            }
        }
        earlier.settled(child)
        return store.state.value.tasks[lost.id] ?: lost
    }

    private suspend fun cancelOwn(origin: String, taskId: String?, requestId: String?): ComputerTask = lock.withLock {
        val task = find(origin, taskId, requestId) ?: error("No task with that id in this source chat.")
        if (task.state == AgentTaskStatus.UNKNOWN) {
            return@withLock task.copy(progress = "Remote outcome is unknown. No live run can be interrupted here; inspect the computer session. No replacement was started.").also { update(it) }
        }
        if (task.terminal) return@withLock task
        stopRequested.add(task.id)
        // Persist the intent before cancelling setup or invoking interruption.
        val next = task.at(AgentTaskStatus.STOPPING, "Stopping; completed actions are not undone.")
        store.saveTask(next)
        task.sessionId?.let { runner().stop(it) }
        if (task.sessionId == null || task.state == AgentTaskStatus.QUEUED) {
            jobs[task.id]?.cancel()
            update(next.at(AgentTaskStatus.CANCELLED))
        } else update(next)
        store.state.value.tasks.getValue(task.id)
    }

    /** [task], whose end this app did not see, asked after on its computer when that keeps records. */
    private fun lost(task: ComputerTask): ComputerTask =
        if (task.state == AgentTaskStatus.UNKNOWN && task.sessionId?.let { earlier?.covers(it) } == true)
            task.copy(checking = true, progress = "Mike lost sight of this and is checking on the computer how it ended.") else task

    private suspend fun watch(id: String) {
        EarlierWorkSource.follow({ lookAt(id) }) { found ->
            lock.withLock {
                val task = store.state.value.tasks[id]
                if (task != null && task.checking && found == EarlierWork.Running) update(task.copy(progress = "Still working on the computer. Mike shows the result when it ends."))
            }
        }
    }

    /** One look at a lost task, settling it when that gives an answer. Null when there is nothing left to ask. */
    private suspend fun lookAt(id: String): EarlierWork? {
        val task = store.state.value.tasks[id]?.takeIf { it.checking } ?: return null
        val child = task.sessionId ?: return null
        val found = checkNotNull(earlier).look(child, task.message)
        if (found == EarlierWork.Running || found == EarlierWork.Unreachable) return found
        lock.withLock {
            val now = store.state.value.tasks[id]?.takeIf { it.checking } ?: return null
            update(when (found) {
                is EarlierWork.Finished -> now.copy(result = found.result).at(AgentTaskStatus.COMPLETED, "Completed")
                is EarlierWork.Failed -> now.at(AgentTaskStatus.FAILED, found.reason)
                is EarlierWork.Unclear -> now.at(AgentTaskStatus.UNKNOWN, found.reason)
                else -> now.at(AgentTaskStatus.UNKNOWN, "It stopped before it finished. Some of the work may be done. Open the chat to look.")
            }.copy(checking = false))
        }
        earlier.settled(child)
        return found
    }

    /** Whether a task in one of the chats [matching] may still be at work where this app cannot see it. It looks first. */
    suspend fun earlierWork(matching: (String) -> Boolean): ComputerTask? {
        val waiting = store.state.value.tasks.values.filter { it.checking && it.sessionId?.let(matching) == true }
        waiting.forEach { lookAt(it.id) }
        return waiting.firstNotNullOfOrNull { old -> store.state.value.tasks[old.id]?.takeIf { it.checking } }
    }

    /** Stop also covers setup jobs that do not own a coordinator yet. */
    fun stopOrigin(origin: String) {
        originStops.getOrPut(origin) { AtomicLong() }.incrementAndGet()
        store.state.value.tasks.values.filter { it.originSessionId == origin && !it.terminal }.forEach { task ->
            stopRequested.add(task.id)
            scope.launch { cancel(origin, task.id, null) }
        }
    }

    /** Covers tasks still looking up their source, before a receipt exists. */
    fun stopAll() {
        globalStops.incrementAndGet()
        store.state.value.tasks.values.map { it.originSessionId }.distinct().forEach(::stopOrigin)
    }

    private suspend fun execute(id: String, stopEpoch: Long, globalStopEpoch: Long) {
        try {
            var task = store.state.value.tasks.getValue(id)
            if (!canDispatch(task) || originStops[task.originSessionId]?.get() != stopEpoch || globalStops.get() != globalStopEpoch) {
                lock.withLock { if (!task.terminal) update(task.at(AgentTaskStatus.CANCELLED, "Stopped before dispatch")) }
                return
            }
            prepare(task.computerId, task.project)
            lock.withLock {
                task = store.state.value.tasks.getValue(id)
                if (!canDispatch(task) || originStops[task.originSessionId]?.get() != stopEpoch ||
                    globalStops.get() != globalStopEpoch || sessions.getSession(task.originSessionId) == null) {
                    if (!task.terminal) update(task.at(AgentTaskStatus.CANCELLED, "Stopped before dispatch"))
                    return
                }
                val session = sessions.createSession()
                sessions.setParent(session.id, task.originSessionId)
                store.bind(session.id, RemoteBinding(task.computerId, task.project))
                store.addProject(task.computerId, task.project)
                sessions.rename(session.id, ComputerToolGateway.folderName(task.project))
                task = task.copy(sessionId = session.id).at(AgentTaskStatus.STARTING, "Starting Codex")
                update(task) // A crash after this point must not dispatch again.
                val dispatched = runner().send(session.id, task.originSessionId, task.message, task.model) {
                    originStops[task.originSessionId]?.get() == stopEpoch && globalStops.get() == globalStopEpoch &&
                        store.state.value.tasks[id]?.let(::canDispatch) == true
                }
                if (!dispatched) {
                    update(task.at(AgentTaskStatus.CANCELLED, "Stopped before dispatch"))
                    return
                }
            }
            val sessionId = task.sessionId!!
            // Observe normal coordinator history and states. No second event
            // reader, no separate approval handler, and no long-held phone lease.
            combine(runner().states, runner().outcomes, sessions.messages(sessionId), store.state) { states, outcomes, messages, _ ->
                Triple(outcomes[sessionId] ?: states[sessionId], messages, outcomes.containsKey(sessionId))
            }.takeWhile { (run, messages, ended) ->
                lock.withLock {
                    val current = store.state.value.tasks.getValue(id)
                    if (current.terminal) return@withLock false
                    // Outcome publication follows history flush, but flow
                    // delivery can race. Read that flushed snapshot at finish.
                    val history = if (ended) sessions.messages(sessionId).first() else messages
                    val latest = history.lastOrNull { it.role in setOf("assistant", "remote_activity", "system") }
                    val status = when {
                        ended -> AgentTaskStatus.ended(run?.outcome)
                        current.state == AgentTaskStatus.STOPPING || id in stopRequested -> AgentTaskStatus.STOPPING
                        run?.waitingForUser == true -> AgentTaskStatus.WAITING_FOR_USER
                        else -> AgentTaskStatus.RUNNING
                    }
                    val next = current.at(status).copy(threadId = store.binding(sessionId)?.threadId,
                        progress = when {
                            ended && run?.stopConfirmed == false -> "Stopped locally; computer interruption could not be confirmed."
                            ended && run?.outcomeUnknown == true -> "Computer connection lost; remote outcome is unknown. No replacement was started."
                            else -> run?.status ?: current.progress
                        },
                        // Why it failed, not an earlier reply that reads like a result.
                        result = if (ended) history.lastOrNull { run?.phase == RunPhase.ERROR && it.role == "system" && it.state == FAILED_RUN }?.text
                            ?: history.lastOrNull { it.role == "assistant" }?.text
                            ?: history.lastOrNull { it.role == "system" }?.text ?: run?.status else current.result)
                    update(lost(next).copy(activity = latest?.text?.take(2000) ?: current.activity))
                    !ended
                }
            }.collect()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            lock.withLock {
                val task = store.state.value.tasks[id] ?: return
                if (task.terminal) return
                // A dispatch exception may be a lost reply, never replay it.
                update(lost(task.at(if (task.sessionId == null) AgentTaskStatus.FAILED else AgentTaskStatus.UNKNOWN,
                    error.message ?: "Computer task failed")))
            }
        } finally {
            withContext(NonCancellable) { lock.withLock { jobs.remove(id) } }
        }
    }

    private fun canDispatch(task: ComputerTask): Boolean =
        !task.terminal && task.state != AgentTaskStatus.STOPPING && task.id !in stopRequested && store.computer(task.computerId) != null

    private suspend fun update(task: ComputerTask) {
        val saved = if (store.state.value.tasks[task.id] != task) store.saveTask(task) else task
        publish(saved)
    }

    private suspend fun publish(task: ComputerTask) {
        if (sessions.getSession(task.originSessionId) == null) return
        val text = display(task)
        val state = if (task.terminal) "complete" else "streaming"
        val existing = sessions.messages(task.originSessionId).first().firstOrNull { it.id == task.id }
        if (existing == null) sessions.append(ChatMessage(task.id, task.originSessionId, "note", text, System.currentTimeMillis(), state))
        else if (existing.text != text || existing.state != state) sessions.updateMessage(task.id, text, state)
    }

    private fun display(task: ComputerTask): String =
        "Computer subagent · ${store.computer(task.computerId)?.label ?: task.computerId}\n" +
            "${task.project}\n${task.status}: ${task.progress}" +
            (task.result ?: task.activity)?.let { "\n$it" }.orEmpty()

    /** Surface the child's existing approval/question on the source screen. */
    fun sourceState(origin: String, states: Map<String, RunState>): RunState {
        val raw = states[origin] ?: RunState(sessionId = origin)
        val own = raw.copy(
            approval = raw.pendingApproval,
            question = raw.pendingQuestion,
            panel = raw.pendingPanel,
            panelActions = if (raw.pendingPanel != null) raw.panelActions else emptyMap(),
        )
        val children = store.state.value.tasks.values.filter { it.originSessionId == origin && !it.terminal }
        val linked = runner().childrenOf(origin)
        val runs = children.sortedBy { task -> linked.indexOf(task.sessionId).takeIf { it >= 0 } ?: Int.MAX_VALUE }
            .mapNotNull { it.sessionId?.let(states::get) }.filter { it.active }
        val waiting = runs.firstOrNull { it.waitingForUser }
        if (waiting != null && !own.waitingForUser && own.phase != RunPhase.STOPPING) return own.copy(
            phase = if (own.active) own.phase else RunPhase.THINKING,
            status = waiting.status, approval = waiting.pendingApproval, question = waiting.pendingQuestion,
            panel = waiting.pendingPanel, panelActions = if (waiting.pendingPanel != null) waiting.panelActions else emptyMap(),
            delegated = !own.active)
        if (own.active || children.isEmpty()) return own
        return own.copy(phase = RunPhase.THINKING, status = children.first().progress, delegated = true)
    }
}
