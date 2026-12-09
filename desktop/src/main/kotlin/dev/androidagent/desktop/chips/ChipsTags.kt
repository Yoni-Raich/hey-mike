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


package dev.androidagent.desktop.chips

/**
 * The test tags of the composer chips and their menus (task B8): `<word>:<name>` or `<word>:<name>:<id>`, lower camel
 * case, ids last. A tag is written only here; `SlotsTest` checks that no other group's tags
 * start with the same word.
 */
object ChipsTags {
    /** The root of the [ComposerChips] of the pane at [paneIndex]. */
    fun chips(paneIndex: Int): String = "chips:$paneIndex"

    /** The root of what [ChipSurfaces] draws. */
    const val chipSurfaces = "chips:surfaces"

    // The chips of the row; each is also the overlay anchor of its menu.
    fun modelChip(paneIndex: Int): String = "chips:model:$paneIndex"
    fun permissionChip(paneIndex: Int): String = "chips:permission:$paneIndex"
    fun planChip(paneIndex: Int): String = "chips:plan:$paneIndex"
    fun contextChip(paneIndex: Int): String = "chips:context:$paneIndex"
    fun skillsChip(paneIndex: Int): String = "chips:skills:$paneIndex"

    /** The chip of the skill picked for the next message, and its remove button. */
    fun skillChip(paneIndex: Int): String = "chips:skill:$paneIndex"
    fun skillChipRemove(paneIndex: Int): String = "chips:skillRemove:$paneIndex"

    // The model menu.
    const val modelMenu = "chips:modelMenu"

    /** An engine row, by `Engine.name` in lower case (`codex`). */
    fun engineRow(engine: String): String = "chips:engine:$engine"

    /** A model row, by `ModelView.id`. */
    fun modelRow(id: String): String = "chips:modelRow:$id"
    const val defaultModelRow = "chips:modelRow"

    /** An effort segment, by `EffortOption.value`. */
    fun effort(value: String): String = "chips:effort:$value"
    const val efforts = "chips:efforts"
    const val nextMessageNote = "chips:nextMessage"
    const val switchNote = "chips:switchNote"
    const val engineExplain = "chips:engineExplain"
    const val enginesAndAccounts = "chips:enginesAndAccounts"
    const val planModeRow = "chips:planModeRow"

    // The permission menu and the full-access dialog.
    const val permissionMenu = "chips:permissionMenu"
    const val permissionAsk = "chips:permissionAsk"
    const val permissionFull = "chips:permissionFull"
    const val fullAccessDialog = "chips:fullAccessDialog"

    // The slash menu.
    const val slashMenu = "chips:slashMenu"
    const val slashInput = "chips:slashInput"
    const val slashEmpty = "chips:slashEmpty"

    /** The [index]th row of the slash menu's list, from 0 (skills first, then commands). */
    fun slashItem(index: Int): String = "chips:slashItem:$index"
}
