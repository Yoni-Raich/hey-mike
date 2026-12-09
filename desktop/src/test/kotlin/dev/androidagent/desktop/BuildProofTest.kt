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

package dev.androidagent.desktop

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.testing.renderToPng
import dev.androidagent.desktop.testing.uiTest
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildProofTest {
    @Test
    fun `a composable renders to a picture`() {
        // The probe of task A1, kept here now that its main-code file is gone (task A7).
        val png = renderToPng(400, 200) {
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF2E5AAC)), contentAlignment = Alignment.Center) {
                    Text("Mike שלום", color = Color.White, style = MaterialTheme.typography.headlineMedium)
                }
            }
        }

        val image = ImageIO.read(ByteArrayInputStream(png))
        assertEquals(400, image.width)
        assertEquals(200, image.height)
        val colours = HashSet<Int>()
        for (x in 0 until image.width) for (y in 0 until image.height) colours += image.getRGB(x, y)
        assertTrue("only ${colours.size} colours", colours.size > 2)
    }

    @Test
    fun `a test finds a node by tag and clicks it`() = uiTest {
        setContent {
            var count by remember { mutableIntStateOf(0) }
            Column {
                Button(onClick = { count++ }, modifier = Modifier.testTag("probe:button")) { Text("Add") }
                Text("$count", modifier = Modifier.testTag("probe:count"))
            }
        }

        compose.onNodeWithTag("probe:button").performClick()
        advance(0)

        compose.onNodeWithTag("probe:count").assertTextEquals("1")
    }

    @Test
    fun `time stands still until it is advanced`() = uiTest {
        setContent {
            var text by remember { mutableStateOf("unset") }
            LaunchedEffect(Unit) {
                delay(150)
                text = "set"
            }
            Text(text, modifier = Modifier.testTag("probe:text"))
        }

        advance(149)
        compose.onNodeWithTag("probe:text").assertTextEquals("unset")
        advance(1)
        compose.onNodeWithTag("probe:text").assertTextEquals("set")
    }

    @Test
    fun `an endless animation does not hang a test or change a picture`() {
        val content = @androidx.compose.runtime.Composable {
            val turn by rememberInfiniteTransition().animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(tween(1000, easing = LinearEasing)),
            )
            Box(Modifier.fillMaxSize().background(Color.White)) {
                Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = turn + 30f }.background(Color.Red))
            }
        }

        val first = renderToPng(120, 120, content = content)
        val second = renderToPng(120, 120, content = content)

        assertArrayEquals(first, second)
    }

    @Test
    fun `a flow value reaches the picture`() = uiTest {
        val flow = MutableStateFlow("before")
        setContent {
            val value by flow.collectAsState()
            Text(value)
        }
        compose.onNodeWithText("before").assertExists()

        flow.value = "after"
        advance(0)

        compose.onNodeWithText("after").assertExists()
    }

    @Test
    fun `the node scope runs on the same virtual time`() = uiTest {
        val flow = MutableStateFlow("waiting")
        scope.launch {
            delay(100)
            flow.value = "arrived"
        }
        setContent {
            val value by flow.collectAsState()
            Text(value, modifier = Modifier.testTag("probe:node"))
        }

        advance(99)
        compose.onNodeWithTag("probe:node").assertTextEquals("waiting")
        advance(1)
        compose.onNodeWithTag("probe:node").assertTextEquals("arrived")
    }
}
