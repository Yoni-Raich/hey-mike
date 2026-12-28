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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.androidagent.node.SharedThread
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.KeyCap
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.ScrollArea
import dev.androidagent.desktop.components.SecondaryButton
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
import dev.androidagent.desktop.theme.MikeIcon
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
 * The chat list (DESIGN §4.1), drawn as the phone's side panel: the heading (what is shown, how
 * many, the list menu), the search button that opens the palette, the New chat card, `2 more need
 * you in other filters`, and the sections of [sections] with their rows ([ChatRow]); or, with no
 * chat at all, the empty list. The filter is chosen in the [Rail] beside it. The shell gives it the list region, docked or in the drawer, above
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
        ListHeader(node, ui)
        SearchButton(ui)
        NewChatCard(ui, actions)
        if (node.chats.isEmpty() && node.sharedProjects.isEmpty() && node.recentFolders.isEmpty() && ui.listView.filter == ListFilter.All) {
            EmptyList(ui, actions, Modifier.weight(1f))
            return@Column
        }
        val view = ui.listView
        val now by rememberNow(env, ticking = node.chats.any { it.inProgress }, newest = node.chats.maxOfOrNull { it.lastActivityAt })
        val formats = remember(env.zone) { Formats(env.zone) }
        val byProject = view.filter.byProject
        val drawn = if (byProject) {
            projectSections(node.chats, view.filter, view.closedProjects, view.openProjects, ui.prefs.showHelpers, ui.list.expandedHelpers, node.sharedProjects, node.recentFolders)
        } else {
            sections(node.chats, now, env.zone, view.filter, ui.prefs.groupProjects(node.chats), ui.prefs.showHelpers, ui.list.expandedHelpers)
        }
        // Another view has other sections: no row is held at a place it had there.
        val lastPlaces = remember(view.filter) { arrayOf<Map<String, RowPlace>>(emptyMap()) }
        val held = view.hovered ?: ui.list.focusedChatId
        val shown = if (held != null) holdInPlace(drawn, held, lastPlaces[0][held]) else drawn
        SideEffect { lastPlaces[0] = shown.places() }
        val order = shown.rowIds()
        val reduced = LocalReducedMotion.current

        MoreNeedYou(needsOutside(node.chats, view.filter))
        ScrollArea(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(start = MikeDimens.space8, end = MikeDimens.space8, bottom = MikeDimens.space8)) {
                if (byProject && drawn.none { it.key is SectionKey.Folder }) NoProjects(view.filter, ui)
                if (view.filter == ListFilter.Pinned) {
                    val projects = node.sharedProjects.filter { it.pinned }
                    val threads = node.sharedProjects.flatMap { it.threads }.filter { it.pinned }
                    if (projects.isNotEmpty()) {
                        ListHeading(strings.list.projects, Modifier.padding(MikeDimens.space8), color = colors.text3, count = projects.size)
                        for (project in projects) {
                            QuietButton(Bidi.auto(project.name), onClick = {
                                view.closedProjects = view.closedProjects - "folder:${project.listKey}"
                                view.filter = ListFilter.Project(project.listKey)
                            }, icon = MikeIcons.folder, modifier = Modifier.testTag("phone-project:${project.id}"))
                        }
                    }
                    if (threads.isNotEmpty()) ListHeading("Pinned conversations", Modifier.padding(MikeDimens.space8), color = colors.text3, count = threads.size)
                    for (thread in threads.sortedByDescending { it.updatedAt }) key(thread.id) { NativeChatRow(thread, env) }
                    if (drawn.isEmpty() && projects.isEmpty() && threads.isEmpty()) {
                        Text("No pins yet. To see phone pins, enable Projects and pinned chats for this PC on your phone.",
                            Modifier.padding(MikeDimens.space12), style = MikeType.caption, color = colors.text2)
                    }
                }
                // One loop over headers and rows, each keyed, so a row that changes section keeps its state and slides.
                for (item in listItems(shown, view.openProjects)) {
                    key(item.key) {
                        when (item) {
                            is ListItem.Project -> ProjectHeader(item.section, sectionTitle(item.section.key, strings), view, actions)
                            is ListItem.More -> ProjectMore(item.section, view)
                            is ListItem.Header -> ListHeading(
                                sectionTitle(item.section.key, strings),
                                Modifier
                                    .testTag(ListTags.section(item.section.key.id))
                                    .padding(top = MikeDimens.space16, bottom = MikeDimens.space4, start = MikeDimens.space8, end = MikeDimens.space8),
                                color = when (item.section.key) {
                                    SectionKey.NeedsYou -> colors.needs
                                    SectionKey.Working -> colors.working
                                    else -> null
                                },
                                count = item.section.count.takeIf { item.section.key.counted },
                            )
                            is ListItem.Native -> NativeChatRow(item.thread, env)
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
 * ([Surface.ProjectsMenu]: one entry per folder with its count, and `General chats`) beside its rail button. The shell calls it whenever any surface is open; it draws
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
fun listedChats(node: NodeState, ui: AppState): List<ChatSummary> {
    val view = ui.listView
    val drawn = if (view.filter.byProject) projectSections(node.chats, view.filter, view.closedProjects, view.openProjects, shared = node.sharedProjects, recent = node.recentFolders)
    else sections(node.chats, 0L, ZoneOffset.UTC, view.filter, ui.prefs.groupProjects(node.chats), showHelpers = false)
    return drawn.flatMap { section -> section.rows.map { it.chat } }
}

/** One thing the list's column draws: a section's header or a row. */
private sealed interface ListItem {
    val key: String

    class Header(val section: ListSection) : ListItem {
        override val key = "section:" + section.key.id
    }

    /** A project's header in the projects view, and the button under its chats. */
    class Project(val section: ListSection) : ListItem {
        override val key = "project:" + section.key.id
    }

    class More(val section: ListSection) : ListItem {
        override val key = "more:" + section.key.id
    }

    class Native(val thread: SharedThread) : ListItem {
        override val key = "native:" + thread.id
    }

    class Row(val row: ListRow) : ListItem {
        override val key = "row:" + row.chat.id
    }
}

private fun listItems(sections: List<ListSection>, open: Set<String> = emptySet()): List<ListItem> =
    sections.flatMap { section ->
        val rows = buildList<ListItem> {
            var i = 0
            for (row in section.rows) {
                if (row.depth == 0 && !row.chat.needsYou && !row.chat.inProgress) {
                    while (i < section.native.size && section.native[i].updatedAt > row.chat.lastActivityAt) add(ListItem.Native(section.native[i++]))
                }
                add(ListItem.Row(row))
            }
            while (i < section.native.size) add(ListItem.Native(section.native[i++]))
        }
        when {
            section.total == null -> listOf(ListItem.Header(section)) + rows
            section.collapsed || section.total <= CHATS_PER_PROJECT || (section.key.id !in open && section.rows.count { it.depth == 0 } + section.native.size >= section.total) -> listOf(ListItem.Project(section)) + rows
            else -> listOf(ListItem.Project(section)) + rows + ListItem.More(section)
        }
    }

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

/** The heading: what the list shows, in the phone's serif, the number of chats under it, and the list menu button. */
@Composable
private fun ListHeader(node: NodeState, ui: AppState) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val s = strings.list
    val filter = ui.listView.filter
    val count = remember(node.chats, node.sharedProjects, filter) {
        node.chats.count { it.parentChatId == null && filter.accepts(it) } + node.sharedProjects.sumOf { project ->
            when (filter) {
                ListFilter.Pinned -> project.threads.count { it.pinned }
                ListFilter.Projects -> project.threads.size
                ListFilter.ThisPc -> if (project.onThisPc) project.threads.size else 0
                is ListFilter.Project -> if (filter.path == project.listKey) project.threads.size else 0
                else -> 0
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(start = MikeDimens.space16, end = MikeDimens.space8, top = MikeDimens.space12, bottom = MikeDimens.space12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                when (filter) {
                    ListFilter.All -> s.everything
                    ListFilter.Pinned -> strings.core.pinned
                    ListFilter.Projects -> s.projects
                    ListFilter.ThisPc -> s.thisPc
                    is ListFilter.Project -> Bidi.auto(projectName(filter, strings))
                },
                modifier = Modifier.testTag(ListTags.heading).semantics { heading() },
                style = MikeType.listHeading,
                color = colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (filter == ListFilter.Pinned) {
                    val pinned = node.sharedProjects.count { it.pinned }
                    if (pinned == 0) s.pinnedChats(count)
                    else (if (pinned == 1) "1 project" else "$pinned projects") + " · " + s.chats(count)
                } else s.chats(count),
                modifier = Modifier.testTag(ListTags.summary),
                style = MikeType.caption,
                color = colors.text3,
                maxLines = 1,
            )
        }
        IconButton(
            MikeIcons.more,
            label = s.listMenu,
            onClick = { ui.open(Surface.ListMenu) },
            modifier = Modifier.overlayAnchor(ListTags.listMenuButton),
            selected = ui.surface == Surface.ListMenu,
        )
    }
}

/** The New chat card (42), filled with `primary` as on the phone, with its key. */
@Composable
private fun NewChatCard(ui: AppState, actions: ListActions) {
    val colors = LocalMikeColors.current
    val label = LocalStrings.current.core.newChat
    val shape = RoundedCornerShape(CARD_RADIUS)
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Row(
        Modifier
            .padding(start = MikeDimens.space8, end = MikeDimens.space8, bottom = MikeDimens.space4)
            .fillMaxWidth()
            .height(MikeDimens.newChatCard)
            .focusRing(shape)
            .hoverable(source)
            .clickable(source, indication = null, role = Role.Button, onClick = actions::newChat)
            .semantics { contentDescription = label }
            .testTag(ListTags.newChat)
            .background(if (hovered) colors.primary.copy(alpha = HOVER_ALPHA) else colors.primary, shape)
            .padding(horizontal = MikeDimens.space12),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8 + MikeDimens.space2),
    ) {
        MikeIcon(MikeIcons.compose, contentDescription = null, tint = colors.sidebar, onFill = true, modifier = Modifier.size(MikeDimens.iconButton))
        Text(label, Modifier.weight(1f), style = MikeType.listTitle.copy(fontWeight = FontWeight.SemiBold), color = colors.sidebar, maxLines = 1)
        KeyCap(keys(ui, Command.NEW_CHAT), inButton = true, color = colors.sidebar)
    }
}

/** A section's heading as the phone draws it: small upper-case mono letters, and the count of a section that has one. */
@Composable
private fun ListHeading(text: String, modifier: Modifier, color: Color?, count: Int?) {
    val ink = color ?: LocalMikeColors.current.text3
    Row(
        modifier.semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText),
    ) {
        Text(Bidi.auto(MikeType.overlineText(text)), Modifier.weight(1f, fill = false), style = MikeType.listSection, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count != null) Text(count.toString(), style = MikeType.listSection, color = ink)
    }
}

/** A project's header: a button that hides or shows its chats, with its count, and a new chat in its folder. */
@Composable
private fun ProjectHeader(section: ListSection, title: String, view: ListView, actions: ListActions) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.list
    val id = section.key.id
    val shape = RoundedCornerShape(MikeDimens.radius12)
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Row(Modifier.fillMaxWidth().padding(top = MikeDimens.space8), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .height(MikeDimens.searchButton)
                .focusRing(shape)
                .hoverable(source)
                .clickable(source, indication = null, role = Role.Button, onClickLabel = if (section.collapsed) s.openProject else s.closeProject) {
                    view.closedProjects = if (section.collapsed) view.closedProjects - id else view.closedProjects + id
                }
                .semantics(mergeDescendants = true) { heading(); stateDescription = if (section.collapsed) s.openProject else s.closeProject }
                .testTag(ListTags.projectToggle(id))
                .background(if (hovered) colors.hover else Color.Transparent, shape)
                .padding(horizontal = MikeDimens.space8),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText),
        ) {
            MikeIcon(if (section.collapsed) MikeIcons.chevronEnd else MikeIcons.expand, contentDescription = null, tint = colors.text3, modifier = Modifier.size(MikeDimens.iconRow))
            Text(Bidi.auto(title), Modifier.weight(1f, fill = false), style = MikeType.listTitle.copy(fontWeight = FontWeight.SemiBold), color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (section.pinnedProject) MikeIcon(MikeIcons.pin, contentDescription = "Pinned project", tint = colors.text2, modifier = Modifier.size(MikeDimens.iconRow))
            Text(section.count.toString(), style = MikeType.caption, color = colors.text3)
        }
        section.folder?.let { path ->
            IconButton(MikeIcons.add, label = s.newChatIn(Bidi.auto(title)), onClick = { actions.newChatIn(path) }, modifier = Modifier.testTag(ListTags.projectNewChat(id)))
        }
    }
}

