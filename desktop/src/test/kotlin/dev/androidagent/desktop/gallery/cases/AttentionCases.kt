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

import dev.androidagent.desktop.text.Bidi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.attention.LiveAnnouncer
import dev.androidagent.desktop.attention.NotificationPlanner
import dev.androidagent.desktop.attention.TrayItem
import dev.androidagent.desktop.attention.TrayModel
import dev.androidagent.desktop.attention.TrayNotice
import dev.androidagent.desktop.attention.windowTitle
import dev.androidagent.desktop.components.Menu
import dev.androidagent.desktop.components.MenuDivider
import dev.androidagent.desktop.components.MenuEntry
import dev.androidagent.desktop.components.MenuHeader
import dev.androidagent.desktop.components.MenuItem
import dev.androidagent.desktop.components.SectionHeader
import dev.androidagent.desktop.components.ToastModel
import dev.androidagent.desktop.components.raisedSurface
import dev.androidagent.desktop.env.Notification
import dev.androidagent.desktop.env.strings
import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.Frame
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.testing.Arranged
import dev.androidagent.desktop.testing.appCase
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.NodeState
import dev.androidagent.node.UiRequest
import dev.androidagent.node.inProgress
import dev.androidagent.node.needsYou
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes

/**
 * The pictures of the window title, notifications, the tray and the live regions (task B13).
 *
 * The title bar, the tray and the system notifications are drawn by Windows (plan 2E), so the
 * sheet prints their texts as this build makes them: the window title in a bar, the tray's
 * tooltip and menu, the notifications of a run, the live regions and the first-close notice.
 * The notifications are those the planner gives when each chat of `busy()` reaches its state
 * from working, as a live run gets there, one chat at a time and then all within 5 s (merged).
 */
object AttentionCases : CaseList {
    private val sheet = Frame.Part(DpSize(1280.dp, 1000.dp), DpSize(480.dp, 2080.dp))

    override val all: List<ScreenCase> = listOf(
        appCase(
            "attention/sheet", listOf("W02", "T01", "T02", "T03", "X06"),
            listOf(
                "Window title in a chrome bar: `Mike — N need you` (Hebrew: the count in words, the line right to left).",
                "Tray: the tooltip `Mike — N need you · N working`, then the menu: Open Mike, Needs you with each chat as `title — need` oldest first, Working · N, New chat, Stop all…, Settings, Quit Mike.",
                "Notifications: raised cards, `Mike` small on top, the chat's title, one body line by kind; no buttons; a command cut with `…` at 80.",
                "The merged card says `N chats need you · …` with the titles; the first-close card says `Mike is still running in the tray`.",
                "Live regions: assertive `Approval needed in …`, `Mike asks in …`; polite `<title>: <status>` and `Opened <title>`.",
                "Hebrew: the sheet mirrors; Hebrew titles read right to left, Latin titles and commands stay left to right inside the Hebrew lines.",
            ),
            frame = sheet,
        ) { Sheet(node.state.value) },
        appCase(
            "attention/sheet-empty", listOf("W01"),
            listOf(
                "No chats: the title and the tooltip are just `Mike`.",
                "The menu: Open Mike, New chat, Settings, Quit Mike (no Stop all, no Needs you).",
                "Notifications: only the first-close notice (no chat changed); live regions: nothing to say.",
            ),
            node = SampleNodes::empty,
            frame = sheet,
        ) { Sheet(node.state.value) },
        appCase(
            "attention/toasts", listOf("X05"),
            listOf(
                "The window with a chat open; at the bottom centre of the pane two in-app toasts: the node's notice in English as it came, then `Copied` (Hebrew: הועתק).",
                "Toasts: raised, radius 12, 40 high, 13/18 text.",
            ),
            arrange = {
                ui.openChat(SampleIds.DONE)
                node.request(UiRequest.Notice("notice-1", "The queued message was sent.", chatId = SampleIds.DONE))
                ui.toast(ToastModel("copied", env.strings(ui.prefs).core.copied))
            },
        ),
        appCase(
            "attention/open-chat", listOf("X06"),
            listOf(
                "The node asked to open the approval chat: it is open in the pane, its card in the dock, its row selected.",
                "Its spoken wording (`Opened <title>`) is printed on attention/sheet.",
            ),
            arrange = { node.request(UiRequest.OpenChat("open-1", SampleIds.APPROVAL)) },
        ),
    )

    /** The bilingual headings of the sheet; it is a picture for reviewers, not an app text. */
    private fun heading(strings: MikeStrings, en: String, he: String) = if (strings.language.rtl) he else en

    /** [state] with every top-level chat that needs the user or has an outcome put back to working, as before a run got there. */
    private fun beforeRun(state: NodeState): NodeState = state.copy(
        chats = state.chats.map {
            if (it.parentChatId == null && (it.needsYou || it.status == ChatStatus.DONE || it.status == ChatStatus.FAILED)) {
                it.copy(status = ChatStatus.WORKING, unread = false, needsYou = ChatStatus.WORKING.needsYou(false), inProgress = ChatStatus.WORKING.inProgress)
            } else {
                it
            }
        },
    )

