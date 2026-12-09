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

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.chips.ChipSurfaces
import dev.androidagent.desktop.chips.ComposerChips
import dev.androidagent.desktop.chips.FullAccessDialog
import dev.androidagent.desktop.chips.chipsModel
import dev.androidagent.desktop.composer.Composer
import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.Frame
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.testing.Arranged
import dev.androidagent.desktop.testing.appCase
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.Engine
import dev.androidagent.node.MessageRole
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.SignIn
import dev.androidagent.node.TokenUsageView
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode

/**
 * The pictures of the composer chips and their menus (task B8; DESIGN §4.2, §5.7, mockups 01 and
 * 07 A to D), on `SampleNodes.busy()`. Each shows the composer of one chat at the bottom of its
 * frame with the chips under it, and the open menu above them through the overlay layer, as in
 * the pane; one whole window shows the model menu in place.
 */
object ChipsCases : CaseList {
    /** The chip row alone: the composer and its chips. */
    private val ROW = Frame.Part(DpSize(760.dp, 200.dp), DpSize(448.dp, 200.dp))

    /** Room for a menu above the chips. The narrow one is the narrowest pane (a 640 window). */
    private val MENU = Frame.Part(DpSize(860.dp, 640.dp), DpSize(640.dp, 640.dp))

    private fun case(
        id: String,
        states: List<String>,
        look: List<String>,
        chatId: String,
        frame: Frame = ROW,
        node: () -> ScriptedNode = SampleNodes::busy,
        arrange: Arranged.() -> Unit = {},
    ): ScreenCase = appCase(
        "chips/$id", states, look, node = node, frame = frame,
        arrange = {
            ui.openChat(chatId)
            arrange()
        },
    ) { ComposerAtBottom(chatId) }

    private fun Arranged.claudeMissing() {
        node.setState { state ->
            state.copy(engines = state.engines.map { if (it.kind == Engine.CLAUDE) it.copy(runtime = RuntimeView(RuntimeStage.MISSING), signIn = SignIn.SignedOut) else it })
        }
    }

    private fun Arranged.slash(query: String, fromField: Boolean = true) {
        if (fromField) ui.panes[0].composer = TextFieldValue("/$query", TextRange(query.length + 1))
        chipsModel(ui.panes[0]).apply {
            slashFromField = fromField
            slashQuery = TextFieldValue(query, TextRange(query.length))
            slashSelected = 0
        }
        ui.surface = Surface.SlashMenu(0)
    }

