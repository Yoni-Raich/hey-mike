package dev.androidagent.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class JevToolGatewayTest {

    @get:Rule val tmp = TemporaryFolder()

    /** A screen with a question and two answer buttons, served by read_ui. Records taps. */
    private class FakeScreen : DeviceToolGateway {
        val calls = mutableListOf<Pair<String, JsonObject>>()
        var question = "Capital of France?"
        override val definitions: List<ToolDefinition> = emptyList()
        override fun beginRun(runId: String, workspace: File) {}
        override fun revoke() {}
        override fun needsControl(name: String) = false
        override fun deviceBackendLive() = true
        override fun statusLine(): String? = null
        override suspend fun cancel() {}
        override suspend fun invoke(name: String, arguments: JsonObject): ToolResult {
            calls += name to arguments
            if (name == "read_ui") {
                val nodes = buildJsonArray {
                    add(node("1", question, false))
                    add(node("2", "Rome", true))
                    add(node("3", "Paris", true))
                }
                return ToolResult(buildJsonObject {
                    put("ok", true); put("activePackage", "com.quiz"); put("observationId", "o1"); put("nodes", nodes)
                }.toString())
            }
            if (name == "tap_node") question = "Next question?"
            return ToolResult("""{"ok": true}""")
        }

        private fun node(id: String, text: String, clickable: Boolean) = buildJsonObject {
            put("nodeId", id); put("text", text); put("package", "com.quiz"); put("clickable", clickable)
        }
    }

    private fun args(json: String) = Json.parseToJsonElement(json).jsonObject

    private fun gateway(
        screen: DeviceToolGateway,
        confirm: suspend (WorkflowConfirmation) -> WorkflowConfirmationOutcome,
        seen: MutableList<String> = mutableListOf(),
    ): Pair<JevToolGateway, File> {
        val chat = tmp.newFolder()
        File(chat, "typesafe.key").writeText("ignored-key\n")
        val testCredential = JevCredential("test-key")
        val gw = JevToolGateway(
            router = { screen },
            credential = { testCredential },
            confirm = confirm,
            client = { key ->
                seen += key
                JevAsk { model, state, questions ->
                    val q = questions.keys.first()
                    val choice = if (state.toString().contains("France")) "Paris" else "Rome"
                    JevReply(mapOf(q to JevAnswer("choice", choice = choice, confidence = 0.9)), 50, model)
                }
            },
        )
        gw.beginRun("r", chat)
        return gw to chat
    }

    @Test
    fun `ask returns typed answers and never echoes the key`() = runTest {
        val keys = mutableListOf<String>()
        val (gw, _) = gateway(FakeScreen(), { WorkflowConfirmationOutcome.ALLOWED }, keys)
        val result = gw.invoke(
            "jev",
            args("""{"mode": "ask", "state": "Capital of France?", "questions": {"a": {"type": "choice", "criteria": {"Paris": null, "Rome": null}}}}"""),
        )
        assertTrue(result.success)
        assertTrue(result.text.contains("\"choice\":\"Paris\""))
        assertEquals(listOf("test-key"), keys)
        assertFalse(result.text.contains("test-key"))
    }

    @Test
    fun `a screen run asks first and taps the chosen button`() = runTest {
        val screen = FakeScreen()
        val asked = mutableListOf<WorkflowConfirmation>()
        val (gw, _) = gateway(screen, { asked += it; WorkflowConfirmationOutcome.ALLOWED })
        val result = gw.invoke(
            "jev",
            args(
                """{"mode": "run", "spec": {"watch": {"candidates": {}},
                   "ask": {"answer": {"type": "choice", "instructions": "pick", "criteria": "candidates"}},
                   "durationMs": 5000, "maxActions": 1}}""",
            ),
        )
        assertTrue(result.text, result.success)
        assertEquals("com.quiz", asked.single().packageName)
        assertTrue(asked.single().summary.contains("taps the answer Jev picks"))
        val tap = screen.calls.single { it.first == "tap_node" }.second
        assertEquals("\"3\"", tap["nodeId"].toString())
        assertTrue(result.text.contains("Ended: maxActions"))
    }

    @Test
    fun `a denied run does nothing`() = runTest {
        val screen = FakeScreen()
        val (gw, _) = gateway(screen, { WorkflowConfirmationOutcome.DENIED })
        val result = gw.invoke(
            "jev",
            args("""{"mode": "run", "spec": {"watch": {"candidates": {}}, "ask": {"a": {"type": "choice", "criteria": "candidates"}}}}"""),
        )
        assertFalse(result.success)
        assertTrue(result.text.contains("approval_denied"))
        assertTrue(screen.calls.none { it.first == "tap_node" })
    }

    @Test
    fun `a bad spec is refused before the screen is read`() = runTest {
        val screen = FakeScreen()
        val (gw, _) = gateway(screen, { WorkflowConfirmationOutcome.ALLOWED })
        val result = gw.invoke("jev", args("""{"mode": "run", "spec": {"ask": {}}}"""))
        assertTrue(result.text.contains("bad_spec"))
        assertTrue(screen.calls.isEmpty())
    }

    @Test
    fun `a browser run is forwarded to the browser tool`() = runTest {
        val screen = FakeScreen()
        val (gw, _) = gateway(screen, { WorkflowConfirmationOutcome.ALLOWED })
        gw.invoke("jev", args("""{"mode": "run", "source": "browser", "spec": {"delay": {"minMs": 500}}}"""))
        val (tool, forwarded) = screen.calls.single()
        assertEquals("browser", tool)
        assertEquals("\"jev\"", forwarded["operation"].toString())
        assertFalse(gw.needsControl("jev", args("""{"mode": "run", "source": "browser"}""")))
        assertTrue(gw.needsControl("jev", args("""{"mode": "run"}""")))
    }

    @Test
    fun `an existing composite follows enable and disable`() = runTest {
        var access: JevCredential? = null
        val gateway = JevToolGateway(router = { FakeScreen() }, credential = { access })
        val composite = CompositeDeviceToolGateway(listOf(gateway))
        composite.beginRun("r", tmp.newFolder())
        assertTrue(composite.definitions.isEmpty())
        access = JevCredential("fake")
        assertEquals("jev", composite.definitions.single().name)
        assertTrue(composite.invoke("jev", args("{}")).text.contains("bad_mode"))
        access = null
        assertTrue(composite.definitions.isEmpty())
        assertFalse(composite.invoke("jev", args("{}")).success)
    }

    @Test
    fun `disabled ignores legacy key and hides the tool`() = runTest {
        val gw = JevToolGateway(router = { FakeScreen() })
        gw.beginRun("r", tmp.newFolder().also { File(it, "typesafe.key").writeText("legacy") })
        assertTrue(gw.definitions.isEmpty())
        val result = gw.invoke("jev", args("""{"mode": "ask", "state": "x", "questions": {"a": {"type": "noul"}}}"""))
        assertTrue(result.text.contains("no_jev_key"))
    }
}
