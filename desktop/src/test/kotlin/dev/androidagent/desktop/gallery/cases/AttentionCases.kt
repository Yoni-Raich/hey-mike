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

import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.ScreenCase

/**
 * The pictures of the window title, notifications, the tray and the live regions (task B13). Write each with `appCase` (`testing/AppHarness.kt`);
 * ids are `attention/<kebab-name>`. When the first case is here, delete the line `"attention"` from
 * `Inventory.pending`.
 */
object AttentionCases : CaseList {
    override val all: List<ScreenCase> = listOf()
}
