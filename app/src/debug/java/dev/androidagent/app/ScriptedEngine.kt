package dev.androidagent.app

import android.content.Context
import dev.androidagent.core.AccountStatus
import dev.androidagent.core.AgentEngine
import dev.androidagent.core.AgentModel
import dev.androidagent.core.ChatTools
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.LimitReached
import dev.androidagent.core.ReasoningEffortOption
import dev.androidagent.core.SessionAgentTools
import dev.androidagent.core.SessionAgentUpdate
import dev.androidagent.core.ToolDefinition
import dev.androidagent.core.ToolResult
import dev.androidagent.node.testkit.ScriptedChat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID

/** The separate test package, dev.androidagent.app.v1. An everyday Dev build never matches. */
internal fun isTestPackage(applicationId: String) = Regex("""dev\.androidagent\.app\.v\d+""").matches(applicationId)

internal fun scriptFlag(context: Context) = File(context.filesDir, "qa-scripted")

/** Scripted Codex chats for the test package once [QaScriptReceiver] turned them on; null everywhere else. */
internal fun scriptedEngine(context: Context, scope: CoroutineScope): AgentEngine? =
    if (isTestPackage(context.packageName) && scriptFlag(context).isFile) ScriptedEngine(scope) else null

/**
 * Plays a script instead of asking a model, with no process and no network. The last line of
 * the prompt that starts with `qa:` chooses it, so text the app puts before a prompt does not matter:
 *
 * `qa:text`, `qa:long` (streamed), `qa:tool`, `qa:approval`, `qa:question`, `qa:slow`, `qa:fail`,
 * `qa:limit`, `qa:offline`, `qa:signin` and `qa:died` (half a reply, then the engine's process ends), `qa:stuck`, `qa:child` (one child), `qa:children` (one slow, one that asks, one that
 * fails). The names are those of the desktop's `QaEngines`. Anything else replies `ok: ...`.
 *
 * `qa:call <tool> <arguments as JSON>` calls that tool as a model would, through the app's own
 * approvals, Stop and trace, and replies with what the tool answered.
 *
 * [tick] is the length of one step in milliseconds.
 */