    override val all: List<ScreenCase> = listOf(
        case(
            "row-idle", listOf("C14", "C13"),
            listOf(
                "Under the composer, 8 below its box and 4 in from its edge: `Codex` (the engine's default model) with a chevron, the shield and `Ask first` with a chevron, `Plan`, `/ Skills`; 28 high, radius 14, 8 apart.",
                "Every chip line-strong outline, 12.5 Medium text-2; no context chip (this chat has no usage yet).",
                "Hebrew: the row starts at the right; the chevrons stay down; `Codex` stays Latin.",
            ),
            SampleIds.IDLE,
        ),
        case(
            "row-picked", listOf("C14"),
            listOf("A model and an effort picked: `Codex fast · Medium`; the rest as idle.", "Narrow (448): the chips wrap onto a second line, 8 apart, none cut."),
            SampleIds.IDLE,
        ) { node.setChat(SampleIds.IDLE) { it.copy(selection = it.selection.copy(model = "codex-fast", effort = "medium")) } },
        case(
            "row-running-switch", listOf("C15"),
            listOf(
                "Mockup 07-B: a pick waits for the running turn: the model chip reads `→ Claude · Claude standard` (in Hebrew `← Claude · Claude standard`, the arrow toward the end edge).",
                "The composer above shows the running switch (Steer | Queue · 1).",
            ),
            SampleIds.WORKING,
        ),
        case(
            "row-plan-full", listOf("C14", "M07"),
            listOf(
                "Full access: the permission chip has the warning icon, its text and outline in the full colour (amber in dark, brown in light), plainly unlike `Ask first`.",
                "Plan is on: a check and `Plan` in accent with an accent outline. This chat cannot change plan mode now, so the chip is faded (canPlan is false).",
            ),
            SampleIds.STOPPED,
        ),
        case(
            "row-context-94", listOf("C14"),
            listOf(
                "The context chip: a 12 ring three quarters and more filled, then `94%`, in the needs colour with a needs outline (80 % and over).",
                "Its tooltip (not shown here) reads `242.6k of 258k`; the chip sits between Plan and `/ Skills`.",
            ),
            SampleIds.DONE,
        ) {
            node.setChat(SampleIds.DONE) { it.copy(usage = TokenUsageView(total = 412_000, input = 380_000, output = 32_000, contextWindow = 258_000, context = 242_600)) }
        },
        case(
            "row-context-97", listOf("C14"),
            listOf("Context at 97 %: ring nearly closed, `97%` and the outline in the failed colour."),
            SampleIds.DONE,
        ) {
            node.setChat(SampleIds.DONE) { it.copy(usage = TokenUsageView(total = 1, input = 1, output = 0, contextWindow = 258_000, context = 250_300)) }
        },
        case(
            "row-skill", listOf("C13"),
            listOf(
                "A picked skill leads the row: the sparkle icon, `Book notes`, a ✕ in a 20 round target, all in accent with an accent outline.",
                "The field holds the skill's default prompt `Write notes on `.",
            ),
            SampleIds.IDLE,
        ) {
            chipsModel(ui.panes[0]).skill = "book-notes"
            ui.panes[0].composer = TextFieldValue("Write notes on ", TextRange(15))
        },
        case(
            "row-other-engine", emptyList(),
            listOf("A chat on an engine this desktop does not offer (Antigravity): the model chip names it in neutral colour; `/ Skills` is faded because the chat cannot send (Sign in to send)."),
            SampleIds.NO_ENGINE,
        ),
        case(
            "model-menu-idle", listOf("M01"),
            listOf(
                "Mockup 07-A without the run: above the model chip, start edges aligned; radius 12, raised, the dark border line-raised.",
                "Start column 200: ENGINE header, Codex (a usage ring, `personal · 18% left`, tint and a check at the end), Claude (`claude 1.0.0`), a divider, `Engines and accounts…` in text-3.",
                "End column 300: MODEL header, `Default` (The engine's own choice, checked), `Codex standard`, `Codex fast`; then the Plan mode row with `Ctrl Shift P`.",
                "No effort row: the default model has none to show. Hebrew: engines on the right, models on the left, names Latin.",
            ),
            SampleIds.IDLE, frame = MENU,
        ) { ui.surface = Surface.ModelMenu(0) },
        case(
            "model-menu-efforts", listOf("M01"),
            listOf(
                "Codex standard chosen: its row tinted and checked; under it EFFORT and the segments `Low · Medium · High · Extra High` on a bubble track, High in primary (the chosen effort).",
            ),
            SampleIds.IDLE, frame = MENU,
        ) {
            node.setChat(SampleIds.IDLE) { it.copy(selection = it.selection.copy(model = "codex-standard", effort = "high")) }
            ui.surface = Surface.ModelMenu(0)
        },
        case(
            "model-menu-no-efforts", listOf("M01"),
            listOf("A Claude chat on `Claude standard`, a model with no efforts: Claude checked on the start column, its two models on the end one, and no EFFORT header or segments."),
            SampleIds.IDLE, frame = MENU,
        ) {
            node.setChat(SampleIds.IDLE) { it.copy(selection = it.selection.copy(engine = Engine.CLAUDE, model = "claude-standard")) }
            ui.surface = Surface.ModelMenu(0)
        },
        case(
            "model-menu-running", listOf("M02", "M03"),
            listOf(
                "Mockup 07-B: the run is live and Claude waits: the end column starts with `For your next message` (13 Medium) and `The running turn keeps its model.` (12 text-3).",
                "Then the switch note in a working-bg box with working text: `Switches after the running turn and the queued messages`.",
                "Claude is checked on the start column and `Claude standard` on the end one; Codex is not.",
            ),
            SampleIds.WORKING, frame = MENU,
        ) { ui.surface = Surface.ModelMenu(0) },
        case(
            "model-menu-engine-missing", listOf("M05"),
            listOf(
                "Mockup 07-C: Claude's row in text-2 with `Not installed` in the needs colour; it is shown, not picked.",
                "The end column explains instead of listing models: `Claude is not installed on this computer`, a line in text-2, and the small `Engines and accounts` button with the gear.",
            ),
            SampleIds.IDLE, frame = MENU,
        ) {
            claudeMissing()
            chipsModel(ui.panes[0]).viewedEngine = Engine.CLAUDE
            ui.surface = Surface.ModelMenu(0)
        },
        case(
            "model-menu-first-run-engines", listOf("M05"),
            listOf("The engines of firstRun(): Codex signed out, Claude not installed; both rows say why in needs colour, and the end column explains Codex (the chat's own engine)."),
            SampleIds.IDLE, frame = MENU,
        ) {
            node.setState { state -> state.copy(engines = state.engines.map { if (it.kind == Engine.CODEX) it.copy(signIn = SignIn.SignedOut) else it }) }
            claudeMissing()
            ui.surface = Surface.ModelMenu(0)
        },
        case(
            "engine-switched-idle", listOf("M04"),
            listOf(
                "An idle chat moved to Claude: the model chip reads `Claude deep · Medium` at once (no arrow: nothing waits).",
                "The note `Switched to Claude` is a message of the chat, drawn by the messages group (a labelled box in this checkout).",
            ),
            SampleIds.IDLE,
        ) {
            node.setChat(SampleIds.IDLE) {
                it.copy(
                    selection = it.selection.copy(engine = Engine.CLAUDE, model = "claude-deep", effort = "medium"),
                    messages = it.messages + ChatMessageView("note-switch", MessageRole.NOTE, "Switched to Claude", SampleNodes.NOW),
                )
            }
        },
        case(
            "permission-menu", listOf("M06"),
            listOf(
                "Mockup 07-D: 340 wide above the permission chip; PERMISSIONS header; `Ask first` with a check at the start and its note; `Full access` in the full colour with its note.",
                "No key is shown for either: no shortcut on purpose.",
            ),
            SampleIds.IDLE, frame = MENU,
        ) { ui.surface = Surface.PermissionMenu(0) },
        case(
            "permission-menu-full", listOf("M06"),
            listOf("A chat with full access: the check and the tint are on `Full access`; the chip under the menu is amber and shows it open."),
            SampleIds.STOPPED, frame = MENU,
        ) { ui.surface = Surface.PermissionMenu(0) },
        case(
            "full-access-dialog", listOf("M06"),
            listOf(
                "Before full access: the dialog `Give this chat full access?` over the scrim, two sentences in text-2.",
                "`Cancel` is the primary (filled) button and has the focus; `Allow full access` is the danger button (failed outline), at the trailing end.",
            ),
            SampleIds.IDLE, frame = MENU,
        ) { ui.surface = Surface.Dialog(FullAccessDialog(SampleIds.IDLE)) },
        case(
            "slash-menu", listOf("C13"),
            listOf(
                "Typed `/` in the field: the menu above `/ Skills`, 360 wide: a 48 filter line with `/` and the placeholder `Search skills and commands`, a divider.",
                "SKILLS: `Book notes` (tinted: Enter picks it) with its summary, `Reading plan` faded (turned off). COMMANDS: `/compact`, `/status`, `/review` with `[file]` at the end, each with its description.",
            ),
            SampleIds.IDLE, frame = MENU,
        ) { slash("") },
        case(
            "slash-menu-filtered", listOf("C13"),
            listOf("Filtered by `re`: `Reading plan` (faded) and `/review`, the matched letters `Re` and `re` in accent SemiBold; `/review` is highlighted, the first that can be picked."),
            SampleIds.IDLE, frame = MENU,
        ) { slash("re") },
        case(
            "slash-menu-empty", listOf("C13"),
            listOf("Nothing matches `zzz`: under the filter line, `No skills or commands` in text-3; nothing to pick."),
            SampleIds.IDLE, frame = MENU,
        ) { slash("zzz") },
        appCase(
            "chips/window-model-menu", listOf("M02"),
            listOf(
                "The model menu in place in the window: above the chips of the working chat, over the composer, the pane's messages behind it.",
                "In Hebrew it opens from the chip's right edge and the columns swap sides.",
            ),
            arrange = {
                ui.openChat(SampleIds.WORKING)
                ui.surface = Surface.ModelMenu(0)
            },
        ),
    )
}

/** The composer of [chatId] in the first pane at the bottom of the frame, its chips under it, and this group's open surface. */
@Composable
private fun Arranged.ComposerAtBottom(chatId: String) {
    val chat by remember { client.chat(chatId) }.collectAsState()
    val node by client.state.collectAsState()
    val ready = chat ?: return
    val pane = ui.panes[0]
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.weight(1f))
        Composer(node, ready, pane, 0, chips = { ComposerChips(node, ready, pane, 0, client, ui, env) }, client, ui, env)
    }
    if (ui.surface != null) ChipSurfaces(node, client, ui, env)
}
