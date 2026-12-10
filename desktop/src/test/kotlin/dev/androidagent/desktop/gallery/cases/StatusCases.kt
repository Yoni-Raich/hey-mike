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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.overlays.RestartToUpdateDialog
import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.Frame
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.status.EngineNotice
import dev.androidagent.desktop.status.Footer
import dev.androidagent.desktop.testing.Arranged
import dev.androidagent.desktop.testing.appCase
import dev.androidagent.node.AppUpdate
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeState
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.SignIn
import dev.androidagent.node.UpdatePhase
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode

/**
 * The pictures of the list footer, usage, the update pill, the node's phases, no chat open and
 * the engine notices (task B2: L32-L34, W08-W11, O01, O02, O04, O05, C11), against DESIGN §4.1
 * and §8 and mockups 04, 07-A and 14.
 */
object StatusCases : CaseList {
    private const val CHECKSUM = "The Codex package did not pass its checksum. Download it again."

    /** [state] with the engine [kind] changed by [change]. */
    private fun NodeState.engine(kind: Engine, change: (EngineState) -> EngineState): NodeState =
        copy(engines = engines.map { if (it.kind == kind) change(it) else it })

    private fun ScriptedNode.codex(change: (EngineState) -> EngineState) = setState { it.engine(Engine.CODEX, change) }

    /** busy() with Codex changed by [change]. */
    private fun busyWith(change: (EngineState) -> EngineState): () -> ScriptedNode = { SampleNodes.busy().apply { codex(change) } }

