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

import dev.androidagent.desktop.gallery.cases.AttentionCases
import dev.androidagent.desktop.gallery.cases.ChipsCases
import dev.androidagent.desktop.gallery.cases.ComponentCases
import dev.androidagent.desktop.gallery.cases.ComposerCases
import dev.androidagent.desktop.gallery.cases.DockCases
import dev.androidagent.desktop.gallery.cases.FirstRunCases
import dev.androidagent.desktop.gallery.cases.JourneyCases
import dev.androidagent.desktop.gallery.cases.ListCases
import dev.androidagent.desktop.gallery.cases.MarkdownCases
import dev.androidagent.desktop.gallery.cases.MessagesCases
import dev.androidagent.desktop.gallery.cases.OverlaysCases
import dev.androidagent.desktop.gallery.cases.PaneCases
import dev.androidagent.desktop.gallery.cases.SettingsCases
import dev.androidagent.desktop.gallery.cases.ShellCases
import dev.androidagent.desktop.gallery.cases.SideCases
import dev.androidagent.desktop.gallery.cases.StatusCases
import dev.androidagent.desktop.gallery.cases.ThemeCases

/**
 * Every screen case, group by group.
 *
 * Every group's `gallery/cases/<G>Cases.kt` is already listed here (task A7), so a screen task
 * never edits this file: it fills its own `<G>Cases.all` and deletes its own line from
 * `Inventory.pending` (only that line; the comments keep each line apart, so the deletions merge
 * with no conflict). `GalleryTest` fails when a `<G>Cases` object is not in [groups], when a
 * pending group has cases, or when a group out of `pending` has none.
 */
object Gallery {
    /** Each group's cases object, in this order. Its list may be empty while its group is pending. */
    val groups: List<CaseList> = listOf(
        ThemeCases,
        ComponentCases,
        ShellCases,
        ListCases,
        StatusCases,
        MarkdownCases,
        PaneCases,
        MessagesCases,
        DockCases,
        ComposerCases,
        ChipsCases,
        SideCases,
        FirstRunCases,
        SettingsCases,
        OverlaysCases,
        AttentionCases,
        JourneyCases,
    )

    /** The sum of every group's list, in the order above. */
    val all: List<ScreenCase> = groups.flatMap { it.all }
}

/** A group's picture cases: `object <G>Cases : CaseList` in `gallery/cases/<G>Cases.kt`. */
interface CaseList {
    val all: List<ScreenCase>
}
