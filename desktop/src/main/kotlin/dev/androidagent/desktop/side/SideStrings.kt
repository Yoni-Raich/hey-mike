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

import dev.androidagent.desktop.text.Bidi

/**
 * The texts of the side area and the new-chat picker (task B9), read through `LocalStrings.current.side`. A member is
 * added to the interface and to the English object at once; `StringsTest` checks them. A text with a
 * number in it is a function.
 * The tab names (`Activity`, `Files`, `Details`), `Copy`, `Stop` and `General chat` are words of
 * `CoreStrings`.
 */
interface SideStrings {
    // The area.
    val tabsLabel: String
    val closeSideArea: String
    val nothingYet: String

    // Activity.
    val output: String

    // Files.
    val filterFiles: String
    val noFilesChanged: String
    val noFileMatches: String
    val readingFiles: String
    val filesFailed: String
    val tryAgain: String
    val someFilesNotListed: String
    val showInFolder: String
    val added: String
    val modified: String
    val deleted: String
    fun files(n: Int): String
    fun filesOf(shown: Int, total: Int): String
    fun changed(n: Int): String

    // Details.
    val runsOn: String
    fun thisComputer(name: String): String
    fun computer(name: String): String
    fun phone(name: String): String
    fun server(name: String): String
    val folder: String
    val noFolderGeneral: String
    val folderMissing: String
    val engine: String
    val model: String
    val defaultModel: String
    val threadId: String
    val notStartedYet: String
    val chatId: String
    val created: String
    val lastActive: String
    val copyName: String
    val copyThreadId: String
    val engineUnknown: String
    fun todayAt(time: String): String
    fun effort(value: String): String

    // The Subagents tab; the words of a state that are not core words.
    val subagents: String
    val thisChat: String
    val allChats: String
    val noSubagents: String
    val noneInThisChat: String
    val waiting: String
    val ended: String
    val checking: String
    val checkChat: String
    val waitsForLimit: String
    val statusUnknown: String
    fun goesOnAt(time: String): String
    fun workingCount(n: Int): String
    fun waitingCount(n: Int): String
    fun endedCount(n: Int): String
    val stopAllWorking: String
    fun stopSubagent(title: String): String
    val expanded: String
    val collapsed: String
    val startedBy: String
    val task: String
    val result: String
    val openChat: String
    val answerInChat: String
    val startAgain: String

    // The picker.
    val whereShouldMikeWork: String
    val youCanChangeThis: String
    val generalChatNote: String
    val chooseFolder: String
    val startChat: String
    val places: String
    fun ago(time: String): String

    // An engine that cannot run a chat now, and why.
    val notInstalled: String
    val signedOut: String
    val signingIn: String
    val signInFailed: String
    val setupFailed: String
    val notReady: String
    fun preparing(percent: Int): String

    // A blank chat's pane.
    val newChatNotStarted: String
    val changeFolder: String
    val useNoFolder: String
    val chooseNewFolder: String
}

object SideStringsEn : SideStrings {
    override val tabsLabel = "Side area"
    override val closeSideArea = "Close the side area"
    override val nothingYet = "Nothing yet"

    override val output = "Output"

    override val filterFiles = "Filter files"
    override val noFilesChanged = "No files changed"
    override val noFileMatches = "No file matches"
    override val readingFiles = "Reading the files…"
    override val filesFailed = "Mike could not read the files."
    override val tryAgain = "Try again"
    override val someFilesNotListed = "Some files are not listed."
    override val showInFolder = "Show in folder"
    override val added = "Added"
    override val modified = "Modified"
    override val deleted = "Deleted"
    override fun files(n: Int) = if (n == 1) "1 file" else "$n files"
    override fun filesOf(shown: Int, total: Int) = "$shown of $total files"
    override fun changed(n: Int) = "$n changed"

    override val runsOn = "Runs on"
    override fun thisComputer(name: String) = "This computer · $name"
    override fun computer(name: String) = "Computer · $name"
    override fun phone(name: String) = "Phone · $name"
    override fun server(name: String) = "Server · $name"
    override val folder = "Folder"
    override val noFolderGeneral = "No folder"
    override val folderMissing = "Folder missing"
    override val engine = "Engine"
    override val model = "Model"
    override val defaultModel = "The engine's default"
    override val threadId = "Thread ID"
    override val notStartedYet = "Not started yet"
    override val chatId = "Chat ID"
    override val created = "Created"
    override val lastActive = "Last active"
    override val copyName = "Copy name"
    override val copyThreadId = "Copy thread ID"
    override val engineUnknown = "Unknown engine"
    override fun todayAt(time: String) = "Today $time"
    override fun effort(value: String) = when (value) {
        "minimal" -> "Minimal"
        "low" -> "Low"
        "medium" -> "Medium"
        "high" -> "High"
        "xhigh" -> "Extra High"
        else -> value
    }

    override val subagents = "Subagents"
    override val thisChat = "This chat"
    override val allChats = "All chats"
    override val noSubagents = "No subagents yet. When Mike splits a task, each part shows here."
    override val noneInThisChat = "None in this chat"
    override val waiting = "Waiting"
    override val ended = "Ended"
    override val checking = "Checking"
    override val checkChat = "Check chat"
    override val waitsForLimit = "Waits for the limit"
    override val statusUnknown = "Status unknown"
    override fun goesOnAt(time: String) = "Usage limit reached. It goes on by itself at $time."
    override fun workingCount(n: Int) = "$n working"
    override fun waitingCount(n: Int) = "$n waiting"
    override fun endedCount(n: Int) = "$n ended"
    override val stopAllWorking = "Stop all working"
    override fun stopSubagent(title: String) = "Stop $title"
    override val expanded = "Open"
    override val collapsed = "Closed"
    override val startedBy = "Started by"
    override val task = "Task"
    override val result = "Result"
    override val openChat = "Open chat"
    override val answerInChat = "Answer in its chat"
    override val startAgain = "Start again"

    override val whereShouldMikeWork = "Where should Mike work?"
    override val youCanChangeThis = "You can change this until you send the first message."
    override val generalChatNote = "No folder. Ask, plan, write."
    override val chooseFolder = "Choose a folder…"
    override val startChat = "Start chat"
    override val places = "Places"
    override fun ago(time: String) = "$time ago"

    override val notInstalled = "Not installed"
    override val signedOut = "Signed out"
    override val signingIn = "Signing in…"
    override val signInFailed = "Sign-in failed"
    override val setupFailed = "Setup failed"
    override val notReady = "Not ready"
    override fun preparing(percent: Int) = "Preparing $percent%"

    override val newChatNotStarted = "New chat · not started"
    override val changeFolder = "Change folder"
    override val useNoFolder = "No folder"
    override val chooseNewFolder = "Choose a new folder"
}