    private val kinds = listOf(
        SampleIds.APPROVAL, SampleIds.QUESTION, SampleIds.PANEL, SampleIds.LIMIT,
        SampleIds.STOP_UNCONFIRMED, SampleIds.QUEUE_HELD, SampleIds.DONE, SampleIds.FAILED,
    )

    @Composable
    private fun Arranged.Sheet(state: NodeState) {
        val strings = LocalStrings.current
        val colors = LocalMikeColors.current
        val now = SampleNodes.NOW
        val tray = remember(state, strings) { TrayModel(state, strings) }
        val notes = remember(state, strings) {
            val before = beforeRun(state)
            val singles = kinds.mapNotNull { id ->
                val chat = state.chats.firstOrNull { it.id == id } ?: return@mapNotNull null
                val after = before.copy(chats = before.chats.map { if (it.id == id) chat else it })
                NotificationPlanner(strings, env.zone).plan(before, after, emptySet(), false, now).singleOrNull()
            }
            val merged = NotificationPlanner(strings, env.zone).plan(before, state, emptySet(), false, now)
            singles + merged + listOfNotNull(TrayNotice(strings).closedToTray())
        }
        val spoken = remember(state, strings) {
            val live = LiveAnnouncer(strings)
            live.observe(beforeRun(state), now)
            val assertive = live.observe(state, now).take(2)
            val polite = live.due(now + 5_000).take(2)
            (assertive + polite).map { (if (it.assertive) "assertive" else "polite") to it.text } +
                listOfNotNull(live.opened(state, SampleIds.DONE)?.let { "polite" to it.text })
        }

        @Composable
        fun Title() {
            Section(heading(strings, "Window title", "כותרת החלון"))
            Box(
                Modifier.fillMaxWidth().height(MikeDimens.titleBar).background(colors.chrome, RoundedCornerShape(MikeDimens.radius8)).padding(horizontal = MikeDimens.space12),
                contentAlignment = Alignment.CenterStart,
            ) { Text(Bidi.safe(windowTitle(state, strings)), style = MikeType.label, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }

        @Composable
        fun Tray() {
            Section(heading(strings, "Tray", "מגש"))
            Box(Modifier.raisedSurface(RoundedCornerShape(MikeDimens.radius8)).padding(horizontal = MikeDimens.space8, vertical = MikeDimens.space4)) {
                Text(Bidi.safe(tray.tooltip), style = MikeType.caption, color = colors.text)
            }
            Box(Modifier.height(MikeDimens.space12))
            val entries: List<MenuEntry> = tray.items.map { item ->
                when (item) {
                    is TrayItem.Action -> MenuItem(item.label, onClick = {})
                    is TrayItem.Chat -> MenuItem(item.label, onClick = {})
                    is TrayItem.Header -> MenuHeader(item.label)
                    TrayItem.Separator -> MenuDivider
                }
            }
            Menu(entries, onDismiss = {})
        }

        @Composable
        fun Notes() {
            Section(heading(strings, "Notifications", "התראות"))
            if (notes.isEmpty()) {
                Text(heading(strings, "None", "אין"), style = MikeType.note, color = colors.text3)
            }
            Column(verticalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
                for (note in notes) NoteCard(note, strings)
            }
        }

        @Composable
        fun Live() {
            Section(heading(strings, "Live regions", "אזורים חיים"))
            Column(verticalArrangement = Arrangement.spacedBy(MikeDimens.space4)) {
                for ((mode, text) in spoken) {
                    Row(horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
                        Text(mode, style = MikeType.codeSm, color = if (mode == "assertive") colors.needs else colors.text3, modifier = Modifier.width(72.dp))
                        Text(Bidi.safe(text), style = MikeType.body, color = colors.text)
                    }
                }
                if (spoken.isEmpty()) Text(heading(strings, "Nothing to say", "אין מה להשמיע"), style = MikeType.note, color = colors.text3)
            }
        }

        val gutter = MikeDimens.space24
        BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth > 800.dp) {
            Row(Modifier.fillMaxSize().padding(gutter), horizontalArrangement = Arrangement.spacedBy(gutter)) {
                Column(Modifier.width(400.dp)) {
                    Title()
                    Tray()
                }
                Column(Modifier.width(380.dp)) { Notes() }
                Column(Modifier.weight(1f)) { Live() }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(MikeDimens.space16)) {
                Title()
                Tray()
                Notes()
                Live()
            }
        }
        }
    }

    @Composable
    private fun Section(text: String) {
        SectionHeader(text, Modifier.padding(top = MikeDimens.space16, bottom = MikeDimens.space4))
    }

    /** One system notification as Windows lays it out: the app's name, the title, one body line; no buttons (ruling 4 of §14). */
    @Composable
    private fun NoteCard(note: Notification, strings: MikeStrings) {
        val colors = LocalMikeColors.current
        Column(
            Modifier.fillMaxWidth().raisedSurface(RoundedCornerShape(MikeDimens.radius12)).padding(MikeDimens.space12),
            verticalArrangement = Arrangement.spacedBy(MikeDimens.space2),
        ) {
            Text(strings.core.appName, style = MikeType.caption, color = colors.text3)
            Text(Bidi.safe(note.title), style = MikeType.label, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (note.body.isNotEmpty()) Text(Bidi.safe(note.body), style = MikeType.note, color = colors.text2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
