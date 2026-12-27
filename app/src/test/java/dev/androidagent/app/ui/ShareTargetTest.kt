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

import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import dev.androidagent.app.entry.SharedContent
import dev.androidagent.core.ChatSession
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ShareTargetTest {
    @Test fun multipleFilesWaitForSearchAndDestinationChoice() {
        val uris = ArrayList((1..28).map { Uri.parse("content://example/video/$it") })
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        val share = checkNotNull(SharedContent.from(intent))
        assertEquals(uris, share.uris)
        val state = AgentUiState(activeSessionId = "one", sessions = listOf(
            ChatSession("one", "Current draft", 1, 5), ChatSession("two", "Holiday", 1, 4)))
        val targets = mutableListOf<String?>()
        Robolectric.buildActivity(ComponentActivity::class.java).use { controller ->
            val activity = controller.setup().get()
            val actions = AgentUiActions(onShareTarget = { targets.add(it) })
            activity.setContent { ShareTargetSheet(IncomingShare(null, share.uris), state, actions) }
            fun nodes(): List<SemanticsNode> {
                finishComposeFrames()
                return WindowInspector.getGlobalWindowViews().mapNotNull { it.rootForTest() }.flatMap { root ->
                    generateSequence(listOf(root.semanticsOwner.rootSemanticsNode)) { level ->
                        level.flatMap { it.children }.takeIf { it.isNotEmpty() }
                    }.flatten().toList()
                }
            }
            fun lookup(title: String) = nodes().firstOrNull { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == title }
            }
            assertNotNull(lookup("Current draft"))
            val search = nodes().first { it.config.contains(SemanticsActions.SetText) }
            search.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("holi"))
            assertNull(lookup("Current draft"))
            assertTrue(targets.isEmpty())
            checkNotNull(lookup("Holiday")).config[SemanticsActions.OnClick].action!!.invoke()
            assertEquals(listOf("two"), targets)
            checkNotNull(lookup("New chat")).config[SemanticsActions.OnClick].action!!.invoke()
            assertNull(targets.last())
        }
        finishComposeFrames()
    }

    private fun View.rootForTest(): RootForTest? = this as? RootForTest ?: (this as? ViewGroup)?.let { group ->
        (0 until group.childCount).firstNotNullOfOrNull { group.getChildAt(it).rootForTest() }
    }
}
