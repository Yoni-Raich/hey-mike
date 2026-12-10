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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.app.ShellTags
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.gallery.Frame
import dev.androidagent.desktop.gallery.Gallery
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.gallery.Shot
import dev.androidagent.desktop.pane.PaneTags
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeTheme
import dev.androidagent.desktop.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Review Focus 4 (task C4): a 640-wide window and 200 % zoom lose nothing. Every whole-window case
 * of the gallery is drawn, in English (dark) and in Hebrew (light), at its own wide size, at
 * 640x900, and at 1440x900 with zoom 200 % (density 2: the app's zoom scales the density by the
 * same factor, `MikeTheme(scale = zoom)`, so the window is laid out as 720x450). Then
 * - every tagged control the wide window shows is, in each smaller window, still shown, or one
 *   named action away: a scroll of the container it sits in, the list button (the drawer), the
 *   side-area button, or the chip of a folded pane;
 * - no text is cut without its `…`: a text whose layout overflows its box without the end
 *   ellipsis, or whose box an enclosing layout (not a scroller) cuts, is clipped;
 * - no two controls overlap, except a parent and its child, and a surface laid over the window
 *   (a menu, a dialog, the drawer, the side sheet, a toast) over what lies under it.
 *
 * One walk serves the three tests; it runs once per test class. While working on one group, set the
 * environment variable `NOTHING_LOST_ONLY` to a case id prefix (`list/`) to walk only those cases.
 */
class NothingLostTest {
    @Test
    fun `every tagged control of the case at 1440 wide is still in the tree, displayed or reachable by one named action`() {
        assertTrue("no whole-window case was walked", walk.cases > 0)
        assertEquals("controls lost when the window is narrow or zoomed", emptyList<String>(), walk.lost)
    }

    @Test
    fun `no text node is clipped unless its semantics say it is shortened`() {
        assertEquals("texts cut without an ellipsis", emptyList<String>(), walk.clipped)
    }

    @Test
    fun `no two controls overlap`() {
        assertEquals("controls laid over each other", emptyList<String>(), walk.overlaps)
    }

    private class Walk(val cases: Int, val lost: List<String>, val clipped: List<String>, val overlaps: List<String>)

    /** A control of one picture: whether it shows, the region it lies in, and the scroller (by its nearest tag) that holds it. */
    private class Control(val displayed: Boolean, val region: String?, val scroller: String?)

    /** What one picture shows: its controls by tag, its scrollers by their nearest tag, and its findings. */
    private class Seen(
        val controls: Map<String, Control>,
        val scrollers: Set<String>,
        val clipped: List<String>,
        val overlaps: List<String>,
        val failure: String? = null,
    ) {
        fun shows(tag: String) = controls[tag]?.displayed == true
        fun showsAny(prefix: String) = controls.any { (tag, control) -> tag.startsWith(prefix) && control.displayed }
    }

