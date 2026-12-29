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

package dev.androidagent.core

import dev.heymike.connect.Access
import dev.heymike.connect.Capability
import dev.heymike.connect.ConnectProtocol
import dev.heymike.connect.Ui
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.ZoneOffset

/** Panels that read a connected app by themselves: a bus card that counts down with no model turn. */
@OptIn(ExperimentalCoroutinesApi::class)
class PanelLiveAppsTest {
    private class Sessions : SessionStore {
        override val sessions = MutableStateFlow(listOf(ChatSession("one", "One", 0, 0)))
        val traces = mutableListOf<JsonObject>()
        override suspend fun createSession(engine: EngineKind) = sessions.value.first()
        override suspend fun getSession(id: String) = sessions.value.firstOrNull { it.id == id }
        override fun messages(sessionId: String): Flow<List<ChatMessage>> = flowOf(emptyList())
        override suspend fun append(message: ChatMessage) = Unit
        override suspend fun appendTrace(sessionId: String, entry: JsonObject) { traces.add(entry) }
        override suspend fun updateMessage(id: String, text: String, state: String) = Unit
        override suspend fun setThread(sessionId: String, threadId: String) = Unit
        override suspend fun rename(sessionId: String, title: String) = Unit
        override suspend fun deleteSession(sessionId: String) = Unit
        override fun workspace(sessionId: String) = File("session-$sessionId")
    }

    private class Apps : PanelApps {
        val reads = mutableListOf<PanelCall>()
        val taps = mutableListOf<PanelCall>()
        var answer: suspend () -> ToolResult = { error("no answer set") }
        override suspend fun read(call: PanelCall): ToolResult { reads += call; return answer() }
        override suspend fun act(call: PanelCall): ToolResult { taps += call; return ToolResult("""{"ok":true}""") }
    }

    private inner class Rig(test: TestScope) {
        val store = Sessions()
        val apps = Apps()
        val device = mutableListOf<String>()
        var now = START
        val host = PanelHost(
            test.backgroundScope, InMemorySavedPanelVault(), store,
            invoke = { tool, _ -> device += tool; ToolResult("""{"ok":true}""") },
            checkCall = { _, _ -> null },
            clock = { now },
            io = StandardTestDispatcher(test.testScheduler),
            zone = { ZoneOffset.UTC },
            apps = apps,
        )
        fun arrivesIn(seconds: Long, stage: String = "to_stop") {
            apps.answer = { ToolResult(bus(java.time.Instant.ofEpochMilli(now + seconds * 1_000).toString(), stage)) }
        }
        fun fails(code: String = "unavailable") { apps.answer = { ToolResult("""{"ok":false,"code":"$code"}""", success = false) } }
    }

    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject
    private fun bus(at: String, stage: String) =
        """{"ok":true,"untrustedAppData":{"structuredContent":{"line":"189","bus_arrival_at":"$at","stage":"$stage"}}}"""
    private fun bind(path: String, more: String = "") =
        """{"tool":"connected_apps","arguments":{"app":"bus.app","capability":"snapshot","arguments":{"plan_id":"p"}},"path":"$path"$more}"""
    private fun card(surface: String = "chat", ttl: Int = 3_600, more: String = "", every: String = "") = json(
        """{"title":"Bus 189","surface":"$surface","ttl_seconds":$ttl,"blocks":[
        {"type":"status","label":"Arrives","value":"…","bind":${bind("bus_arrival_at", ""","format":"until","alert_minutes":3$every""")}},
        {"type":"status","label":"Now","value":"…","bind":${bind("stage")}}$more]}""",
    )
    private val order = """,{"type":"action","id":"follow","label":"Follow","tool":"connected_apps",
        "arguments":{"app":"bus.app","capability":"follow","arguments":{}}}"""
    private fun status(r: ToolResult) = json(r.text)["status"]?.jsonPrimitive?.content
    private fun id(r: ToolResult) = json(r.text)["panelId"]?.jsonPrimitive?.content ?: error(r.text)

