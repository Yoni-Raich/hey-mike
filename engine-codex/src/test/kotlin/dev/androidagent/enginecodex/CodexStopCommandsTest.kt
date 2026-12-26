package dev.androidagent.enginecodex

import dev.androidagent.core.RuntimeHost
import dev.androidagent.core.RuntimeStatus
import java.io.File
import java.io.PipedInputStream
import java.io.PipedOutputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

/** Codex keeps a command running after its turn is interrupted, so Stop has to end it (REMOTE-05). */
class CodexStopCommandsTest {
    @Test fun stopEndsTheCommandsOfItsTurnAndLeavesTheOthers() = runBlocking {
        val wire = Wire()
        try {
            wire.engine.models()
            wire.command("turn-1", "server"); wire.end("turn-1", "completed")
            wire.command("turn-2", "sleep"); wire.command("turn-2", "watch")
            wire.barrier()
            // The end of the turn may be told before the interrupt is answered.
            wire.endOnInterrupt = "turn-2"
            wire.engine.interrupt("thread", "turn-2")
            val ended = withTimeout(5_000) { listOf(wire.terminated.receive(), wire.terminated.receive()) }
            assertEquals(listOf("p-sleep", "p-watch"), ended.sorted())
            wire.barrier()
            assertTrue("The server of an earlier turn stays", wire.terminated.isEmpty)
        } finally { wire.close() }
    }

    @Test fun aTurnWithoutCommandsAsksForNothingMore() = runBlocking {
        val wire = Wire()
        try {
            wire.engine.models()
            wire.engine.interrupt("thread", "turn-1")
            wire.barrier()
            assertFalse("thread/backgroundTerminals/list" in wire.asked)
        } finally { wire.close() }
    }

    @Test fun aServerThatCannotEndCommandsStillStopsTheTurn() = runBlocking {
        val wire = Wire(old = true)
        try {
            wire.engine.models()
            wire.command("turn-1", "sleep"); wire.barrier()
            wire.engine.interrupt("thread", "turn-1")
            assertTrue("turn/interrupt" in wire.asked)
            withTimeout(5_000) { while ("thread/backgroundTerminals/list" !in wire.asked) delay(10) }
            wire.barrier()
        } finally { wire.close() }
    }

    /** Lists one terminal a page, and one of another turn between them. */
    private class Wire(old: Boolean = false) {
        private val serverIn = PipedInputStream()
        private val clientOut = PipedOutputStream(serverIn)
        private val clientIn = PipedInputStream()
        private val serverOut = PipedOutputStream(clientIn)
        private val writer = serverOut.bufferedWriter()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val terminated = Channel<String>(Channel.UNLIMITED)
        val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
        @Volatile var endOnInterrupt: String? = null
        private val process = object : Process() {
            @Volatile private var alive = true
            override fun isAlive() = alive
            override fun getOutputStream() = clientOut
            override fun getInputStream() = clientIn
            override fun getErrorStream() = ByteArray(0).inputStream()
            override fun waitFor() = 0
            override fun exitValue() = 0
            override fun destroy() { alive = false; runCatching { serverOut.close() } }
        }
        private val host = object : RuntimeHost {
            override val status = MutableStateFlow(RuntimeStatus())
            override val homeDirectory = File("home")
            override suspend fun prepare() = Unit
            override suspend fun startAppServer() = process
            override suspend fun stop() { process.destroy() }
        }
        val engine = CodexEngine(host, diagnosticSink = {})
        init {
            scope.launch {
                val reader = serverIn.bufferedReader()
                while (isActive) {
                    val request = Json.parseToJsonElement(reader.readLine() ?: break).jsonObject
                    val id = request["id"] ?: continue
                    val method = request["method"]?.jsonPrimitive?.content.orEmpty()
                    val params = request["params"] as? JsonObject
                    asked += method
                    if (method == "turn/interrupt") endOnInterrupt?.let { end(it, "interrupted") }
                    write(when {
                        method == "model/list" -> """{"id":$id,"result":{"data":[]}}"""
                        old && method.startsWith("thread/backgroundTerminals/") -> """{"id":$id,"error":{"code":-32601,"message":"unknown method"}}"""
                        method == "thread/backgroundTerminals/list" -> {
                            val at = params?.get("cursor")?.jsonPrimitive?.content?.toInt() ?: 0
                            val name = listOf("sleep", "server", "watch")[at]
                            val next = if (at < 2) "\"${at + 1}\"" else "null"
                            """{"id":$id,"result":{"data":[{"itemId":"$name","processId":"p-$name","command":"x","cwd":"/tmp"}],"nextCursor":$next}}"""
                        }
                        method == "thread/backgroundTerminals/terminate" -> {
                            terminated.send(params!!.getValue("processId").jsonPrimitive.content)
                            """{"id":$id,"result":{"terminated":true}}"""
                        }
                        else -> """{"id":$id,"result":{}}"""
                    })
                }
            }
        }
        private fun write(message: String) = synchronized(writer) { writer.write(message); writer.newLine(); writer.flush() }
        private fun send(method: String, params: String) = write("""{"method":"$method","params":$params}""")
        fun command(turn: String, item: String) = send("item/started",
            """{"threadId":"thread","turnId":"$turn","item":{"id":"$item","type":"commandExecution","command":"x"}}""")
        fun end(turn: String, status: String) =
            send("turn/completed", """{"threadId":"thread","turn":{"id":"$turn","status":"$status"}}""")
        suspend fun barrier() { engine.models() }
        suspend fun close() {
            engine.close()
            scope.cancel()
            listOf(serverIn, clientIn, serverOut, clientOut).forEach { runCatching { it.close() } }
        }
    }
}
