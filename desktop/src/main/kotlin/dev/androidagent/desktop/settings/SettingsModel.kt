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


package dev.androidagent.desktop.settings

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.DialogKind
import dev.androidagent.node.Engine
import dev.androidagent.node.MemoryBackup
import java.util.WeakHashMap

/**
 * What only Settings shows and `AppState` has no field for (ruling 4: not in `remember`, so a
 * picture or a test sets it directly). One per `AppState`, through [settingsModel]. Snapshot
 * state, changed on the UI thread only. Named under "Wanted in shared code" in the task report:
 * these fields belong in `AppState`.
 */
@Stable
class SettingsModel {
    /** The page shown last, kept when Settings closes, for a shell that wants to open it again. */
    var lastPage: SettingsTab by mutableStateOf(SettingsTab.GENERAL)

    /** The anchor tag of the open select (a short-list menu), or null. */
    var openSelect: String? by mutableStateOf(null)

    /** The node's refusal of the last intent of a control, by the control's tag; cleared when the next one is taken. */
    val refusals: SnapshotStateMap<String, String> = mutableStateMapOf()

    /** The command whose chord waits for the next key press on the Keyboard page, or null. */
    var capturing: Command? by mutableStateOf(null)

    /** The last chord refused on the Keyboard page, or null. */
    var keyRefusal: KeyRefusal? by mutableStateOf(null)

    /** The Keyboard page's search text. */
    var keySearch: TextFieldValue by mutableStateOf(TextFieldValue(""))

    /** The memory profile as the node gave it (`Query.MemoryProfile`), or null before it came. */
    var profile: ProfileView? by mutableStateOf(null)

    /** Raised to ask for the profile again (after a clear or a restore); the Memory page asks once per value while it is open. */
    var profileReload: Int by mutableIntStateOf(0)

    /** The profile as edited, or null while it is the node's text. */
    var profileDraft: TextFieldValue? by mutableStateOf(null)

    /** The node name as edited on the Devices page, or null while it is the node's. */
    var nodeNameDraft: TextFieldValue? by mutableStateOf(null)

    /**
     * The node's sentence when it answered `Review now` with `UNSUPPORTED`: this node cannot review its memory, so
     * the button stays off with it as its reason (task E10). The contract says so only in that answer.
     */
    var reviewUnavailable: String? by mutableStateOf(null)
}

/** A chord the Keyboard page refused for [command]: [chord] is held by [holder]. */
data class KeyRefusal(val command: Command, val chord: String, val holder: Command)

/** What `Query.MemoryProfile` answered: the profile and its backups, or the node's [failure] sentence. */
data class ProfileView(val text: String, val backups: List<MemoryBackup> = emptyList(), val failure: String? = null)

private val models = WeakHashMap<AppState, SettingsModel>()

/** The [SettingsModel] of this window's state. Call on the UI thread. */
fun AppState.settingsModel(): SettingsModel = synchronized(models) { models.getOrPut(this) { SettingsModel() } }

/** The confirmations of Settings, opened as `Surface.Dialog` and drawn by [SettingsScreen]. */
sealed interface SettingsConfirm : DialogKind {
    data class SignOutEngine(val engine: Engine) : SettingsConfirm
    data class RemoveAccount(val accountId: String) : SettingsConfirm
    data object ClearMemory : SettingsConfirm
    data class RestoreBackup(val backupId: String) : SettingsConfirm
    data object WithdrawConsent : SettingsConfirm
}