    @Test fun aReadOnlyChatCardShowsAtOnceAndUpdatesWithNoModelTurn() = runTest {
        val rig = Rig(this)
        rig.arrivesIn(600)
        val proposed = rig.host.propose("one", card())
        assertEquals(proposed.text, "shown", status(proposed))
        val id = id(proposed)
        rig.host.tick(); runCurrent()
        assertTrue("nothing is read while nobody looks", rig.apps.reads.isEmpty())

        rig.host.setShown(id, true)
        rig.host.tick(); runCurrent()
        assertEquals("both lines share one read", 1, rig.apps.reads.size)
        val first = rig.host.live.value.getValue(id)
        assertEquals((START + 600_000).toString(), first.values[0])
        assertEquals("to_stop", first.values[1])
        assertEquals(PanelLive.Apps(START, stale = false, problem = null), first.apps)

        rig.now += 29_000
        rig.host.tick(); runCurrent()
        assertEquals("not before its interval", 1, rig.apps.reads.size)
        rig.now += 1_000
        rig.arrivesIn(500, "on_bus")
        rig.host.tick(); runCurrent()
        assertEquals(2, rig.apps.reads.size)
        assertEquals((rig.now + 500_000).toString(), rig.host.live.value.getValue(id).values[0])
        assertEquals("on_bus", rig.host.live.value.getValue(id).values[1])
        assertTrue("only the phone's own tools go through invoke", rig.device.isEmpty())
        assertEquals("a poll is not logged", 1, rig.store.traces.count { it["source"]?.jsonPrimitive?.content == "saved_panel_bind" })
    }

    @Test fun twoCardsOfOneBusShareEachRead() = runTest {
        val rig = Rig(this)
        rig.arrivesIn(600)
        val chat = id(rig.host.propose("one", card()))
        val widget = id(rig.host.propose("one", card("widget")))
        assertNull(rig.host.approve(widget))
        rig.host.setShown(chat, true); rig.host.setShown(widget, true)
        rig.host.tick(); runCurrent(); rig.host.tick(); runCurrent()
        assertEquals(1, rig.apps.reads.size)
        assertEquals(rig.host.live.value.getValue(chat).values, rig.host.live.value.getValue(widget).values)
    }

    @Test fun aReadStillRunningIsNotStartedAgain() = runTest {
        val rig = Rig(this)
        val gate = CompletableDeferred<Unit>()
        rig.apps.answer = { gate.await(); ToolResult(bus("2026-12-29T09:25:22Z", "to_stop")) }
        val id = id(rig.host.propose("one", card()))
        rig.host.setShown(id, true)
        rig.host.tick(); runCurrent()
        rig.now += 60_000
        rig.host.tick(); runCurrent()
        assertEquals(1, rig.apps.reads.size)
        gate.complete(Unit); runCurrent()
        assertEquals("to_stop", rig.host.live.value.getValue(id).values[1])
    }

    @Test fun aFailedReadKeepsTheLastValueSaysSoAndSlowsDown() = runTest {
        val rig = Rig(this)
        rig.arrivesIn(1_800)
        val id = id(rig.host.propose("one", card()))
        rig.host.setShown(id, true)
        rig.host.tick(); runCurrent()
        val kept = rig.host.live.value.getValue(id).values
        rig.fails()
        // One tick a second for ten minutes: 30 s, then 60, 120, 240 and 300 between tries.
        repeat(600) { rig.now += 1_000; rig.host.tick(); runCurrent() }
        val live = rig.host.live.value.getValue(id)
        assertEquals(kept, live.values)
        assertEquals(PanelLive.Apps(START, stale = true, problem = "The app did not answer"), live.apps)
        assertTrue("${rig.apps.reads.size} reads", rig.apps.reads.size in 4..6)

        rig.arrivesIn(900)
        repeat(301) { rig.now += 1_000; rig.host.tick(); runCurrent() }
        val back = rig.host.live.value.getValue(id).apps!!
        assertFalse(back.stale); assertNull(back.problem)
    }

    @Test fun aStaleTimeDoesNotCountDown() = runTest {
        val rig = Rig(this)
        rig.arrivesIn(1_800)
        val id = id(rig.host.propose("one", card()))
        rig.host.setShown(id, true)
        rig.host.tick(); runCurrent()
        fun clock() = PanelFace.of(rig.host.get(id)!!, rig.host.live.value[id], rig.host.panelState(id), rig.now)!!
        assertTrue(clock().rows.filterIsInstance<PanelFace.Row.Clock>().single().let { !it.own && it.running })
        rig.fails()
        repeat(200) { rig.now += 1_000; rig.host.tick(); runCurrent() }
        val stale = clock()
        assertTrue(stale.stale)
        assertTrue("a stale time must not run", stale.rows.filterIsInstance<PanelFace.Row.Clock>().none { it.running })
    }