internal class ScriptedEngine(
    private val scope: CoroutineScope,
    private val tick: Long = 1_000,
    private val now: () -> Long = System::currentTimeMillis,
) : AgentEngine {
    private class Turn(val thread: String, val id: String, val stuck: Boolean) {
        lateinit var job: Job
    }

    private val lock = Any()
    private val open = HashMap<String, Turn>()
    private val answers = HashMap<String, CompletableDeferred<Any>>()
    private val stream = MutableSharedFlow<EngineEvent>(extraBufferCapacity = Int.MAX_VALUE)
    override val events: Flow<EngineEvent> = stream.asSharedFlow()

    override suspend fun connect() = Unit
    override suspend fun account() = AccountStatus(signedIn = true, label = "Scripted test account")
    override suspend fun login() = account()
    override suspend fun logout() = Unit
    override suspend fun models() = modelCatalog().map { it.id }
    override suspend fun modelCatalog() = listOf("low", "medium", "high").map(::ReasoningEffortOption).let { efforts ->
        listOf(
            AgentModel("scripted-large", "Scripted Large", efforts, "medium", "Plays a script. No model is asked."),
            AgentModel("scripted-small", "Scripted Small", efforts, "low", "Plays a script. No model is asked."),
        )
    }

    override suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>) =
        threadId ?: "scripted-${UUID.randomUUID()}"

    override suspend fun startTurn(threadId: String, prompt: String, images: List<File>): String {
        val script = prompt.lines().lastOrNull { it.startsWith("qa:") }?.trim()
        val turn = Turn(threadId, "scripted-turn-${UUID.randomUUID()}", stuck = script == "qa:stuck")
        turn.job = scope.launch(start = CoroutineStart.LAZY) { Player(turn).play(script, prompt) }
        synchronized(lock) { open[turn.id] = turn }
        turn.job.start()
        return turn.id
    }

    override suspend fun steer(threadId: String, turnId: String, prompt: String) {
        val turn = synchronized(lock) { open[turnId] }
        check(turn != null && turn.thread == threadId) { "No turn of that chat is running." }
        Player(turn).say("steered: ${prompt.take(40)}")
    }

    override suspend fun interrupt(threadId: String, turnId: String) {
        val turn = synchronized(lock) { open[turnId]?.takeIf { it.thread == threadId } } ?: return
        // A stuck turn never confirms a stop; only the end of its process ends it.
        if (!turn.stuck) finish(turn, EngineEvent.TurnFinished("interrupted", threadId = threadId, turnId = turnId))
    }

    override suspend fun endProcess(threadId: String) {
        synchronized(lock) { open.values.filter { it.thread == threadId } }.forEach {
            finish(it, EngineEvent.Failure("The engine process ended.", threadId, it.id, uncertain = true))
        }
    }

    override suspend fun close() {
        synchronized(lock) { open.values.map { it.thread }.distinct() }.forEach { endProcess(it) }
    }

    override suspend fun answerTool(requestId: String, result: ToolResult) = answer(requestId, result)
    override suspend fun answerApproval(requestId: String, allow: Boolean) = answer(requestId, allow)

    private fun answer(requestId: String, value: Any) {
        synchronized(lock) { answers.remove(requestId) }?.complete(value)
    }

    private fun finish(turn: Turn, event: EngineEvent) {
        synchronized(lock) {
            if (open.remove(turn.id) == null) return
            stream.tryEmit(event)
        }
        turn.job.cancel()
    }

    private inner class Player(private val turn: Turn) {
        private fun emit(event: EngineEvent) {
            synchronized(lock) { if (turn.id in open) stream.tryEmit(event) }
        }

        suspend fun say(text: String, chunks: Int = 1, pause: Long = 0) {
            val item = "item-${UUID.randomUUID()}"
            text.chunked((text.length / chunks).coerceAtLeast(1)).forEach {
                emit(EngineEvent.TextDelta(it, turn.thread, turn.id, item))
                delay(pause)
            }
            emit(EngineEvent.MessageCompleted(text, turn.thread, turn.id, item))
        }

        private suspend fun ask(event: (String) -> EngineEvent): Any {
            val id = "scripted-request-${UUID.randomUUID()}"
            val answer = CompletableDeferred<Any>()
            synchronized(lock) { answers[id] = answer }
            try {
                emit(event(id))
                return answer.await()
            } finally {
                synchronized(lock) { answers.remove(id) }
            }
        }

        private suspend fun tool(name: String, arguments: JsonObject) =
            ask { EngineEvent.ToolCall(it, name, arguments, turn.thread, turn.id) } as ToolResult

        private suspend fun child(title: String, task: String) = tool(SessionAgentTools.NAME, buildJsonObject {
            put("mode", "start"); put("title", title); put("task", task); put("requestId", UUID.randomUUID().toString())
        })

        suspend fun play(script: String?, prompt: String) {
            emit(EngineEvent.TurnStarted(turn.thread, turn.id))
            emit(EngineEvent.Activity("Thinking", turn.thread, turn.id))
            delay(tick / 5)
            var end: EngineEvent = EngineEvent.TurnFinished("completed", threadId = turn.thread, turnId = turn.id)
            when (script?.substringBefore(' ')) {
                "qa:call" -> {
                    val call = script.split(' ', limit = 3)
                    val result = tool(call[1], call.getOrNull(2)?.let { Json.parseToJsonElement(it).jsonObject } ?: JsonObject(emptyMap()))
                    say("${if (result.success) "worked" else "failed"}: ${result.text}")
                }
                "qa:text" -> say("This is a scripted reply. No model was asked.", chunks = 4, pause = tick / 20)
                "qa:long" -> say(longText(), chunks = 120, pause = tick / 20)
                // The chat both apps play: the desktop's QA engines play the same object.
                ScriptedChat.PROMPT -> {
                    for (step in ScriptedChat.steps) {
                        val item = "item-${UUID.randomUUID()}"
                        emit(EngineEvent.ItemActivity(item, step.title, step.detail, "streaming", turn.thread, turn.id, remote = true))
                        delay(tick * step.millis / 1_000)
                        emit(EngineEvent.ItemActivity(item, step.title, step.detail, if (step.failed) "failed" else "completed", turn.thread, turn.id, remote = true))
                    }
                    say(ScriptedChat.reply, ScriptedChat.REPLY_CHUNKS, tick / 20)
                }
                "qa:tool" -> tool("device_status", JsonObject(emptyMap())).let { say("tool ${if (it.success) "worked" else "failed"}") }
                "qa:approval" -> {
                    val allowed = ask {
                        EngineEvent.Approval(it, "item/commandExecution/requestApproval", buildJsonObject {
                            put("command", "git tag -a v9.9.9 -m \"QA\""); put("reason", "Create a release tag")
                        }, turn.thread, turn.id)
                    }
                    say(if (allowed == true) "approved" else "denied")
                }
                "qa:question" -> tool(ChatTools.ASK, buildJsonObject {
                    put("question", "Which module should own the cache?")
                    put("options", JsonArray(listOf("core", "node", "store").map(::JsonPrimitive)))
                }).let { say("answer: ${it.text}") }
                "qa:slow" -> {
                    for (step in 1..10) {
                        emit(EngineEvent.Activity("QA step $step of 10", turn.thread, turn.id))
                        delay(tick * 2)
                    }
                    say("The slow QA turn is done.")
                }
                "qa:fail" -> end = EngineEvent.Failure("QA failure", turn.thread, turn.id)
                "qa:limit" -> end = EngineEvent.TurnFinished("failed", "You've hit your usage limit.", turn.thread, turn.id,
                    limitReached = LimitReached(resetsAt = now() / 1_000 + 120))
                "qa:offline" -> end = EngineEvent.TurnFinished("failed", "stream disconnected before completion: error sending request", turn.thread, turn.id)
                "qa:signin" -> end = EngineEvent.TurnFinished("failed", "Your access token could not be refreshed. Please sign in again.", turn.thread, turn.id)
                "qa:died" -> {
                    emit(EngineEvent.TextDelta("Half of a reply", turn.thread, turn.id))
                    delay(tick)
                    end = EngineEvent.Failure("Codex app-server exited code=137", turn.thread, turn.id, uncertain = true)
                }
                "qa:stuck" -> awaitCancellation()
                "qa:child" -> say(started(child("QA slow child", "qa:slow")))
                "qa:children" -> {
                    val results = listOf("QA slow child" to "qa:slow", "QA asking child" to "qa:question", "QA failing child" to "qa:fail")
                        .map { (title, task) -> child(title, task) }
                    say(results.joinToString("\n") { started(it) })
                }
                // Enough children to fill the overview and to go over the limits on how many work at once.
                "qa:children20" -> {
                    val tasks = listOf("qa:slow", "qa:question", "qa:text", "qa:fail", "qa:slow")
                    val results = (1..20).map { child("QA child $it: check module number $it", tasks[it % tasks.size]) }
                    say("${results.count { it.success }} of ${results.size} children started.")
                }
                else -> say(if (prompt.startsWith(SessionAgentUpdate.GUIDANCE)) "Child update received." else "ok: ${prompt.take(40)}")
            }
            finish(turn, end)
        }

        private fun started(result: ToolResult) = if (result.success) "Child started." else "Child refused: ${result.text.take(200)}"
    }

    companion object {
        /** Headings, a table, code and a Hebrew paragraph with a path: every block the chat lays out. */
        fun longText(sections: Int = 6): String = buildString {
            append("# A long QA answer\n\n")
            for (section in 1..sections) {
                append("## Section $section\n\n")
                repeat(3) { append("This is paragraph ${it + 1} of section $section. It is ordinary text to lay out, wrap, scroll and select. Every word comes from a **script**, not from a model.\n\n") }
                when (section) {
                    2 -> append("| Module | Owns | Size |\n|---|---|---|\n| core | contracts | small |\n| node | the chat server | large |\n\n")
                    3 -> append("```kotlin\nfun cacheKey(chat: String, turn: Int): String = \"\$chat/\$turn\"\n```\n\n")
                    4 -> append("זו פסקה בעברית עם נתיב בתוכה: C:\\Users\\qa\\דוח.txt וגם מילים נוספות כדי לבדוק יישור וכיוון כתיבה.\n\n")
                    5 -> append("- first point\n- second point with `code`\n- נקודה שלישית\n\n")
                }
            }
        }
    }
}
