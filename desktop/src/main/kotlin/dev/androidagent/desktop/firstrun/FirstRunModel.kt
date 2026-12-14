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


package dev.androidagent.desktop.firstrun

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.Screen
import dev.androidagent.node.Engine
import dev.androidagent.node.NodeState
import java.util.WeakHashMap

/** The four steps of first run (DESIGN §4.5), in order. */
enum class FirstRunStep { WELCOME, CONSENT, ENGINES, PLACE }

/** Where the first chat works: a folder (a recent one or one picked), or no folder. */
sealed interface FirstPlace {
    data class Folder(val path: String) : FirstPlace
    data object General : FirstPlace
}

/**
 * What only the screen knows of first run (ruling 4): the step shown, the ticks of the consent,
 * the language menu, the pasted sign-in code, the place chosen, and what is on its way to the
 * node. A picture or a test sets it before the first frame; change it on the UI thread.
 *
 * It belongs to one [AppState] ([firstRunScreen]). The step is the screen's own,
 * `Screen.FirstRun(step)` (task W, B7): [step] reads and writes it.
 */
@Stable
class FirstRunScreen internal constructor(private val ui: AppState) {
    /** The step shown: `ui.screen`'s when it is first run, else the first one. Setting it shows first run on that step. */
    var step: FirstRunStep
        get() = (ui.screen as? Screen.FirstRun)?.step ?: FirstRunStep.WELCOME
        set(value) {
            ui.screen = Screen.FirstRun(value)
        }

    /** The three statements of the consent step, ticked or not. They survive Back. */
    val ticks: SnapshotStateList<Boolean> = mutableStateListOf(false, false, false)

    /** The language menu of the welcome step is open. */
    var languageMenuOpen: Boolean by mutableStateOf(false)

    /** An `AcceptConsent` was sent and its answer, or the consent in the state, is not here yet. */
    var consentSending: Boolean by mutableStateOf(false)

    /** The node took `AcceptConsent`; the step moves on once the state says the consent is accepted. */
    var consentTaken: Boolean by mutableStateOf(false)

    /** The node's message for a refused `AcceptConsent`, English, shown as it is. */
    var consentRefusal: String? by mutableStateOf(null)

    /** The code typed or pasted for a sign-in that asks for one (`SignIn.InProgress.needsPastedCode`). */
    var pastedCode: TextFieldValue by mutableStateOf(TextFieldValue(""))

    /** The place chosen; null is the default ([defaultPlace]). */
    var place: FirstPlace? by mutableStateOf(null)

    /** A folder picked with `Choose a folder…`, listed with the recent ones. */
    var chosenFolder: String? by mutableStateOf(null)

    /** A `CreateChat` is on its way, or its chat is awaited. */
    var starting: Boolean by mutableStateOf(false)

    /** The id of the chat a `CreateChat` made; first run ends when it is in the state. */
    var awaitingChat: String? by mutableStateOf(null)

    /** The node's message for a refused `CreateChat`. */
    var placeRefusal: String? by mutableStateOf(null)

    /** Back to the start, for a first run shown again later. The step goes with the screen. */
    internal fun reset() {
        for (i in ticks.indices) ticks[i] = false
        languageMenuOpen = false
        consentSending = false
        consentTaken = false
        consentRefusal = null
        pastedCode = TextFieldValue("")
        place = null
        chosenFolder = null
        starting = false
        awaitingChat = null
        placeRefusal = null
    }
}

private val screens = WeakHashMap<AppState, FirstRunScreen>()

/** First run's own screen state of this window. */
val AppState.firstRunScreen: FirstRunScreen
    get() = synchronized(screens) { screens.getOrPut(this) { FirstRunScreen(this) } }

/** The engines first run offers, in the order of their cards (ruling 12). */
val firstRunEngines: List<Engine> = listOf(Engine.CODEX, Engine.CLAUDE)

/** The engines first run offers that can run a chat now: installed and signed in. */
fun readyEngines(node: NodeState): List<Engine> =
    firstRunEngines.filter { kind -> node.engines.any { it.kind == kind && it.ready } }

/** `Continue` on the engines step: one offered engine is ready and signed in, and nothing else counts. */
fun canContinue(node: NodeState): Boolean = readyEngines(node).isNotEmpty()

/** The most recent folders the place step lists. */
internal const val RECENT_FOLDERS = 5

/** The place chosen at first: the latest recent folder, else a general chat. */
fun defaultPlace(node: NodeState): FirstPlace =
    node.recentFolders.maxByOrNull { it.lastUsedAt }?.let { FirstPlace.Folder(it.path) } ?: FirstPlace.General

/** First run is what the window shows: the node's terms are not accepted, or the screen is first run (`MikeApp`). */
internal fun firstRunShown(client: NodeClient, ui: AppState): Boolean =
    !client.state.value.consent.accepted || ui.screen is Screen.FirstRun

/** End first run: the window shows the chats. The screen state starts afresh for a later first run. */
internal fun leaveFirstRun(ui: AppState) {
    ui.screen = Screen.Main
    ui.firstRunScreen.reset()
}
