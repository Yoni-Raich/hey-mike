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

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.androidagent.app.ui.theme.AndroidAgentTheme
import dev.androidagent.app.ui.theme.MikeColors
import dev.androidagent.app.ui.theme.MikeType
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h1600dp-420dpi")
class PulseIconsTest {
    @Test fun eachSymbolHasItsOwnDrawingAndBothInkAndAccent() {
        val catalog = PulseIcons.catalog
        assertEquals(118, catalog.size)
        assertEquals(catalog.size, catalog.map { it.first }.distinct().size)
        assertEquals(catalog.size, catalog.map { it.second.root }.distinct().size)
        for ((name, icon) in catalog) {
            assertEquals(name, 24.dp, icon.defaultWidth)
            assertEquals(name, 24.dp, icon.defaultHeight)
            val paints = icon.root.flatMap { node ->
                val path = node as VectorPath
                assertTrue(name, path.pathData.isNotEmpty())
                listOfNotNull(path.stroke, path.fill)
            }
            assertTrue("$name missing ink", SolidColor(MikeColors.text) in paints)
            assertTrue("$name missing accent", SolidColor(MikeColors.accent) in paints)
        }
        val mirrored = setOf(
            "ArrowBack", "ChevronRight", "ChevronLeft", "OpenInNew", "CallSplit",
            "PlaylistAdd", "Play", "SkipNext", "VolumeUp", "VolumeOff",
            "Document", "Login", "Logout",
        )
        for ((name, icon) in catalog) {
            assertEquals("$name autoMirror", name in mirrored, icon.autoMirror)
        }
        for (icon in listOf(PulseIcons.NewChatOnLight, PulseIcons.SendOnLight)) {
            assertEquals(SolidColor(MikeColors.onPrimary), (icon.root[0] as VectorPath).stroke)
        }
    }

    @Test fun noMaterialIconsRemainInAppSources() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { it.resolve("settings.gradle.kts").isFile }
        val iconRef = Regex("""androidx\.compose\.material\.icons|\bIcons\.(?:AutoMirrored\.)?(?:Outlined|Rounded|Filled|Default|TwoTone|Sharp)\.""")
        val leftovers = root.resolve("app/src/main/java").walkTopDown()
            .filter { it.extension == "kt" }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { i, line ->
                    iconRef.find(line)?.let { "${file.name}:${i + 1} ${it.value}" }
                }
            }
            .toList()
        assertEquals("Use PulseIcons instead of Material icons", emptyList<String>(), leftovers)
    }

    @Test fun chatAndAttachmentActionsKeepLabelsAndSeparateCallbacks() {
        val taps = mutableListOf<String>()
        val state = AgentUiState(activeSessionId = "chat", activeSessionTitle = "Hey Mike")
        val actions = AgentUiActions(
            onNewChat = { taps.add("new") },
            onTakePhoto = { taps.add("camera") },
            onAttachPhoto = { taps.add("media") },
            onAttach = { taps.add("files") },
        )
        Robolectric.buildActivity(ComponentActivity::class.java).use { controller ->
            val activity = controller.setup().get()
            val root = activity.window.decorView
            activity.setContent {
                AndroidAgentTheme {
                    Surface(Modifier.fillMaxWidth(), color = MikeColors.canvas) {
                        Column {
                            ChatTopBar(state, actions) { taps.add("drawer") }
                            AgentComposer(state, actions)
                            AgentComposer(state.copy(composerSeeds = mapOf("chat" to "Hey Mike")), actions)
                            Surface(color = MikeColors.surface) {
                                Box(Modifier.padding(16.dp)) {
                                    AttachmentChoices(actions.onTakePhoto, actions.onAttachPhoto, actions.onAttach)
                                }
                            }
                        }
                    }
                }
            }
            fun nodes(): List<SemanticsNode> {
                finishComposeFrames()
                val owner = checkNotNull(root.composeRoot()).semanticsOwner
                return generateSequence(listOf(owner.rootSemanticsNode)) { level ->
                    level.flatMap { it.children }.takeIf { it.isNotEmpty() }
                }.flatten().toList()
            }
            fun SemanticsNode.label() = config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString()
            fun click(label: String) {
                val node = nodes().first {
                    it.config.contains(SemanticsActions.OnClick) && (it.label() == label ||
                        it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { desc -> desc.startsWith(label) })
                }
                node.config[SemanticsActions.OnClick].action!!.invoke()
            }
            val descriptions = nodes().flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
            for (label in listOf("New chat", "Add a photo, video or file", "Send message", "Start voice conversation")) {
                assertTrue(descriptions.toString(), label in descriptions)
            }
            assertTrue(taps.isEmpty())
            listOf("Open chats and rules", "New chat", "Camera", "Media", "Files").forEach(::click)
            assertEquals(listOf("drawer", "new", "camera", "media", "files"), taps)
        }
        finishComposeFrames()

        System.getenv("MIKE_PULSE_DIR")?.let { dir ->
            val outDir = File(dir).apply { mkdirs() }
            val newIcons = PulseIcons.catalog.drop(16)
            val sheets = listOf(
                "pulse-sheet-1.png" to ("Pulse · Navigation, Actions & Media (1/2)" to newIcons.take(52)),
                "pulse-sheet-2.png" to ("Pulse · Files, System & Device Tiles (2/2)" to newIcons.drop(52)),
            )
            for ((fileName, pair) in sheets) {
                val (heading, items) = pair
                Robolectric.buildActivity(ComponentActivity::class.java).use { controller ->
                    val activity = controller.setup().get()
                    activity.setContent {
                        AndroidAgentTheme {
                            Column(Modifier.fillMaxWidth().background(MikeColors.canvas).padding(vertical = 14.dp)) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(heading, color = MikeColors.accent, style = MikeType.title)
                                    Spacer(Modifier.weight(1f))
                                    Text("${items.size}", color = MikeColors.text2, style = MikeType.labelSm)
                                }
                                HorizontalDivider(color = MikeColors.line, modifier = Modifier.padding(bottom = 10.dp))
                                items.chunked(4).forEach { row ->
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 7.dp),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                    ) {
                                        row.forEach { (name, icon) ->
                                            Column(
                                                Modifier.weight(1f),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Icon(icon, null, Modifier.size(30.dp), tint = Color.Unspecified)
                                                    Icon(icon, null, Modifier.size(18.dp), tint = MikeColors.text2)
                                                }
                                                Text(
                                                    name,
                                                    color = MikeColors.text2,
                                                    fontSize = 10.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                    }
                    finishComposeFrames()
                    val view = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
                    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                    view.draw(Canvas(bitmap))
                    File(outDir, fileName).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
                finishComposeFrames()
            }
        }
    }

    private fun View.composeRoot(): RootForTest? = this as? RootForTest ?: (this as? ViewGroup)?.let { group ->
        (0 until group.childCount).firstNotNullOfOrNull { group.getChildAt(it).composeRoot() }
    }
}