    private companion object {
        val walk: Walk by lazy { walkAll() }

        /** Groups whose cases are not a window of the app: `theme` shows the tokens on a sheet. */
        val NOT_WINDOWS = setOf("theme")

        /** A case already at 200 % zoom: its own wide picture is the zoomed window of `shell/wide`, and 400 % is out of range. */
        val ZOOMED = setOf("shell/zoom-200")

        /**
         * A tag as it is from one drawing to the next: a staged file's temporary name and the serial of the
         * picker's engine anchor change with every drawing, so their digits do not name the control.
         */
        fun stable(tag: String): String = tag.replace(Regex("\\d{6,}"), "#").replace(Regex("^(newChat:engineAnchor:)\\d+$"), "$1#")

        /** Overlaps and cuts smaller than this many pixels are rounding. */
        const val SLACK = 1.5f

        /** Surfaces laid over the window: what they cover is not overlapped by them. */
        val LAYERS = listOf(ComponentTags.anchored, ComponentTags.scrim, ShellTags.drawer, ShellTags.sideOverlay, ComponentTags.toastStack(), ComponentTags.tooltip)

        fun walkAll(): Walk {
            val lost = mutableListOf<String>()
            val clipped = mutableListOf<String>()
            val overlaps = mutableListOf<String>()
            val only = System.getenv("NOTHING_LOST_ONLY")
            val cases = Gallery.all.filter { it.frame !is Frame.Part && it.group !in NOT_WINDOWS && it.id !in ZOOMED && (only == null || it.id.startsWith(only)) }
            for (case in cases) {
                for (language in Language.entries) {
                    val mode = if (language.rtl) ThemeMode.LIGHT else ThemeMode.DARK
                    val lang = if (language.rtl) "he" else "en"
                    val wide = case.shot(mode, language, wide = true)
                    val base = see(case, wide, wide.widthPx, wide.heightPx, 1f)
                    if (base.failure != null) {
                        lost += "${case.id} $lang: the wide picture failed to draw: ${base.failure}"
                        continue
                    }
                    val variants = listOf(
                        "640" to case.shot(mode, language, wide = false).let { it to Triple(it.widthPx, it.heightPx, 1f) },
                        "zoom200" to (wide to Triple(ZOOM_WIDTH, ZOOM_HEIGHT, 2f)),
                    )
                    for ((name, spec) in variants) {
                        val (shot, size) = spec
                        val where = "${case.id} $lang $name"
                        val seen = see(case, shot, size.first, size.second, size.third)
                        if (seen.failure != null) {
                            lost += "$where: failed to draw: ${seen.failure}"
                            continue
                        }
                        clipped += seen.clipped.map { "$where: $it" }
                        overlaps += seen.overlaps.map { "$where: $it" }
                        for ((tag, control) in base.controls) {
                            if (!control.displayed || seen.shows(tag)) continue
                            val there = seen.controls[tag]
                            val reached = when {
                                there?.scroller != null -> true
                                control.scroller != null && control.scroller in seen.scrollers -> true
                                // DESIGN §4.2: the ⋯ menu holds Open in new pane, so a narrow header drops the split button into it.
                                tag.startsWith("pane:splitButton:") -> seen.shows(PaneTags.menuButton(tag.substringAfterLast(':').toInt()))
                                control.region == ShellTags.list -> seen.shows(PaneTags.listButton) || seen.shows(ShellTags.list)
                                control.region == ShellTags.side -> seen.showsAny("pane:sideButton:")
                                control.region?.startsWith("shell:pane:") == true ->
                                    seen.shows(PaneTags.chip(control.region.substringAfterLast(':').toInt()))
                                else -> false
                            }
                            if (!reached) lost += "$where: $tag (in ${control.region ?: "the window"}) is gone"
                        }
                    }
                }
            }
            return Walk(cases.size, lost, clipped, overlaps)
        }

        const val ZOOM_WIDTH = 1440
        const val ZOOM_HEIGHT = 900

        fun see(case: ScreenCase, shot: Shot, widthPx: Int, heightPx: Int, density: Float): Seen {
            var seen: Seen? = null
            try {
                uiTest(widthPx, heightPx, density) {
                    setContent {
                        MikeTheme(shot.mode, shot.language, reducedMotion = true) {
                            Box(Modifier.fillMaxSize().background(LocalMikeColors.current.canvas)) { case.content(shot) }
                        }
                    }
                    val screen = Rect(0f, 0f, widthPx.toFloat(), heightPx.toFloat())
                    val all = compose.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes()
                    seen = Seen(controls(all, screen), scrollers(all), clipped(all, screen), overlaps(all, screen))
                }
            } catch (e: Throwable) {
                var cause: Throwable = e
                while (cause.cause != null && cause.cause !== cause) cause = cause.cause!!
                return Seen(emptyMap(), emptySet(), emptyList(), emptyList(), "${cause.javaClass.simpleName}: ${cause.message}")
            }
            return seen ?: Seen(emptyMap(), emptySet(), emptyList(), emptyList(), "nothing seen")
        }

        fun tagOf(node: SemanticsNode): String? = node.config.getOrNull(SemanticsProperties.TestTag)

        fun ancestors(node: SemanticsNode): Sequence<SemanticsNode> = generateSequence(node.parent) { it.parent }

        fun scrolls(node: SemanticsNode): Boolean =
            node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null ||
                node.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) != null

        /** The nearest tag at or above [node]. */
        fun nearestTag(node: SemanticsNode): String? = tagOf(node) ?: ancestors(node).firstNotNullOfOrNull { tagOf(it) }

        fun isControl(node: SemanticsNode): Boolean =
            node.config.getOrNull(SemanticsActions.OnClick) != null || node.config.getOrNull(SemanticsActions.SetText) != null

        fun visible(node: SemanticsNode, screen: Rect): Boolean {
            val box = node.boundsInRoot.intersect(screen)
            return box.width >= 1f && box.height >= 1f
        }

