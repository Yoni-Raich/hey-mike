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

import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.TerminalPlace
import dev.androidagent.desktop.app.terminalSignIn
import dev.androidagent.desktop.firstrun.FirstPlace
import dev.androidagent.desktop.firstrun.FirstRunStep
import dev.androidagent.desktop.firstrun.firstRunScreen
import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.Frame
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.testing.Arranged
import dev.androidagent.desktop.testing.RecordingAppControl
import dev.androidagent.desktop.testing.appCase
import dev.androidagent.node.Consent
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.NodeState
import dev.androidagent.node.RecentFolder
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.SignIn
import dev.androidagent.node.testkit.SampleNodes

/**
 * The pictures of first run (task B10): each step, the consent with one tick and with three,
 * each card state of both engines, the first place with and without recent folders. Every case
 * is drawn in English and Hebrew, dark and light, at 1440 and 640 wide. The engine steps are
 * also drawn at 1100x800, the size of mockup 11.
 */
object FirstRunCases : CaseList {
    private val mockup = Frame.SizedWindow(DpSize(1100.dp, 800.dp))
    private val ready = RuntimeView(RuntimeStage.READY, version = "1.0.0")
    private val recipes = "C:\\Users\\me\\projects\\recipe-box"
    private val garden = "C:\\Users\\me\\projects\\garden-planner"

    private fun NodeState.with(kind: Engine, runtime: RuntimeView, signIn: SignIn): NodeState =
        copy(engines = engines.map { if (it.kind == kind) EngineState(kind, runtime, signIn) else it })

    /** First run past the consent, on [step], with [change] applied to `firstRun()`'s state. */
    private fun Arranged.at(step: FirstRunStep, change: (NodeState) -> NodeState = { it }) {
        node.setState { change(it).copy(consent = Consent(accepted = true, acceptedAt = SampleNodes.NOW, textVersion = 1)) }
        ui.screen = Screen.FirstRun(step)
    }

    private fun engines(
        id: String,
        states: List<String>,
        look: List<String>,
        change: (NodeState) -> NodeState,
    ) = appCase("firstrun/$id", states, look, node = SampleNodes::firstRun, frame = mockup, arrange = { at(FirstRunStep.ENGINES, change) })

