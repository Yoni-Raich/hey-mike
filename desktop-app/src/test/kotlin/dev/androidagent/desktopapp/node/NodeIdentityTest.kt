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

package dev.androidagent.desktopapp.node

import java.io.File
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class NodeIdentityTest {
    private val setup = FakeHostsSetup()
    private val folder = File(setup.root, "node")

    @After fun cleanUp() = setup.delete()

    @Test fun `a new id is a UUID and is saved`() {
        val id = NodeIdentity.of(folder)
        assertEquals(id, UUID.fromString(id).toString())
        assertEquals(id, File(folder, "node-id").readText())
    }

    @Test fun `the second call gives the same id`() {
        assertEquals(NodeIdentity.of(folder), NodeIdentity.of(folder))
    }

    @Test fun `a file that is not a UUID is replaced`() {
        folder.mkdirs()
        val file = File(folder, "node-id")
        for (bad in listOf("not an id", "", "1-1-1-1-1", UUID.randomUUID().toString().uppercase())) {
            file.writeText(bad)
            val id = NodeIdentity.of(folder)
            assertNotEquals(bad, id)
            assertEquals(id, UUID.fromString(id).toString())
            assertEquals(id, file.readText())
        }
        assertEquals(listOf("node-id"), folder.list()!!.toList())
    }
}
