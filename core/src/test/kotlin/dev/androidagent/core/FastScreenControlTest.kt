/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FastScreenControlTest {

    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `JevClient parses box answers and builds image asset requests`() {
        val reply = JevClient.parse(
            """{"model":"jev-1.14.0","answers":{
                "nested":{"type":"box","box":{"left":0.2,"top":0.1,"right":0.6,"bottom":0.5},"confidence":0.92},
                "flat":{"left":0.0,"top":0.5,"right":0.5,"bottom":1.0},
                "bad":{"left":0.8,"top":0.2,"right":0.2,"bottom":0.5}
            }}""",
            145,
        )
        val nested = reply.answers["nested"]!!.box!!
        assertTrue(nested.valid())
        assertEquals(432 to 720, nested.centerPx(1080, 2400))
        assertEquals(0.92, reply.answers["nested"]!!.confidence, 1e-6)

        val flat = reply.answers["flat"]!!.box!!
        assertEquals("box", reply.answers["flat"]!!.type)
        assertEquals(270 to 1800, flat.centerPx(1080, 2400))

        assertNull(reply.answers["bad"]!!.box)

        val q = Json.parseToJsonElement("""{"t":{"type":"box","instructions":"button"}}""").jsonObject
        assertTrue(JevClient.usesImages(q, emptyMap()))
        val body = JevClient.requestBody("jev-latest", buildJsonObject { put("img", "s1") }, q, mapOf("s1" to "data:image/jpeg;base64,AA=="))
        assertTrue(body.contains("\"assets\":{\"s1\":{\"type\":\"image\",\"format\":\"jpeg\",\"data_base64\":\"AA==\"}}"))
    }

    @Test
    fun `FastScreenSnapshot deduplicates targets redacts passwords and resolves indexes`() {
        val raw = buildJsonObject {
            put("activePackage", "com.example.chat")
            put("observationId", "ui-7")
            put("nodes", buildJsonArray {
                add(buildJsonObject {
                    put("nodeId", "n1"); put("text", "Search"); put("clickable", true)
                    put("class", "android.widget.ImageButton"); put("bounds", buildJsonArray { add(900); add(100); add(1040); add(240) })
                })
                add(buildJsonObject {
                    put("nodeId", "n2"); put("text", "Shira"); put("clickable", false)
                    put("clickableAncestor", buildJsonObject {
                        put("nodeId", "n2p"); put("bounds", buildJsonArray { add(0); add(300); add(1080); add(500) })
                    })
                })
                add(buildJsonObject {
                    put("nodeId", "n3"); put("text", "Online"); put("clickable", false)
                    put("clickableAncestor", buildJsonObject { put("nodeId", "n2p") })
                })
                add(buildJsonObject {
                    put("nodeId", "n4"); put("text", "hunter2"); put("password", true); put("clickable", true)
                    put("class", "android.widget.EditText")
                })
                add(buildJsonObject {
                    put("nodeId", "n5"); put("text", "Third message bubble"); put("clickable", false)
                    put("bounds", buildJsonArray { add(200); add(1600); add(800); add(1720) })
                })
            })
        }
        val snap = FastScreenSnapshot.fromReadUi(raw, screenWidth = 1080, screenHeight = 2400)
        assertEquals(3, snap.elements.size)
        assertEquals("n1", snap.resolveTarget("#1")!!.handleId)
        assertEquals("n2p", snap.resolveTarget("#2")!!.handleId)
        assertTrue(snap.elements[1].label.contains("Shira") && snap.elements[1].label.contains("Online"))
        assertEquals("n1", snap.resolveTarget("search")!!.nodeId)
        assertEquals(500 to 1660, snap.resolveTextCenter("Third message"))
        assertNull("password text must not be indexed as anchor", snap.resolveTextCenter("hunter2"))
        val prompt = snap.toCompactPrompt()
        assertFalse("password text must never leak", prompt.contains("hunter2"))
        assertTrue(prompt.contains("#1 [icon] Search"))

        assertEquals(539 to 1199, FastScreenSnapshot.normToPx(500.0, 500.0, 1080, 2400))
        assertEquals(539 to 1199, FastScreenSnapshot.normToPx(0.5, 0.5, 1080, 2400))
    }

    @Test
    fun `FastJevPilot completes multi-step A11y goal and stops on completion`() = runTest {
        val screens = ArrayDeque(listOf(
            snapshot("ui-1", "com.settings", "Network", "Bluetooth"),
            snapshot("ui-2", "com.settings", "Pair new device", "Connected"),
        ))
        val actions = mutableListOf<FastPilotAction>()
        var round = 0
        val jev = JevAsk { model, _, _ ->
            round++
            if (round == 1) {
                JevReply(
                    mapOf(
                        "done" to JevAnswer("noul", noul = 0.05, confidence = 0.9),
                        "next" to JevAnswer("choice", choice = "#2 [btn] Bluetooth", confidence = 0.94),
                    ),
                    ms = 180,
                    model = model,
                )
            } else {
                JevReply(
                    mapOf(
                        "done" to JevAnswer("noul", noul = 0.96, confidence = 0.92),
                        "next" to JevAnswer("choice", choice = "#1 [btn] Pair new device", confidence = 0.5),
                    ),
                    ms = 160,
                    model = model,
                )
            }
        }
        val report = FastJevPilot(
            jev = jev,
            observe = { screens.removeFirstOrNull() },
            execute = { action, _ -> actions += action; JevPerformed(true, "tapped") },
        ).run(FastPilotSpec(goal = "Open Bluetooth settings", maxSteps = 5))

        assertTrue(report.completed)
        assertEquals("completed", report.ended)
        assertEquals(1, actions.size)
        assertEquals("Bluetooth", (actions.single() as FastPilotAction.TapElement).element.label)
        assertEquals(170L, report.avgJevMs)
    }

    @Test
    fun `FastJevPilot falls back to Jev vision box when A11y has no elements`() = runTest {
        val screens = ArrayDeque(listOf(
            FastScreenSnapshot("ui-1", "com.game", 1000, 2000, emptyList(), "", "empty"),
            FastScreenSnapshot("ui-2", "com.game", 1000, 2000, emptyList(), "Started", "started"),
        ))
        val taps = mutableListOf<Pair<Int, Int>>()
        val assetKeys = mutableListOf<Set<String>>()
        var calls = 0
        val jev = object : JevAsk {
            override suspend fun ask(model: String, state: JsonElement, questions: JsonObject): JevReply =
                error("expected vision askWithAssets")

            override suspend fun askWithAssets(
                model: String,
                state: JsonElement,
                questions: JsonObject,
                assets: Map<String, String>,
            ): JevReply {
                calls++
                assetKeys += assets.keys
                return if (calls == 1) {
                    JevReply(
                        mapOf(
                            "done" to JevAnswer("noul", noul = 0.1, confidence = 0.8),
                            "target" to JevAnswer("box", box = JevBox(0.4, 0.7, 0.6, 0.9), confidence = 0.9),
                        ),
                        ms = 240,
                        model = model,
                    )
                } else {
                    JevReply(mapOf("done" to JevAnswer("noul", noul = 0.95, confidence = 0.9)), ms = 190, model = model)
                }
            }
        }
        val frame = FastScreenFrame(byteArrayOf(1, 2, 3), "image/jpeg", 500, 1000, 20, 0x1234L)
        val report = FastJevPilot(
            jev = jev,
            observe = { screens.removeFirstOrNull() },
            captureFrame = { frame },
            execute = { action, _ ->
                val pt = action as FastPilotAction.TapPoint
                taps += pt.x to pt.y
                JevPerformed(true, "tapped")
            },
        ).run(FastPilotSpec(goal = "Tap Play button", maxSteps = 4, visionFallback = true))

        assertTrue(report.completed)
        assertEquals(listOf(500 to 1600), taps)
        assertEquals(setOf("screen"), assetKeys.first())
    }

    @Test
    fun `FastJevPilot halts safely on low confidence or Stop revocation`() = runTest {
        val actions = mutableListOf<FastPilotAction>()
        val lowConf = FastJevPilot(
            jev = JevAsk { m, _, _ ->
                JevReply(
                    mapOf(
                        "done" to JevAnswer("noul", noul = 0.1, confidence = 0.8),
                        "next" to JevAnswer("choice", choice = "#1 [btn] OK", confidence = 0.2),
                    ),
                    100,
                    m,
                )
            },
            observe = { snapshot("ui-1", "com.app", "OK", "Cancel") },
            execute = { a, _ -> actions += a; JevPerformed(true, "ok") },
        ).run(FastPilotSpec(goal = "Confirm", minConfidence = 0.5))

        assertFalse(lowConf.completed)
        assertTrue(lowConf.ended.startsWith("low confidence"))
        assertTrue(actions.isEmpty())

        val stopped = FastJevPilot(
            jev = JevAsk { _, _, _ -> error("must not call Jev after stop") },
            observe = { snapshot("ui-1", "com.app", "OK", "Cancel") },
            execute = { _, _ -> error("must not act after stop") },
            isRevoked = { true },
        ).run(FastPilotSpec(goal = "Confirm"))

        assertEquals("stopped", stopped.ended)
        assertTrue(stopped.steps.isEmpty())
    }

    @Test
    fun `JevToolGateway pilot mode requires user approval and runs fast loop`() = runTest {
        val tapped = mutableListOf<String>()
        val fakeRouter = object : DeviceToolGateway {
            var step = 0
            override val definitions: List<ToolDefinition> = emptyList()
            override fun beginRun(runId: String, workspace: File) {}
            override fun revoke() {}
            override fun needsControl(name: String) = false
            override fun statusLine(): String? = null
            override suspend fun cancel() {}
            override suspend fun invoke(name: String, arguments: JsonObject): ToolResult {
                if (name == "read_ui") {
                    val nodes = buildJsonArray {
                        add(buildJsonObject { put("nodeId", "n1"); put("text", if (step == 0) "Settings" else "Done"); put("clickable", true) })
                        add(buildJsonObject { put("nodeId", "n2"); put("text", "Back"); put("clickable", true) })
                    }
                    return ToolResult(buildJsonObject {
                        put("ok", true); put("activePackage", "com.app"); put("observationId", "o-$step"); put("nodes", nodes)
                    }.toString())
                }
                if (name == "tap_node") {
                    tapped += arguments["nodeId"].toString()
                    step++
                }
                return ToolResult("""{"ok":true}""")
            }
        }
        val asked = mutableListOf<WorkflowConfirmation>()
        var round = 0
        val gw = JevToolGateway(
            router = { fakeRouter },
            confirm = { asked += it; WorkflowConfirmationOutcome.ALLOWED },
            credential = { JevCredential("k-test") },
            client = {
                JevAsk { m, _, _ ->
                    round++
                    if (round == 1) JevReply(
                        mapOf("done" to JevAnswer("noul", noul = 0.0, confidence = 1.0), "next" to JevAnswer("choice", choice = "#1 [item] Settings", confidence = 0.9)),
                        110,
                        m,
                    ) else JevReply(mapOf("done" to JevAnswer("noul", noul = 0.95, confidence = 0.9)), 90, m)
                }
            },
        )
        gw.beginRun("r1", tmp.newFolder())
        assertTrue(gw.needsControl("jev", Json.parseToJsonElement("""{"mode":"pilot","goal":"Open Settings"}""").jsonObject))
        val res = gw.invoke("jev", Json.parseToJsonElement("""{"mode":"pilot","goal":"Open Settings"}""").jsonObject)
        assertTrue(res.text, res.success)
        assertEquals(1, asked.size)
        assertEquals(listOf("\"n1\""), tapped)
        assertTrue(res.text.contains("ended: completed"))
        assertNotNull(FastScreenFrame(byteArrayOf(0), "image/jpeg", 10, 10, 1, 0L).diffBits(null))
    }

    private fun snapshot(obsId: String, pkg: String, vararg labels: String): FastScreenSnapshot {
        val els = labels.mapIndexed { i, label ->
            FastScreenElement(i + 1, "n${i + 1}", "n${i + 1}", label, "btn", listOf(10, 10 + i * 100, 200, 90 + i * 100))
        }
        return FastScreenSnapshot(obsId, pkg, 1080, 2400, els, labels.joinToString(" | "), "$obsId:$pkg")
    }
}
