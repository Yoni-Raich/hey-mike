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

package dev.androidagent.desktop.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.NodeState
import dev.androidagent.node.RefreshAccount
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.SignIn
import java.util.WeakHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * While active: `RefreshAccount(engine)` every [everyMillis] (5 s), for at most [forMillis] (10
 * minutes); it ends as soon as the node reads [engine] signed in. The sign-in happens in the
 * engine's own program (a terminal Mike opened), so the node learns of it only when it reads the
 * account again.
 *
 * Runs on [scope]: give it the scope of the card that shows the wait, so the poll ends when the
 * card leaves the screen. [start] begins again from zero when the poll is already active; [stop]
 * ends it. Any thread: the job and its generation are guarded by this object's lock; [active] is
 * a state flow.
 */
class SignInPoll(
    private val client: NodeClient,
    private val engine: Engine,
    private val scope: CoroutineScope,
    private val everyMillis: Long = 5_000,
    private val forMillis: Long = 600_000,
) {
    private val running = MutableStateFlow(false)

    /** The poll is running. */
    val active: StateFlow<Boolean> = running.asStateFlow()

    // Guarded by `this`.
    private var job: Job? = null
    private var generation = 0L

    fun start() {
        synchronized(this) {
            val old = job
            val mine = ++generation
            running.value = true
            job = scope.launch {
                try {
                    poll()
                } finally {
                    synchronized(this@SignInPoll) {
                        if (generation == mine) {
                            job = null
                            running.value = false
                        }
                    }
                }
            }
            old?.cancel()
        }
    }

    fun stop() {
        synchronized(this) {
            generation++
            job?.cancel()
            job = null
            running.value = false
        }
    }

    // Two children, not withTimeout: a delay is all the UI's dispatcher is asked for, so a test's virtual time drives it.
    private suspend fun poll() = coroutineScope {
        val ticks = launch {
            var waited = 0L
            while (waited < forMillis) {
                delay(everyMillis)
                waited += everyMillis
                client.perform(RefreshAccount(client.newId(), engine))
            }
        }
        // The node reads the engine signed in: the poll ends at once.
        val watch = launch {
            client.state.first { signedIn(it) }
            ticks.cancel()
        }
        ticks.join()
        watch.cancel()
    }

    private fun signedIn(state: NodeState): Boolean = state.engines.any { it.kind == engine && it.signIn is SignIn.SignedIn }
}

/**
 * An engine card offers `Open a terminal to sign in` (plan 2E): Claude is found (its runtime READY
 * or RUNNING) and signed out, and the product can open a terminal for it. Codex never: it signs
 * in through Mike.
 */
fun terminalOffered(engine: EngineState, env: AppEnvironment): Boolean =
    engine.kind == Engine.CLAUDE &&
        (engine.runtime.stage == RuntimeStage.READY || engine.runtime.stage == RuntimeStage.RUNNING) &&
        engine.signIn == SignIn.SignedOut &&
        env.control.canSignInInTerminal(engine.kind)

/** Where an engine card that offers a sign-in in a terminal is: each place keeps its own wait. */
enum class TerminalPlace { FIRST_RUN, SETTINGS }

/**
 * The sign-in in a terminal of one engine card (plan 2E): [waiting] while the poll after an open
 * runs (the card shows `Finish the sign-in in the terminal…`), [failed] after an open that did
 * not happen (the card shows `Mike could not open a terminal.`). Snapshot state; UI thread.
 * A picture case may set [waiting] or [failed] directly.
 */
@Stable
class TerminalSignIn internal constructor() {
    var waiting: Boolean by mutableStateOf(false)
    var failed: Boolean by mutableStateOf(false)

    /** An open is on its way (the program is being found). */
    var opening: Boolean by mutableStateOf(false)
        internal set

    // UI thread.
    internal var poll: SignInPoll? = null

    /** Back to nothing shown, the poll stopped: the card left the screen. */
    internal fun clear() {
        poll?.stop()
        poll = null
        waiting = false
        failed = false
        opening = false
    }
}

private val terminals = WeakHashMap<AppState, MutableMap<TerminalPlace, TerminalSignIn>>()

/** The terminal sign-in of the card at [place] in this window. */
fun AppState.terminalSignIn(place: TerminalPlace): TerminalSignIn =
    synchronized(terminals) { terminals.getOrPut(this) { HashMap() }.getOrPut(place) { TerminalSignIn() } }

/**
 * The action of `Open a terminal to sign in` on a card at [place] for [engine], while the card is
 * on the screen. A click asks `env.control.signInInTerminal(engine)` off the UI thread (it finds
 * the engine's program first, which takes a moment); true starts a [SignInPoll] on the card's
 * scope and shows the wait, false shows the failure. When the card leaves the screen, the poll
 * stops and the wait is no longer shown.
 */
@Composable
fun rememberTerminalSignIn(ui: AppState, place: TerminalPlace, client: NodeClient, env: AppEnvironment, engine: Engine): () -> Unit {
    val sign = remember(ui, place) { ui.terminalSignIn(place) }
    val scope = rememberCoroutineScope()
    DisposableEffect(sign) { onDispose { sign.clear() } }
    return remember(sign, client, env, engine, scope) {
        {
            if (!sign.opening) {
                sign.opening = true
                sign.failed = false
                scope.launch {
                    val opened = try {
                        withContext(Dispatchers.IO) { env.control.signInInTerminal(engine) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    } finally {
                        sign.opening = false
                    }
                    if (!opened) {
                        sign.failed = true
                        return@launch
                    }
                    val poll = sign.poll ?: SignInPoll(client, engine, scope).also { sign.poll = it }
                    poll.start()
                    sign.waiting = true
                    // The wait shows until this poll ends: signed in, out of time, or stopped.
                    poll.active.takeWhile { it }.collect { }
                    if (sign.poll === poll && !poll.active.value) sign.waiting = false
                }
            }
        }
    }
}
