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


package dev.androidagent.desktop.gallery.cases

import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.SettingsSection
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.app.TerminalPlace
import dev.androidagent.desktop.app.terminalSignIn
import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.settings.KeyRefusal
import dev.androidagent.desktop.settings.SettingsConfirm
import dev.androidagent.desktop.settings.settingsModel
import dev.androidagent.desktop.testing.Arranged
import dev.androidagent.desktop.testing.RecordingAppControl
import dev.androidagent.desktop.testing.appCase
import dev.androidagent.node.AppUpdate
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineDefault
import dev.androidagent.node.MemoryBackup
import dev.androidagent.node.NodeKind
import dev.androidagent.node.PairedNode
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.UpdatePhase
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.problems.ProblemEntry
import dev.androidagent.problems.ProblemKind
import dev.androidagent.problems.SyncHealth
import dev.androidagent.problems.SyncProblem
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The pictures of Settings (task B11), DESIGN §4.6 and mockup 12. Every case is the whole window,
 * so each page is drawn wide (1440, page list on the start side) and narrow (640, the pages in a
 * row over the page), in both themes and both languages.
 */
object SettingsCases : CaseList {
    private const val MINUTE = 60_000L
    private const val DAY = 24 * 60 * MINUTE

    private fun Arranged.page(tab: SettingsSection) {
        ui.screen = Screen.Settings(tab)
    }

    private fun Arranged.update(update: AppUpdate) {
        node.setState { it.copy(update = update) }
        page(SettingsSection.ABOUT)
    }

    private val frameLook = listOf(
        "Wide: the page list 220 on `chrome` at the start edge with a hairline, the back arrow and `Settings` over it; the chosen page on `tint` in `text`, the others `text-2`.",
        "The page: its title in title-lg, rows of 14/20 titles with 12.5 notes in `text-3`, a hairline under each row, the column at most 720 plus 40 each side.",
        "Narrow (640): the back arrow and `Settings` in a 52 header, the pages in a row under it (scrolls sideways), the controls under their titles.",
    )

