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

import dev.androidagent.desktop.app.Command
import dev.androidagent.node.Engine

/**
 * The test tags of Settings (task B11): `<word>:<name>` or `<word>:<name>:<id>`, lower camel
 * case, ids last. A tag is written only here; `SlotsTest` checks that no other group's tags
 * start with the same word.
 */
object SettingsTags {
    /** The root of [SettingsScreen]. */
    const val settingsScreen = "settings:screen"

    // The frame.
    const val back = "settings:back"
    const val nav = "settings:nav"
    fun navItem(tab: SettingsTab): String = "settings:nav:${tab.name}"
    fun page(tab: SettingsTab): String = "settings:page:${tab.name}"

    /** The confirmations of this group (`DialogFrame` tag). */
    const val dialog = "settings:dialog"

    /** The node's refusal shown beside the control named [control] (one of the tags here). */
    fun refusal(control: String): String = "settings:refusal:$control"

    // General.
    const val theme = "settings:theme"
    const val textSize = "settings:textSize"
    const val textSizeMenu = "settings:textSizeMenu"
    const val messageSize = "settings:messageSize"
    const val closeButton = "settings:closeButton"
    const val startWithWindows = "settings:startWithWindows"
    const val notifyNeedsYou = "settings:notify:needsYou"
    const val notifyFinished = "settings:notify:finished"
    const val notifyFailed = "settings:notify:failed"

    // Chats.
    const val enterDoes = "settings:enterDoes"
    const val sendWith = "settings:sendWith"
    const val showWork = "settings:showWork"
    const val defaultPermission = "settings:defaultPermission"

    // Engines and accounts.
    const val defaultEngine = "settings:defaultEngine"
    fun engineCard(engine: Engine): String = "settings:engine:${engine.name}"
    fun engineVersion(engine: Engine): String = "settings:engineVersion:${engine.name}"
    fun signIn(engine: Engine): String = "settings:signIn:${engine.name}"
    fun signOut(engine: Engine): String = "settings:signOut:${engine.name}"
    fun cancelSignIn(engine: Engine): String = "settings:cancelSignIn:${engine.name}"
    fun checkAgain(engine: Engine): String = "settings:checkAgain:${engine.name}"
    fun prepare(engine: Engine): String = "settings:prepare:${engine.name}"
    fun model(engine: Engine): String = "settings:model:${engine.name}"
    fun modelMenu(engine: Engine): String = "settings:modelMenu:${engine.name}"
    fun effort(engine: Engine): String = "settings:effort:${engine.name}"
    fun effortMenu(engine: Engine): String = "settings:effortMenu:${engine.name}"
    const val longContext = "settings:longContext"
    fun account(id: String): String = "settings:account:$id"
    fun switchAccount(id: String): String = "settings:switchAccount:$id"
    fun removeAccount(id: String): String = "settings:removeAccount:$id"
    const val addAccount = "settings:addAccount"

    // Memory.
    const val memoryEnabled = "settings:memoryEnabled"
    const val memoryAutoLearn = "settings:memoryAutoLearn"
    const val memoryNightly = "settings:memoryNightly"
    const val memoryNightlyMenu = "settings:memoryNightlyMenu"
    const val memoryProfile = "settings:memoryProfile"
    const val memorySave = "settings:memorySave"
    const val memoryClear = "settings:memoryClear"
    const val memoryReview = "settings:memoryReview"
    fun memoryRestore(backupId: String): String = "settings:memoryRestore:$backupId"

    // Usage.
    fun usage(engine: Engine): String = "settings:usage:${engine.name}"
    fun usageWindow(engine: Engine, index: Int): String = "settings:usageWindow:${engine.name}:$index"
    fun refreshUsage(engine: Engine): String = "settings:refreshUsage:${engine.name}"

    // Keyboard.
    const val keySearch = "settings:keySearch"
    const val resetAllKeys = "settings:resetAllKeys"
    fun chord(command: Command): String = "settings:chord:${command.name}"
    fun resetKey(command: Command): String = "settings:resetKey:${command.name}"
    fun keyRefusal(command: Command): String = "settings:keyRefusal:${command.name}"

    // Devices.
    const val nodeName = "settings:nodeName"
    const val renameNode = "settings:renameNode"
    const val nodeId = "settings:nodeId"
    const val copyNodeId = "settings:copyNodeId"
    const val noDevices = "settings:noDevices"
    fun pairedNode(id: String): String = "settings:pairedNode:$id"
    fun pairedLiveSwitch(id: String): String = "settings:pairedLive:$id"
    fun pairedShares(id: String): String = "settings:pairedShares:$id"
    fun pairedUsable(id: String): String = "settings:pairedUsable:$id"
    fun pairedReconnect(id: String): String = "settings:pairedReconnect:$id"

    fun pairedChangeAccess(id: String): String = "settings:pairedChangeAccess:$id"
    fun pairedUnpair(id: String): String = "settings:pairedUnpair:$id"
    fun pairedStopWork(id: String): String = "settings:pairedStopWork:$id"
    fun pairedRoute(id: String): String = "settings:pairedRoute:$id"
    fun pairedStatusNote(id: String): String = "settings:pairedStatusNote:$id"

    // Privacy.
    const val consent = "settings:consent"
    const val withdrawConsent = "settings:withdrawConsent"

    // About and updates.
    const val appVersion = "settings:appVersion"
    const val updateStatus = "settings:updateStatus"
    const val updateAction = "settings:updateAction"
    const val releaseNotes = "settings:releaseNotes"
    const val notices = "settings:notices"

    // Engines: Claude's sign-in in a terminal (plan 2E).
    fun openTerminal(engine: Engine): String = "settings:openTerminal:${engine.name}"
    fun terminalWaiting(engine: Engine): String = "settings:terminalWaiting:${engine.name}"
    fun terminalFailed(engine: Engine): String = "settings:terminalFailed:${engine.name}"

    // Advanced (plan 2E).
    const val logsPath = "settings:logsPath"
    const val openLogs = "settings:openLogs"
    const val problems = "settings:problems"
    const val copyReport = "settings:copyReport"
    const val clearProblems = "settings:clearProblems"
    const val makeDiagnostics = "settings:makeDiagnostics"
    const val diagnosticsFailed = "settings:diagnosticsFailed"
    const val showFirstRun = "settings:showFirstRun"
}
