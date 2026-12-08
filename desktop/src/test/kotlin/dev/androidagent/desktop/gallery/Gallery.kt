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

import dev.androidagent.desktop.gallery.cases.ThemeCases

/**
 * Every screen case, group by group.
 *
 * To add a group: write `gallery/cases/<G>Cases.kt` with `object <G>Cases { val all: List<ScreenCase> }`,
 * then add exactly one line, `dev.androidagent.desktop.gallery.cases.<G>Cases.all,`, right under
 * the comment that names your group, and change no other line: no import, the full name is in the
 * line. Then delete your group's line (not its comment) from `Inventory.pending`. Each group has
 * its own place in both files, so the groups merge in any order with no conflict. `GalleryTest`
 * fails when a `<G>Cases` object is not in [all], or when a group's cases and `pending` disagree.
 */
object Gallery {
    private val groups: List<List<ScreenCase>> = listOf(
        ThemeCases.all,
        // components (A5)
        dev.androidagent.desktop.gallery.cases.ComponentCases.all,
        // shell (A7)
        // list (B1)
        // status (B2)
        // markdown (B3)
        // pane (B4)
        // messages (B5)
        // dock (B6)
        // composer (B7)
        // chips (B8)
        // side (B9)
        // firstrun (B10)
        // settings (B11)
        // overlays (B12)
        // attention (B13)
    )

    /** The sum of every group's list, in the order above. */
    val all: List<ScreenCase> = groups.flatten()
}
