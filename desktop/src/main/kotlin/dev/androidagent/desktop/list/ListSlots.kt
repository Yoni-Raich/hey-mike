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

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.KeyCap
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.ScrollArea
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.components.SectionHeader
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.components.overlayAnchor
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalReducedMotion
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.NodeState
import kotlinx.coroutines.delay
import java.time.ZoneOffset

/*
 * The slots of this group (task A7, filled by task B1). Each signature is fixed: the shell calls
 * it. `act` in the brief is the three parameters `client`, `ui`, `env`.
 */

/**
 * The chat list (DESIGN §4.1, mockup 04): the header (orb, `Mike`, New chat, the list menu), the
 * search button that opens the palette, the filter chips with `2 more need you in other
 * filters`, and the sections of [sections] with their rows ([ChatRow]); or, with no chat at all,
 * the empty list. The shell gives it the list region, docked or in the drawer, above
 * [dev.androidagent.desktop.status.ListFooter]. Root tag [ListTags.chatList].
 *
 * The row under the pointer or with the focus is held in its place ([holdInPlace]); the others
 * slide to theirs in `MikeMotion.rowMove`, none under reduced motion.
 */
@Composable
fun ChatList(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val strings = LocalStrings.current
    val colors = LocalMikeColors.current
    val actions = remember(client, ui, env) { ListActions(client, ui, env) }
    Column(modifier.fillMaxSize().testTag(ListTags.chatList)) {
        ListHeader(node, ui, actions)
        SearchButton(ui)
        if (node.chats.isEmpty()) {
            EmptyList(ui, actions, Modifier.weight(1f))
            return@Column
        }
        val view = ui.listView
        val now by rememberNow(env, ticking = node.chats.any { it.inProgress }, newest = node.chats.maxOfOrNull { it.lastActivityAt })
        val formats = remember(env.zone) { Formats(env.zone) }
        val drawn = sections(node.chats, now, env.zone, view.filter, ui.prefs.groupProjects(node.chats), ui.prefs.showHelpers, ui.list.expandedHelpers)
        val lastPlaces = remember { arrayOf<Map<String, RowPlace>>(emptyMap()) }
        val held = view.hovered ?: ui.list.focusedChatId
        val shown = if (held != null) holdInPlace(drawn, held, lastPlaces[0][held]) else drawn
        SideEffect { lastPlaces[0] = shown.places() }
        val order = shown.rowIds()
        val reduced = LocalReducedMotion.current

        FilterChips(ui)
        MoreNeedYou(needsOutside(node.chats, view.filter))
        ScrollArea(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(start = MikeDimens.space8, end = MikeDimens.space8, bottom = MikeDimens.space8)) {
                // One loop over headers and rows, each keyed, so a row that changes section keeps its state and slides.
                for (item in listItems(shown)) {
                    key(item.key) {
                        when (item) {
                            is ListItem.Header -> SectionHeader(
                                sectionTitle(item.section.key, strings),
                                Modifier
                                    .testTag(ListTags.section(item.section.key.id))
                                    .padding(top = MikeDimens.space8 + MikeDimens.space2, start = MikeDimens.space8, end = MikeDimens.space8),
                                color = when (item.section.key) {
                                    SectionKey.NeedsYou -> colors.needs
                                    SectionKey.Working -> colors.working
                                    else -> null
                                },
                                count = item.section.count.takeIf { item.section.key.counted },
                            )
                            is ListItem.Row -> ChatRow(
                                row = item.row,
                                model = rowModel(item.row.chat, now, strings, formats),
                                ui = ui,
                                actions = actions,
                                order = { order },
                                animate = !reduced && item.row.chat.id != held,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The list's surfaces, drawn through the overlay layer: the row menu ([Surface.RowMenu]) beside
 * its row, the list menu ([Surface.ListMenu]) under its button, and the projects menu
 * ([Surface.ProjectsMenu]: one entry per folder with its count, and `General chats`) under its chip. The shell calls it whenever any surface is open; it draws
 * only its own.
 */
@Composable
fun ListSurfaces(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val open = ui.surface
    val mine = open is Surface.RowMenu || open == Surface.ListMenu || open == Surface.ProjectsMenu
    if (!mine) return
    val actions = remember(client, ui, env) { ListActions(client, ui, env) }
    Box(modifier.testTag(ListTags.listSurfaces)) {
        ListMenus(node, ui, actions)
    }
}

/**
 * The top-level chats in the order the list draws them (DESIGN §4.1), with the list's filter and
 * grouping: Needs you, oldest request first; Working, most recently started first; Pinned by pin
 * order; then the rest, latest activity first (by project: folder by folder, then the general
 * chats). Helpers are not listed. The shell uses it for Ctrl+1…9, Ctrl+PageDown and Ctrl+PageUp.
 *
 * The time sections only cut this order, so any day gives it: it is worked out at the epoch.
 */
fun listedChats(node: NodeState, ui: AppState): List<ChatSummary> =
    sections(node.chats, 0L, ZoneOffset.UTC, ui.listView.filter, ui.prefs.groupProjects(node.chats), showHelpers = false)
        .flatMap { section -> section.rows.map { it.chat } }

/** One thing the list's column draws: a section's header or a row. */
private sealed interface ListItem {
    val key: String

    class Header(val section: ListSection) : ListItem {
        override val key = "section:" + section.key.id
    }

    class Row(val row: ListRow) : ListItem {
        override val key = "row:" + row.chat.id
    }
}

private fun listItems(sections: List<ListSection>): List<ListItem> =
    sections.flatMap { section -> listOf(ListItem.Header(section)) + section.rows.map { ListItem.Row(it) } }

/** Needs you, Working and the project sections show their count (mockup 04); the time sections do not. */
private val SectionKey.counted: Boolean
    get() = this == SectionKey.NeedsYou || this == SectionKey.Working || this is SectionKey.Folder || this == SectionKey.General

private fun sectionTitle(key: SectionKey, strings: MikeStrings): String = when (key) {
    SectionKey.NeedsYou -> strings.core.needsYou
    SectionKey.Working -> strings.core.working
    SectionKey.Pinned -> strings.core.pinned
    SectionKey.Today -> strings.core.today
    SectionKey.Yesterday -> strings.core.yesterday
    SectionKey.ThisWeek -> strings.core.thisWeek
    SectionKey.Earlier -> strings.core.earlier
    is SectionKey.Folder -> key.name
    SectionKey.General -> strings.list.generalChats
}

/**
 * The time rows read, from `AppEnvironment.clock`. It moves each second while a run goes (the elapsed times) and
 * each minute otherwise, so "5m" and "Today" stay true in a window left open for days; a chat that changes
 * ([newest]) reads it again at once.
 */
@Composable
private fun rememberNow(env: AppEnvironment, ticking: Boolean, newest: Long?): State<Long> {
    val now = remember { mutableLongStateOf(env.clock()) }
    LaunchedEffect(ticking, newest) {
        now.longValue = env.clock()
        while (true) {
            delay(if (ticking) TICK else IDLE_TICK)
            now.longValue = env.clock()
        }
    }
    return now
}

/** The header (52): the orb tinted by the most urgent chat, `Mike`, New chat, and the list menu button. */
@Composable
private fun ListHeader(node: NodeState, ui: AppState, actions: ListActions) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val tone = when {
        node.chats.any { it.needsYou } -> colors.needs
        node.chats.any { it.inProgress } -> colors.working
        else -> colors.accent
    }
    Row(
        Modifier.fillMaxWidth().height(MikeDimens.listHeader).padding(start = MikeDimens.space12, end = MikeDimens.space8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8 + MikeDimens.space2),
    ) {
        ListOrb(MikeDimens.space40, tone)
        Text(strings.core.appName, style = MikeType.titleLg, color = colors.text, maxLines = 1)
        Spacer(Modifier.weight(1f))
        IconButton(
            MikeIcons.newChat,
            label = strings.core.newChat,
            onClick = actions::newChat,
            modifier = Modifier.testTag(ListTags.newChat),
            key = keys(ui, Command.NEW_CHAT),
        )
        IconButton(
            MikeIcons.more,
            label = strings.list.listMenu,
            onClick = { ui.open(Surface.ListMenu) },
            modifier = Modifier.overlayAnchor(ListTags.listMenuButton),
            selected = ui.surface == Surface.ListMenu,
        )
    }
}

/** The field-shaped button under the header (36): `Search chats and actions` and its key; it opens the palette. */
@Composable
private fun SearchButton(ui: AppState) {
    val colors = LocalMikeColors.current
    val label = LocalStrings.current.list.searchChatsAndActions
    val shape = RoundedCornerShape(MikeDimens.searchButtonRadius)
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Row(
        Modifier
            .padding(start = MikeDimens.space12, end = MikeDimens.space12, bottom = MikeDimens.space8 + MikeDimens.space2)
            .fillMaxWidth()
            .height(MikeDimens.searchButton)
            .focusRing(shape)
            .hoverable(source)
            .clickable(source, indication = null, role = Role.Button) { ui.open(Surface.Palette()) }
            .semantics { contentDescription = label }
            .testTag(ListTags.search)
            .background(colors.tint, shape)
            .background(if (hovered) colors.tint else androidx.compose.ui.graphics.Color.Transparent, shape)
            .padding(start = MikeDimens.fieldPadding, end = MikeDimens.space8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        Icon(MikeIcons.search, contentDescription = null, tint = colors.text3, modifier = Modifier.size(MikeDimens.iconRow))
        Text(
            Bidi.auto(label),
            modifier = Modifier.weight(1f),
            style = MikeType.label.copy(fontWeight = FontWeight.Normal),
            color = colors.text3,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        KeyCap(keys(ui, Command.PALETTE))
    }
}

/** No chat at all (mockup 04-D): `No chats yet`, a line, New chat and Open folder. */
@Composable
private fun EmptyList(ui: AppState, actions: ListActions, modifier: Modifier) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    Box(modifier.fillMaxWidth().testTag(ListTags.empty), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(horizontal = MikeDimens.space20),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        ) {
            Text(strings.list.noChatsYet, style = MikeType.title, color = colors.text, textAlign = TextAlign.Center)
            Text(
                strings.list.emptyBody,
                style = MikeType.label.copy(fontWeight = FontWeight.Normal),
                color = colors.text2,
                textAlign = TextAlign.Center,
            )
            // The docked list sits beside the same two actions on the welcome screen.
            if (!ui.drawerOpen && ui.panes.isEmpty()) return@Column
            Row(Modifier.padding(top = MikeDimens.space8), horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
                PrimaryButton(
                    strings.core.newChat,
                    onClick = actions::newChat,
                    modifier = Modifier.testTag(ListTags.emptyNewChat),
                    icon = MikeIcons.add,
                    small = true,
                )
                SecondaryButton(
                    strings.core.openFolder,
                    onClick = { ui.offer(Command.NEW_CHAT_IN_FOLDER) },
                    modifier = Modifier.testTag(ListTags.emptyOpenFolder),
                    icon = MikeIcons.folder,
                    small = true,
                )
            }
        }
    }
}

/** The chord of [command] as a key cap shows it (`Ctrl K`), from the user's keys. */
private fun keys(ui: AppState, command: Command): String = ui.keyMap.chord(command).label

private const val TICK = 1_000L
private const val IDLE_TICK = 60_000L
