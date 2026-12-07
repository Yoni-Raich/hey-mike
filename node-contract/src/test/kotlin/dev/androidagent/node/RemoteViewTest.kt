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

package dev.androidagent.node

import dev.androidagent.core.EngineKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteViewTest {
    @Test fun signInMaterialDoesNotLeaveTheNode() {
        val codex = EngineState(
            kind = EngineKind.CODEX,
            signIn = SignIn.InProgress(loginUrl = "https://x", userCode = "ABCD-1234", needsPastedCode = false),
            busy = true,
        )
        val full = fullNodeState()
        val state = full.copy(engines = listOf(codex) + full.engines)

        val remote = state.forRemote()

        val cleared = codex.copy(signIn = SignIn.InProgress(loginUrl = null, userCode = null, needsPastedCode = false))
        assertEquals(state.copy(engines = listOf(cleared) + full.engines), remote)
    }

    @Test fun aLocalOnlyIntentIsNotAllowedFromARemoteUi() {
        val setPermission = SetPermission(id = "i", chatId = "c", level = PermissionLevel.FULL)
        assertFalse(setPermission.allowedFrom(remote = true))
        assertTrue(setPermission.allowedFrom(remote = false))

        val rename = RenameChat(id = "i", chatId = "c", title = "New")
        assertTrue(rename.allowedFrom(remote = true))
        assertTrue(rename.allowedFrom(remote = false))
    }
}
