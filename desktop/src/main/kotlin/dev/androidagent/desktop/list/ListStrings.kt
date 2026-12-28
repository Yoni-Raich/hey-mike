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

package dev.androidagent.desktop.list

/**
 * The texts of the chat list (task B1), read through `LocalStrings.current.list`. A member is
 * added to the interface and to the English object at once; `StringsTest` checks them. A text with a
 * number in it is a function.
 *
 * A function that takes a value from the node (a command, a question, a time, an engine's name)
 * takes it already wrapped by the caller in `Bidi.ltr` or `Bidi.auto`: these texts never wrap.
 * The words of the design are facts §4.4, letter for letter.
 */
interface ListStrings {
    // Header and search.
    val searchChatsAndActions: String
    val listMenu: String

    // Filters.
    val all: String
    val projects: String

    /** The heading over every chat, and the count under a heading. */
    val everything: String

    /** The projects view: a project's header and its foot, and what stands there with no project. */
    val openProject: String
    val closeProject: String
    fun newChatIn(project: String): String
    fun showAll(n: Int): String
    val showFewer: String
    val noProjectsYet: String
    val noProjectsBody: String
    val noPcProjects: String
    val noPcProjectsBody: String
    fun chats(n: Int): String
    fun pinnedChats(n: Int): String

    // The rail's devices.
    val thisPc: String
    val phone: String
    val add: String
    val addDevice: String
    val ready: String
    val connected: String
    val notConnected: String
    val historyOnly: String

    /** Under the search field: needy chats the filter hides (DESIGN §4.1). */
    fun moreNeedYou(n: Int): String
    val generalChats: String

    // The list menu.
    val groupByProject: String
    val showHelpers: String
    val markAllRead: String

    // Second lines, by status (DESIGN §4.1).
    fun wantsToRun(command: String): String
    fun helperWantsToRun(command: String): String
    fun asks(question: String): String
    fun helperAsks(question: String): String
    fun limitReached(engine: String): String
    fun limitResets(engine: String, time: String): String
    /** The reset time has passed: `Codex limit reset at 14:20`. */
    fun limitWasReset(engine: String, time: String): String
    val usageLimitReached: String
    fun usageLimitResets(time: String): String
    fun usageLimitWasReset(time: String): String
    fun held(n: Int): String
    fun failedBecause(detail: String): String
    val thinking: String
    fun continuesAt(time: String): String
    fun doneAgo(time: String): String
    fun helpers(n: Int): String
    val notStarted: String
    val folderMissing: String

    // The row, for a screen reader and the hover buttons.
    val unread: String
    val openInOtherPane: String
    val moreActions: String
    val unpin: String
    val renameField: String

    // The row menu.
    val markUnread: String
    val markRead: String
    val deleteWhileWorking: String
    val threePanesOpen: String

    // The empty list.
    val noChatsYet: String
    val emptyBody: String
}

object ListStringsEn : ListStrings {
    override val searchChatsAndActions = "Search chats and actions"
    override val listMenu = "List options"

    override val all = "All"
    override val projects = "Projects"
    override val everything = "Everything"
    override val openProject = "Show chats"
    override val closeProject = "Hide chats"
    override fun newChatIn(project: String) = "New chat in $project"
    override fun showAll(n: Int) = "Show all $n"
    override val showFewer = "Show fewer"
    override val noProjectsYet = "No projects yet"
    override val noProjectsBody = "To see your phone's projects here, turn on \"Projects and pinned chats\" for this PC in Mike on the phone. A chat you start in a folder gets its own project."
    override val noPcProjects = "No projects on this PC yet"
    override val noPcProjectsBody = "On your phone, link this desktop to its computer and enable Projects and pinned chats. Or start a chat here in a folder."
    override fun chats(n: Int) = if (n == 1) "1 chat" else "$n chats"
    override fun pinnedChats(n: Int) = if (n == 1) "1 pinned chat" else "$n pinned chats"
    override val thisPc = "This PC"
    override val phone = "Phone"
    override val add = "Add"
    override val addDevice = "Add device"
    override val ready = "Ready"
    override val connected = "Connected"
    override val notConnected = "Not connected"
    override val historyOnly = "Chat history only"
    override fun moreNeedYou(n: Int) = if (n == 1) "1 more needs you in other filters" else "$n more need you in other filters"
    override val generalChats = "General chats"

    override val groupByProject = "Group by project"
    override val showHelpers = "Show subagents"
    override val markAllRead = "Mark all read"

    override fun wantsToRun(command: String) = "Wants to run $command"
    override fun helperWantsToRun(command: String) = "A subagent wants to run $command"
    override fun asks(question: String) = "Asks: $question"
    override fun helperAsks(question: String) = "A subagent asks: $question"
    override fun limitReached(engine: String) = "$engine limit reached"
    override fun limitResets(engine: String, time: String) = "$engine limit reached · resets $time"
    override fun limitWasReset(engine: String, time: String) = "$engine limit reset at $time"
    override val usageLimitReached = "Usage limit reached"
    override fun usageLimitResets(time: String) = "Usage limit reached · resets $time"
    override fun usageLimitWasReset(time: String) = "Usage limit reset at $time"
    override fun held(n: Int) = if (n == 1) "1 message held" else "$n messages held"
    override fun failedBecause(detail: String) = "Failed: $detail"
    override val thinking = "Thinking"
    override fun continuesAt(time: String) = "Continues at $time"
    override fun doneAgo(time: String) = "Done · $time"
    override fun helpers(n: Int) = if (n == 1) "1 subagent" else "$n subagents"
    override val notStarted = "New chat · not started"
    override val folderMissing = "Folder missing"

    override val unread = "Unread"
    override val openInOtherPane = "Open in another pane"
    override val moreActions = "More actions"
    override val unpin = "Unpin"
    override val renameField = "Chat name"

    override val markUnread = "Mark unread"
    override val markRead = "Mark read"
    override val deleteWhileWorking = "This chat is working. Stop it first."
    override val threePanesOpen = "Three panes are open. Close one first."

    override val noChatsYet = "No chats yet"
    override val emptyBody = "Your conversations will appear here."
}
