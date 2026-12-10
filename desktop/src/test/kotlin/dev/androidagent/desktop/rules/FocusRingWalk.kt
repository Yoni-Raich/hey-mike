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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.performSemanticsAction
import dev.androidagent.desktop.components.FocusRingShown
import dev.androidagent.desktop.gallery.Gallery
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeTheme
import dev.androidagent.desktop.theme.ThemeMode

/**
 * The walk of rule 54: every gallery case is drawn once (dark, English, wide: the ring does not
 * depend on theme or language), and every focusable node of it is looked at.
 *
 * - A focusable node must carry the focus ring (`FocusRingShown` in its semantics).
 * - Each one that carries it gets the focus by the keyboard's modality; its ring must then be shown.
 */
internal object FocusRingWalk {
    /** Nodes that take the focus and draw their own focus mark, by a reason: text fields show a caret and a border. */
    private fun ownMark(node: SemanticsNode): Boolean = node.config.getOrNull(SemanticsProperties.EditableText) != null

    private val focusable = SemanticsMatcher.keyIsDefined(SemanticsProperties.Focused)

    private fun name(node: SemanticsNode): String {
        val own = node.config.getOrNull(SemanticsProperties.TestTag)
            ?: node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
            ?: node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("")
        if (own != null) return own
        val above = generateSequence(node.parent) { it.parent }.firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.TestTag) }
        val role = node.config.getOrNull(SemanticsProperties.Role)
        return "unnamed ${role ?: "node"} in ${above ?: "the window"} keys=${node.config.map { it.key.name }}"
    }

    /**
     * Focus targets that are not controls drawn with a ring, each for a stated reason:
     * - the regions of the shell (list, pane, side area, messages, settings screen) and the overlay layer's anchors take
     *   the focus only to hand it on or to take keys; the focused pane is marked by its header's accent line (DESIGN 3.4);
     * - menu items, palette rows and the key map rows are marked as the current item by their row fill, not a ring;
     * - a splitter shows its own line and handle.
     */
    private val regionTags = listOf("shell:", "messages:", "settings:screen", "overlay:", "markdown:")
    private val rowTags = listOf("menu:item", "palette:", "list:rowMenu", "list:listMenu", "list:projectsMenu", "pane:menu", "chips:modelMenu", "chips:permissionMenu", "firstRun:languageMenu", "newChat:engineMenu", "keyMap:")

    /**
     * - A selection container takes the focus to get Ctrl+C and Ctrl+A: no tag, no role, no click, only the focus keys.
     * - A text link is focusable from the text's own link annotation; its focused style (a fill behind the link) is the mark.
     */
    private fun selectionOrLink(node: SemanticsNode): Boolean {
        val keys = node.config.map { it.key.name }.toSet()
        if ("LinkTestMarker" in keys) return true
        return keys == setOf("RequestFocus", "Focused") && node.config.getOrNull(SemanticsProperties.TestTag) == null
    }

    private fun excused(node: SemanticsNode): Boolean {
        if (selectionOrLink(node)) return true
        val tag = node.config.getOrNull(SemanticsProperties.TestTag) ?: return false
        return regionTags.any { tag.startsWith(it) } || rowTags.any { tag.startsWith(it) }
    }

    /** The cases with a focusable node that has no ring, and those where a focused node shows none. */
    fun run(): Pair<List<String>, List<String>> {
        val missing = mutableListOf<String>()
        val hidden = mutableListOf<String>()
        for (case in Gallery.all) {
            val shot = case.shot(ThemeMode.DARK, Language.ENGLISH, wide = true)
            uiTest(shot.widthPx, shot.heightPx) {
                setContent {
                    MikeTheme(shot.mode, shot.language, reducedMotion = true) {
                        Box(Modifier.fillMaxSize().background(LocalMikeColors.current.canvas)) { case.content(shot) }
                    }
                }
                val nodes = compose.onAllNodes(focusable, useUnmergedTree = true).fetchSemanticsNodes()
                for (node in nodes) {
                    if (FocusRingShown !in node.config) {
                        if (!ownMark(node) && !excused(node)) missing += "${case.id}: ${name(node)}"
                        continue
                    }
                    val id = node.id
                    val target = compose.onNode(SemanticsMatcher("node $id") { it.id == id }, useUnmergedTree = true)
                    runCatching {
                        target.performSemanticsAction(SemanticsActions.RequestFocus)
                        advance(0)
                    }
                    val now = runCatching { target.fetchSemanticsNode() }.getOrNull() ?: continue
                    val has = now.config.getOrNull(SemanticsProperties.Focused) == true
                    if (has && now.config.getOrNull(FocusRingShown) != true) hidden += "${case.id}: ${name(now)}"
                }
            }
        }
        return missing.distinct() to hidden.distinct()
    }
}
