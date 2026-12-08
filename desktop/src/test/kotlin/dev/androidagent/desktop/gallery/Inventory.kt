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

package dev.androidagent.desktop.gallery

/**
 * Every screen state of the design (the 179 ids of the 2D facts, section 1), each with the group
 * that must draw it or the reason it waits for a later plan.
 *
 * Owners come from the "States" line of each phase-B task of the 2D plan; the group name is the
 * package of that task (`desktop/<group>/`), and the prefix of its case ids. Three rulings of the
 * architect settle what the plan left inexact:
 * - W03 to W07, the shell's layout states, belong to `shell` (task A7).
 * - L37 belongs to `list` (B1). B7 may name it in a case for the drop target; only the owner must cover it.
 * - P11, P16, P17, F03, S01 and C09 belong to the task whose States line lists them; only a part
 *   of each waits for later, so they are not in [leftOut].
 */
object Inventory {
    /** Id to group, e.g. `"L06" to "list"`. */
    val owner: Map<String, String> = buildMap {
        fun own(group: String, vararg ids: List<String>) = ids.forEach { list ->
            list.forEach { id -> put(id, group)?.let { error("$id has two owners: $it and $group") } }
        }
        own("shell", range("W", 3, 7))
        own("list", range("L", 1, 31), one("L35", "L37"))
        own("status", range("L", 32, 34), range("W", 8, 11), one("O01", "O02", "O04", "O05", "C11"))
        own("pane", range("P", 1, 8), one("P24", "P25", "P28", "P29", "P30", "P32"))
        own("messages", range("P", 9, 23), one("P26", "P27"))
        own("dock", range("K", 1, 8), range("K", 10, 12), range("K", 14, 24))
        own("composer", range("C", 1, 10), one("C12"), range("C", 16, 20))
        own("chips", range("C", 13, 15), range("M", 1, 7))
        own("side", range("S", 1, 3), range("N", 1, 4))
        own("firstrun", range("F", 1, 10))
        own("settings", range("G", 1, 8), range("G", 10, 12))
        own("overlays", range("Q", 1, 3), range("X", 1, 4))
        own("attention", one("W01", "W02", "T01", "T02", "T03", "X05", "X06"))
        // markdown (B3) owns no id: it draws the reply body of P09 and P14, which `messages` owns.
    }

    /**
     * The owners that have no cases yet. An owner here must have no case in `Gallery.all`; an
     * owner not here must have cases that show every id it owns. A group is done when its line is
     * gone: the task that adds `<G>Cases.all,` to `Gallery.kt` deletes its own line here, and only
     * that line (the comments keep each line apart, so the deletions merge with no conflict).
     * Phase C checks that this set is empty.
     */
    val pending: Set<String> = setOf(
        // shell (A7)
        "shell",
        // list (B1)
        "list",
        // status (B2)
        "status",
        // pane (B4)
        "pane",
        // messages (B5)
        "messages",
        // dock (B6)
        "dock",
        // composer (B7)
        "composer",
        // chips (B8)
        "chips",
        // side (B9)
        "side",
        // firstrun (B10)
        "firstrun",
        // settings (B11)
        "settings",
        // overlays (B12)
        "overlays",
        // attention (B13)
        "attention",
    )

    /**
     * Groups that may have cases but own no id: `theme` (the tokens), `markdown` (B3, which
     * draws the reply body of P09 and P14 for `messages`) and `components` (A5, the shared
     * components and the overlay layer).
     */
    val groupsWithoutIds: Set<String> = setOf("theme", "markdown", "components")

    /** Id to the reason it is not drawn by this plan, from its section "Left for later plans". */
    val leftOut: Map<String, String> = linkedMapOf(
        "L36" to "Undo after deleting a chat: needs an undelete intent, or a delete that the node holds back for some seconds.",
        "P31" to "Counts in the stopped note: needs structured activity steps (kind, command, exit code, files changed, failed or not).",
        "K09" to "Several approvals at once, 1 of 3, Back: needs a list of cards in RunView.",
        "K13" to "Several questions at once, multi-choice, Recommended: needs a list of cards in RunView, a multi-choice question, a recommended option.",
        "O03" to "The offline bar: needs a connectivity field in NodeState.",
        "G09" to "Settings: Advanced. The design does not say what is on it; plan 2E.",
        "T04" to "The taskbar badge: plan 2E, behind the interfaces of ruling 14.",
        "R01" to "Other devices: the phone as a node, moving a chat, takeover. Later stages.",
    )

    private fun range(prefix: String, from: Int, to: Int): List<String> = (from..to).map { "%s%02d".format(prefix, it) }

    private fun one(vararg ids: String): List<String> = ids.toList()
}
