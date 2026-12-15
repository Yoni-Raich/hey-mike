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

package dev.androidagent.app

import dev.androidagent.app.ui.AgentUiState
import dev.androidagent.app.update.AppUpdateInfo
import dev.androidagent.app.update.bannerKey
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatControlsTest {
    @Test fun clearingOneComputerChatKeepsOtherChatsAndTheirErrors() {
        val state = AgentUiState().withComputerSync("one", true, "offline")
            .withComputerSync("two", true, "locked")
            .withComputerSync("one", false, null)
        assertEquals(setOf("two"), state.pcBusyChats)
        assertEquals(mapOf("two" to "locked"), state.pcSyncProblems)
        val warning = state.withComputerSync("two", false, "no history")
        assertEquals(emptySet<String>(), warning.pcBusyChats)
        assertEquals("no history", warning.pcSyncProblems["two"])
    }

    @Test fun dismissingOnePreviewDoesNotDismissTheNextBuildOnTheSameTag() {
        val info = AppUpdateInfo("1", "dev-nightly", "", "", "", 0L, true)
        assertEquals("dev-nightly", info.bannerKey())
        assertEquals("first", info.copy(commitSha = "first").bannerKey())
        assertEquals("second", info.copy(commitSha = "second").bannerKey())
    }
}
