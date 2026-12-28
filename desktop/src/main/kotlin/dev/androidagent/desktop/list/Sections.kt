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

import dev.androidagent.node.ChatSummary
import dev.androidagent.node.SharedProject
import dev.androidagent.node.SharedThread
import dev.androidagent.node.RecentFolder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Stable filter key only. Local folders always take priority over phone labels. */
internal val ChatSummary.listProjectKey: String?
    get() = folder?.path ?: phoneProjectId?.let { "phone:$it/$phoneProjectName" }
internal val ChatSummary.listProjectName: String? get() = folder?.name ?: phoneProjectName
internal val ChatSummary.listPinned: Boolean get() = pinned || phonePinned

internal fun dev.androidagent.desktop.env.UiPrefs.groupProjects(chats: List<ChatSummary>) =
    groupByProject || (!preferDates && chats.any { it.phoneProjectId != null && it.folder == null })

/** Which chats the list shows: the filter chips (DESIGN §4.1). */
sealed interface ListFilter {
    /** Every chat. */
    data object All : ListFilter

    /** Pinned chats. */
    data object Pinned : ListFilter

    /** Every chat under its project ([projectSections]). */
    data object Projects : ListFilter

    /** This computer's projects: the chats that work in a folder here, under it, and what runs here now. */
    data object ThisPc : ListFilter

    /** The chats of the project folder at [path]; a null [path] is the general chats (no folder). */
    data class Project(val path: String?) : ListFilter

    /** Whether [chat] passes this filter. Helpers pass with their parent: call it on top-level chats. */
    fun accepts(chat: ChatSummary): Boolean = when (this) {
        All -> true
        Pinned -> chat.listPinned
        Projects -> true
        // A chat does not say which device it began on. Its folder is on this computer, and so is its run.
        ThisPc -> chat.folder != null || chat.phoneProjectHere || chat.inProgress || (chat.needsYou && chat.phoneProjectId == null)
        is Project -> chat.listProjectKey == path
    }
}

/** The list is drawn project by project, each with its own header to close and open. */
internal val ListFilter.byProject: Boolean get() = this == ListFilter.Projects || this == ListFilter.ThisPc ||
    (this is ListFilter.Project && path?.startsWith("phone:") == true)

internal val SharedProject.listKey get() = "phone:$id/$name"

/** What a section of the list is. Its words come from the strings; a folder's from the node. */
sealed interface SectionKey {
    /** A stable id, for the section header's tag. */
    val id: String

    data object NeedsYou : SectionKey { override val id = "needsYou" }
    data object Working : SectionKey { override val id = "working" }
    data object Pinned : SectionKey { override val id = "pinned" }
    data object Today : SectionKey { override val id = "today" }
    data object Yesterday : SectionKey { override val id = "yesterday" }
    data object ThisWeek : SectionKey { override val id = "thisWeek" }
    data object Earlier : SectionKey { override val id = "earlier" }

    /** One project folder, grouping by project; [name] is the node's. */
    data class Folder(val path: String, val name: String) : SectionKey { override val id = "folder:$path" }

    /** The chats with no folder, grouping by project: `General chats`, last. */
    data object General : SectionKey { override val id = "general" }
}

/** One row of the list: a chat, and its depth (0, or 1 for a helper nested under its parent). */
data class ListRow(val chat: ChatSummary, val depth: Int = 0)

/** One section: its [key] and its [rows], helpers right after their parent. */
data class ListSection(
    val key: SectionKey,
    val rows: List<ListRow>,
    /** Every top-level chat of a project, also the ones not drawn; null when all of them are in [rows]. */
    val total: Int? = null,
    /** The user closed this project: only its header is drawn. */
    val collapsed: Boolean = false,
    /** Where a new chat of this project works; null when it is no folder of this computer, or the folder is gone. */
    val folder: String? = null,
    val native: List<SharedThread> = emptyList(),
    val pinnedProject: Boolean = false,
) {
    /** The number shown beside the header: top-level chats only, as the window title counts them. */
    val count: Int get() = total ?: rows.count { it.depth == 0 }
}

/** How many chats of a project are drawn before `Show all`, as on the phone. */
const val CHATS_PER_PROJECT = 5

/**
 * The sections of the list, in the design's order (DESIGN §4.1): Needs you (oldest request
 * first), Working (most recently started first), Pinned (by `pinOrder`), then Today, Yesterday,
 * This week and Earlier (latest activity first), each split at local midnight of [zone] on the
 * day of [now]. With [byProject], the time sections become one section per folder (the folder
 * with the latest activity first) and `General chats` last; Needs you, Working and Pinned stay on
 * top.
 *
 * - Each chat appears once: the first section that takes it wins, so a need wins over a pin.
 * - A section is decided by `needsYou`, `inProgress` and `pinned` only, never by `status`: the
 *   node decides the first two (constraints).
 * - Empty sections are not in the result.
 * - [filter] keeps the top-level chats it accepts, in every section; see [needsOutside] for the
 *   needy chats it hides.
 * - A helper (`parentChatId` set) is never a row of its own: with [showHelpers], or when its
 *   parent is in [expanded], it follows its parent at depth 1, oldest first. Its need is already
 *   on its parent (`ChatSummary.fromHelper`). A helper whose parent is not in [chats] is listed as
 *   a top-level chat, so nothing the node holds goes missing.
 *
 * Pure: the same arguments give the same sections.
 */
