package dev.androidagent.remote

import java.io.File
import java.net.Socket
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import dev.androidagent.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Runs the shipped Windows broker with a harmless echo child, without Codex or an account. */
class CodexRelayHostTest {
    private companion object { const val THREAD = "0199a213-81c0-7800-8aa1-bbab2a035a53" }
    @get:Rule val temp = TemporaryFolder()

    @Test fun disconnectKeepsTheChildAndAnUnacknowledgedInputRunsOnlyOnce() = withHost { host ->
        val text = "{\"method\":\"turn/start\",\"text\":\"שלום 🙂\"}\n"
        val input = CodexRelayProcess.frame("I", 1, text.toByteArray(Charsets.UTF_8))
        host.client(0).use { first ->
            first.send(input)
            await { host.count.readText().isNotEmpty() }
            // Deliberately lose the input receipt and the output acknowledgement.
        }
        assertTrue(host.process.isAlive)
        host.client(0).use { second ->
            second.send(input)
            var receipt = false
            var output: String? = null
            while (!receipt || output == null) {
                val line = second.read()
                if (line == "A 1") receipt = true
                if (line.startsWith("O ")) {
                    val (seq, bytes) = CodexRelayProcess.payload(line)
                    assertTrue(seq > 0)
                    output = String(bytes, Charsets.UTF_8)
                    second.send("A $seq")
                } else if (line.startsWith("D ")) {
                    second.send("A ${CodexRelayProcess.payload(line).first}")
                }
            }
            assertEquals(text, output)
            second.send("X")
            assertEquals("X", second.read())
        }
        assertEquals("1", host.count.readText())
        await { !host.process.isAlive }
        assertFalse(processExists(host.childPid.readText().trim().toLong()))
    }

    @Test fun onlyTheCapabilityOwnerCanAttachAndTheOfflineLeaseEndsTheOwnedChild() = withHost(lease = 2) { host ->
        Socket("127.0.0.1", host.port).use { socket ->
            socket.soTimeout = 5_000
            socket.getOutputStream().write("H1 wrong-capability 0\n".toByteArray())
            socket.getOutputStream().flush()
            assertNull(socket.getInputStream().bufferedReader().readLine())
        }
        assertTrue(host.process.isAlive)
        await { host.childPid.exists() }
        val pid = host.childPid.readText().trim().toLong()
        await(8_000) { !host.process.isAlive }
        assertFalse(processExists(pid))
        assertTrue(host.metadata.readText().contains("\"ended\":true"))
    }

    @Test fun nativeLaunchPreservesWorkingFolderAndEnvironmentAndASecondOwnerEndsTheFirst() = withHost(configured = true) { host ->
        await { host.settings.isFile && host.childPid.isFile && host.childPid.readText().isNotBlank() }
        val settings = host.settings.readText()
        assertTrue(settings.contains("relay with spaces"))
        assertTrue(settings.contains("שלום 100% 🙂"))
        val child = host.childPid.readText().trim().toLong()
        val secondMetadata = File(host.metadata.parentFile, "second-connection.json")
        val secondCommand = host.command.toMutableList().apply { this[indexOf("-Metadata") + 1] = secondMetadata.absolutePath }
        val second = ProcessBuilder(secondCommand).redirectErrorStream(true).start()
        try {
            // One owner at a time: the earlier relay and its child end before the new one starts its own.
            await(25_000) { !host.process.isAlive }
            assertFalse(processExists(child))
            await(20_000) { secondMetadata.isFile && secondMetadata.readText().contains("\"child\"") }
            assertTrue(second.isAlive)
            assertEquals("", host.count.readText())
        } finally {
            // This second host and its echo child were created by this test only.
            runCatching {
                val port = Json.parseToJsonElement(secondMetadata.readText()).jsonObject["port"]!!.jsonPrimitive.content.toInt()
                Socket("127.0.0.1", port).use { socket ->
                    socket.soTimeout = 8_000
                    socket.getOutputStream().write("S ${host.token}\n".toByteArray())
                    socket.getOutputStream().flush()
                    socket.getInputStream().bufferedReader().readLine()
                }
            }
            if (!second.waitFor(8, TimeUnit.SECONDS)) second.destroyForcibly()
        }
    }