    override val all: List<ScreenCase> = listOf(
        appCase(
            "firstrun/welcome", listOf("F01"),
            listOf(
                "the orb, 'Mike on your computer.' in display 28 and the line under it, centred in a 560 column",
                "'Get started' is the one primary button; 'Language' with its chip under it; the first dot of four is the accent pill",
                "Hebrew: the window is mirrored, the first dot is the rightmost",
            ),
            node = SampleNodes::firstRun,
        ),
        appCase(
            "firstrun/welcome-language-menu", listOf("F01"),
            listOf("the language menu open under its chip: the system's language, English, עברית, the chosen one checked"),
            node = SampleNodes::firstRun,
            arrange = { ui.firstRunScreen.languageMenuOpen = true },
        ),
        appCase(
            "firstrun/consent-one-tick", listOf("F02"),
            listOf(
                "'Before you start', 'Tick each one to continue.', three statements on surface blocks",
                "only the first box is ticked (accent with a check); 'I agree' is disabled; Back has its arrow",
                "the second dot is the accent pill",
            ),
            node = SampleNodes::firstRun,
            arrange = {
                ui.firstRunScreen.step = FirstRunStep.CONSENT
                ui.firstRunScreen.ticks[0] = true
            },
        ),
        appCase(
            "firstrun/consent-all-ticked", listOf("F02"),
            listOf("all three boxes ticked; 'I agree' is the filled primary button"),
            node = SampleNodes::firstRun,
            arrange = {
                ui.firstRunScreen.step = FirstRunStep.CONSENT
                for (i in 0..2) ui.firstRunScreen.ticks[i] = true
            },
        ),
        appCase(
            "firstrun/consent-refused", listOf("F02"),
            listOf("the node's refusal in failed colour, left to right, above the buttons; 'I agree' enabled again"),
            node = SampleNodes::firstRun,
            arrange = {
                ui.firstRunScreen.step = FirstRunStep.CONSENT
                for (i in 0..2) ui.firstRunScreen.ticks[i] = true
                ui.firstRunScreen.consentRefusal = "The consent could not be saved. Try again."
            },
        ),
        engines(
            "engines-start", listOf("F07"),
            listOf(
                "'Connect an engine'; Codex: 'Signed out' tag, 'The runtime is not downloaded yet.', Download, Sign in, the vault note",
                "Claude: 'Not installed' tag in needs colours, the sentence, 'Open install page' and 'Check again'",
                "'Continue' disabled, 'Skip for now' and Back beside it; the third dot is the accent pill",
            ),
        ) { it },
        engines(
            "engines-preparing", listOf("F03"),
            listOf("Codex: a 4 high bar 38 % filled in accent, 'Preparing runtime · 38%', the node's 'Preparing Codex' under it, Sign in still there"),
        ) { it.with(Engine.CODEX, RuntimeView(RuntimeStage.PREPARING, message = "Preparing Codex", progress = 0.38f), SignIn.SignedOut) },
        engines(
            "engines-code", listOf("F04", "F03"),
            listOf(
                "Codex as mockup 11: the bar, 'Waiting for sign-in' tag in working colours",
                "the code K7QF-92XM in mono 28 on sunken, left to right also in Hebrew; 'Copy code' beside it; 'Open sign-in page' primary at the end",
                "the waiting line with its spinner and Cancel; the vault note",
            ),
        ) {
            it.with(
                Engine.CODEX, RuntimeView(RuntimeStage.PREPARING, message = "Preparing Codex", progress = 0.62f),
                SignIn.InProgress(loginUrl = "https://example.invalid/sign-in", userCode = "K7QF-92XM"),
            )
        },
        appCase(
            "firstrun/engines-pasted-code", listOf("F05"),
            listOf("Codex asks for a pasted code: 'Open sign-in page' outlined, the field with the code typed, 'Continue' primary, the waiting line"),
            node = SampleNodes::firstRun, frame = mockup,
            arrange = {
                at(FirstRunStep.ENGINES) {
                    it.with(Engine.CODEX, ready, SignIn.InProgress(loginUrl = "https://example.invalid/sign-in", needsPastedCode = true))
                }
                ui.firstRunScreen.pastedCode = TextFieldValue("4/0Adeu5BW")
            },
        ),
        engines(
            "engines-ready", listOf("F06", "F08"),
            listOf(
                "Codex: 'Ready' tag in done colours, a check and 'Codex is ready · signed in', the account 'personal' under it",
                "Claude found and signed out: 'Sign in inside Claude Code, then check again.' and 'Check again' only",
                "'Continue' enabled",
            ),
        ) { it.with(Engine.CODEX, ready, SignIn.SignedIn("personal")).with(Engine.CLAUDE, ready, SignIn.SignedOut) },
        appCase(
            "firstrun/claude-terminal", listOf("F08"),
            listOf(
                "Plan 2E: Claude found and signed out, and the product can open a terminal: 'Sign in inside Claude Code, then check again.',",
                "then a primary 'Open a terminal to sign in' with the terminal icon, and 'Check again' beside it; nothing under the buttons",
            ),
            node = SampleNodes::firstRun, frame = mockup,
            control = { RecordingAppControl(terminalEngines = setOf(Engine.CLAUDE)) },
            arrange = { at(FirstRunStep.ENGINES) { it.with(Engine.CLAUDE, ready, SignIn.SignedOut) } },
        ),
        appCase(
            "firstrun/claude-terminal-waiting", listOf("F08"),
            listOf(
                "After the click: the same buttons, and under them 'Finish the sign-in in the terminal. Mike checks every few seconds.' in text-2",
                "Hebrew: the sentence reads right to left, Mike in it left to right",
            ),
            node = SampleNodes::firstRun, frame = mockup,
            control = { RecordingAppControl(terminalEngines = setOf(Engine.CLAUDE)) },
            arrange = {
                at(FirstRunStep.ENGINES) { it.with(Engine.CLAUDE, ready, SignIn.SignedOut) }
                ui.terminalSignIn(TerminalPlace.FIRST_RUN).waiting = true
            },
        ),
        engines(
            "engines-failed", listOf("F09"),
            listOf(
                "Codex: 'Sign-in failed' tag, a warning and the node's English message left to right, 'Try again'; in Hebrew the message sits right beside its warning icon at the right edge, not across the card",
                "Claude signed in: 'Claude is ready · signed in'; 'Continue' enabled",
            ),
        ) {
            it.with(Engine.CODEX, ready, SignIn.Failed("The sign-in page did not answer. Try again."))
                .with(Engine.CLAUDE, ready, SignIn.SignedIn("personal"))
        },
        engines(
            "engines-runtime-error", listOf("F03"),
            listOf(
                "Codex: 'Runtime error' tag, the checksum message with a warning, 'Download again'; Sign in still offered",
                "Claude: a sign-in state this build does not know: one neutral line and 'Check again'",
            ),
        ) {
            it.with(Engine.CODEX, RuntimeView(RuntimeStage.ERROR, message = "The Codex package did not pass its checksum. Download it again."), SignIn.SignedOut)
                .with(Engine.CLAUDE, ready, SignIn.Unrecognized)
        },
        appCase(
            "firstrun/place-recent", listOf("F10"),
            listOf(
                "'Where do you want to start?', a check and 'Codex is ready · signed in'",
                "Mockup 11: two tiles side by side (120 high, icon, SemiBold place, quiet note): 'Choose a folder…' and 'General chat'; under them 'Recent folders': recipe-box chosen (accent border), garden-planner, each with its path",
                "the two boxes: tray ticked, Windows not; Back, 'Skip for now', 'Start'; the fourth dot is the accent pill",
            ),
            node = SampleNodes::firstRun,
            arrange = {
                at(FirstRunStep.PLACE) {
                    it.with(Engine.CODEX, ready, SignIn.SignedIn("personal")).copy(
                        recentFolders = listOf(
                            RecentFolder(recipes, "recipe-box", SampleNodes.NOW - 60_000),
                            RecentFolder(garden, "garden-planner", SampleNodes.NOW - 120_000),
                        ),
                    )
                }
            },
        ),
        appCase(
            "firstrun/place-empty", listOf("F10"),
            listOf(
                "no recent folders: the two tiles 'Choose a folder…' and 'General chat', General chat chosen (accent border, tint)",
                "no engine ready: 'No engine is signed in yet. You can sign in later in Settings.'",
            ),
            node = SampleNodes::firstRun,
            arrange = { at(FirstRunStep.PLACE) },
        ),
        appCase(
            "firstrun/place-chosen-folder", listOf("F10"),
            listOf("a folder picked with 'Choose a folder…' is listed and chosen; 'Start Mike when I sign in to Windows' ticked"),
            node = SampleNodes::firstRun,
            arrange = {
                at(FirstRunStep.PLACE) { it.with(Engine.CLAUDE, ready, SignIn.SignedIn("personal")) }
                ui.firstRunScreen.chosenFolder = "D:\\עבודה\\my site"
                ui.firstRunScreen.place = FirstPlace.Folder("D:\\עבודה\\my site")
                ui.prefs = ui.prefs.copy(startWithWindows = true)
            },
        ),
    )
}