fun sections(
    chats: List<ChatSummary>,
    now: Long,
    zone: ZoneId,
    filter: ListFilter,
    byProject: Boolean,
    showHelpers: Boolean,
    expanded: Set<String> = emptySet(),
): List<ListSection> {
    val ids = chats.mapTo(HashSet()) { it.id }
    val helpers = chats.filter { it.parentChatId != null && it.parentChatId in ids }
        .groupBy { it.parentChatId!! }
        .mapValues { (_, list) -> list.sortedWith(compareBy<ChatSummary>({ it.createdAt }, { it.id })) }
    val top = chats.filter { it.parentChatId == null || it.parentChatId !in ids }.filter(filter::accepts)

    val needs = top.filter { it.needsYou }.sortedWith(compareBy<ChatSummary>({ it.statusSince ?: it.lastActivityAt }, { it.id }))
    val working = top.filter { !it.needsYou && it.inProgress }
        .sortedWith(compareByDescending<ChatSummary> { it.statusSince ?: it.lastActivityAt }.thenBy { it.id })
    val pinned = top.filter { !it.needsYou && !it.inProgress && it.listPinned }
        .sortedWith(compareBy<ChatSummary>({ !it.pinned }, { it.pinOrder }, { if (it.pinned) 0L else -it.lastActivityAt }, { it.id }))
    val rest = top.filter { !it.needsYou && !it.inProgress && !it.listPinned }
        .sortedWith(compareByDescending<ChatSummary> { it.lastActivityAt }.thenBy { it.id })

    fun rows(list: List<ChatSummary>): List<ListRow> = list.flatMap { chat ->
        val nested = if (showHelpers || chat.id in expanded) helpers[chat.id].orEmpty().map { ListRow(it, depth = 1) } else emptyList()
        listOf(ListRow(chat)) + nested
    }

    val result = mutableListOf<ListSection>()
    fun add(key: SectionKey, list: List<ChatSummary>) {
        if (list.isNotEmpty()) result += ListSection(key, rows(list))
    }
    add(SectionKey.NeedsYou, needs)
    add(SectionKey.Working, working)
    add(SectionKey.Pinned, pinned)
    if (byProject) {
        // `rest` is newest first, so a folder's first chat is its latest: folders in that order.
        val byFolder = rest.filter { it.listProjectKey != null }.groupBy { it.listProjectKey!! }
        for ((path, list) in byFolder) add(SectionKey.Folder(path, list.first().listProjectName!!), list)
        add(SectionKey.General, rest.filter { it.listProjectKey == null })
    } else {
        val today = day(now, zone)
        val byDay = rest.groupBy { timeSection(day(it.lastActivityAt, zone), today) }
        for (key in listOf(SectionKey.Today, SectionKey.Yesterday, SectionKey.ThisWeek, SectionKey.Earlier)) add(key, byDay[key].orEmpty())
    }
    return result
}

/**
 * The list project by project, as the phone draws a computer: one section per project, the one with the
 * latest activity first, `General chats` last. A chat that needs the user or works stays in its project, on
 * top of it, then the pinned ones, then the latest. A project shows its first [CHATS_PER_PROJECT] chats
 * and every one that needs the user or works; all of them when its section id is in [open]; none when it is in [closed].
 */