    @Test fun anOpenTurnOutlivesTheOfflineLeaseAndItsEndStartsIt() = withHost(lease = 2) { host ->
        host.client(0).use { it.say(1, "{\"method\":\"turn/started\",\"params\":{}}") }
        Thread.sleep(5_000)
        assertTrue("Work goes on without a client", host.process.isAlive)
        val pid = host.childPid.readText().trim().toLong()
        host.client(0).use { it.say(2, "{\"method\":\"turn/completed\",\"params\":{}}") }
        await(8_000) { !host.process.isAlive }
        assertFalse(processExists(pid))
    }

    @Test fun aClaudeTurnIsOpenFromItsMessageToItsResult() = withHost(lease = 2) { host ->
        host.client(0).use { it.say(1, "{\"type\":\"user\",\"message\":{\"content\":\"say {\\\"type\\\":\\\"result\\\"\"}}") }
        Thread.sleep(5_000)
        assertTrue(host.process.isAlive)
        host.client(0).use { it.say(2, "{\"type\":\"result\",\"subtype\":\"success\"}") }
        await(8_000) { !host.process.isAlive }
    }

    @Test fun aTurnThatNeverEndsIsEndedAtTheCap() = withHost(lease = 1, work = 5) { host ->
        host.client(0).use { it.say(1, "{\"method\":\"turn/started\"}") }
        Thread.sleep(2_500)
        assertTrue(host.process.isAlive)
        await(10_000) { !host.process.isAlive }
        assertFalse(processExists(host.childPid.readText().trim().toLong()))
    }

    @Test fun anotherProcessOfTheAppCanEndTheRelayItLostByItsOwner() = withHost(configured = true) { host ->
        await { host.childPid.isFile && host.childPid.readText().isNotBlank() }
        val child = host.childPid.readText().trim().toLong()
        val owner = File(host.metadata.parentFile, "owner.lock").absolutePath
        fun end(path: String): String {
            val process = ProcessBuilder(CodexRelayScripts.end(path).split(' ')).redirectErrorStream(true).start()
            val text = process.inputStream.bufferedReader().readText()
            assertTrue(process.waitFor(30, TimeUnit.SECONDS))
            return text
        }
        // An owner that holds nothing ends nothing.
        assertTrue(end("$owner.other").contains("\"ended\":true"))
        assertTrue(host.process.isAlive)
        val said = end(owner)
        assertTrue(said, said.contains("\"ended\":true"))
        await { !host.process.isAlive }
        assertFalse(processExists(child))
    }

    // Phone tool calls while no client is attached. The child asks for the tools, so its input shows every answer it gets.

    @Test fun aCallThatNoPhoneGotIsAnsweredOnceAndNeverReplayed() = withHost(away = 2, child = ::toolCaller) { host ->
        host.client(0).use { it.input(1, "LATER ${mcpCall("m1", 7)}|||${mcpCall("m2", 8)}") }
        await(12_000) { host.said().size == 2 }
        val first = Json.parseToJsonElement(host.said()[0].second).jsonObject
        val response = first["response"]!!.jsonObject
        assertEquals("control_response", first["type"]!!.jsonPrimitive.content)
        assertEquals("m1", response["request_id"]!!.jsonPrimitive.content)
        val reply = response["response"]!!.jsonObject["mcp_response"]!!.jsonObject
        assertEquals("7", reply["id"].toString())
        assertEquals("true", reply["result"]!!.jsonObject["isError"].toString())
        assertTrue(reply.toString().contains("this call was not run"))
        // The phone is known to be away now, so the next call does not wait again.
        assertTrue(host.said()[1].second.contains("m2"))
        assertTrue("${host.said()}", host.said()[1].first - host.said()[0].first < 1_500)
        Thread.sleep(2_500)
        assertEquals("One answer for each call", 2, host.said().size)

        // A phone that comes back sees whole numbering, and neither of the calls.
        host.client(0).use { back ->
            for (expected in 1L..2L) {
                val line = back.frame()
                assertTrue(line, line.startsWith("D "))
                assertEquals(expected, CodexRelayProcess.payload(line).first)
            }
            back.input(2, "LATER {\"type\":\"assistant\"}")
            val (seq, bytes) = CodexRelayProcess.payload(back.frame())
            assertEquals(3L, seq)
            assertTrue(String(bytes).contains("assistant"))
        }
    }