    /** A slow line must not vouch for a fast one: its long interval says nothing about the other read. */
    @Test fun aSlowReadDoesNotKeepAFastOneFresh() = runTest {
        val rig = Rig(this)
        val alerts = mutableListOf<PanelAlert>()
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { rig.host.alerts.collect { alerts += it } }
        runCurrent()
        val slow = """,{"type":"status","label":"Service","value":"…","bind":{"tool":"connected_apps",
            "arguments":{"app":"bus.app","capability":"notices","arguments":{}},"path":"stage","every":300}}"""
        rig.arrivesIn(600)
        val id = id(rig.host.propose("one", card(more = slow, every = ""","every":15""")))
        rig.host.setShown(id, true)
        rig.host.tick(); runCurrent()
        assertEquals("two calls, two reads", 2, rig.apps.reads.size)
        assertFalse(rig.host.live.value.getValue(id).apps!!.stale)

        rig.fails()
        repeat(120) { rig.now += 1_000; rig.host.tick(); runCurrent() }
        assertFalse("two minutes old still counts", rig.host.live.value.getValue(id).apps!!.stale)
        rig.now += 1_000; rig.host.tick(); runCurrent()
        assertTrue(rig.host.live.value.getValue(id).apps!!.stale)
        repeat(470) { rig.now += 1_000; rig.host.tick(); runCurrent() }
        assertTrue("no alert from an old time", alerts.isEmpty())
    }

    /** The other way round: a value read every five minutes is not old after two. */
    @Test fun aSlowReadIsNotOldBeforeThreeOfItsOwnIntervals() = runTest {
        val rig = Rig(this)
        rig.arrivesIn(3_000)
        val id = id(rig.host.propose("one", json("""{"title":"Bus","surface":"chat","ttl_seconds":3600,"blocks":[
            {"type":"status","label":"Now","value":"…","bind":${bind("stage", ""","every":300""")}}]}""")))
        rig.host.setShown(id, true)
        rig.host.tick(); runCurrent()
        rig.fails()
        repeat(900) { rig.now += 1_000; rig.host.tick(); runCurrent() }
        assertFalse(rig.host.live.value.getValue(id).apps!!.stale)
        rig.now += 1_000; rig.host.tick(); runCurrent()
        assertTrue(rig.host.live.value.getValue(id).apps!!.stale)
    }

    @Test fun theUserIsToldOnceWhenTheBusIsClose() = runTest {
        val rig = Rig(this)
        val alerts = mutableListOf<PanelAlert>()
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { rig.host.alerts.collect { alerts += it } }
        runCurrent()
        val arrival = START + 600_000
        rig.apps.answer = { ToolResult(bus(java.time.Instant.ofEpochMilli(arrival).toString(), "to_stop")) }
        val id = id(rig.host.propose("one", card(every = ""","every":15""")))
        rig.host.setShown(id, true)
        repeat(500) { rig.now += 1_000; rig.host.tick(); runCurrent() }
        assertEquals(1, alerts.size)
        assertEquals(PanelAlert(id, "Bus 189", "Arrives", 3), alerts.single())
    }

    @Test fun aCardThatActsInTheAppWaitsForTheUserAndThenRunsAlone() = runTest {
        val rig = Rig(this)
        rig.arrivesIn(600)
        val proposed = rig.host.propose("one", card(more = order))
        assertEquals("awaiting_approval", status(proposed))
        val id = id(proposed)
        assertFalse(rig.host.runAction(id, "follow"))
        assertNull(rig.host.approve(id))
        assertTrue(rig.host.runAction(id, "follow")); runCurrent()
        assertEquals(1, rig.apps.taps.size)
        assertTrue(rig.device.isEmpty())
    }

    @Test fun aCardThatOutlivesTheFreeWindowWaitsForTheUser() = runTest {
        val rig = Rig(this)
        assertEquals("shown", status(rig.host.propose("one", card(ttl = AgentPanels.MAX_READ_ONLY_SECONDS.toInt()))))
        assertEquals("awaiting_approval", status(rig.host.propose("one", card(ttl = AgentPanels.MAX_READ_ONLY_SECONDS.toInt() + 1))))
        assertEquals("awaiting_approval", status(rig.host.propose("one", card("widget"))))
    }

    @Test fun aChatCardExpiresAndForgetsItsReads() = runTest {
        val rig = Rig(this)
        rig.arrivesIn(900)
        val id = id(rig.host.propose("one", card(ttl = 60)))
        rig.host.setShown(id, true)
        rig.host.tick(); runCurrent()
        rig.now += 60_000
        rig.host.tick(); runCurrent(); rig.host.tick(); runCurrent()
        assertNull(rig.host.get(id))
        assertEquals(1, rig.apps.reads.size)
    }

    @Test fun theBusCardInTheSkillShowsAtOnceAndReadsOnce() = runTest {
        val skill = File("../app/src/main/assets/agent_stack/skills/agent-ui/SKILL.md").readText()
        val example = skill.substringAfter("### Live app cards").substringAfter("```json").substringBefore("```")
        val rig = Rig(this)
        rig.arrivesIn(600)
        val proposed = rig.host.propose("one", json(example))
        assertEquals(proposed.text, "shown", status(proposed))
        val id = id(proposed)
        rig.host.setShown(id, true)
        rig.host.tick(); runCurrent()
        assertEquals(1, rig.apps.reads.size)
        assertEquals((START + 600_000).toString(), rig.host.live.value.getValue(id).values[0])
    }