@Composable
private fun NativeChatRow(thread: SharedThread, env: AppEnvironment) {
    val colors = LocalMikeColors.current
    var sent by remember(thread.id) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(sent) { if (sent != null) { kotlinx.coroutines.delay(10_000); sent = null } }
    val shape = RoundedCornerShape(MikeDimens.radius12)
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Column(
        Modifier.fillMaxWidth()
            .focusRing(shape)
            .hoverable(source)
            .clickable(source, indication = null, role = Role.Button) {
                sent = env.requestPhoneChat?.invoke(thread.id) == true
            }
            .testTag("phone-thread:${thread.id}")
            .background(if (hovered) colors.hover else Color.Transparent, shape)
            .padding(MikeDimens.space12),
    ) {
        Text(Bidi.auto(thread.title.ifBlank { "Untitled" }), color = colors.text, style = MikeType.listTitle,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(when (sent) {
            true -> "Open Mike on your phone to confirm"
            false -> "Reconnect your phone and try again"
            null -> (if (thread.engine == "CLAUDE") "Claude" else "Codex") + " · Open via phone"
        }, style = MikeType.caption, color = colors.text2)
    }
}

/** Under a project with more chats than it draws: `Show all 24`, then `Show fewer`. */
@Composable
private fun ProjectMore(section: ListSection, view: ListView) {
    val s = LocalStrings.current.list
    val id = section.key.id
    val open = id in view.openProjects
    QuietButton(
        if (open) s.showFewer else s.showAll(section.count),
        onClick = { view.openProjects = if (open) view.openProjects - id else view.openProjects + id },
        modifier = Modifier.testTag(ListTags.projectMore(id)),
    )
}

/** No chat has a project: what to do about it, above the general chats. */
@Composable
private fun NoProjects(filter: ListFilter, ui: AppState) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val s = strings.list
    val here = filter == ListFilter.ThisPc
    Column(
        Modifier.fillMaxWidth().testTag(ListTags.noProjects).padding(horizontal = MikeDimens.space8, vertical = MikeDimens.space12),
        verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        Text(if (here) s.noPcProjects else s.noProjectsYet, style = MikeType.listTitle.copy(fontWeight = FontWeight.SemiBold), color = colors.text)
        Text(if (here) s.noPcProjectsBody else s.noProjectsBody, style = MikeType.caption, color = colors.text2)
        SecondaryButton(
            strings.core.openFolder, onClick = { ui.offer(Command.NEW_CHAT_IN_FOLDER) },
            modifier = Modifier.testTag(ListTags.noProjectsOpenFolder), icon = MikeIcons.folder, small = true,
        )
    }
}

/** The field-shaped button under the header (36): `Search chats and actions` and its key; it opens the palette. */
@Composable
private fun SearchButton(ui: AppState) {
    val colors = LocalMikeColors.current
    val label = LocalStrings.current.list.searchChatsAndActions
    val shape = RoundedCornerShape(MikeDimens.radius12)
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Row(
        Modifier
            .padding(start = MikeDimens.space8, end = MikeDimens.space8, bottom = MikeDimens.space8)
            .fillMaxWidth()
            .height(MikeDimens.searchButton)
            .focusRing(shape)
            .hoverable(source)
            .clickable(source, indication = null, role = Role.Button) { ui.open(Surface.Palette()) }
            .semantics { contentDescription = label }
            .testTag(ListTags.search)
            .background(colors.tint, shape)
            .background(if (hovered) colors.tint else Color.Transparent, shape)
            .padding(start = MikeDimens.fieldPadding, end = MikeDimens.space8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        MikeIcon(MikeIcons.search, contentDescription = null, tint = colors.text3, modifier = Modifier.size(MikeDimens.iconRow))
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

private val CARD_RADIUS = 13.dp
private const val HOVER_ALPHA = 0.9f
private const val TICK = 1_000L
private const val IDLE_TICK = 60_000L
