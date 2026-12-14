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

package dev.androidagent.desktop.rules

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import dev.androidagent.desktop.app.ShellTags
import dev.androidagent.desktop.gallery.Gallery
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeTheme
import dev.androidagent.desktop.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The accessibility rules, on the pictures of the gallery (one walk: dark, English, wide, since
 * neither theme nor language changes what a name or a role is) and on the whole app:
 *
 * - every clickable node has a name, the words a screen reader says: its text or its
 *   description (merged, as the reader gets it). [UNNAMED_ALLOWED] lists the exceptions, each
 *   with a reason; it is empty.
 * - no two siblings share a name and a role (two buttons both called `Delete` with no other
 *   word to tell them apart). Only controls are compared: a node with a click action.
 * - the headings of settings, first run and dialogs are marked as headings.
 * - the list, each pane and the side area are named regions.
 */
class AccessTest {
    private fun SemanticsNode.name(): String {
        val description = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")
        val text = config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }
        return listOfNotNull(description, text).joinToString(" ").trim()
    }

    private fun SemanticsNode.clickable() = SemanticsActions.OnClick in config

    private fun SemanticsNode.describe(): String {
        val tag = generateSequence(this) { it.parent }.firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.TestTag) }
        return "${config.getOrNull(SemanticsProperties.Role) ?: "node"} in ${tag ?: "the window"}"
    }

    private fun SemanticsNode.walk(): Sequence<SemanticsNode> = sequenceOf(this) + children.asSequence().flatMap { it.walk() }

    private class Findings {
        val unnamed = sortedSetOf<String>()
        val twins = sortedSetOf<String>()
        val noHeading = sortedSetOf<String>()
    }

    /** Cases whose picture must hold a heading: a settings page, a first-run step, a dialog. */
    private fun needsHeading(id: String): Boolean = id.startsWith("settings/") || id.startsWith("firstRun/") || id.contains("dialog", ignoreCase = true)

    private fun walkGallery(): Findings {
        val found = Findings()
        for (case in Gallery.all) {
            val shot = case.shot(ThemeMode.DARK, Language.ENGLISH, wide = true)
            uiTest(shot.widthPx, shot.heightPx) {
                setContent {
                    MikeTheme(shot.mode, shot.language, reducedMotion = true) {
                        Box(Modifier.fillMaxSize().background(LocalMikeColors.current.canvas)) { case.content(shot) }
                    }
                }
                val root = compose.onRoot().fetchSemanticsNode()
                val all = root.walk().toList()
                for (node in all) {
                    if (node.clickable() && node.name().isBlank() && UNNAMED_ALLOWED.none { it.matches(case.id, node) }) {
                        found.unnamed += "${case.id}: ${node.describe()}"
                    }
                    // The component samples show a row of one button in its states: twins there are the point.
                    if (case.id.startsWith("components/")) continue
                    val controls = node.children.filter { it.clickable() && it.name().isNotBlank() }
                    for ((key, twins) in controls.groupBy { it.name() to it.config.getOrNull(SemanticsProperties.Role) }) {
                        if (twins.size > 1) found.twins += "${case.id}: ${twins.size} x '${key.first}' (${key.second}) in ${node.describe()}"
                    }
                }
                if (needsHeading(case.id) && all.none { SemanticsProperties.Heading in it.config }) found.noHeading += case.id
            }
        }
        return found
    }

    @Test
    fun `every clickable node has a name, siblings never share a name and role, headings are marked`() {
        val found = walkGallery()
        assertEquals("clickable nodes with no name: case, role, where", emptyList<String>(), found.unnamed.toList())
        assertEquals("siblings with the same name and role", emptyList<String>(), found.twins.toList())
        assertEquals("cases of settings, first run or dialogs with no heading", emptyList<String>(), found.noHeading.toList())
    }

    @Test
    fun `the list, each pane and the side area are named regions`() = appTest(busyNode, widthPx = 1800) {
        ui.openChat(dev.androidagent.node.testkit.SampleIds.WORKING)
        ui.openChat(dev.androidagent.node.testkit.SampleIds.IDLE, newPane = true)
        ui.side.open = true
        advance(0)
        advance(500)
        fun name(tag: String): String? = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")?.takeIf { it.isNotBlank() }
        val regions = listOf(ShellTags.list, ShellTags.pane(0), ShellTags.pane(1), ShellTags.side)
        val names = regions.associateWith { name(it) }
        assertTrue("every region has a name: $names", names.values.all { it != null })
        assertEquals("and no two share one: $names", names.size, names.values.toSet().size)
    }

    private class Allowed(val reason: String, val matches: (caseId: String, node: SemanticsNode) -> Boolean)

    private companion object {
        /** Clickable nodes allowed to have no name, each with its reason. */
        val UNNAMED_ALLOWED = listOf(
            Allowed("a link inside a paragraph is Compose's own node for the link range; the paragraph that holds it carries the words") { _, node ->
                node.config.any { it.key.name == "LinkTestMarker" }
            },
            Allowed("the component sample `fields` draws filled fields with an empty placeholder to show their states; every field of the app gets a name from its label or placeholder") { id, node ->
                id == "components/fields" && SemanticsProperties.EditableText in node.config
            },
        )
    }
}
