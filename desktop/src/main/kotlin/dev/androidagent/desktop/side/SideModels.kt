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


package dev.androidagent.desktop.side

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.SideTab
import dev.androidagent.node.Engine
import dev.androidagent.node.FileEntry
import java.util.WeakHashMap

/**
 * What only the screen knows of the side area and the new-chat picker (ruling 4), beyond what
 * `AppState.side` holds: the tab each pane's chat showed last, the Files tab of each chat, the
 * picker's choices, the last choice (Ctrl+Shift+N), the chat a `CreateChat` made and the UI waits
 * to see, and the refusal of a blank chat's `SetChatFolder`.
 *
 * It belongs to one [AppState] ([sideScreen]): this group may not add fields to `AppState`, so it
 * hangs them on it here ("Wanted in shared code" of task B9 asks to move them into `AppState`).
 * Snapshot state: a test or a picture sets it before the first frame. Change it on the UI thread.
 */
@Stable
class SideScreen internal constructor() {
    /** The tab the side area showed last for a chat, by chat id: the tab is remembered per pane. */
    internal val tabs: HashMap<String, SideTab> = HashMap()

    /** Subagents tab: all chats' (true) or this chat's; null until the user chose. */
    internal var allSubagents: Boolean? by mutableStateOf(null)

    /** The subagents whose detail is open, by `HelperView.id`. */
    internal var openSubagents: Set<String> by mutableStateOf(emptySet())

    private val files: HashMap<String, FilesModel> = HashMap()

    /** The new-chat picker. It starts afresh each time it closes. */
    val picker: NewChatModel = NewChatModel()

    /** The engine and folder of the last chat made here; Ctrl+Shift+N makes the next one with them. */
    var last: NewChatChoice? by mutableStateOf(null)

    /** The id a `CreateChat` was accepted with: the chat opens once it is in `NodeState.chats`. */
    var awaiting: String? by mutableStateOf(null)

    /** The node's message for a refused `SetChatFolder`, by chat id, shown in the blank chat's pane. */
    val folderRefusals: SnapshotStateMap<String, String> = mutableStateMapOf()

    /** The Files tab of [chatId], made the first time it is asked for. */
    fun filesOf(chatId: String): FilesModel = files.getOrPut(chatId) { FilesModel() }
}

private val screens = WeakHashMap<AppState, SideScreen>()

/** The side group's own screen state of this window. */
val AppState.sideScreen: SideScreen
    get() = synchronized(screens) { screens.getOrPut(this) { SideScreen() } }

/** The engine and folder a new chat was made with. A null [folder] is a general chat. */
data class NewChatChoice(val engine: Engine, val folder: String?)

/** The new-chat picker's choices while it is open (ruling 4). */
@Stable
class NewChatModel {
    /** The chosen row of [places]; -1 is the default row (the focused chat's folder, else General chat). */
    var selected: Int by mutableIntStateOf(-1)

    /** The chosen engine; null is the node's default. */
    var engine: Engine? by mutableStateOf(null)

    var engineMenuOpen: Boolean by mutableStateOf(false)

    /** A `CreateChat` is on its way, or its chat is awaited. */
    var sending: Boolean by mutableStateOf(false)

    /** The node's message for a refused `CreateChat`, shown until the next try. */
    var refusal: String? by mutableStateOf(null)

    fun reset() {
        selected = -1
        engine = null
        engineMenuOpen = false
        sending = false
        refusal = null
    }
}

/** The Files tab of one chat: its filter, what the node answered, and the asks still to come. */
@Stable
class FilesModel {
    var filter: TextFieldValue by mutableStateOf(TextFieldValue(""))

    /** The last answer, kept while a new one is asked; null before the first. */
    var result: FilesResult? by mutableStateOf(null)

    var loading: Boolean by mutableStateOf(false)

    /** Goes up each time the listing must be asked again (Try again, the end of a run). */
    var asks: Int by mutableIntStateOf(0)
}

/** The node's answer to the Files tab's listing. */
sealed interface FilesResult {
    /** Every entry of the chat's folder and its sub-folders. [truncated] when the node left some out. */
    data class Listed(val entries: List<FileEntry>, val truncated: Boolean) : FilesResult

    /** The listing failed; [message] is the node's sentence (English), or null for one this build cannot read. */
    data class Failed(val message: String?) : FilesResult
}
