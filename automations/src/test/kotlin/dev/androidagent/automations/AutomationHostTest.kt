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

package dev.androidagent.automations

import android.Manifest
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import dev.androidagent.core.AutomationActionResult
import dev.androidagent.core.AutomationActions
import dev.androidagent.core.AutomationHistory
import dev.androidagent.core.AutomationLibrary
import dev.androidagent.core.AutomationPlace
import dev.androidagent.core.AutomationPlaces
import dev.androidagent.core.AutomationRule
import dev.androidagent.core.AutomationTroubles.Part
import dev.androidagent.core.AutomationVoiceRequest
import dev.androidagent.core.InMemoryAutomationHistory
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutomationHostTest {
    @get:Rule val temp = TemporaryFolder()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val problems = mutableListOf<String>()
    private val notes = mutableListOf<String>()
    private var notifyFails = false

    /** A phone that can refuse alarms or receivers. */
    private inner class Phone(var alarms: Boolean = true, var receivers: Boolean = true) : ContextWrapper(app) {
        override fun getApplicationContext(): Context = this
        override fun getSystemService(name: String): Any? = if (name == ALARM_SERVICE && !alarms) null else super.getSystemService(name)
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?): Intent? {
            if (!receivers) throw SecurityException("refused")
            return super.registerReceiver(receiver, filter)
        }
    }

    private val actions = object : AutomationActions {
        override suspend fun runWorkflow(workflow: String, parameters: JsonObject) = AutomationActionResult(true)
        override suspend fun openIntent(arguments: JsonObject) = AutomationActionResult(true)
        override suspend fun notify(title: String?, text: String): AutomationActionResult {
            if (notifyFails) return AutomationActionResult(false, "Notifications are off.")
            notes += text
            return AutomationActionResult(true)
        }
        override suspend fun agentTurn(prompt: String, ruleId: String, validUntil: Long) = AutomationActionResult(true)
        override suspend fun voiceCall(request: AutomationVoiceRequest) = AutomationActionResult(true)
        override suspend fun ask(question: String) = true
    }

    private val library by lazy { AutomationLibrary(File(temp.root, "rules")) }
    private fun host(phone: Context, history: AutomationHistory = InMemoryAutomationHistory(), places: AutomationPlaces? = null) = AutomationHost(
        phone, library, history, actions, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        places = places, onProblem = { source, _ -> problems += source },
    )

    private fun rule(id: String = "evening") = library.save(AutomationRule.parse(Json.parseToJsonElement(
        """{"id":"$id","when":{"type":"schedule","at":"19:00"},"then":[{"type":"notify","text":"Time"}]}""").jsonObject))

    @Test fun aRefusedAlarmIsSaidUntilItIsArmed() {
        rule()
        val phone = Phone(alarms = false); val host = host(phone)
        host.rearm(); host.rearm()
        assertEquals(listOf(Part.ALARM.line), host.troubles())
        assertEquals("recorded once per outage", listOf(Part.ALARM.source), problems)
        library.delete("evening"); host.rearm()
        assertTrue("no rule needs an alarm", host.troubles().isEmpty())
    }

    @Test fun aRefusedReceiverDoesNotKeepTheClockFromBeingArmed() {
        rule()
        val host = host(Phone(receivers = false))
        host.start()
        assertEquals(listOf(Part.SIGNALS.line), host.troubles())
        assertTrue(shadowOf(app.getSystemService(android.app.AlarmManager::class.java)).scheduledAlarms.isNotEmpty())
        host.stop()
    }

    @Test fun refusedLocationUpdatesAreSaidAndAskedForAgain() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        val location = shadowOf(app.getSystemService(LocationManager::class.java))
        val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        providers.forEach(location::removeProvider)
        val places = AutomationPlaces(File(temp.root, "places.json")).apply { save(AutomationPlace("Home", 32.0, 34.8, 200)) }
        val host = host(app, places = places)
        host.start()
        assertEquals(listOf(Part.PLACES.line), host.troubles())
        location.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        host.rearm()
        assertTrue(host.troubles().toString(), host.troubles().isEmpty())
        assertEquals(1, location.getLocationUpdateListeners(LocationManager.NETWORK_PROVIDER).size)
        host.stop()
    }

    @Test fun runNowSaysWhatCameOfIt() {
        rule(); rule("off"); library.setEnabled("off", false)
        val said = mutableListOf<String>()
        val host = host(app)
        host.runNow("evening", said::add)
        host.runNow("off", said::add)
        host.runNow("missing", said::add)
        notifyFails = true
        rule("second"); host.runNow("second", said::add)
        assertEquals(listOf("Time"), notes)
        assertEquals(4, said.size)
        assertTrue(said[0], said[0].endsWith(" ran"))
        assertTrue(said[1], said[1].contains("did not run") && said[1].contains("turned off"))
        assertTrue(said[2], said[2].contains("no longer exists"))
        assertTrue(said[3], said[3].contains("stopped") && said[3].contains("Notifications are off."))
        assertEquals("ran", host.lastOutcome("evening")?.state?.wire)
        assertEquals(null, host.lastOutcome("off"))
        assertEquals("stopped", host.lastOutcome("second")?.state?.wire)
        assertTrue(host.lastOutcome("second")!!.text.contains("Notifications are off."))
        // The rule fired moments ago, so its own cooldown holds the next one.
        host.runNow("evening", said::add)
        assertEquals("held", host.lastOutcome("evening")?.state?.wire)
    }

    @Test fun anErrorInACheckIsRecordedAndTheNextCheckStillRuns() {
        rule()
        var broken = true
        val memory = InMemoryAutomationHistory()
        val history = object : AutomationHistory by memory {
            override fun firedOn(ruleId: String, date: LocalDate): Int { check(!broken) { "Disk" }; return memory.firedOn(ruleId, date) }
        }
        val said = mutableListOf<String>()
        val host = host(app, history)
        host.runNow("evening", said::add)
        assertTrue(said.single(), said.single().contains("could not run"))
        assertTrue(Part.RULES.line in host.troubles())
        assertTrue(Part.RULES.source in problems)
        broken = false
        host.runNow("evening", said::add)
        assertTrue(said.last(), said.last().endsWith(" ran"))
        assertTrue(host.troubles().toString(), host.troubles().isEmpty())
    }
}
