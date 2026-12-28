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

import dev.androidagent.node.ChatFolder
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.Engine
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class SectionsTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val now = SampleNodes.NOW
    private val busy = SampleNodes.busy().state.value.chats
    private val edge = SampleNodes.edgeCases().state.value.chats

    private fun List<ListSection>.shape(): List<Pair<String, List<String>>> = map { s -> s.key.id to s.rows.map { it.chat.id } }

    @Test fun pcShowsOnlyItsProjectsIncludingEmptyAndNativeOnlyOnes() {
        val native = dev.androidagent.node.SharedThread("native", "Review", "CLAUDE", 9, true)
        val first = dev.androidagent.node.SharedProject("one", "Work", pinned = true, onThisPc = true)
        val projects = listOf(first, first.copy(id = "two", onThisPc = false),
            first.copy(id = "three", name = "Empty"), first.copy(id = "four", threads = listOf(native)))
        val row = chat("a").copy(phoneProjectId = "one", phoneProjectName = "Work", phoneProjectHere = true)
        val remote = row.copy(id = "b", phoneProjectId = "two", phoneProjectHere = false)
        val pc = projectSections(listOf(row, remote), ListFilter.ThisPc, shared = projects)
        assertEquals(3, pc.size)
        assertEquals(listOf("a"), pc.rowIds())
        assertTrue(pc.all { it.pinnedProject && it.folder == null })
        assertEquals(1, pc.count { it.count == 0 })
        assertEquals(listOf(native), pc.flatMap { it.native })
        val all = projectSections(listOf(row, remote), ListFilter.Projects, shared = projects)
        assertEquals(4, all.size)
        assertEquals(1, all.count { it.rows.any { item -> item.chat.id == "b" } })
    }

    @Test fun phoneGroupsAndPinsAreVisibleWithoutBindingFolders() {
        val phone = chat("a").copy(phoneProjectId = "one", phoneProjectName = "Work")
        val pin = phone.copy(id = "b", phonePinned = true)
        val local = chat("c", pinned = true)
        val rows = listOf(phone, pin, local)
        val prefs = dev.androidagent.desktop.env.UiPrefs()
        assertTrue(prefs.groupProjects(rows))
        assertFalse(prefs.copy(preferDates = true).groupProjects(rows))
        assertFalse(prefs.groupProjects(listOf(local)))
        val grouped = sections(rows, now, zone, ListFilter.All, true, false)
        assertEquals(listOf("pinned" to listOf("c", "b"), "folder:phone:one/Work" to listOf("a")), grouped.shape())
        assertTrue(ListFilter.Pinned.accepts(pin))
        assertTrue(ListFilter.Project(phone.listProjectKey).accepts(pin))
        assertFalse(ListFilter.Project(null).accepts(phone))
        assertEquals(null, phone.folder)
    }

    private fun chat(
        id: String,
        lastActivityAt: Long = now,
        needsYou: Boolean = false,
        inProgress: Boolean = false,
        pinned: Boolean = false,
        pinOrder: Long = 0,
        statusSince: Long? = null,
        status: ChatStatus = ChatStatus.IDLE,
        folder: ChatFolder? = null,
        parent: String? = null,
    ) = ChatSummary(
        id = id, title = id, homeNodeId = "node", engine = Engine.CODEX, createdAt = 0, lastActivityAt = lastActivityAt,
        needsYou = needsYou, inProgress = inProgress, pinned = pinned, pinOrder = pinOrder, statusSince = statusSince,
        status = status, folder = folder, parentChatId = parent,
    )

    @Test
    fun `the order of sections is the design's and empty ones are absent`() {
        val result = sections(busy, now, zone, ListFilter.All, byProject = false, showHelpers = false)
        assertEquals(
            listOf(
                "needsYou" to listOf(
                    SampleIds.FAILED, SampleIds.QUEUE_HELD, SampleIds.STOP_UNCONFIRMED, SampleIds.HELPERS, SampleIds.APPROVAL_OTHER,
                    SampleIds.LIMIT, SampleIds.APPROVAL_TOOL, SampleIds.APPROVAL_NETWORK, SampleIds.PANEL, SampleIds.APPROVAL_FILES,
                    SampleIds.QUESTION, SampleIds.APPROVAL,
                ),
                "working" to listOf(SampleIds.STARTING, SampleIds.WORKING, SampleIds.STOPPING, SampleIds.WAITING_FOR_RESET),
                "today" to listOf(SampleIds.DONE, SampleIds.STOPPED, SampleIds.IDLE, SampleIds.FOLDER_MISSING, SampleIds.NO_ENGINE, SampleIds.LOADING),
            ),
            result.shape(),
        )
        // No pinned chat outside the two need sections, nothing yesterday or earlier: those sections are not there.
        assertTrue(result.none { it.rows.isEmpty() })
    }

    @Test
    fun `a pinned chat that needs you is under Needs you only`() {
        val chats = listOf(
            chat("pinned-needy", needsYou = true, pinned = true, statusSince = now - 5),
            chat("pinned-quiet", pinned = true),
            chat("plain"),
        )
        val result = sections(chats, now, zone, ListFilter.All, byProject = false, showHelpers = false)
        assertEquals(listOf("needsYou" to listOf("pinned-needy"), "pinned" to listOf("pinned-quiet"), "today" to listOf("plain")), result.shape())
        // The sample's working chat is pinned and sits in Working, not in Pinned.
        val sample = sections(busy, now, zone, ListFilter.All, byProject = false, showHelpers = false)
        assertTrue(busy.first { it.id == SampleIds.WORKING }.pinned)
        assertTrue(sample.none { it.key == SectionKey.Pinned })
    }

    @Test
    fun `Needs you is oldest request first`() {
        val chats = listOf(
            chat("newest", needsYou = true, statusSince = now - 1_000),
            chat("oldest", needsYou = true, statusSince = now - 900_000),
            chat("middle", needsYou = true, statusSince = now - 60_000, lastActivityAt = now - 10),
        )
        val result = sections(chats, now, zone, ListFilter.All, byProject = false, showHelpers = false)
        assertEquals(listOf("needsYou" to listOf("oldest", "middle", "newest")), result.shape())
    }

    @Test
    fun `a chat appears once`() {
        val filters = listOf(ListFilter.All, ListFilter.Pinned, ListFilter.Project(null), ListFilter.Project(edge.first { it.folder != null }.folder!!.path))
        for (chats in listOf(busy, edge)) for (filter in filters) for (byProject in listOf(false, true)) for (helpers in listOf(false, true)) {
            val ids = sections(chats, now, zone, filter, byProject, helpers).rowIds()
            assertEquals("$filter byProject=$byProject helpers=$helpers", ids.distinct(), ids)
        }
        val all = sections(edge, now, zone, ListFilter.All, byProject = false, showHelpers = true).rowIds()
        assertEquals("every chat of the node is listed once", edge.map { it.id }.toSet(), all.toSet())
    }

    @Test
    fun `Today, Yesterday, This week and Earlier split at local midnight of the given zone`() {
        val result = sections(edge, now, zone, ListFilter.All, byProject = false, showHelpers = false)
        fun sectionOf(id: String) = result.first { s -> s.rows.any { it.chat.id == id } }.key
        assertEquals(SectionKey.Yesterday, sectionOf(SampleIds.EDGE_YESTERDAY))
        assertEquals(SectionKey.ThisWeek, sectionOf(SampleIds.EDGE_FOUR_DAYS))
        assertEquals(SectionKey.Earlier, sectionOf(SampleIds.EDGE_FORTY_DAYS))
        assertEquals(listOf("needsYou", "working", "today", "yesterday", "thisWeek", "earlier"), result.map { it.key.id })

        fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
        // Two minutes apart, either side of midnight in Jerusalem.
        val late = chat("late", lastActivityAt = at("2026-12-07T23:59:00"))
        val early = chat("early", lastActivityAt = at("2026-12-08T00:00:30"))
        val justAfter = sections(listOf(late, early), at("2026-12-08T00:01:00"), zone, ListFilter.All, false, false)
        assertEquals(listOf("today" to listOf("early"), "yesterday" to listOf("late")), justAfter.shape())
        // The same instants are both on 7 December in UTC (21:59 and 22:00:30).
        val utc = sections(listOf(late, early), at("2026-12-08T00:01:00"), ZoneId.of("UTC"), ListFilter.All, false, false)
        assertEquals(listOf("today" to listOf("early", "late")), utc.shape())
        // At 23:59 a chat of 00:01 the same day is today.
        val sameDay = sections(listOf(chat("morning", lastActivityAt = at("2026-12-08T00:01:00"))), at("2026-12-08T23:59:00"), zone, ListFilter.All, false, false)
        assertEquals(listOf("today" to listOf("morning")), sameDay.shape())
    }

    @Test
    fun `by project gives one section per folder and General chats last`() {
        val garden = ChatFolder("C:\\p\\garden", "garden")
        val recipes = ChatFolder("C:\\p\\recipes", "recipes")
        val chats = listOf(
            chat("general-new", lastActivityAt = now - 1),
            chat("garden-old", lastActivityAt = now - 50, folder = garden),
            chat("recipes-new", lastActivityAt = now - 2, folder = recipes),
            chat("garden-new", lastActivityAt = now - 3, folder = garden),
            chat("needy", needsYou = true, folder = garden),
            chat("busy", inProgress = true, folder = recipes),
            chat("general-old", lastActivityAt = now - 9_000_000_000),
        )
        val result = sections(chats, now, zone, ListFilter.All, byProject = true, showHelpers = false)
        assertEquals(
            listOf(
                "needsYou" to listOf("needy"),
                "working" to listOf("busy"),
                "folder:C:\\p\\recipes" to listOf("recipes-new"),
                "folder:C:\\p\\garden" to listOf("garden-new", "garden-old"),
                "general" to listOf("general-new", "general-old"),
            ),
            result.shape(),
        )
        assertEquals(SectionKey.Folder("C:\\p\\garden", "garden"), result[3].key)
        // The sample: one folder among the quiet chats (the missing one), then the general chats.
        val sample = sections(busy, now, zone, ListFilter.All, byProject = true, showHelpers = false)
        assertEquals(listOf("needsYou", "working", "folder:C:\\Users\\me\\projects\\old-site", "general"), sample.map { it.key.id })
    }

    @Test
    fun `the projects view keeps every chat under its project`() {
        val garden = ChatFolder("C:\\p\\garden", "garden")
        val gone = ChatFolder("C:\\p\\gone", "gone", missing = true)
        val chats = List(7) { chat("g$it", lastActivityAt = now - 10 - it, folder = garden) } + listOf(
            chat("g-busy", lastActivityAt = now - 900, inProgress = true, folder = garden),
            chat("g-pin", lastActivityAt = now - 800, pinned = true, folder = garden),
            chat("gone1", lastActivityAt = now - 5, folder = gone),
            chat("talk", lastActivityAt = now),
        )
        val all = projectSections(chats, ListFilter.Projects)
        assertEquals(
            listOf(
                "folder:C:\\p\\gone" to listOf("gone1"),
                "folder:C:\\p\\garden" to listOf("g-busy", "g-pin", "g0", "g1", "g2"),
                "general" to listOf("talk"),
            ),
            all.shape(),
        )
        assertEquals(listOf(1, 9, 1), all.map { it.count })
        assertEquals("No new chat in a folder that is gone", listOf(null, garden.path, null), all.map { it.folder })

        val open = projectSections(chats, ListFilter.Projects, open = setOf("folder:C:\\p\\garden"))
        assertEquals(9, open[1].rows.size)
        val closed = projectSections(chats, ListFilter.Projects, closed = setOf("folder:C:\\p\\garden"))
        assertTrue(closed[1].rows.isEmpty() && closed[1].collapsed && closed[1].count == 9)
        // This PC leaves out a chat with no folder that does not run here.
        assertEquals(listOf("folder:C:\\p\\gone", "folder:C:\\p\\garden"), projectSections(chats, ListFilter.ThisPc).map { it.key.id })
    }

    @Test
    fun `helpers are hidden unless shown, and a hidden helper that needs you still counts on its parent row`() {
        val hidden = sections(busy, now, zone, ListFilter.All, byProject = false, showHelpers = false)
        val ids = hidden.rowIds()
        assertFalse(SampleIds.HELPER_A in ids)
        assertFalse(SampleIds.HELPER_B in ids)
        val helperB = busy.first { it.id == SampleIds.HELPER_B }
        assertTrue("the hidden helper needs the user", helperB.needsYou)
        val needs = hidden.first { it.key == SectionKey.NeedsYou }
        assertTrue("its parent is in Needs you", needs.rows.any { it.chat.id == SampleIds.HELPERS && it.chat.fromHelper })
        assertEquals(12, needs.count)

        val shown = sections(busy, now, zone, ListFilter.All, byProject = false, showHelpers = true)
        val rows = shown.first { it.key == SectionKey.NeedsYou }.rows
        val at = rows.indexOfFirst { it.chat.id == SampleIds.HELPERS }
        assertEquals(listOf(SampleIds.HELPER_A to 1, SampleIds.HELPER_B to 1), rows.subList(at + 1, at + 3).map { it.chat.id to it.depth })
        assertEquals("helpers are not counted as chats that need you", 12, shown.first { it.key == SectionKey.NeedsYou }.count)
        assertFalse("a helper is never a row of its own", shown.drop(1).any { s -> s.rows.any { it.chat.id == SampleIds.HELPER_A } })

        // One parent expanded by the keys shows its helpers with the switch off.
        val expanded = sections(busy, now, zone, ListFilter.All, byProject = false, showHelpers = false, expanded = setOf(SampleIds.HELPERS))
        assertTrue(SampleIds.HELPER_B in expanded.rowIds())
    }

    @Test
    fun `a filter that hides needy chats reports how many`() {
        val garden = busy.first { it.id == SampleIds.APPROVAL }.folder!!
        val filter = ListFilter.Project(garden.path)
        val result = sections(busy, now, zone, filter, byProject = false, showHelpers = false)
        assertEquals(listOf("needsYou" to listOf(SampleIds.APPROVAL)), result.shape())
        assertEquals(11, needsOutside(busy, filter))
        assertEquals(0, needsOutside(busy, ListFilter.All))
        assertEquals("no needy chat is pinned", 12, needsOutside(busy, ListFilter.Pinned))
        assertEquals("helpers are not counted", 12, needsOutside(busy, ListFilter.Project("nowhere")))
        assertEquals(listOf(SampleIds.WORKING), sections(busy, now, zone, ListFilter.Pinned, false, false).rowIds())
    }

    @Test
    fun `sections never read status to decide a section`() {
        val quiet = chat("a", status = ChatStatus.NEEDS_APPROVAL, needsYou = false, lastActivityAt = now - 1)
        val needy = quiet.copy(id = "b", needsYou = true)
        val result = sections(listOf(quiet, needy), now, zone, ListFilter.All, byProject = false, showHelpers = false)
        assertEquals(listOf("needsYou" to listOf("b"), "today" to listOf("a")), result.shape())
        // A status that says working, with the flag off, is not in Working; the flag alone puts a chat there.
        val idleFlagged = chat("c", status = ChatStatus.IDLE, inProgress = true)
        val workingNot = chat("d", status = ChatStatus.WORKING, inProgress = false)
        assertEquals(
            listOf("working" to listOf("c"), "today" to listOf("d")),
            sections(listOf(idleFlagged, workingNot), now, zone, ListFilter.All, false, false).shape(),
        )
    }

    @Test
    fun `a held row keeps its place while the others move`() {
        val before = sections(listOf(chat("x", lastActivityAt = now - 1), chat("y", lastActivityAt = now - 2)), now, zone, ListFilter.All, false, false)
        val place = before.places().getValue("y")
        // y now needs the user and would jump to Needs you; held, it stays second in Today.
        val after = sections(listOf(chat("x", lastActivityAt = now - 1), chat("y", lastActivityAt = now - 2, needsYou = true)), now, zone, ListFilter.All, false, false)
        assertEquals(listOf("needsYou" to listOf("y"), "today" to listOf("x")), after.shape())
        assertEquals(listOf("today" to listOf("x", "y")), holdInPlace(after, "y", place).shape())
        assertEquals(after, holdInPlace(after, "x", before.places()["x"]))
    }
}
