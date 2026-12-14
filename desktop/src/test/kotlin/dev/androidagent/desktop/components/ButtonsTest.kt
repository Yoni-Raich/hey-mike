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

package dev.androidagent.desktop.components

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.theme.MikeIcons
import org.junit.Assert.assertEquals
import org.junit.Test

class ButtonsTest {
    @Test
    fun `a disabled button does not call onClick and says so in semantics`() {
        uiTest(400, 300) {
            var clicks = 0
            setShell {
                Column {
                    PrimaryButton("Send", onClick = { clicks++ }, enabled = false, modifier = Modifier.testTag("primary"))
                    SecondaryButton("Open", onClick = { clicks++ }, enabled = false, modifier = Modifier.testTag("secondary"))
                    QuietButton("Later", onClick = { clicks++ }, enabled = false, modifier = Modifier.testTag("quiet"))
                    DangerButton("Quit", onClick = { clicks++ }, enabled = false, modifier = Modifier.testTag("danger"))
                    IconButton(MikeIcons.close, "Close", onClick = { clicks++ }, enabled = false, modifier = Modifier.testTag("icon"))
                    PrimaryButton("Send", onClick = { clicks++ }, modifier = Modifier.testTag("enabled"))
                }
            }
            for (tag in listOf("primary", "secondary", "quiet", "danger", "icon")) {
                compose.onNodeWithTag(tag).assertIsNotEnabled()
                    .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                compose.onNodeWithTag(tag).performClick()
                advance(0)
            }
            assertEquals(0, clicks)
            compose.onNodeWithTag("enabled").assertIsEnabled().performClick()
            advance(0)
            assertEquals(1, clicks)
        }
    }

    @Test
    fun `an icon button's name is its label`() {
        uiTest(400, 300) {
            setShell { IconButton(MikeIcons.close, "Close", onClick = {}, modifier = Modifier.testTag("icon")) }
            compose.onNodeWithTag("icon")
                .assertContentDescriptionEquals("Close")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        }
    }
}