        fun controls(all: List<SemanticsNode>, screen: Rect): Map<String, Control> {
            val out = HashMap<String, Control>()
            for (node in all) {
                val tag = tagOf(node)?.let(::stable) ?: continue
                if (!isControl(node)) continue
                val region = ancestors(node).mapNotNull { tagOf(it) }.firstOrNull {
                    it == ShellTags.list || it == ShellTags.side || it.startsWith("shell:pane:")
                }
                val scroller = ancestors(node).firstOrNull { scrolls(it) }?.let { nearestTag(it) ?: "scroller" }
                val shown = visible(node, screen)
                val before = out[tag]
                if (before == null || (shown && !before.displayed)) out[tag] = Control(shown, region, scroller)
            }
            return out
        }

        fun scrollers(all: List<SemanticsNode>): Set<String> = all.filter { scrolls(it) }.map { nearestTag(it) ?: "scroller" }.toSet()

        fun layerOf(node: SemanticsNode): String =
            (sequenceOf(node) + ancestors(node)).mapNotNull { tagOf(it) }.firstOrNull { tag -> LAYERS.any { tag == it } } ?: "window"

        fun describe(node: SemanticsNode): String =
            tagOf(node) ?: node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }?.take(40)
                ?: node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()?.take(40)
                ?: "node ${node.id} under ${nearestTag(node)}"

        fun clipped(all: List<SemanticsNode>, screen: Rect): List<String> {
            val out = mutableListOf<String>()
            for (node in all) {
                val texts = node.config.getOrNull(SemanticsProperties.Text) ?: continue
                if (node.config.getOrNull(SemanticsProperties.EditableText) != null) continue
                if (texts.all { it.text.isBlank() }) continue
                if (ancestors(node).any { scrolls(it) } || scrolls(node)) continue
                val at = node.positionInRoot
                val whole = Rect(at.x, at.y, at.x + node.size.width, at.y + node.size.height)
                // A text wholly out of the window is not on it: the control checks see to it.
                if (!whole.overlaps(screen)) continue
                val results = mutableListOf<TextLayoutResult>()
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
                val layout = results.firstOrNull()
                val name = describe(node)
                if (layout != null && layout.layoutInput.overflow != TextOverflow.Ellipsis) {
                    // With no `…`, a text is cut when a line is wider than its box, its lines are taller, or a line limit dropped its end.
                    val wide = (0 until layout.lineCount).maxOfOrNull { layout.getLineRight(it) - layout.getLineLeft(it) } ?: 0f
                    val tall = layout.getLineBottom(layout.lineCount - 1)
                    val shownChars = layout.getLineEnd(layout.lineCount - 1, visibleEnd = true)
                    val length = layout.layoutInput.text.text.trimEnd().length
                    if (wide > layout.size.width + SLACK || tall > layout.size.height + SLACK || shownChars < length) {
                        out += "\"$name\" is cut with no ellipsis: lines ${wide.toInt()}x${tall.toInt()} in ${layout.size}, $shownChars of $length characters"
                        continue
                    }
                }
                val shown = node.boundsInRoot
                val inWindow = whole.intersect(screen)
                if (shown.width < inWindow.width - SLACK || shown.height < inWindow.height - SLACK) {
                    out += "\"$name\" is cut by what holds it: ${shown.width.toInt()}x${shown.height.toInt()} of ${whole.width.toInt()}x${whole.height.toInt()}"
                } else if (inWindow.width < whole.width - SLACK || inWindow.height < whole.height - SLACK) {
                    out += "\"$name\" runs out of the window: ${inWindow.width.toInt()}x${inWindow.height.toInt()} of ${whole.width.toInt()}x${whole.height.toInt()}"
                }
            }
            return out
        }

        fun overlaps(all: List<SemanticsNode>, screen: Rect): List<String> {
            val clickables = all.filter { it.config.getOrNull(SemanticsActions.OnClick) != null && visible(it, screen) }
            val out = mutableListOf<String>()
            for (i in clickables.indices) {
                val a = clickables[i]
                val aUp = ancestors(a).map { it.id }.toSet()
                for (j in i + 1 until clickables.size) {
                    val b = clickables[j]
                    if (b.id in aUp || a.id in ancestors(b).map { it.id }) continue
                    if (layerOf(a) != layerOf(b)) continue
                    val both = a.boundsInRoot.intersect(b.boundsInRoot)
                    if (both.width > SLACK && both.height > SLACK) {
                        out += "${describe(a)} and ${describe(b)} overlap by ${both.width.toInt()}x${both.height.toInt()}"
                    }
                }
            }
            return out
        }
    }
}
