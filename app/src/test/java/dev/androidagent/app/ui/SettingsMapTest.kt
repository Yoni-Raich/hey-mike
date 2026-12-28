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

import dev.androidagent.core.SetupChecklist
import dev.androidagent.core.SetupItem
import dev.androidagent.core.SetupSignals
import dev.androidagent.core.SetupState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsMapTest {
    @Test fun aPageIsAtMostTwoStepsFromTheHub() {
        SettingsRoute.entries.forEach { assertNull(it.name, it.parent?.parent) }
        assertEquals(setOf(SettingsRoute.PERMISSIONS, SettingsRoute.CONNECTIONS), SettingsRoute.entries.mapNotNull { it.parent }.toSet())
    }

    @Test fun everythingTheChecklistAsksForHasItsOwnPlace() {
        assertEquals(SettingsRoute.ABOUT, SetupItem.RUNTIME.route())
        assertEquals(SettingsRoute.ACCOUNT, SetupItem.ACCOUNT.route())
        (SetupItem.entries - SetupItem.RUNTIME - SetupItem.ACCOUNT).forEach {
            assertEquals(it.name, SettingsRoute.PERMISSIONS, it.route().parent)
        }
        assertTrue(SetupItem.entries.all { it.missing().isNotBlank() })
    }

    @Test fun thePermissionsRowSaysWhatBlocksMikeBeforeWhatIsOptional() {
        fun row(signals: SetupSignals) = permissionsSummary(SetupChecklist.rows(signals))
        assertEquals(SetupState.PENDING to "2 things Mike needs are off", row(SetupSignals()))
        assertEquals(SetupState.BLOCKED to "2 things Mike needs are off", row(SetupSignals(a11yDeclared = true)))
        assertEquals(SetupState.PENDING to "1 thing Mike needs is off", row(SetupSignals(a11yConnected = true)))
        val able = SetupSignals(a11yConnected = true, overlayGranted = true)
        assertEquals(null to "Mike can use the phone · 4 optional off", row(able))
        assertEquals(
            null to "Mike can use the phone · 1 optional off",
            row(able.copy(notificationsGranted = true, installUpdatesGranted = true, microphoneGranted = true)),
        )
    }
}
