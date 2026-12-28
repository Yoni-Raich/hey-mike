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

import dev.androidagent.desktop.text.Bidi

/**
 * The texts of the composer chips and their menus (task B8), read through `LocalStrings.current.chips`. A member is
 * added to the interface and to the English object at once; `StringsTest` checks them. A text with a
 * number in it is a function.
 * `Ask first` and `Full access` are the glossary's (`CoreStrings`).
 */
interface ChipsStrings {
    // Engines (ruling 12: only Codex and Claude are offered; another engine is named, never offered).
    val codex: String
    val claude: String
    val antigravity: String
    val otherEngine: String

    // The chip row (DESIGN §4.2).
    /** The skills chip (facts §4.4). */
    val skillsChip: String

    /** The skills chip's accessible name. */
    val skillsAndCommands: String

    /** The model chip's accessible name. */
    val modelAndEffort: String

    /** The model chip while another pick waits (DESIGN §5.7, mockup 07-B): the arrow points to the end edge. */
    fun pendingPick(name: String): String

    /** The permission chip's accessible name. */
    val permission: String

    /** The permission chip for a level this build does not know (the neutral branch). */
    val permissionUnknown: String
    val plan: String
    val planModeOn: String
    val planModeOff: String
    val planNotHere: String

    /** The context chip's accessible name, with its percent. */
    fun context(percent: String): String

    /** The context chip's tooltip: `241k of 258k`. */
    fun contextOf(used: String, window: String): String

    /** The chip of a skill picked for the next message, and its remove button. */
    fun skillChip(label: String): String
    val removeSkill: String

    // The model menu (DESIGN §5.7, mockup 07).
    val engine: String
    val model: String
    val effort: String
    val enginesAndAccounts: String
    val forNextMessage: String
    val runningKeepsModel: String
    val switchesAfter: String
    val defaultModel: String
    val defaultModelNote: String
    val loadingModels: String
    val noModels: String
    val planMode: String
    val signedOut: String
    val notInstalled: String
    fun preparing(percent: String): String
    val preparingNoPercent: String
    val signingIn: String
    val signInFailed: String
    val notWorking: String
    val notAvailable: String
    fun percentLeft(percent: String): String
    fun notInstalledTitle(engine: String): String
    fun signedOutTitle(engine: String): String
    fun preparingTitle(engine: String): String
    fun unavailableTitle(engine: String): String
    val setUpInSettings: String
    val openEnginesAndAccounts: String
    val effortMinimal: String
    val effortLow: String
    val effortMedium: String
    val effortHigh: String
    val effortExtraHigh: String

    // The permission menu and the full-access dialog (mockup 07-D).
    val permissions: String
    val askFirstNote: String
    val fullAccessNote: String
    val fullAccessTitle: String
    val fullAccessText: String
    val fullAccessBack: String
    val allowFullAccess: String

    // The slash menu (DESIGN §4.2, §11).
    val skills: String
    val commands: String
    val searchSkillsAndCommands: String
    val noSkillsOrCommands: String
    val skillOff: String
    val engineCommandsOff: String
}

object ChipsStringsEn : ChipsStrings {
    override val codex = "Codex"
    override val claude = "Claude"
    override val antigravity = "Antigravity"
    override val otherEngine = "Other engine"

    override val skillsChip = "/ Skills"
    override val skillsAndCommands = "Skills and commands"
    override val modelAndEffort = "Model and effort"
    override fun pendingPick(name: String) = "→ ${Bidi.ltr(name, false)}"
    override val permission = "Permission"
    override val permissionUnknown = "Permission unknown"
    override val plan = "Plan"
    override val planModeOn = "Plan mode on"
    override val planModeOff = "Plan mode off"
    override val planNotHere = "Plan mode is not available in this chat"
    override fun context(percent: String) = "Context $percent"
    override fun contextOf(used: String, window: String) = "$used of $window"
    override fun skillChip(label: String) = "Skill: $label"
    override val removeSkill = "Remove the skill"

    override val engine = "Engine"
    override val model = "Model"
    override val effort = "Effort"
    override val enginesAndAccounts = "Engines and accounts…"
    override val forNextMessage = "For your next message"
    override val runningKeepsModel = "The running turn keeps its model."
    override val switchesAfter = "Switches after the running turn and the queued messages"
    override val defaultModel = "Default"
    override val defaultModelNote = "The engine's own choice"
    override val loadingModels = "Loading models…"
    override val noModels = "No models to pick"
    override val planMode = "Plan mode"
    override val signedOut = "Signed out"
    override val notInstalled = "Not installed"
    override fun preparing(percent: String) = "Preparing $percent"
    override val preparingNoPercent = "Preparing…"
    override val signingIn = "Signing in…"
    override val signInFailed = "Sign-in failed"
    override val notWorking = "Not working"
    override val notAvailable = "Not available"
    override fun percentLeft(percent: String) = "$percent left"
    override fun notInstalledTitle(engine: String) = "$engine is not installed on this computer"
    override fun signedOutTitle(engine: String) = "$engine is signed out on this computer"
    override fun preparingTitle(engine: String) = "$engine is being prepared"
    override fun unavailableTitle(engine: String) = "$engine cannot be used now"
    override val setUpInSettings = "Set it up in Engines and accounts, then pick its models here."
    override val openEnginesAndAccounts = "Engines and accounts"
    override val effortMinimal = "Minimal"
    override val effortLow = "Low"
    override val effortMedium = "Medium"
    override val effortHigh = "High"
    override val effortExtraHigh = "Extra High"

    override val permissions = "Permissions"
    override val askFirstNote = "Mike asks before a command or change the engine marks as needing approval."
    override val fullAccessNote = "Mike does all of it without asking, in this chat and the subagents it starts."
    override val fullAccessTitle = "Give this chat full access?"
    override val fullAccessText = "Mike will run commands and change files without asking first, in this chat and in the subagents it starts."
    override val fullAccessBack = "You can go back to Ask first at any time."
    override val allowFullAccess = "Allow full access"

    override val skills = "Skills"
    override val commands = "Commands"
    override val searchSkillsAndCommands = "Search skills and commands"
    override val noSkillsOrCommands = "No skills or commands"
    override val skillOff = "This skill is turned off"
    override val engineCommandsOff = "This chat cannot run the engine's commands now"
}