    override val all: List<ScreenCase> = listOf(
        appCase(
            "settings/general", listOf("G01"),
            frameLook + listOf(
                "General as mockup 12-B: Theme (System · Dark · Light), Text size `100%`, Message text size 14 · 15 · 16 · 17 with 15 chosen,",
                "Close button (Keep in tray · Quit), Start with Windows off, then Notifications with the note `Only when Mike is not in front` and three switches on.",
            ),
            arrange = { page(SettingsSection.GENERAL) },
        ),
        appCase(
            "settings/general-zoom-200", listOf("G01"),
            listOf(
                "Text size 200 %: the 1440 window lays out as 720, so the narrow frame (pages in a row) takes over; nothing is cut off, the page scrolls.",
            ),
            arrange = {
                ui.prefs = ui.prefs.copy(zoom = 2f)
                page(SettingsSection.GENERAL)
            },
        ),
        appCase(
            "settings/chats", listOf("G02"),
            frameLook + listOf(
                "Chats: `While a chat works`, Enter… (Steers the running turn · Queues the next turn), Send with (Enter · Ctrl+Enter), Show work (All steps · Summary · Answers only),",
                "and Default permission for new chats (Ask first · Full access) with the node's value, Ask first, chosen.",
            ),
            arrange = { page(SettingsSection.CHATS) },
        ),
        appCase(
            "settings/engines", listOf("G03"),
            frameLook + listOf(
                "As mockup 12-A: Default engine (Codex · Claude), then a card per engine on `surface`, radius 16.",
                "Codex: `Runtime 0.166.0 · sha256 verified`, `Signed in · personal` with Sign out, the accounts personal (Active, `1 reset banked`) and work (Switch), Add account, Download again, the vault note.",
                "Claude: `Claude Code 2.4.1`, signed in, Sign out, Check again, the note that Mike never reads its sign-in files. No Antigravity card.",
                "Then each engine's default model (and effort where the model has efforts) as chips, and Long context.",
            ),
            arrange = {
                node.setState { state ->
                    state.copy(
                        engines = state.engines.map {
                            when (it.kind) {
                                Engine.CODEX -> it.copy(runtime = RuntimeView(RuntimeStage.READY, version = "0.166.0"))
                                Engine.CLAUDE -> it.copy(runtime = RuntimeView(RuntimeStage.READY, version = "2.4.1"))
                                else -> it
                            }
                        },
                        settings = state.settings.copy(engineDefaults = mapOf(Engine.CODEX to EngineDefault("codex-standard", "high"))),
                    )
                }
                page(SettingsSection.ENGINES)
            },
        ),
        appCase(
            "settings/engines-signed-out", listOf("G03"),
            listOf(
                "Both engines signed out: `Signed out` in `needs`, a primary Sign in on each card; no Sign out.",
            ),
            node = SampleNodes::signedOut,
            arrange = { page(SettingsSection.ENGINES) },
        ),
        appCase(
            "settings/codex-login", listOf("G03"),
            listOf("Example device code, copy action, sign-in page and phone QR."),
            node = SampleNodes::signedOut,
            arrange = {
                node.setState { state ->
                    state.copy(engines = state.engines.map {
                        if (it.kind == Engine.CODEX) it.copy(signIn = dev.androidagent.node.SignIn.InProgress(
                            "https://auth.openai.com/codex/device", "TEST-CODE"
                        )) else it
                    })
                }
                page(SettingsSection.ENGINES)
            },
        ),
        appCase(
            "settings/engines-runtime-error", listOf("G03"),
            listOf(
                "Codex's runtime in ERROR: the node's sentence in `failed`, left to right, and a primary `Download again`.",
                "Claude is ready as usual.",
            ),
            node = SampleNodes::runtimeError,
            arrange = { page(SettingsSection.ENGINES) },
        ),
        appCase(
            "settings/engines-sign-out-dialog", listOf("G03"),
            listOf(
                "The sign-out confirmation: `Sign out of Claude?`, the sentence, Cancel focused and `Sign out` in `failed` outline at the end edge.",
            ),
            arrange = {
                page(SettingsSection.ENGINES)
                ui.open(Surface.Dialog(SettingsConfirm.SignOutEngine(Engine.CLAUDE)))
            },
        ),
        appCase(
            "settings/memory", listOf("G04"),
            frameLook + listOf(
                "Memory: Use memory on, Learn from chats on, Nightly review `03:00` with `Next review` and the time, the profile in a several-line field,",
                "Save (disabled: nothing changed), Review now, Clear memory in `failed` outline, then Backups with one row and Restore.",
            ),
            arrange = {
                node.setState { it.copy(memory = it.memory.copy(enabled = true, autoLearn = true, nightlyHour = 3, nextRunAt = SampleNodes.NOW + 13 * 60 * MINUTE, hasProfile = true)) }
                node.onQuery { query ->
                    if (query == Query.MemoryProfile) {
                        QueryResult.MemoryProfile(
                            "Prefers short answers. Works on the Hey Mike app in Kotlin. Writes in Hebrew and English.",
                            listOf(MemoryBackup("backup-1", SampleNodes.NOW - DAY)),
                        )
                    } else {
                        null
                    }
                }
                page(SettingsSection.MEMORY)
            },
        ),
        appCase(
            "settings/usage", listOf("G05"),
            frameLook + listOf(
                "Usage: a card per engine; Codex has `5 hours` (18% left) and `Week` (59% left), each bar in `accent` (it turns `full` at 10% left or less), each with when it resets,",
                "`Read at` with the time and Refresh; Claude says the engine gave no usage windows.",
            ),
            arrange = { page(SettingsSection.USAGE) },
        ),
        appCase(
            "settings/keyboard", listOf("G06"),
            frameLook + listOf(
                "Keyboard: the note, a search field and Reset all (disabled), then the commands grouped (Everywhere, Chat pane, …), each with its chord as a chip and a disabled Reset.",
            ),
            arrange = { page(SettingsSection.KEYBOARD) },
        ),
        appCase(
            "settings/keyboard-waiting", listOf("G06"),
            listOf(
                "The search narrowed to `Ctrl+F`; `Find in chat` waits for a key: its chip reads `Press keys…` in `accent` with the `tint` fill.",
            ),
            arrange = {
                page(SettingsSection.KEYBOARD)
                ui.settingsModel().keySearch = androidx.compose.ui.text.input.TextFieldValue("Ctrl+F")
                ui.settingsModel().capturing = Command.FIND
            },
        ),
        appCase(
            "settings/keyboard-refused", listOf("G06"),
            listOf(
                "A refused chord: under `Find in chat`, `Ctrl+L is used by Focus the composer.` in `failed`; the chip still shows `Ctrl F`.",
            ),
            arrange = {
                page(SettingsSection.KEYBOARD)
                ui.settingsModel().keySearch = androidx.compose.ui.text.input.TextFieldValue("Ctrl+F")
                ui.settingsModel().keyRefusal = KeyRefusal(Command.FIND, "Ctrl+L", Command.FOCUS_COMPOSER)
            },
        ),
        appCase(
            "settings/devices", listOf("G07"),
            frameLook + listOf(
                "Devices as mockup 12-C: the `This computer` card with the name `Desk` in a field and Save (disabled), the node id `node-sample` in mono with Copy,",
                "then `No other devices yet` and the note about paired phones.",
            ),
            arrange = { page(SettingsSection.DEVICES) },
        ),
        appCase(
            "settings/devices-paired", listOf("G07"),
            listOf(
                "Two paired nodes: `Pixel` (Phone, a `done` dot, Reachable) and `Lab server` (Server, a faint dot, Not reachable).",
            ),
            arrange = {
                node.setState { it.copy(nodes = listOf(PairedNode("p1", "Pixel", NodeKind.PHONE, true), PairedNode("s1", "Lab server", NodeKind.SERVER, false))) }
                page(SettingsSection.DEVICES)
            },
        ),
        appCase(
            "settings/devices-sync-problem", listOf("G07"),
            listOf("A paired phone whose sync is stuck: when it last worked, how many messages wait, and what to do."),
            arrange = {
                node.setState { it.copy(nodes = listOf(PairedNode("p1", "Pixel", NodeKind.PHONE, true))) }
                env.pairedPhone = MutableStateFlow(true)
                env.syncHealth = MutableStateFlow(SyncHealth(SampleNodes.NOW - 40 * MINUTE, waiting = 4, problem = SyncProblem.SAVE_HERE))
                page(SettingsSection.DEVICES)
            },
        ),
        appCase(
            "settings/privacy", listOf("G08"),
            frameLook + listOf(
                "Privacy: the agreement card with the three statements and checks, `Accepted` with the date and the text version, Withdraw consent in `failed` outline,",
                "then `What is stored where` with three sentences.",
            ),
            arrange = { page(SettingsSection.PRIVACY) },
        ),
        appCase(
            "settings/about", listOf("G10"),
            frameLook + listOf(
                "About: `Version`, `Mike 0.0.0-sample`, `Version 2.5.0 is available.` with a primary Download and Release notes,",
                "then Third-party notices: the fonts (Heebo, JetBrains Mono, Noto Serif, OFL 1.1) and the libraries with their licences, the file name left to right.",
            ),
            arrange = { page(SettingsSection.ABOUT) },
        ),
        appCase(
            "settings/update-idle", listOf("G11"),
            listOf("No update is waiting, with an outlined `Check for updates`."),
            arrange = { update(AppUpdate(phase = UpdatePhase.IDLE)) },
        ),
        appCase(
            "settings/update-checking", listOf("G11"),
            listOf("`Checking for updates…` and no button."),
            arrange = { update(AppUpdate(phase = UpdatePhase.CHECKING)) },
        ),
        appCase(
            "settings/update-downloading", listOf("G11"),
            listOf("`Downloading version 2.5.0 · 38%` with a bar at 38 % in `accent`, no button."),
            arrange = { update(AppUpdate(phase = UpdatePhase.DOWNLOADING, version = "2.5.0", progress = 0.38f)) },
        ),
        appCase(
            "settings/update-ready", listOf("G11"),
            listOf("`Version 2.5.0 is ready to install.` with a primary `Restart to update` and Release notes."),
            arrange = { update(AppUpdate(phase = UpdatePhase.READY, version = "2.5.0", notesUrl = "https://example.invalid/notes")) },
        ),
        appCase(
            "settings/update-failed", listOf("G11"),
            listOf("`The update did not finish.` in `failed`, the node's sentence under it (left to right), and `Try again`."),
            arrange = { update(AppUpdate(phase = UpdatePhase.FAILED, version = "2.5.0", message = "The download stopped halfway. Check the connection.")) },
        ),
        appCase(
            "settings/opened-by-node", listOf("G12"),
            listOf(
                "The node asked `OpenSettings(accounts)`: Settings opens on Engines and accounts (ruling 13), that page chosen in the list.",
            ),
            arrange = { ui.screen = Screen.Settings(SettingsSection.fromRequest("accounts")) },
        ),
        appCase(
            "settings/claude-terminal", listOf("G03"),
            listOf(
                "Plan 2E: Claude found and signed out, and the product can open a terminal: `Signed out` in `needs` and no Sign in on Claude's card;",
                "a primary `Open a terminal to sign in` with the terminal icon beside `Check again`, and under the buttons",
                "`Finish the sign-in in the terminal. Mike checks every few seconds.` in `text-2` (the wait after a click). Codex keeps its own Sign in.",
            ),
            node = SampleNodes::signedOut,
            control = { RecordingAppControl(terminalEngines = setOf(Engine.CLAUDE)) },
            arrange = {
                ui.terminalSignIn(TerminalPlace.SETTINGS).waiting = true
                page(SettingsSection.ENGINES)
            },
        ),
        appCase(
            "settings/advanced", listOf("G09"),
            frameLook + listOf(
                "Plan 2E: Advanced, last in the page list under About. Three cards: Logs with the folder's path in mono, left to right, and `Open folder`;",
                "Diagnostics file with its note (no chat text, no sign-in details) and `Make the file`; First-run steps with `Show again`.",
            ),
            control = { RecordingAppControl(logsFolder = "C:\\Users\\מיכל לוי\\AppData\\Local\\HeyMike\\logs") },
            arrange = { page(SettingsSection.ADVANCED) },
        ),
        appCase(
            "settings/advanced-problems", listOf("G09"),
            listOf(
                "Advanced with four problems: each has a title, the time, the engine, how often when more than once, and what to do; no raw text.",
                "Copy report and Clear under the list.",
            ),
            control = {
                RecordingAppControl().apply {
                    problemEntries = listOf(ProblemKind.NETWORK, ProblemKind.ENGINE, ProblemKind.STORAGE, ProblemKind.SIGN_IN).mapIndexed { index, kind ->
                        ProblemEntry("problem-$index", SampleNodes.NOW - index * 3 * 60 * MINUTE, kind, "run", "1.0.0", "Codex".takeIf { kind != ProblemKind.STORAGE }, times = if (index == 0) 3 else 1)
                    }
                }
            },
            arrange = { page(SettingsSection.ADVANCED) },
        ),
    )
}