    @Test fun aPhoneThatComesBackInTimeAnswersItsOwnCall() = withHost(lease = 8, away = 1, child = ::toolCaller) { host ->
        host.client(0).use { it.input(1, "{\"type\":\"user\"}"); it.input(2, "LATER ${mcpCall("m1", 7)}"); it.frame() }
        Thread.sleep(3_000)
        assertEquals("The phone has the call and may still answer it", emptyList<String>(), host.said().drop(1).map { it.second })
        val answer = "{\"type\":\"control_response\",\"response\":{\"request_id\":\"m1\",\"response\":{}}}"
        host.client(1).use { it.input(3, answer) }
        Thread.sleep(9_000)
        assertEquals(listOf(answer), host.said().drop(1).map { it.second })
        assertTrue("The turn is still open", host.process.isAlive)
    }

    @Test fun aLateAnswerOfThePhoneIsReceivedButNotPassedOn() = withHost(lease = 3, away = 1, child = ::toolCaller) { host ->
        host.client(0).use { it.input(1, "{\"type\":\"user\"}"); it.input(2, "LATER ${mcpCall("m1", 7)}"); it.frame() }
        await(10_000) { host.said().size == 2 }
        assertTrue(host.said()[1].second, host.said()[1].second.contains("may or may not have run"))
        host.client(1).use {
            it.input(3, "{\"type\":\"control_response\",\"response\":{\"request_id\":\"m1\",\"response\":{}}}")
            it.input(4, "next")
        }
        await { host.said().size == 3 }
        assertEquals("next", host.said()[2].second)
    }

