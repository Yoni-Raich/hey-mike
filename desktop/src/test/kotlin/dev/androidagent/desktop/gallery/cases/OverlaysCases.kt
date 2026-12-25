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

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.desktop.app.Chord
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.DeleteChatDialog
import dev.androidagent.desktop.dock.LimitPlanDialog
import dev.androidagent.desktop.app.QuitDialog
import dev.androidagent.desktop.app.StopAllDialog
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.overlays.RestartToUpdateDialog
import dev.androidagent.desktop.overlays.keyMapView
import dev.androidagent.desktop.overlays.paletteView
import dev.androidagent.desktop.overlays.searchText
import dev.androidagent.desktop.testing.Arranged
import dev.androidagent.desktop.testing.appCase
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.UpdatePhase
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleSearch
import kotlinx.coroutines.runBlocking

/**
 * The pictures of the palette, the key map and the dialogs (task B12; DESIGN §4.7, §4.8, §5.4,
 * §6, §7, §8; mockups 14 and 15), each the whole window on `SampleNodes.busy()` with the chat
 * `chat-working` open behind, so the scrim and the surface sit over a real shell.
 */
object OverlaysCases : CaseList {
    /** Opens the palette with [query]; with [search], the node's answer is already in (a picture cannot wait 200 ms). */
    private fun Arranged.palette(query: String, search: Boolean = true) {
        ui.openChat(SampleIds.WORKING)
        val palette = Surface.Palette(TextFieldValue(query, TextRange(query.length)))
        ui.surface = palette
        val text = searchText(query) ?: return
        if (!search) return
        SampleSearch.install(node)
        val answer = runBlocking { node.ask(Query.SearchChats(text)) }
        paletteView(palette).hits = (answer as? QueryResult.Chats)?.hits.orEmpty()
        paletteView(palette).hitsFor = text
    }

    private fun Arranged.dialog(kind: dev.androidagent.desktop.app.DialogKind) {
        ui.openChat(SampleIds.WORKING)
        ui.surface = Surface.Dialog(kind)
    }

    override val all: List<ScreenCase> = listOf(
        appCase(
            "overlays/palette-empty", listOf("Q01"),
            listOf(
                "640 wide (less 16 from each edge when narrow), its top at 12 % of the window, raised, radius 16, over the scrim.",
                "The field 48 high with the search icon and `Search chats and actions`, `Esc` at the end; a line under it.",
                "Groups `NEEDS YOU` (needs colour), `CHATS`, `ACTIONS` in that order, five rows each and a `Show all (n)` row in accent.",
                "The first row tinted, with `Enter · Ctrl Enter new pane` at its end; other chat rows end in their folder or time; actions end in their key.",
                "Footer: `↑↓ move`, `Enter open`, `Ctrl Enter new pane`, `> actions only`, 12 text-3.",
            ),
            arrange = { palette("") },
        ),
        appCase(
            "overlays/palette-query", listOf("Q01"),
            listOf(
                "Query `the`: titles that start with it first, then a word, then inside a word; the letters in bold.",
                "A chat matched only in a message shows its matching line under the title, the match in bold text colour.",
                "Actions whose name holds `the` (`Copy the last reply`) with their keys.",
            ),
            arrange = { palette("the") },
        ),
        appCase(
            "overlays/palette-hebrew-query", listOf("Q01"),
            listOf("Query `טיול`: the Hebrew title found, right to left, the match in bold; one row only."),
            arrange = { palette("טיול") },
        ),
        appCase(
            "overlays/palette-searching", listOf("Q01"),
            listOf("Query `garden` before the node answered: the title matches show, and `Searching messages…` sits at the footer's end."),
            arrange = { palette("garden", search = false) },
        ),
        appCase(
            "overlays/palette-actions", listOf("Q02"),
            listOf("`>`: only `ACTIONS`, every one, not cut; each with its icon and its key at the end; the list scrolls inside the palette."),
            arrange = { palette(">") },
        ),
        appCase(
            "overlays/palette-no-result", listOf("Q01"),
            listOf("Nothing matches: `Nothing matches` and the hint about `>` centred in the palette; the footer stays."),
            arrange = { palette("qqzx") },
        ),
        appCase(
            "overlays/key-map", listOf("Q03"),
            listOf(
                "Centred, 1080 at most, raised, radius 16; `Keyboard` title-lg, the filter (240) with the focus, the close button.",
                "Four columns when wide (Global, Chat, Cards, List; 36 apart), two at 640; rows 28 high, the name and its key at the end.",
                "Grouped rows: `Ctrl PgDn / PgUp`, `Ctrl 1…9`, `1…9`, `Esc Esc`.",
                "Footer: the note about physical keys and `Change keys in Settings`.",
            ),
            arrange = {
                ui.openChat(SampleIds.WORKING)
                ui.surface = Surface.KeyMapSheet
            },
        ),
        appCase(
            "overlays/key-map-filtered", listOf("Q03"),
            listOf("Filter `chat`: only rows whose name holds it; `New chat` rebound to F9 shows `Changed` and its key in accent."),
            arrange = {
                ui.openChat(SampleIds.WORKING)
                ui.keyMap = ui.keyMap.rebind(Command.NEW_CHAT, Chord(Key.F9))
                keyMapView(ui).filter = TextFieldValue("chat", TextRange(4))
                ui.surface = Surface.KeyMapSheet
            },
        ),
        appCase(
            "overlays/stop-all", listOf("X01"),
            listOf(
                "440 wide, centred, `Stop N working chats?` title-lg, `Steps that already ran are not undone.`",
                "`Cancel` filled and focused, then `Stop all` in failed outline at the end edge.",
            ),
            arrange = { dialog(StopAllDialog) },
        ),
        appCase(
            "overlays/delete", listOf("X02"),
            listOf(
                "`Delete \"תכנון טיול משפחתי לצפון\"?`: the Hebrew title right to left inside the English sentence, which reads left to right.",
                "`This removes the chat, its messages and the files in its workspace from this computer. A project folder stays.`; `Cancel` focused, `Delete` in failed outline.",
            ),
            arrange = { dialog(DeleteChatDialog(SampleIds.QUESTION)) },
        ),
        appCase(
            "overlays/limit-plan", listOf("X02"),
            listOf(
                "`When this chat hits a usage limit`, `Now on Codex · personal`, `Codex · work` and `Claude` as checkboxes with `Has usage` at the end.",
                "`Continue when usage resets` with its sentence; `Cancel` then `Save`, filled and focused.",
            ),
            arrange = { dialog(LimitPlanDialog(SampleIds.LIMIT)) },
        ),
        appCase(
            "overlays/quit", listOf("X03"),
            listOf("`Quit Mike?`, the number of working chats and that quitting stops them, the steps sentence; `Cancel` focused, `Stop all and quit`."),
            arrange = { dialog(QuitDialog) },
        ),
        appCase(
            "overlays/restart", listOf("X04"),
            listOf("`Restart to update?`, `Mike 2.5.0 is ready to install.`, the working count; `Later` focused, `Restart`."),
            arrange = {
                node.setState { it.copy(update = it.update.copy(phase = UpdatePhase.READY, version = "2.5.0")) }
                dialog(RestartToUpdateDialog)
            },
        ),
    )
}
