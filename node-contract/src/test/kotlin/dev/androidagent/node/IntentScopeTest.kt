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

import org.junit.Assert.assertEquals
import org.junit.Test

class IntentScopeTest {
    @Test fun exactlyTheseIntentsAreLocalOnly() {
        // allIntents holds every Intent class (ContractSerializationTest checks it by reflection),
        // so a new intent that is not marked local shows up here as missing from the set.
        val expected = setOf(
            "CloseBlankChat", "StageFiles", "SetPermission", "SetDefaultPermission", "RenameNode", "PrepareEngine",
            "StartSignIn", "CompleteSignIn", "CancelSignIn", "SignOut", "AddCodexAccount", "SwitchCodexAccount",
            "RemoveCodexAccount", "RefreshAccount", "AcceptConsent", "WithdrawConsent", "DownloadUpdate", "InstallUpdate",
        )
        assertEquals(finalSubclasses(Intent::class), allIntents.map { it::class }.toSet())
        val local = allIntents.filter { it.scope == IntentScope.LOCAL_ONLY }.map { it::class.simpleName!! }.toSet()
        assertEquals(expected, local)
    }
}
