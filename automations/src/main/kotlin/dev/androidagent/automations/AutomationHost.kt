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

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.util.Log
import dev.androidagent.core.AutomationActions
import dev.androidagent.core.AutomationContext
import dev.androidagent.core.AutomationEvaluator
import dev.androidagent.core.AutomationEvent
import dev.androidagent.core.AutomationHistory
import dev.androidagent.core.AutomationLibrary
import dev.androidagent.core.AutomationRunReport
import dev.androidagent.core.AutomationLastOutcome
import dev.androidagent.core.AutomationRunWords
import dev.androidagent.core.AutomationRunner
import dev.androidagent.core.AutomationSummaries
import dev.androidagent.core.AutomationTriggerKind
import dev.androidagent.core.AutomationTroubles
import dev.androidagent.core.AutomationWakeups
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Lets a system-created component — an alarm receiver, the notification
 * listener — reach the one host without a static field of its own.
 *
 * `AgentApplication` implements this. The same shape as `A11yServiceHandle`
 * and for the same reason: the system constructs these classes, so they have
 * nowhere to be injected into.
 */
interface AutomationHostOwner {
    val automationHost: AutomationHost?
}

internal fun Context.automationHost(): AutomationHost? =
    (applicationContext as? AutomationHostOwner)?.automationHost

/**
 * Where a trigger becomes a run.
 *
 * The host owns nothing clever: `:core` decides which rules an event fires and
 * what to do about it, and this class is the part that cannot be unit-tested
 * because it is alarms, broadcasts and a notification listener. Keeping it
 * thin is deliberate — everything worth getting right lives on the other side
 * of [AutomationEvaluator] and [AutomationRunner].
 *
 * One alarm serves every scheduled rule ([AutomationWakeups.nextRunAt]) and is
 * re-armed after every firing and after any change to the rules. The alarm is
 * a wake-up, not a decision: what actually fires is re-checked against each
 * rule's own schedule, so a coalesced or early alarm fires nothing.
 *
 * Runs are serialised behind [runLock]. Two rules that both want the screen
 * cannot have it at once, and the coordinator would refuse the second anyway;
 * queueing them here means the second waits its turn instead of being dropped
 * for a collision it did not cause.
 */
