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

package dev.androidagent.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class WorkspaceFilesTest {
    private val items = listOf(
        WorkspaceFileItem("AGENTS.md", 900, modifiedAt = 500),
        WorkspaceFileItem("attachments/3f2b1c4d-1234-4abc-8def-0123456789ab-receipt.jpg", 204_800, modifiedAt = 200),
        WorkspaceFileItem(".agents/skills/app-cards/SKILL.md", 400, modifiedAt = 500),
        WorkspaceFileItem("notes/summary.md", 1_200, modifiedAt = 300),
        WorkspaceFileItem("preferences.json", 300, modifiedAt = 500),
        WorkspaceFileItem("attachments", isDirectory = true),
    )

    @Test fun theUsersFilesComeFirstNewestOnTop() {
        val listing = workspaceListing(items)
        assertEquals(listOf("summary.md", "receipt.jpg"), listing.yours.map { it.name })
        assertEquals(listOf("notes", "attachments"), listing.yours.map { it.folder })
    }

    @Test fun whatTheAppPlantsIsKeptApartInPathOrder() {
        val listing = workspaceListing(items)
        assertEquals(listOf(".agents/skills/app-cards/SKILL.md", "AGENTS.md", "preferences.json"), listing.agent.map { it.item.path })
    }
}
