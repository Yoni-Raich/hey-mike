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

package dev.androidagent.desktopapp.qa

import dev.androidagent.desktopapp.AppVersion
import dev.androidagent.desktopapp.update.DesktopUpdater
import dev.androidagent.node.UpdatePhase
import java.io.File
import java.util.Collections
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QaReleaseServerTest {
    @get:Rule val tmp = TemporaryFolder()

    private val current = AppVersion("0.17.0-dev.codex171-1232", 1232, "0.17.1232")

    @Test
    fun `DesktopUpdater over it reaches READY`() = runTest {
        QaReleaseServer(current).use { server ->
            val installs = Collections.synchronizedList(mutableListOf<Pair<File, String>>())
            val folder = File(tmp.root, "updates עדכון")
            val updater = DesktopUpdater(
                current, folder, backgroundScope, { msi, sha -> installs += msi to sha },
                server.latestUrl, { it.scheme == "http" && it.host == "127.0.0.1" }, DesktopUpdater.httpClient(),
            )
            updater.check()
            assertEquals(UpdatePhase.AVAILABLE, updater.state.value.phase)
            assertEquals("0.17.1", updater.state.value.version)
            updater.download()
            assertEquals(UpdatePhase.READY, updater.state.value.phase)
            val msi = folder.listFiles { f -> f.name.endsWith(".msi") }.orEmpty().single()
            assertEquals(1_000_000L, msi.length())
            assertTrue(installs.isEmpty())
        }
    }
}