class AutomationHost(
    private val context: Context,
    val library: AutomationLibrary,
    private val history: AutomationHistory,
    private val actions: AutomationActions,
    private val scope: CoroutineScope,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    /** True when a turn could run now: signed in, runtime up, nothing else running. */
    private val agentAvailable: () -> Boolean = { false },
    /** Told about every run, for a log line or a settings screen. */
    private val onReport: (AutomationRunReport) -> Unit = {},
    /** Named places for place triggers; null serves none. */
    private val places: dev.androidagent.core.AutomationPlaces? = null,
    /** Told once when a part that rules depend on starts to fail. */
    onProblem: (source: String, error: Throwable) -> Unit = { _, _ -> },
) {
    private val troubles = AutomationTroubles(onProblem)

    private val evaluator = AutomationEvaluator(history)
    private val runner = AutomationRunner(actions, history, { ZonedDateTime.now(zone()) })
    private val alarms = AutomationAlarms(context)
    private val headphones = dev.androidagent.voice.BluetoothHeadphones(context)
    private val wifi = AutomationWifi(context)
    private val bluetooth = AutomationBluetooth(context)
    private val placeSource = AutomationPlaceSource(context)
    private val placeTracker = dev.androidagent.core.PlaceTracker()
    private val runLock = Mutex()

    private val outcomes = java.util.concurrent.ConcurrentHashMap<String, AutomationLastOutcome>()

    /** What last came of a rule since Mike started, for its row and for `mode:"describe"`. */
    fun lastOutcome(ruleId: String): AutomationLastOutcome? = outcomes[ruleId]

    @Volatile private var started = false

    /** Charging and screen, refreshed by [deviceStateReceiver] and read on every event. */
    @Volatile private var lastDeviceState: Map<String, String> = emptyMap()
    @Volatile private var lastConnections: List<dev.androidagent.core.AutomationConnection> = emptyList()
    private val connectionLock = Any()

    fun start() {
        if (started) return
        started = true
        // Each on its own: a radio that refuses a listener must not keep the clock from being armed.
        val refused = listOf<() -> Unit>(
            { context.registerReceiver(deviceStateReceiver, deviceStateFilter) },
            { lastDeviceState = readDeviceState() },
            { headphones.start { connectionChanged(dev.androidagent.core.AutomationDeviceStates.BLUETOOTH_HEADPHONES) } },
            { wifi.start { connectionChanged("wifi") } },
            { bluetooth.start { connectionChanged("bluetooth_device") } },
        ).mapNotNull { runCatching(it).exceptionOrNull() }
        troubles.report(AutomationTroubles.Part.SIGNALS, refused.firstOrNull())
        catchUp()
    }

    /** What keeps rules from running on this phone now, in words. Empty when nothing is wrong. */
    fun troubles(): List<String> = troubles.lines()

    fun stop() {
        if (!started) return
        started = false
        runCatching { context.unregisterReceiver(deviceStateReceiver) }
        headphones.stop()
        wifi.stop()
        bluetooth.stop()
        placeSource.stop()
        alarms.cancel()
    }

    /**
     * Which triggers this phone can actually serve right now.
     *
     * Handed to `AutomationToolGateway`, which saves a rule it cannot serve and
     * reports it **dormant** rather than pretending it is live. `place` is
     * served once location access all the time is granted (see
     * [AutomationPlaceSource]).
     */
    fun supportedTriggers(): Set<AutomationTriggerKind> = buildSet {
        add(AutomationTriggerKind.SCHEDULE)
        add(AutomationTriggerKind.DEVICE_STATE)
        add(AutomationTriggerKind.MANUAL)
        if (AutomationNotificationListener.isEnabled(context)) add(AutomationTriggerKind.NOTIFICATION)
        if (places != null && placeSource.permitted()) add(AutomationTriggerKind.PLACE)
    }

    /** Places the phone is inside now. Empty before the first usable fix. */
    fun insidePlaces(): Set<String> = placeTracker.current

    /** Last known (latitude, longitude), for saving the current place. */
    fun currentLocation(): Pair<Double, Double>? = placeSource.lastKnown()?.let { it.latitude to it.longitude }

    /** Starts location updates once places exist and location access all the time is granted. */
    private fun startPlaces() {
        val store = places ?: return
        if (store.all().isEmpty()) {
            placeSource.stop()
            troubles.report(AutomationTroubles.Part.PLACES, null)
            return
        }
        val refused = placeSource.start { fix ->
            val changes = placeTracker.onFix(store.all(), fix.latitude, fix.longitude, if (fix.hasAccuracy()) fix.accuracy else Float.MAX_VALUE)
            val now = ZonedDateTime.now(zone())
            changes.forEach { (name, transition) -> onEvent(AutomationEvent.Place(name, transition, now)) }
        }
        troubles.report(AutomationTroubles.Part.PLACES, refused)
    }

    /** True when the clock can be trusted to the minute rather than to the hour. */
    fun canFireOnTime(): Boolean = alarms.canScheduleExact()
    fun supportedDeviceStates(): Set<String> = buildSet {
        add("power")
        add("screen")
        if (headphones.permitted()) add(dev.androidagent.core.AutomationDeviceStates.BLUETOOTH_HEADPHONES)
        if (bluetooth.permitted()) add("bluetooth_device")
        if (wifi.permitted()) add("wifi")
    }

    /**
     * Packages the notification listener may look at, read before it touches a
     * title or a body. Empty means it has nothing to do.
     */
    fun watchedNotificationPackages(): Set<String> = AutomationWakeups.watchedPackages(library.all())

    /**
     * Deliver an event. Evaluation and any run happen off the caller's thread.
     *
     * Evaluation happens inside [runLock], not before it. Deciding outside the
     * lock let two events that landed together — the alarm and a catch-up, a
     * charger bouncing — both read the history before either run recorded, and
     * both fire the same rule. Under the lock the second decision sees the
     * first run's record and its cooldown.
     */
    fun onEvent(event: AutomationEvent) = handle(event)

    /** [done] hears each outcome of the event, or null after an error in Mike itself. */
    private fun handle(event: AutomationEvent, done: (List<Result>?) -> Unit = {}) {
        scope.launch {
            val results = try {
                runLock.withLock {
                    val context = snapshot(event.at)
                    evaluator.evaluate(library.all(), event, context).map { outcome ->
                        val id = outcome.rule.id
                        if (outcome is AutomationEvaluator.Outcome.Skipped) {
                            AutomationLastOutcome.of(nowMs(), outcome, asked = event is AutomationEvent.Manual)?.let { outcomes[id] = it }
                        }
                        if (outcome !is AutomationEvaluator.Outcome.Fired) return@map Result(outcome)
                        outcomes[id] = AutomationLastOutcome.running(nowMs())
                        val report = try {
                            runner.run(outcome)
                        } catch (error: Throwable) {
                            outcomes.remove(id)
                            throw error
                        }
                        outcomes[id] = AutomationLastOutcome.of(nowMs(), report)
                        onReport(report)
                        if (!report.ok) Log.w(TAG, "Rule ${report.ruleId} stopped: ${report.errorType} ${report.message.orEmpty()}")
                        Result(outcome, report)
                    }
                }.also { troubles.report(AutomationTroubles.Part.RULES, null) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                // Unhandled, this would close the whole app from a wake-up nobody saw.
                Log.w(TAG, "Checking the rules failed", error)
                troubles.report(AutomationTroubles.Part.RULES, error)
                null
            }
            done(results)
            // A rule that just fired has a new cooldown and a new next run.
            rearm()
        }
    }

    /**
     * Check the clock now, then re-arm.
     *
     * A schedule owes its slot for a while after the moment passes (see
     * `AutomationSchedule.dueSlot`), so a phone that was off, asleep past an
     * inexact alarm, or locked when a rule needed you still runs it when it
     * next can — and never twice, because a served slot is in the journal.
     */
    fun catchUp() = onEvent(AutomationEvent.Clock(ZonedDateTime.now(zone())))

    /** Run one rule by name, as if a person had asked for it. [onDone] hears in one sentence what came of it. */
    fun runNow(ruleId: String, onDone: (String) -> Unit = {}) {
        val name = AutomationSummaries.chipName(ruleId)
        handle(AutomationEvent.Manual(ruleId, ZonedDateTime.now(zone()))) { results ->
            val result = results?.firstOrNull { it.outcome.rule.id.equals(ruleId, ignoreCase = true) }
            val outcome = result?.outcome
            onDone(when {
                results == null -> AutomationRunWords.failed(name)
                outcome is AutomationEvaluator.Outcome.Skipped -> AutomationRunWords.skipped(name, outcome)
                result?.report != null -> AutomationRunWords.ran(name, result.report)
                else -> AutomationRunWords.gone(name)
            })
        }
    }

    private fun nowMs() = ZonedDateTime.now(zone()).toInstant().toEpochMilli()

    private class Result(val outcome: AutomationEvaluator.Outcome, val report: AutomationRunReport? = null)

    /**
     * Point the single alarm at the earliest rule that is next due.
     *
     * Called after every firing, after a rule is saved, enabled or disabled,
     * and at boot — the alarm itself does not survive a restart.
     */
    fun rearm() {
        val refused = runCatching {
            val next = AutomationWakeups.nextRunAt(library.all(), ZonedDateTime.now(zone()), history)
            if (next == null) { alarms.cancel(); null } else alarms.armFor(next)
        }.getOrElse { it }
        troubles.report(AutomationTroubles.Part.ALARM, refused)
        // A new place or a new grant takes effect here, not at the next restart.
        if (started) runCatching { startPlaces() }.onFailure { troubles.report(AutomationTroubles.Part.PLACES, it) }
    }

    private fun snapshot(now: ZonedDateTime): AutomationContext {
        val devices = deviceSnapshot()
        return AutomationContext(
        now = now,
        // Before the first usable fix nothing is inside a place, so an
        // `at_place` condition is false rather than quietly true.
        places = placeTracker.current,
        deviceState = devices.states,
        userReachable = userReachable(),
        agentAvailable = agentAvailable(),
        connections = devices.connections,
    )
    }

    fun deviceSnapshot(): dev.androidagent.core.AutomationDeviceSnapshot {
        val headphoneConnections = runCatching { headphones.connections() }.getOrNull()
        val wifiState = wifi.snapshot()
        val bluetoothState = bluetooth.snapshot()
        val states = readPowerAndScreen() + wifiState.states + bluetoothState.states + mapOf(
            dev.androidagent.core.AutomationDeviceStates.BLUETOOTH_HEADPHONES to when {
                headphoneConnections == null -> "unknown"
                headphoneConnections.isEmpty() -> "disconnected"
                else -> "connected"
            }
        )
        return dev.androidagent.core.AutomationDeviceSnapshot(states, headphoneConnections.orEmpty() + wifiState.connections + bluetoothState.connections)
    }

    private fun connectionChanged(name: String) = synchronized(connectionLock) {
        val snapshot = deviceSnapshot()
        val value = snapshot.states[name]
        val entries = snapshot.connections.filter { it.state == name }.toSet()
        val previous = lastConnections.filter { it.state == name }.toSet()
        val changed = value != lastDeviceState[name] || entries != previous
        // Update only this source; another callback still owes its own change.
        lastDeviceState = lastDeviceState + mapOf(name to (value ?: "unknown"))
        lastConnections = lastConnections.filter { it.state != name } + entries
        if (started && changed && value != null && value != "unknown") {
            onEvent(AutomationEvent.DeviceState(name, value, ZonedDateTime.now(zone())))
        }
    }

    /**
     * True when a person could answer a question right now.
     *
     * Screen on and not behind the lock screen. Deliberately strict: this gates
     * every action that needs the user, and a host that answers `true` from a
     * pocket produces a phone that starts talking in a meeting.
     */
    private fun userReachable(): Boolean = runCatching {
        val power = context.getSystemService(PowerManager::class.java)
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        power?.isInteractive == true && keyguard?.isKeyguardLocked != true
    }.getOrDefault(false)

    fun readDeviceState(): Map<String, String> = deviceSnapshot().states
    private fun readPowerAndScreen(): Map<String, String> = runCatching {
        val battery = context.getSystemService(BatteryManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        buildMap {
            battery?.let { put("power", if (it.isCharging) "charging" else "discharging") }
            power?.let { put("screen", if (it.isInteractive) "on" else "off") }
        }
    }.getOrDefault(emptyMap())

    private val deviceStateFilter = IntentFilter().apply {
        addAction(Intent.ACTION_POWER_CONNECTED)
        addAction(Intent.ACTION_POWER_DISCONNECTED)
        // Screen actions cannot be declared in a manifest; they are only ever
        // delivered to a receiver registered at runtime, which is why the host
        // registers this one itself rather than shipping another <receiver>.
        addAction(Intent.ACTION_SCREEN_ON)
        addAction(Intent.ACTION_SCREEN_OFF)
        addAction(Intent.ACTION_USER_PRESENT)
    }

    private val deviceStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(received: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            lastDeviceState = readDeviceState()
            val now = ZonedDateTime.now(zone())
            val change = when (action) {
                Intent.ACTION_POWER_CONNECTED -> AutomationEvent.DeviceState("power", "charging", now)
                Intent.ACTION_POWER_DISCONNECTED -> AutomationEvent.DeviceState("power", "discharging", now)
                Intent.ACTION_SCREEN_ON -> AutomationEvent.DeviceState("screen", "on", now)
                Intent.ACTION_SCREEN_OFF -> AutomationEvent.DeviceState("screen", "off", now)
                Intent.ACTION_USER_PRESENT -> AutomationEvent.DeviceState("screen", "unlocked", now)
                else -> return
            }
            onEvent(change)
            // Unlocking is the moment a rule held for "needs you" can finally
            // run, so a schedule still inside its window gets its chance now.
            if (action == Intent.ACTION_USER_PRESENT) catchUp()
        }
    }

    companion object {
        const val TAG = "Automations"
    }
}