    @Test fun codexCallsKeepTheirIdAndOtherQuestionsWaitForTheUser() = withHost(away = 1, child = ::toolCaller) { host ->
        fun codex(id: String) = "{\"method\":\"item/tool/call\",\"id\":$id,\"params\":{\"tool\":\"tap\",\"arguments\":{\"id\":99,\"method\":\"x\"}}}"
        val questions = listOf(
            "{\"type\":\"control_request\",\"request_id\":\"q1\",\"request\":{\"subtype\":\"can_use_tool\",\"tool_name\":\"Bash\",\"input\":{\"command\":\"echo \\\"mcp_message\\\"\",\"subtype\":\"mcp_message\"}}}",
            "{\"method\":\"item/commandExecution/requestApproval\",\"id\":50,\"params\":{\"method\":\"item/tool/call\"}}",
            mcpCall("o1", 1).replace("\"mike\"", "\"other\""),
        )
        host.client(0).use {
            // The app's own request 4 is not an answer to the engine's request 4.
            it.input(1, "LATER ${codex("4")}"); it.frame()
            it.input(2, "{\"id\":4,\"method\":\"turn/steer\"}")
            it.input(3, "{\"id\":4,\"result\":{\"success\":true}}")
            it.input(4, "LATER ${(questions + codex("5") + codex("\"five\"")).joinToString("|||")}")
            // Nobody answers the questions here, so the child moves on by itself.
        }
        await(15_000) { host.said().size == 4 }
        Thread.sleep(2_000)
        val answers = host.said().drop(2).map { Json.parseToJsonElement(it.second).jsonObject }
        assertEquals(listOf("5", "\"five\""), answers.map { it["id"].toString() })
        for (answer in answers) {
            val result = answer["result"]!!.jsonObject
            assertEquals("false", result["success"].toString())
            assertTrue(result["contentItems"].toString().contains("\"type\":\"inputText\""))
        }
    }

    private fun mcpCall(request: String, id: Int) = "{\"type\":\"control_request\",\"request_id\":\"$request\",\"request\":{\"subtype\":\"mcp_message\"," +
        "\"server_name\":\"mike\",\"message\":{\"method\":\"tools/call\",\"params\":{\"name\":\"tap\",\"arguments\":{\"request_id\":\"no\"}},\"jsonrpc\":\"2.0\",\"id\":$id}}}"

    /**
     * On "LATER a|||b" it waits until the client is gone and writes a, then b once a phone call was answered.
     * What is not a phone call it writes without waiting. Every other input line goes to said.txt with its time.
     */
    private fun toolCaller(folder: File) = """
        ${'$'}ProgressPreference = 'SilentlyContinue'
        [Console]::InputEncoding = New-Object Text.UTF8Encoding(${'$'}false)
        [Console]::OutputEncoding = New-Object Text.UTF8Encoding(${'$'}false)
        [IO.File]::WriteAllText('${File(folder, "child-pid.txt").absolutePath}', ${'$'}PID.ToString())
        ${'$'}next = New-Object Collections.Generic.Queue[string]
        while ((${'$'}line = [Console]::ReadLine()) -ne ${'$'}null) {
            if (${'$'}line.StartsWith('LATER ')) {
                foreach (${'$'}one in ${'$'}line.Substring(6) -split '\|\|\|') { ${'$'}next.Enqueue(${'$'}one) }
                Start-Sleep -Milliseconds 700
            } else {
                [IO.File]::AppendAllText('${File(folder, "said.txt").absolutePath}', [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds().ToString() + ' ' + ${'$'}line + "`n")
                if (${'$'}line -notmatch 'request_id|"result"') { continue }
            }
            while (${'$'}next.Count -gt 0) {
                ${'$'}one = ${'$'}next.Dequeue(); [Console]::WriteLine(${'$'}one)
                if (${'$'}one -match '^\{"method":"item/tool/call"|"server_name":"mike"') { break }
            }
        }
    """.trimIndent()

    /** Stands in for Codex: one turn of a few seconds that is saved the way Codex saves it. */
    private fun scriptedCodex(folder: File) = """
        [Console]::InputEncoding = New-Object Text.UTF8Encoding(${'$'}false)
        [Console]::OutputEncoding = New-Object Text.UTF8Encoding(${'$'}false)
        ${'$'}home1 = '${folder.absolutePath}'
        [IO.File]::WriteAllText("${'$'}home1\\child-pid.txt", ${'$'}PID.ToString())
        ${'$'}lock = [IO.File]::Open("${'$'}home1\\codex\\thread-writer-locks\\$THREAD.lock", 'OpenOrCreate', 'ReadWrite', 'None')
        ${'$'}log = "${'$'}home1\\codex\\sessions\\rollout-2026-12-25T10-00-00-$THREAD.jsonl"
        while ((${'$'}line = [Console]::ReadLine()) -ne ${'$'}null) {
            [IO.File]::AppendAllText("${'$'}home1\\count.txt", '1')
            ${'$'}text = (${'$'}line | ConvertFrom-Json).text
            ${'$'}item = @{type='response_item';payload=@{type='message';role='user';content=@(@{type='input_text';text=${'$'}text})}} | ConvertTo-Json -Compress -Depth 9
            [IO.File]::AppendAllText(${'$'}log, '{"type":"event_msg","payload":{"type":"task_started","turn_id":"t1"}}' + "`n" + ${'$'}item + "`n")
            [Console]::WriteLine('{"method":"turn/started","params":{}}')
            Start-Sleep -Milliseconds 4000
            [IO.File]::AppendAllText(${'$'}log, '{"type":"event_msg","payload":{"type":"task_complete","turn_id":"t1","last_agent_message":"Done by ' + ${'$'}PID + '"}}' + "`n")
            [Console]::WriteLine('{"method":"turn/completed","params":{}}')
        }
    """.trimIndent()

    @Test fun aChildSurvivesALostConnectionAndANewAppProcessFiveTimes() = repeat(5) { round ->
        withHost(lease = 1, child = ::scriptedCodex) { host -> runBlocking {
            val home = File(host.count.parentFile, "codex")
            val reader = File(host.count.parentFile, EarlierWorkRecords.CODEX_SCRIPT).apply { writeText(EarlierWorkRecords.codexScript()) }
            val source = object : EarlierWorkSource {
                val settled = CopyOnWriteArrayList<String>()
                override fun covers(sessionId: String) = true
                override suspend fun look(sessionId: String, message: String) = withContext(Dispatchers.IO) {
                    val process = ProcessBuilder(EarlierWorkRecords.codexCommand(reader.absolutePath.replace('\\', '/'), THREAD, message).split(' '))
                        .apply { environment()["CODEX_HOME"] = home.absolutePath }.start()
                    val out = process.inputStream.bufferedReader(Charsets.UTF_8).readText()
                    EarlierWorkRecords.codex(WindowsHost.payload(ExecResult(out, "", process.waitFor())))
                }
                override suspend fun end(sessionId: String) = false
                override suspend fun settled(sessionId: String) { settled += sessionId }
            }
            val disk = Disk(host.count.parentFile)
            val sent = CopyOnWriteArrayList<String>()
            fun app(scope: CoroutineScope, runner: SessionAgentRunner) = SessionAgents(disk, scope, { runner }, earlier = source,
                prepareChild = {}, openChat = {}, onError = { throw it })

            // The first app process sends the work, then is gone with all it held: no Stop, no goodbye.
            val first = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            var client: Client? = null
            val request = buildJsonObject { put("mode", "start"); put("requestId", "r"); put("task", "Round $round: שלום"); put("title", "Child") }
            assertTrue(app(first, Phone { message ->
                sent += message
                client = host.client(0).also { it.send(CodexRelayProcess.frame("I", 1, (buildJsonObject { put("text", message) }.toString() + "\n").toByteArray(Charsets.UTF_8))) }
            }).invoke("root", request) { true }.success)
            await { host.count.readText() == "1" }
            first.cancel(); client!!.close()
            val pid = host.childPid.readText().trim()

            val second = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val phone = Phone { sent += it }
                val agents = app(second, phone)
                val told = CopyOnWriteArrayList<SessionAgentUpdate>()
                second.launch { agents.events.collect { told += it } }
                withTimeout(15_000) { agents.tasks.first { it.singleOrNull()?.checking == true } }
                assertNotNull("The computer is not free for a new engine", agents.earlierWork { true })
                assertTrue(agents.invoke("root", request) { true }.success)
                val done = withTimeout(20_000) { agents.tasks.first { all -> all.single().let { !it.checking && it.terminal } } }.single()
                assertEquals("completed", done.status)
                assertEquals("The same engine process finished it", "Done by $pid", done.result)
                assertNull(agents.earlierWork { true })
                assertEquals(listOf("Done by $pid"), disk.history.value.filter { it.role == "assistant" }.map { it.text })
                phone.live["root"] = RunState(RunPhase.THINKING, "root", "Working", runId = "next")
                phone.signals.value++
                await { told.isNotEmpty() }
                phone.signals.value++; Thread.sleep(200)
                assertEquals(1, told.size)
                assertEquals(listOf(done.sessionId), source.settled)
                assertEquals("One request, one turn", 1, sent.size); assertEquals("1", host.count.readText())
            } finally { second.cancel() }
        } }
    }

    private class Phone(private val send: (String) -> Unit) : SessionAgentRunner {
        val signals = MutableStateFlow(0)
        val live = ConcurrentHashMap<String, RunState>()
        override val changes = signals
        override fun link(child: String, parent: String) = Unit
        override fun unlink(child: String) = Unit
        override fun state(sessionId: String) = live[sessionId]
        override fun outcome(sessionId: String): RunState? = null
        override fun dispatch(child: String, parent: String, message: String, model: String?, engine: EngineKind, first: Boolean, reasoningEffort: String?, allowed: () -> Boolean): String? {
            live[child] = RunState(RunPhase.THINKING, child, "Working", runId = "run")
            send(message); signals.value++
            return "run"
        }
        override fun stop(sessionId: String) = Unit
    }

    /** What stays when the app process is gone. */
    private class Disk(private val root: File) : SessionStore {
        override val sessions = MutableStateFlow(listOf(ChatSession("root", "Root", 0, 0)))
        val history = MutableStateFlow(emptyList<ChatMessage>())
        private val tasks = ConcurrentHashMap<String, SessionAgentTask>()
        override suspend fun loadAgentTasks() = tasks.values.toList()
        override suspend fun saveAgentTask(task: SessionAgentTask) { tasks[task.id] = task }
        override suspend fun createSession(engine: EngineKind): ChatSession = error("Use child creation")
        override suspend fun createChildSession(parentSessionId: String, engine: EngineKind, title: String) =
            ChatSession("child", title, 0, 0, engine = engine, parentSessionId = parentSessionId).also { child -> sessions.update { it + child } }
        override suspend fun getSession(id: String) = sessions.value.firstOrNull { it.id == id }
        override fun messages(sessionId: String) = history.map { all -> all.filter { it.sessionId == sessionId } }
        override suspend fun append(message: ChatMessage) { history.update { it + message } }
        override suspend fun updateMessage(id: String, text: String, state: String) { history.update { all -> all.map { if (it.id == id) it.copy(text = text, state = state) else it } } }
        override suspend fun setThread(sessionId: String, threadId: String) = Unit
        override suspend fun rename(sessionId: String, title: String) = Unit
        override suspend fun deleteSession(sessionId: String) = Unit
        override fun workspace(sessionId: String) = File(root, sessionId)
    }

    private fun Host.said(): List<Pair<Long, String>> = File(metadata.parentFile, "said.txt").takeIf { it.isFile }?.readLines().orEmpty()
        .map { it.substringBefore(' ').toLong() to it.substringAfter(' ') }

    /** Sends one input line and waits for its receipt only. Output that comes first waits for [frame]. */
    private fun Client.input(seq: Long, line: String) {
        send(CodexRelayProcess.frame("I", seq, (line + "\n").toByteArray(Charsets.UTF_8)))
        while (true) { val got = read(); if (got == "A $seq") return; early += got }
    }
    private fun Client.frame(): String = early.removeFirstOrNull() ?: read()

    private fun Client.say(seq: Long, line: String) {
        send(CodexRelayProcess.frame("I", seq, (line + "\n").toByteArray(Charsets.UTF_8)))
        // Both the receipt and the echo, so the relay has seen the line come out of the child.
        var receipt = false; var echoed = false
        while (!receipt || !echoed) {
            val got = read()
            if (got == "A $seq") receipt = true
            if (got.startsWith("O ") && String(CodexRelayProcess.payload(got).second, Charsets.UTF_8).trim() == line) echoed = true
        }
    }

    private fun withHost(lease: Int = 30, configured: Boolean = false, work: Int = 7200, away: Int = 45, child: ((File) -> String)? = null, check: (Host) -> Unit) {
        assumeTrue("Windows helper execution", System.getProperty("os.name").orEmpty().startsWith("Windows"))
        val folder = File(temp.newFolder(), "relay with spaces")
        for (name in listOf("codex/sessions", "codex/thread-writer-locks")) File(folder, name).mkdirs()
        for (name in listOf("relay.cs", "relay.ps1")) {
            javaClass.getResourceAsStream("/codex-relay/$name").use { source ->
                assertNotNull("Packaged relay resource $name", source)
                File(folder, name).outputStream().use { source!!.copyTo(it) }
            }
        }
        val count = File(folder, "count.txt").apply { writeText("") }
        val childPid = File(folder, "child-pid.txt")
        val settings = File(folder, "settings.txt")
        fun quote(path: File) = "'" + path.absolutePath.replace("'", "''") + "'"
        val echo = """
            [Console]::InputEncoding = New-Object Text.UTF8Encoding(${ '$' }false)
            [Console]::OutputEncoding = New-Object Text.UTF8Encoding(${ '$' }false)
            [IO.File]::WriteAllText(${quote(childPid)}, [Diagnostics.Process]::GetCurrentProcess().Id.ToString())
            [IO.File]::WriteAllText(${quote(settings)}, [Environment]::CurrentDirectory + "`n" + ${ '$' }env:MIKE_RELAY_TEST)
            while ((${ '$' }line=[Console]::ReadLine()) -ne ${ '$' }null) {
                [IO.File]::AppendAllText(${quote(count)}, '1')
                [Console]::WriteLine(${ '$' }line); [Console]::Out.Flush()
            }
        """.trimIndent()
        val encoded = Base64.getEncoder().encodeToString((child?.invoke(folder) ?: echo).toByteArray(Charsets.UTF_16LE))
        val metadata = File(folder, "connection.json")
        val token = UUID.randomUUID().toString().replace("-", "")
        val launch = if (configured) {
            val config = File(folder, "launch.json").apply { writeText(CodexRelayScripts.launchConfig(
                "powershell.exe", listOf("-NoProfile", "-NonInteractive", "-EncodedCommand", encoded), folder.absolutePath,
                mapOf("MIKE_RELAY_TEST" to "שלום 100% 🙂"), File(folder, "owner.lock").absolutePath,
            )) }
            listOf("-LaunchConfig", config.absolutePath)
        } else listOf("-Executable", "powershell.exe", "-Arguments", "-NoProfile -NonInteractive -EncodedCommand $encoded")
        val command = listOf("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
            "-File", File(folder, "relay.ps1").absolutePath, "-Mode", "host") + launch + listOf("-Token", token,
            "-Metadata", metadata.absolutePath, "-LeaseSeconds", lease.toString(), "-WorkSeconds", work.toString(), "-AwaySeconds", away.toString())
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        try {
            await(20_000) {
                kotlin.check(process.isAlive) { "Relay failed: ${process.inputStream.bufferedReader().readText()}" }
                metadata.isFile && runCatching { Json.parseToJsonElement(metadata.readText()).jsonObject["port"]!!.jsonPrimitive.content.toInt() > 0 }.getOrDefault(false)
            }
            val port = Json.parseToJsonElement(metadata.readText()).jsonObject["port"]!!.jsonPrimitive.content.toInt()
            check(Host(process, port, token, metadata, count, childPid, settings, command))
        } finally {
            // This host and echo child were created by this test only.
            if (process.isAlive) {
                runCatching {
                    val port = Json.parseToJsonElement(metadata.readText()).jsonObject["port"]!!.jsonPrimitive.content.toInt()
                    Socket("127.0.0.1", port).use { socket ->
                        socket.soTimeout = 8_000
                        socket.getOutputStream().write("S $token\n".toByteArray())
                        socket.getOutputStream().flush()
                        assertEquals("X", socket.getInputStream().bufferedReader().readLine())
                    }
                }
                if (!process.waitFor(8, TimeUnit.SECONDS)) process.destroyForcibly()
            }
        }
    }

    private data class Host(val process: Process, val port: Int, val token: String, val metadata: File, val count: File, val childPid: File,
                            val settings: File, val command: List<String>) {
        fun client(after: Long) = Client(port, token, after)
    }
    private class Client(port: Int, token: String, after: Long) : AutoCloseable {
        private val socket = Socket("127.0.0.1", port).apply { soTimeout = 8_000 }
        private val writer = socket.getOutputStream().bufferedWriter(Charsets.UTF_8)
        private val reader = socket.getInputStream().bufferedReader(Charsets.UTF_8)
        val early = ArrayDeque<String>()
        init { send("H1 $token $after"); assertEquals("H1", read()) }
        fun send(line: String) { writer.write(line); writer.newLine(); writer.flush() }
        fun read() = reader.readLine() ?: throw IllegalStateException("Relay closed")
        override fun close() { socket.close() }
    }
    private fun await(timeout: Long = 5_000, check: () -> Boolean) {
        val deadline = System.nanoTime() + timeout * 1_000_000
        while (!check()) {
            kotlin.check(System.nanoTime() < deadline) { "Relay condition timed out" }
            Thread.sleep(20)
        }
    }
    private fun processExists(pid: Long): Boolean {
        // The Android compile stubs omit ProcessHandle; the unit-test JVM has it.
        val handle = Class.forName("java.lang.ProcessHandle")
        return (handle.getMethod("of", java.lang.Long.TYPE).invoke(null, pid) as java.util.Optional<*>).isPresent
    }
}
