package dev.androidagent.remote

import dev.androidagent.core.EarlierWork
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Runs the shipped reader on saved sessions written here. No Codex, no account and no real session. */
class EarlierWorkRecordsTest {
    @get:Rule val temp = TemporaryFolder()
    private val thread = "0199a213-81c0-7800-8aa1-bbab2a035a53"
    private val message = "Fix the \"login\" page\n  and say שלום 🙂"

    private fun event(type: String, turn: String?, extra: String = "") =
        """{"timestamp":"t","type":"event_msg","payload":{"type":"$type"${turn?.let { ""","turn_id":"$it"""" }.orEmpty()}$extra}}"""
    private fun user(text: String) = buildJsonObject {
        put("type", "response_item")
        put("payload", buildJsonObject {
            put("type", "message"); put("role", "user")
            putJsonArray("content") { add(buildJsonObject { put("type", "input_text"); put("text", text) }) }
        })
    }.toString()

    private fun read(vararg lines: String, held: Boolean = false, partial: String = ""): EarlierWork {
        assumeTrue("Windows helper execution", System.getProperty("os.name").orEmpty().startsWith("Windows"))
        val home = temp.newFolder()
        File(home, "sessions/2026/12/25").apply { mkdirs() }.let { folder ->
            if (lines.isNotEmpty()) File(folder, "rollout-2026-12-25T10-00-00-$thread.jsonl").writeText(lines.joinToString("\n", postfix = "\n") + partial)
        }
        val lock = File(home, "thread-writer-locks/$thread.lock").apply { parentFile.mkdirs(); writeText("") }
        val script = File(home, EarlierWorkRecords.CODEX_SCRIPT).apply { writeText(EarlierWorkRecords.codexScript()) }
        val holder = if (held) RandomAccessFile(lock, "rw").also { it.channel.lock() } else null
        try {
            val process = ProcessBuilder(EarlierWorkRecords.codexCommand(script.absolutePath.replace('\\', '/'), thread, message).split(' '))
                .apply { environment()["CODEX_HOME"] = home.absolutePath }.start()
            val out = process.inputStream.bufferedReader(Charsets.UTF_8).readText()
            val err = process.errorStream.bufferedReader(Charsets.UTF_8).readText()
            assertTrue(process.waitFor(30, TimeUnit.SECONDS))
            return EarlierWorkRecords.codex(WindowsHost.payload(ExecResult(out, err, process.exitValue())))
        } finally { holder?.close() }
    }

    @Test fun aFinishedTurnGivesItsAnswer() {
        val done = ""","last_agent_message":"בוצע 🙂 done""""
        assertEquals(EarlierWork.Finished("בוצע 🙂 done"), read(event("task_started", "1"), user(message), event("task_complete", "1", done)))
        // The newer names, an answer of an earlier turn, and a line that is still being written.
        assertEquals(EarlierWork.Finished("second"), read(
            event("turn_started", "1"), user("other"), event("turn_complete", "1", ""","last_agent_message":"first""""),
            event("turn_started", "2"), user("<context> $message"), event("turn_complete", "2", ""","last_agent_message":"second""""),
            partial = """{"type":"event_msg","payload":{"type":"turn_star"""))
    }

    @Test fun aFailedAndAnInterruptedTurnAreNotCalledFinished() {
        assertEquals(EarlierWork.Failed("No quota"), read(event("task_started", "1"), user(message), event("task_complete", "1", ""","last_agent_message":null,"error":{"message":"No quota"}""")))
        assertEquals(EarlierWork.Stopped, read(event("task_started", "1"), user(message), event("turn_aborted", "1", ""","reason":"interrupted"""")))
        assertEquals(EarlierWork.Stopped, read(event("task_started", "1"), user(message)))
    }

    @Test fun anotherTurnsAnswerIsNeverTakenForThisMessage() {
        val other = arrayOf(event("task_started", "1"), user("something else"), event("task_complete", "1", ""","last_agent_message":"not yours""""))
        assertTrue(read(*other) is EarlierWork.Unclear)
        assertTrue(read() is EarlierWork.Unclear)
    }

    @Test fun aSessionThatIsStillWrittenIsStillAtWork() {
        assertEquals(EarlierWork.Running, read(event("task_started", "1"), user(message), held = true))
        assertEquals(EarlierWork.Running, read(event("task_started", "1"), held = true))
        assertEquals(EarlierWork.Finished("done"), read(event("task_started", "1"), user(message), event("task_complete", "1", ""","last_agent_message":"done""""), held = true))
    }

    private fun claude(busy: Boolean, vararg messages: Triple<String, String, String?>) = EarlierWorkRecords.claude(buildJsonObject {
        put("busy", busy)
        put("messages", buildJsonArray { messages.forEach { (role, text, stop) -> add(buildJsonObject { put("role", role); put("text", text); put("stop", stop) }) } })
    }, message)

    @Test fun claudeIsFinishedOnlyWithItsLastWordAfterThisMessage() {
        val asked = Triple("user", message, null)
        assertEquals(EarlierWork.Finished("done"), claude(false, asked, Triple("assistant", "looking", "tool_use"), Triple("assistant", "done", "end_turn")))
        assertEquals(EarlierWork.Stopped, claude(false, asked, Triple("assistant", "looking", "tool_use")))
        assertEquals(EarlierWork.Running, claude(true, asked, Triple("assistant", "looking", "tool_use")))
        assertTrue(claude(false, Triple("user", "other", null), Triple("assistant", "not yours", "end_turn")) is EarlierWork.Unclear)
        // Someone went on in the same chat, and a message can be added while it works.
        assertEquals(EarlierWork.Finished("done"), claude(false, asked, Triple("assistant", "done", "end_turn"), Triple("user", "more", null)))
        assertEquals(EarlierWork.Finished("both"), claude(false, asked, Triple("assistant", "looking", "tool_use"), Triple("user", "more", null), Triple("assistant", "both", "end_turn")))
    }
}
