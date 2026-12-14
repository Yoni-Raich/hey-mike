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


package dev.androidagent.desktopapp.shell

import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.QuitDialog
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.env.AppControl
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.node.Engine
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuitFlowTest {
    private class CountingControl : AppControl {
        var quits = 0
        override fun quit() {
            quits++
        }
        override val logsFolder: String? = null
        override fun openLogsFolder() = Unit
        override suspend fun writeDiagnostics(): String? = null
        override fun canSignInInTerminal(engine: Engine) = false
        override fun signInInTerminal(engine: Engine) = false
    }

    private val control = CountingControl()
    private val ui = AppState(UiPrefs())
    private var shown = 0
    private val flow = QuitFlow(control, ui) { shown++ }

    @Test fun `nothing working quits at once`() {
        val idle = SampleNodes.empty().state.value
        flow.requestQuit(idle)
        assertEquals(1, control.quits)
        assertEquals(0, shown)
        assertNull(ui.surface)
    }

    @Test fun `something working shows the window and the quit dialog, and does not quit`() {
        val busy = SampleNodes.busy().state.value
        assertTrue(busy.chats.any { it.inProgress })
        flow.requestQuit(busy)
        assertEquals(0, control.quits)
        assertEquals(1, shown)
        assertEquals(Surface.Dialog(QuitDialog), ui.surface)
    }

    @Test fun `a helper that works counts as working`() {
        val idle = SampleNodes.empty().state.value
        val busy = SampleNodes.busy().state.value
        val helper = busy.chats.first().copy(id = "helper", parentChatId = "parent", inProgress = true)
        flow.requestQuit(idle.copy(chats = listOf(helper)))
        assertEquals(0, control.quits)
        assertEquals(Surface.Dialog(QuitDialog), ui.surface)
    }
}