    /** Footers stacked, one per state, at the list's width. */
    @Composable
    private fun Arranged.footers(states: List<NodeState>) {
        Column(Modifier.fillMaxWidth()) {
            for (state in states) {
                Footer(state, client, ui, env, anchor = false)
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    private fun footerFrame(count: Int, each: Int) = Frame.Part(DpSize(288.dp, (count * (each + 16)).dp), DpSize(240.dp, (count * (each + 16)).dp))

    override val all: List<ScreenCase> = listOf(
        appCase(
            "status/footer", listOf("L32", "L34"),
            listOf(
                "Mockup 04-A: under the list, the update pill (32 high, radius 10, accent text on done-bg, download icon): Update 2.5.0 available.",
                "A line, then the account button: a 16 ring in accent filled to 18 % (the tightest window), Codex · personal 13/18 Medium, and 5 h · 18% left · week 58% in text-3.",
                "The Settings gear at the end edge. Narrow: the drawer is open so the footer shows. Hebrew: mirrored, the ring at the start (right), the version 2.5.0 reads whole.",
            ),
            arrange = { ui.drawerOpen = true },
        ),
        appCase(
            "status/footer-forms", listOf("L32", "O01"),
            listOf(
                "Four footers, top to bottom: two windows (5 h · 18% left · week 58%); one window only (5 h · 18% left, the weekly one not given, never shown as 0%);",
                "no usage read: Usage not read yet with a refresh button before the gear, the ring an empty track;",
                "Codex signed out: Signed out in needs amber, the ring an amber track, no usage, no account label.",
                "No pill here (the node's update is IDLE).",
            ),
            frame = footerFrame(4, 50),
            content = {
                val base = node.state.value.copy(update = AppUpdate())
                footers(
                    listOf(
                        base,
                        base.engine(Engine.CODEX) { e -> e.copy(usage = e.usage.map { if (it.name == "weekly") it.copy(usedPercent = null) else it }) },
                        base.engine(Engine.CODEX) { it.copy(usage = emptyList(), usageReadAt = null) },
                        base.engine(Engine.CODEX) { it.copy(signIn = SignIn.SignedOut) },
                    ),
                )
            },
        ),
        appCase(
            "status/update-pill", listOf("L34"),
            listOf(
                "One footer per update phase: Update 2.5.0 available (download icon); Downloading update · 40% with a small bar at the end, not a button;",
                "Update 2.5.0 ready · Restart (restart icon); Update failed in failed red on failed-bg with the warning icon.",
                "IDLE, CHECKING and UNKNOWN draw no pill (not shown). The version reads whole and left to right in Hebrew.",
            ),
            frame = footerFrame(4, 90),
            content = {
                val base = node.state.value
                footers(
                    listOf(
                        base,
                        base.copy(update = base.update.copy(phase = UpdatePhase.DOWNLOADING, progress = 0.4f)),
                        base.copy(update = base.update.copy(phase = UpdatePhase.READY)),
                        base.copy(update = base.update.copy(phase = UpdatePhase.FAILED, message = "The download did not finish.")),
                    ),
                )
            },
        ),
        appCase(
            "status/usage-popover", listOf("L33"),
            listOf(
                "Mockup 07-A's engine column as a popover above the footer's account button (raised, radius 12): USAGE, then Codex (ring, personal) with Refresh;",
                "its windows: 5 h · 18% left / Resets 15:35 with a bar (accent), Week · 58% left / Resets Thu 14:… ; Read at …;",
                "ACCOUNTS: personal checked, In use; work with the person icon, a hover tint. Then Claude: personal, Usage not read yet. No Antigravity.",
                "The account button stays tinted while the popover is open.",
            ),
            arrange = {
                ui.drawerOpen = true
                ui.open(Surface.UsagePopover)
            },
        ),
        appCase(
            "status/restart-dialog", listOf("L34"),
            listOf(
                "Mockup 14 Update ready, opened by the pill while chats work: the overlays group's one restart dialog (task W, A9), Restart to update?, the version, the working chats and that steps that already ran stay.",
                "Later (the safe default, focused, drawn as the primary) and Restart (danger outline). No Restart when chats finish (no intent for it, ruling 11).",
            ),
            node = { SampleNodes.busy().apply { setState { it.copy(update = it.update.copy(phase = UpdatePhase.READY)) } } },
            arrange = { ui.open(Surface.Dialog(RestartToUpdateDialog)) },
        ),
        appCase(
            "status/starting", listOf("W08"),
            listOf(
                "Ruling 12: no list, one centred state: the orb in working blue (64), Starting Mike… (title 16/24),",
                "a card listing each offered engine: Codex · Preparing · 40% in blue with a bar; Claude · Ready in done teal.",
                "Hebrew: הפעלת Mike…, mirrored, the percent whole.",
            ),
            node = SampleNodes::starting,
        ),
        appCase(
            "status/failed", listOf("W09"),
            listOf(
                "The warning icon in failed red (40), Mike could not start, then the node's problem in text-2, centred and left to right in both languages,",
                "and Copy details (outlined, copy icon). No stack trace, no path, no setting.",
            ),
            node = SampleNodes::failed,
        ),
        appCase(
            "status/unknown-phase", listOf("W11"),
            listOf("A phase this build does not know: the orb at rest (grey) and Mike is in a state this version does not know. No button."),
            node = { SampleNodes.failed().apply { setState { it.copy(phase = NodePhase.UNKNOWN) } } },
        ),
        appCase(
            "status/no-chat", listOf("W10"),
            listOf(
                "Mockup 14 No chat open: the orb at rest (64), Pick a chat or start a new one, then N chats need you. in needs amber (a link to the oldest),",
                "then New chat (primary, Ctrl N) and Open folder (outlined, Ctrl O). Narrow: the list is a drawer, the screen fills the window.",
            ),
        ),
        appCase(
            "status/no-chat-calm", listOf("W10"),
            listOf("No chat needs the user: no link line; the title and the two buttons only. The list shows its own empty state."),
            node = SampleNodes::empty,
        ),
        appCase(
            "status/notice-signed-out", listOf("O01"),
            listOf(
                "Mockup 14 Signed out: under the pane header, in the 760 column, a card (surface, radius 16): person icon, Codex is signed out on this computer. (600 14/20),",
                "Sign in to send. Your chats and drafts are kept. in text-2, then Sign in (primary) and Use Claude for this chat (outlined).",
                "The footer says Signed out in amber. The draft and composer below are the composer's (a stub here).",
            ),
            node = busyWith { it.copy(signIn = SignIn.SignedOut) },
            arrange = { ui.openChat(SampleIds.IDLE) },
        ),
        appCase(
            "status/notice-preparing", listOf("C11"),
            listOf(
                "DESIGN §8 Runtime preparing: a quiet banner (36, radius 12): the turning arc, Sends when Codex is ready, 38% at the end edge, a 2 high blue bar under it. No button.",
            ),
            node = busyWith { it.copy(runtime = RuntimeView(stage = RuntimeStage.PREPARING, message = "Preparing Codex", progress = 0.38f)) },
            arrange = { ui.openChat(SampleIds.IDLE) },
        ),
        appCase(
            "status/notice-runtime-error", listOf("O02"),
            listOf(
                "DESIGN §8 Runtime check failed: a card: warning icon in failed red, Codex cannot run on this computer, then the node's message left to right and left-aligned even in Hebrew,",
                "then Download again (primary, download icon).",
            ),
            node = busyWith { it.copy(runtime = RuntimeView(stage = RuntimeStage.ERROR, message = CHECKSUM)) },
            arrange = { ui.openChat(SampleIds.IDLE) },
        ),
        appCase(
            "status/notice-unknown", listOf("O04"),
            listOf("A sign-in this build does not know: one neutral banner, info icon in text-3, Mike cannot tell whether Codex can run this chat. No button."),
            node = busyWith { it.copy(signIn = SignIn.Unrecognized) },
            arrange = { ui.openChat(SampleIds.IDLE) },
        ),
        appCase(
            "status/notice-not-offered", listOf("O05"),
            listOf(
                "A chat on Antigravity (ruling 12: never offered): a card with the name Antigravity in text-2 SemiBold and This engine is not available on this computer. in text-3. No button.",
            ),
            arrange = { ui.openChat(SampleIds.NO_ENGINE) },
        ),
        appCase(
            "status/notices", listOf("O01", "O02", "O04", "O05", "C11"),
            listOf(
                "Every notice at a pane's width, top to bottom: signed out (with Use Claude); signed out with Claude not ready (Sign in only); preparing 38%; runtime error;",
                "sign-in failed (the node's message, Sign in); signing in; not installed; a state not known; an engine not offered; an engine not known.",
                "Each in the 760 column, 12 apart; cards and banners line up on both edges.",
            ),
            frame = Frame.Part(DpSize(1152.dp, 1080.dp), DpSize(480.dp, 1500.dp)),
            content = {
                val idle by remember { client.chat(SampleIds.IDLE) }.collectAsState()
                val chat = idle ?: return@appCase
                val base = node.state.value
                val signedOut = base.engine(Engine.CODEX) { it.copy(signIn = SignIn.SignedOut) }
                val forms = listOf(
                    signedOut to chat,
                    signedOut.engine(Engine.CLAUDE) { it.copy(signIn = SignIn.SignedOut) } to chat,
                    base.engine(Engine.CODEX) { it.copy(runtime = RuntimeView(stage = RuntimeStage.PREPARING, progress = 0.38f)) } to chat,
                    base.engine(Engine.CODEX) { it.copy(runtime = RuntimeView(stage = RuntimeStage.ERROR, message = CHECKSUM)) } to chat,
                    base.engine(Engine.CODEX) { it.copy(signIn = SignIn.Failed("The sign-in page did not answer. Try again.")) } to chat,
                    base.engine(Engine.CODEX) { it.copy(signIn = SignIn.InProgress()) } to chat,
                    base.engine(Engine.CODEX) { it.copy(runtime = RuntimeView(stage = RuntimeStage.MISSING)) } to chat,
                    base.engine(Engine.CODEX) { it.copy(signIn = SignIn.Unknown) } to chat,
                    base to chat.copy(selection = chat.selection.copy(engine = Engine.ANTIGRAVITY)),
                    base to chat.copy(selection = chat.selection.copy(engine = Engine.UNKNOWN)),
                )
                Column(Modifier.fillMaxWidth()) {
                    for ((state, c) in forms) EngineNotice(state, c, client, ui, env)
                }
            },
        ),
    )
}
