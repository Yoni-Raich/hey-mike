/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.voice

import dev.androidagent.core.FastScreenFrame
import dev.androidagent.core.LiveScreenHandler
import dev.androidagent.core.LiveScreenToolCall
import dev.androidagent.core.LiveScreenToolResult
import dev.androidagent.core.RealtimeTransport
import dev.androidagent.core.RealtimeVideoFrame
import dev.androidagent.core.VoiceEvent
import dev.androidagent.core.VoiceStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString.Companion.encodeUtf8
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class GeminiLiveScreenControlTest {

    private class FakeLine : WebSocketListener() {
        val got = LinkedBlockingQueue<JsonObject>()
        @Volatile var socket: WebSocket? = null
        override fun onOpen(webSocket: WebSocket, response: Response) { socket = webSocket }
        override fun onMessage(webSocket: WebSocket, text: String) {
            val msg = Json.parseToJsonElement(text).jsonObject
            if ("setup" in msg) webSocket.send("""{"setupComplete":{}}""".encodeUtf8())
            got += msg
        }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, reason) }
        fun says(json: String) { checkNotNull(socket).send(json.encodeUtf8()) }
        fun next(key: String): JsonObject {
            while (true) {
                val msg = checkNotNull(got.poll(5, TimeUnit.SECONDS)) { "Never received $key" }
                if (key in msg) return msg.getValue(key).jsonObject
            }
        }
    }

    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val events = CopyOnWriteArrayList<VoiceEvent>()

    @After fun tearDown() {
        scope.cancel()
        server.shutdown()
    }

    @Test
    fun `live screen mode declares direct tools streams video frames and executes screen_tap without delegating`() = runBlocking {
        val line = FakeLine()
        server.enqueue(MockResponse().withWebSocketUpgrade(line))
        val handled = CopyOnWriteArrayList<LiveScreenToolCall>()
        val handler = object : LiveScreenHandler {
            override val enabled = true
            override val hasJev = true
            override suspend fun execute(call: LiveScreenToolCall): LiveScreenToolResult {
                handled += call
                return LiveScreenToolResult(
                    ok = true,
                    summary = "Tapped #2 Search",
                    screenContext = "[SCREEN] app=com.demo\nelements:\n#1 [input] Query",
                    elapsedMs = 42,
                    freshFrame = RealtimeVideoFrame(byteArrayOf(9, 8, 7), "image/jpeg"),
                )
            }
        }
        val voice = GeminiLiveVoice(
            scope = scope,
            key = { "test-gemini-key" },
            url = server.url("/live").toString(),
            times = GeminiLiveVoice.Times(open = 3_000, minVideoIntervalMs = 5_000),
            liveScreen = handler,
        )
        scope.launch { voice.voiceEvents.collect { events += it } }
        withTimeout(5_000) { (voice.voiceEvents as MutableSharedFlow).subscriptionCount.first { it > 0 } }

        voice.startVoice("gemini-live:1", null, RealtimeTransport.WEBSOCKET, null, VoiceStart("You are Mike"))
        val setup = line.next("setup")
        val names = setup.getValue("tools").jsonArray.single().jsonObject
            .getValue("functionDeclarations").jsonArray
            .map { it.jsonObject.getValue("name").jsonPrimitive.content }
            .toSet()
        assertTrue(GeminiLiveVoice.TOOL_SCREEN_TAP in names)
        assertTrue(GeminiLiveVoice.TOOL_SCREEN_MARK in names)
        assertTrue(GeminiLiveVoice.TOOL_SCREEN_FAST_GOAL in names)
        assertTrue(voice.screenControlActive)

        // Video frame streaming respects rate cap unless forced.
        assertTrue(voice.appendVideoFrame(RealtimeVideoFrame(byteArrayOf(1, 2, 3))))
        assertFalse("second passive frame within interval is dropped", voice.appendVideoFrame(RealtimeVideoFrame(byteArrayOf(4, 5, 6))))
        val firstVideo = line.next("realtimeInput").getValue("video").jsonObject
        assertEquals("image/jpeg", firstVideo.getValue("mimeType").jsonPrimitive.content)
        assertEquals("AQID", firstVideo.getValue("data").jsonPrimitive.content)

        // Deduplicated [SCREEN] context pushes once.
        assertTrue(voice.appendScreenContext("[SCREEN] app=com.demo\nelements:\n#2 [btn] Search"))
        assertFalse(voice.appendScreenContext("[SCREEN] app=com.demo\nelements:\n#2 [btn] Search"))
        val ctx = line.next("clientContent")
        assertEquals("false", ctx.getValue("turnComplete").jsonPrimitive.content)

        // Direct tool call executes via handler, pushes fresh frame, and returns toolResponse with zero Delegated event.
        line.says("""{"toolCall":{"functionCalls":[{"id":"c1","name":"screen_tap","args":{"target":"#2"}}]}}""")
        val postVideo = line.next("realtimeInput").getValue("video").jsonObject
        assertEquals("CQgH", postVideo.getValue("data").jsonPrimitive.content)
        val resp = line.next("toolResponse").getValue("functionResponses").jsonArray.single().jsonObject
        assertEquals("c1", resp.getValue("id").jsonPrimitive.content)
        assertEquals("screen_tap", resp.getValue("name").jsonPrimitive.content)
        assertTrue(resp.getValue("response").jsonObject.getValue("ok").jsonPrimitive.content == "true")
        assertTrue(resp.getValue("response").jsonObject.getValue("screen").jsonPrimitive.content.contains("#1 [input] Query"))
        assertEquals(1, handled.size)
        assertTrue(events.none { it is VoiceEvent.Delegated })

        voice.stopVoice()
        assertFalse(voice.screenControlActive)
    }

    @Test
    fun `GeminiComputerUseClient sends key in header and parses 0-1000 coordinates`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"candidates":[{"content":{"parts":[{"text":"```json\n{\"found\":true,\"x\":500,\"y\":250,\"label\":\"Search\",\"confidence\":0.91}\n```"}]}}]}""",
            ),
        )
        val client = GeminiComputerUseClient(baseUrl = server.url("/").toString())
        val frame = FastScreenFrame(byteArrayOf(7, 8, 9), "image/jpeg", 720, 1600, 15, 0L)
        val res = client.ground("secret-key-xyz", frame, "Search icon", displayWidth = 1080, displayHeight = 2400)
        val req = server.takeRequest()
        assertEquals("secret-key-xyz", req.getHeader("x-goog-api-key"))
        assertFalse("key must never appear in URL", req.path!!.contains("secret-key-xyz"))
        assertTrue(res.found)
        assertEquals(539, res.pxX)
        assertEquals(599, res.pxY)
        assertEquals("Search", res.label)
        assertEquals(0.91, res.confidence, 1e-6)
    }

    @Test
    fun `GeminiComputerUseClient redacts API key from HTTP errors`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(403).setBody("Denied for secret-key-xyz"))
        val client = GeminiComputerUseClient(baseUrl = server.url("/").toString())
        val frame = FastScreenFrame(byteArrayOf(1), "image/jpeg", 100, 100, 5, 0L)
        val res = client.ground("secret-key-xyz", frame, "Button")
        assertFalse(res.found)
        assertTrue(res.error!!.contains("HTTP 403"))
        assertFalse(res.error!!.contains("secret-key-xyz"))
    }

    @Test
    fun `live screen executes batched tool calls strictly sequentially without racing`() = runBlocking {
        val line = FakeLine()
        server.enqueue(MockResponse().withWebSocketUpgrade(line))
        val trace = CopyOnWriteArrayList<String>()
        val handler = object : LiveScreenHandler {
            override val enabled = true
            override val hasJev = false
            override suspend fun execute(call: LiveScreenToolCall): LiveScreenToolResult {
                trace += "start:${call.id}"
                kotlinx.coroutines.delay(if (call.id == "m1") 80L else 10L)
                trace += "end:${call.id}"
                return LiveScreenToolResult(ok = true, summary = "ok:${call.id}")
            }
        }
        val voice = GeminiLiveVoice(
            scope = scope,
            key = { "test-gemini-key" },
            url = server.url("/live").toString(),
            times = GeminiLiveVoice.Times(open = 3_000),
            liveScreen = handler,
        )
        voice.startVoice("gemini-live:2", null, RealtimeTransport.WEBSOCKET, null, VoiceStart("You are Mike"))
        line.next("setup")
        line.says(
            """{"toolCall":{"functionCalls":[
                {"id":"m1","name":"screen_type","args":{"text":"first"}},
                {"id":"m2","name":"screen_tap","args":{"target":"Send"}},
                {"id":"m3","name":"screen_type","args":{"text":"second"}}
            ]}}""",
        )
        val r1 = line.next("toolResponse").getValue("functionResponses").jsonArray.single().jsonObject
        val r2 = line.next("toolResponse").getValue("functionResponses").jsonArray.single().jsonObject
        val r3 = line.next("toolResponse").getValue("functionResponses").jsonArray.single().jsonObject
        assertEquals(listOf("m1", "m2", "m3"), listOf(r1, r2, r3).map { it.getValue("id").jsonPrimitive.content })
        assertEquals(listOf("start:m1", "end:m1", "start:m2", "end:m2", "start:m3", "end:m3"), trace.toList())
        voice.stopVoice()
    }
}
