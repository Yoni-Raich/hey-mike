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

package dev.androidagent.desktop.chips

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateSet
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.DialogKind
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.node.Engine
import dev.androidagent.node.Submit
import java.util.WeakHashMap

/**
 * What only the chips of one pane show beyond `PaneModel` (ruling 4: not in `remember`, so a
 * picture sets it in `arrange`). Get it with [chipsModel]; change it on the UI thread.
 */
@Stable
class ChipsModel {
    /** The engine whose models the model menu shows; null follows the chat's chosen engine (the pending pick's, else the selection's). */
    var viewedEngine: Engine? by mutableStateOf(null)

    /** The skill picked for the next message (`SkillView.name`), shown as a chip; null when none. */
    var skill: String? by mutableStateOf(null)

    /** The slash menu's filter: what follows the `/`. */
    var slashQuery: TextFieldValue by mutableStateOf(TextFieldValue(""))

    /** The slash menu was opened by typing `/` in the field: closing it puts `/` and the filter back in the field. */
    var slashFromField: Boolean by mutableStateOf(false)

    /** The highlighted row of the slash menu, an index of its list. */
    var slashSelected: Int by mutableIntStateOf(0)

    /** The field's text as the chips last saw or wrote it; typing `/` at its start opens the slash menu. Not drawn; UI thread only. */
    internal var seenText: String? = null
}

private val models = WeakHashMap<PaneModel, ChipsModel>()

/** The [ChipsModel] of [pane]: one per pane, gone with it. Pictures may compose on other threads, hence the lock. */
fun chipsModel(pane: PaneModel): ChipsModel = synchronized(models) { models.getOrPut(pane) { ChipsModel() } }

/** What the chips of the whole window remember (ruling 4): the chats whose full access the user confirmed. */
@Stable
class ChipsWindow {
    /** Chats where `Full access` was confirmed once in this window; it is not asked again there (task B8). */
    val confirmedFullAccess: SnapshotStateSet<String> = SnapshotStateSet()
}

private val windows = WeakHashMap<AppState, ChipsWindow>()

/** The [ChipsWindow] of [ui]. */
fun chipsWindow(ui: AppState): ChipsWindow = synchronized(windows) { windows.getOrPut(ui) { ChipsWindow() } }

/** The dialog that asks before a chat gets full access (DESIGN §5.7); it closes when [chatId] is gone. */
data class FullAccessDialog(override val chatId: String) : DialogKind

/**
 * [submit] with the skill picked for the next message of [pane] ([ChipsModel.skill]), which is
 * then cleared. The composer builds its `Submit` through this, so the picked skill goes with it
 * (see the task B8 report, "Wanted in shared code"). Call it on the UI thread.
 */
fun submitWithSkill(pane: PaneModel, submit: Submit): Submit {
    val model = chipsModel(pane)
    val skill = model.skill ?: return submit
    model.skill = null
    return submit.copy(skill = skill)
}