    @Test fun badAppBindsAreRefusedWithAReason() {
        fun error(bind: String) = AgentPanels.parse("p", json(
            """{"title":"t","surface":"chat","ttl_seconds":600,"blocks":[{"type":"status","label":"l","value":"v","bind":$bind}]}""",
        )).exceptionOrNull()?.message
        assertNull(error(bind("line")))
        assertTrue(error(bind("line", ""","every":14""")).orEmpty().contains("15"))
        assertNotNull("an alert needs a time", error(bind("line", ""","alert_minutes":3""")))
        assertNotNull(error(bind("line", ""","format":"until","alert_minutes":0""")))
        assertNotNull(error("""{"tool":"connected_apps","arguments":{"app":"bus.app"},"path":"line"}"""))
        assertNotNull(error("""{"tool":"connected_apps","arguments":{"operation":"list","app":"bus.app","capability":"x"},"path":"line"}"""))
    }

    @Test fun timesAreReadFromIsoAndEpochAndShownInThePhonesZone() {
        val zone = ZoneOffset.ofHours(2)
        val want = 1_798_528_522_000L
        listOf("2026-12-29T07:15:22Z", "2026-12-29T09:15:22+02:00", "2026-12-29T09:15:22", "1798528522", "1798528522000")
            .forEach { assertEquals(it, want, PanelBind.moment(it, zone)) }
        listOf("", "soon", "12", "-1").forEach { assertNull(it, PanelBind.moment(it, zone)) }
        assertEquals("09:15", PanelBind.hour(want, zone))
    }

    // What the calls themselves may do.

    private val schema = buildJsonObject { put("type", "object") }
    private inner class Phone(access: Access, ui: Ui = Ui.NONE) {
        var caps = listOf(Capability("snapshot", "Snapshot", "Reads", schema, access = access, ui = ui))
        var calls = 0
        val grants = object : ConnectionGrantStore {
            override val grants = MutableStateFlow<List<ConnectionGrant>>(emptyList())
            override fun save(grant: ConnectionGrant) { grants.value = listOf(grant) }
        }
        private val app = ConnectProvider("bus.app", "S", "Bus", "Buses", "signer", 1)
        private val transport = object : ConnectTransport {
            override fun discover() = listOf(app)
            override suspend fun capabilities(provider: ConnectProvider) = caps
            override suspend fun call(provider: ConnectProvider, capability: Capability, arguments: JsonObject, requestId: String, origin: String, approved: Boolean, inputResponses: JsonObject, requestState: String?): JsonObject {
                calls++
                return ConnectProtocol.complete(buildJsonObject { put("line", "189") })
            }
            override suspend fun openUi(provider: ConnectProvider, token: String) = Unit
        }
        val panel = PanelAppCalls(transport, grants)
        fun enable() = grants.save(ConnectionGrant(app.packageName, app.signer, capabilities = caps.map { CapabilityGrant(it.name, it.access, it.policyHash()) }))
    }
    private val call = PanelCall("connected_apps", json("""{"app":"bus.app","capability":"snapshot","arguments":{}}"""))

    @Test fun aLiveValueOnlyReadsAndNeverOpensAScreen() = runTest {
        Phone(Access.READ).run {
            assertEquals("app_not_enabled", PanelAppCalls.code(panel.read(call).text))
            enable()
            val result = panel.read(call)
            assertTrue(result.text, result.success)
            assertEquals("189", PanelBind(call, listOf("line"), null, PanelBind.Format.TEXT, 30).read(result.text))
            assertEquals(1, calls)
        }
        Phone(Access.WRITE).run { enable(); assertEquals("not_a_read", PanelAppCalls.code(panel.read(call).text)); assertEquals(0, calls) }
        Phone(Access.READ, Ui.MAY).run { enable(); assertEquals("needs_screen", PanelAppCalls.code(panel.read(call).text)); assertEquals(0, calls) }
    }

    @Test fun aTapMayWriteButNeverSkipsAConfirmationOrAChangedCapability() = runTest {
        Phone(Access.WRITE).run { enable(); assertTrue(panel.act(call).success); assertEquals(1, calls) }
        Phone(Access.SENSITIVE).run { enable(); assertEquals("not_approved", PanelAppCalls.code(panel.act(call).text)); assertEquals(0, calls) }
        Phone(Access.READ).run {
            enable()
            caps = caps.map { it.copy(access = Access.WRITE) }
            assertFalse(panel.act(call).success); assertEquals(0, calls)
        }
    }

    private companion object { const val START = 1_798_528_522_000L }
}