fun projectSections(
    chats: List<ChatSummary>,
    filter: ListFilter,
    closed: Set<String> = emptySet(),
    open: Set<String> = emptySet(),
    showHelpers: Boolean = false,
    expanded: Set<String> = emptySet(),
    shared: List<SharedProject> = emptyList(),
    recent: List<RecentFolder> = emptyList(),
): List<ListSection> {
    // Its order inside the special sections is the order the project keeps.
    val ordered = sections(chats, 0L, java.time.ZoneOffset.UTC, filter, byProject = false, showHelpers, expanded).flatMap { it.rows }
    val groups = mutableListOf<MutableList<ListRow>>()
    for (row in ordered) if (row.depth == 0) groups += mutableListOf(row) else groups.last() += row
    val local = groups.groupBy { it.first().chat.listProjectKey }
    val catalog = shared.filter {
        when (filter) {
            ListFilter.ThisPc -> it.onThisPc
            is ListFilter.Project -> filter.path == it.listKey
            else -> true
        }
    }.associateBy { it.listKey }
    val folders = recent.filter { filter !is ListFilter.Project || it.path == filter.path }.associateBy { it.path }
    return (local.keys + catalog.keys + folders.keys).map { path ->
        val list = local[path].orEmpty()
        val phone = catalog[path]
        val folder = folders[path]
        val key = if (path == null) SectionKey.General else SectionKey.Folder(
            path, list.firstOrNull()?.first()?.chat?.listProjectName ?: phone?.name ?: folder?.name ?: path,
        )
        val native = phone?.threads.orEmpty().sortedByDescending { it.updatedAt }
        val all = key.id in open
        val collapsed = key.id in closed
        val shown = if (collapsed) emptyList() else list.filterIndexed { i, rows ->
            val chat = rows.first().chat
            all || chat.needsYou || chat.inProgress || i + native.take(CHATS_PER_PROJECT).count { it.updatedAt > chat.lastActivityAt } < CHATS_PER_PROJECT
        }
        val visible = when {
            collapsed -> emptyList()
            all -> native
            else -> native.take((CHATS_PER_PROJECT - shown.size).coerceAtLeast(0))
        }
        val latest = maxOf(folder?.lastUsedAt ?: 0L, list.maxOfOrNull { it.first().chat.lastActivityAt } ?: 0L, native.firstOrNull()?.updatedAt ?: 0L)
        latest to ListSection(
            key, shown.flatten(), total = list.size + native.size, collapsed = collapsed,
            folder = if (list.isEmpty()) folder?.path else list.firstNotNullOfOrNull { it.first().chat.folder?.takeIf { f -> !f.missing }?.path },
            native = visible, pinnedProject = phone?.pinned == true,
        )
    }
        .sortedWith(compareBy<Pair<Long, ListSection>> { it.second.key == SectionKey.General }.thenByDescending { it.first }.thenBy { it.second.key.id })
        .map { it.second }
}

/**
 * How many top-level chats need the user but are hidden by [filter]: the note under the chips,
 * `2 more need you in other filters` (DESIGN §4.1). 0 for [ListFilter.All].
 */
fun needsOutside(chats: List<ChatSummary>, filter: ListFilter): Int {
    val ids = chats.mapTo(HashSet()) { it.id }
    return chats.count { (it.parentChatId == null || it.parentChatId !in ids) && it.needsYou && !filter.accepts(it) }
}

/** The chats of [sections] in the order drawn, helpers included, for the keyboard. */
fun List<ListSection>.rowIds(): List<String> = flatMap { section -> section.rows.map { it.chat.id } }

/**
 * Where a row stands: its section and its index there. [holdInPlace] puts a row back where it
 * stood, so the row under the pointer or with the focus never moves (DESIGN §4.1, Movement).
 */
data class RowPlace(val key: SectionKey, val index: Int)

/** The place of each row of [this], by chat id. */
fun List<ListSection>.places(): Map<String, RowPlace> = buildMap {
    for (section in this@places) section.rows.forEachIndexed { i, row -> put(row.chat.id, RowPlace(section.key, i)) }
}

/**
 * [sections] with the row of [chatId] moved back to [place] (its section and index there, the
 * section made again if it is gone, the index kept inside the section), when it now stands
 * elsewhere. Every other row stays where [sections] put it. The result is [sections] itself when
 * the row is not listed, or already in place.
 */
fun holdInPlace(sections: List<ListSection>, chatId: String, place: RowPlace?): List<ListSection> {
    if (place == null) return sections
    val now = sections.places()[chatId] ?: return sections
    if (now == place) return sections
    val row = sections.first { it.key == now.key }.rows[now.index]
    // Its helpers go with it.
    val moving = listOf(row) + sections.first { it.key == now.key }.rows.drop(now.index + 1).takeWhile { it.depth > row.depth }
    val without = sections.map { s -> if (s.key == now.key) s.copy(rows = s.rows - moving.toSet()) else s }
    val target = without.indexOfFirst { it.key == place.key }
    val result = without.toMutableList()
    if (target >= 0) {
        val rows = result[target].rows.toMutableList()
        rows.addAll(place.index.coerceIn(0, rows.size), moving)
        result[target] = result[target].copy(rows = rows)
    } else {
        // The section is gone: it comes back where the row's old section stood among the others.
        val order = sectionOrder(place.key)
        val at = result.indexOfFirst { sectionOrder(it.key) > order }.let { if (it < 0) result.size else it }
        result.add(at, ListSection(place.key, moving))
    }
    return result.filter { it.rows.isNotEmpty() || it.total != null }
}

private fun sectionOrder(key: SectionKey): Int = when (key) {
    SectionKey.NeedsYou -> 0
    SectionKey.Working -> 1
    SectionKey.Pinned -> 2
    SectionKey.Today -> 3
    SectionKey.Yesterday -> 4
    SectionKey.ThisWeek -> 5
    SectionKey.Earlier -> 6
    is SectionKey.Folder -> 3
    SectionKey.General -> 7
}

private fun day(millis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

/** The phone's `ChatDayGroups` rule: today (or later), yesterday, the six days before, earlier. */
private fun timeSection(day: LocalDate, today: LocalDate): SectionKey = when {
    !day.isBefore(today) -> SectionKey.Today
    day == today.minusDays(1) -> SectionKey.Yesterday
    day.isAfter(today.minusDays(7)) -> SectionKey.ThisWeek
    else -> SectionKey.Earlier
}
