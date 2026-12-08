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

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.roundToIntRect
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeDimens
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.MaskFilter
import kotlin.math.max

/**
 * The state of one [OverlayHost]: what is open above the shell. Read it through [LocalOverlay].
 *
 * Inside the layer, from the bottom up: anchored surfaces and menus, then a dialog with its
 * scrim, then toasts, then tooltips. Only one dialog shows at a time: a [DialogFrame] that comes
 * while another is open waits, unseen, until the first one leaves the composition, then shows in
 * its place. A dialog takes the keyboard: while one shows, nothing under it gets a key or a click.
 */
@Stable
class OverlayState internal constructor() {
    internal val entries = mutableStateListOf<OverlayEntry>()
    internal val anchors = mutableStateMapOf<String, Rect>()
    internal var origin by mutableStateOf(Offset.Zero)
    internal val shellLayer = FocusLayer()
    internal var restoreTick by mutableIntStateOf(0)

    /** True while a dialog shows. A shortcut of the shell should do nothing then. */
    val hasDialog: Boolean get() = entries.any { it.kind == OverlayKind.DIALOG }

    /** True while an anchored surface (a menu, a popover) is open. */
    val hasAnchored: Boolean get() = entries.any { it.kind == OverlayKind.ANCHORED }

    internal fun add(entry: OverlayEntry) {
        entries += entry
    }

    internal fun remove(entry: OverlayEntry) {
        if (entries.remove(entry) && entry.kind.takesFocus) restoreTick++
    }

    /** What is drawn, bottom first: every anchored surface, the first dialog, every toast stack, the newest tooltip. */
    internal fun visible(): List<OverlayEntry> {
        val byKind = entries.groupBy { it.kind }
        return OverlayKind.entries.flatMap { kind ->
            val list = byKind[kind].orEmpty()
            when (kind) {
                OverlayKind.DIALOG -> list.take(1)
                OverlayKind.TOOLTIP -> list.takeLast(1)
                else -> list
            }
        }
    }

    /** [Rect] in root pixels to the host's own pixels. */
    internal fun local(rect: Rect): IntRect = rect.translate(-origin).roundToIntRect()
}

/** The [OverlayState] of the [OverlayHost] around, or null outside one. */
val LocalOverlay = staticCompositionLocalOf<OverlayState?> { null }

internal enum class OverlayKind(val takesFocus: Boolean) {
    ANCHORED(true), DIALOG(true), TOAST(false), TOOLTIP(false)
}

internal class OverlayEntry(
    val kind: OverlayKind,
    val content: State<@Composable () -> Unit>,
    val onDismiss: State<() -> Unit>,
    /** Where it belongs, in root pixels: the anchor of a surface or tooltip, the region of a toast stack. */
    val anchor: State<() -> Rect?>,
) {
    val focusLayer = FocusLayer()
}

/**
 * The one layer above the shell. Things drawn through it sit above everything, in the same
 * composition and the same root: no second window, so a picture shows them and a test finds them.
 *
 * Put it right inside `MikeTheme`, around the whole window; the theme must be outside it, because
 * what the layer draws takes the theme's locals from here. Global shortcuts belong inside
 * [content], so that a dialog, which takes the keyboard, keeps them from firing.
 */
@Composable
fun OverlayHost(content: @Composable () -> Unit) {
    val state = remember { OverlayState() }
    val modality = remember { InputModality() }
    CompositionLocalProvider(LocalOverlay provides state, LocalInputModality provides modality) {
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { state.origin = it.positionInRoot() }
                .pointerInput(modality) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.type == PointerEventType.Press) modality.keyboard = false
                        }
                    }
                }
                .onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown) modality.keyboard = true
                    false
                },
        ) {
            CompositionLocalProvider(LocalFocusLayer provides state.shellLayer) {
                Box(Modifier.fillMaxSize()) { content() }
            }
            OverlayLayer(state)
        }
    }
}

/**
 * Marks this node as an anchor named [tag] for [Anchored], and gives it the test tag [tag] too.
 * Put it on the control that opens the surface (a chip, a button, a row).
 */
fun Modifier.overlayAnchor(tag: String): Modifier = this.testTag(tag) then OverlayAnchorElement(tag)

/**
 * Draws [content] beside the node tagged [anchorTag] (with [overlayAnchor]): below it, start
 * edges aligned, moved to stay inside the window, mirrored in right-to-left; above it when there
 * is no room below. It opens at once (no slide, also without reduced motion: a picture shows it
 * whole).
 *
 * While it is open: it takes the focus (a [Menu] inside moves it to its first item); a click
 * anywhere outside calls [onDismiss] and reaches nothing else; Esc calls [onDismiss]. Closing it
 * is the caller's job: [onDismiss] must take it out of the composition. When it leaves, the focus
 * goes back to the control that had it before. It must be inside an [OverlayHost].
 */
@Composable
fun Anchored(anchorTag: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val state = LocalOverlay.current ?: error("Anchored is used outside OverlayHost")
    OverlayEntryEffect(OverlayKind.ANCHORED, anchor = { state.anchors[anchorTag] }, onDismiss = onDismiss, content = content)
}

/** Puts an entry into the layer of the [OverlayHost] around while this is in the composition. */
@Composable
internal fun OverlayEntryEffect(
    kind: OverlayKind,
    anchor: () -> Rect?,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val state = LocalOverlay.current ?: error("${kind.name.lowercase()} is used outside OverlayHost")
    val currentContent = rememberUpdatedState(content)
    val currentDismiss = rememberUpdatedState(onDismiss)
    val currentAnchor = rememberUpdatedState(anchor)
    val entry = remember(kind) { OverlayEntry(kind, currentContent, currentDismiss, currentAnchor) }
    DisposableEffect(state, entry) {
        state.add(entry)
        onDispose { state.remove(entry) }
    }
}

@Composable
private fun OverlayLayer(state: OverlayState) {
    val visible = state.visible()
    for (entry in visible) {
        key(entry) {
            CompositionLocalProvider(LocalFocusLayer provides entry.focusLayer) {
                when (entry.kind) {
                    OverlayKind.ANCHORED -> AnchoredLayer(state, entry)
                    OverlayKind.DIALOG -> DialogLayer(entry)
                    OverlayKind.TOAST -> PlacedLayer(state, entry, Placement.BOTTOM_CENTRE)
                    OverlayKind.TOOLTIP -> PlacedLayer(state, entry, Placement.TOOLTIP)
                }
            }
        }
    }
    // Give the focus back when a surface that held it leaves: to the topmost surface still open
    // that had the focus before, or to the shell. A dialog that just came in focuses itself.
    LaunchedEffect(state.restoreTick) {
        if (state.restoreTick == 0) return@LaunchedEffect
        val top = state.visible().lastOrNull { it.kind.takesFocus }
        if (top == null) state.shellLayer.restore() else top.focusLayer.restore()
    }
}

@Composable
private fun AnchoredLayer(state: OverlayState, entry: OverlayEntry) {
    Box(
        Modifier
            .fillMaxSize()
            .testTag(ComponentTags.outside)
            .pointerInput(entry) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false).consume()
                    entry.onDismiss.value()
                }
            },
    )
    PlacedLayer(state, entry, Placement.BESIDE) {
        val requester = remember { FocusRequester() }
        var inside by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { if (!inside) requester.requestFocus() }
        Box(
            Modifier
                .testTag(ComponentTags.anchored)
                // A press on the surface stays on it and never reaches the outside layer.
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
                .onFocusChanged { inside = it.hasFocus }
                .onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) {
                        entry.onDismiss.value()
                        true
                    } else {
                        false
                    }
                }
                .focusRequester(requester)
                .focusable(),
        ) { entry.content.value() }
    }
}

@Composable
private fun DialogLayer(entry: OverlayEntry) {
    val colors = LocalMikeColors.current
    Box(
        Modifier
            .fillMaxSize()
            .testTag(ComponentTags.scrim)
            .background(colors.scrim)
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() } },
        contentAlignment = Alignment.Center,
    ) { entry.content.value() }
}

internal enum class Placement { BESIDE, TOOLTIP, BOTTOM_CENTRE }

/** The entry's content placed by its anchor over the whole host, never mirrored by `place`. */
@Composable
private fun PlacedLayer(
    state: OverlayState,
    entry: OverlayEntry,
    placement: Placement,
    content: @Composable () -> Unit = { entry.content.value() },
) {
    Layout(content = content, modifier = Modifier.fillMaxSize()) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val margin = MikeDimens.overlayMargin.roundToPx()
        val loose = Constraints(maxWidth = max(0, width - 2 * margin), maxHeight = max(0, height - 2 * margin))
        val placeables = measurables.map { it.measure(loose) }
        val anchor = entry.anchor.value()?.let { state.local(it) }
        layout(width, height) {
            if (anchor == null) return@layout
            val rtl = layoutDirection == LayoutDirection.Rtl
            placeables.forEach { p ->
                val at = when (placement) {
                    Placement.BOTTOM_CENTRE -> IntOffset(
                        anchor.left + (anchor.width - p.width) / 2,
                        anchor.bottom - MikeDimens.toastBottom.roundToPx() - p.height,
                    )
                    else -> placeBeside(
                        anchor, IntSize(p.width, p.height), IntSize(width, height), rtl,
                        gap = MikeDimens.anchorGap.roundToPx(), margin = margin, centred = placement == Placement.TOOLTIP,
                    )
                }
                p.place(at)
            }
        }
    }
}

/**
 * Where a surface of [size] goes beside [anchor] in a window of [window] (all in pixels): below,
 * start edges aligned ([rtl]: right edges), or centred; above when it does not fit below; always
 * [margin] inside the window when it fits.
 */
internal fun placeBeside(
    anchor: IntRect,
    size: IntSize,
    window: IntSize,
    rtl: Boolean,
    gap: Int,
    margin: Int,
    centred: Boolean = false,
): IntOffset {
    val wantX = when {
        centred -> anchor.left + (anchor.width - size.width) / 2
        rtl -> anchor.right - size.width
        else -> anchor.left
    }
    val x = wantX.coerceIn(margin, max(margin, window.width - margin - size.width))
    val below = anchor.bottom + gap
    val above = anchor.top - gap - size.height
    val y = when {
        below + size.height <= window.height - margin -> below
        above >= margin -> above
        window.height - anchor.bottom >= anchor.top -> below.coerceAtMost(max(margin, window.height - margin - size.height))
        else -> margin
    }
    return IntOffset(x, y)
}

/**
 * A floating surface of the design (DESIGN §10.3): `raised`, a 1 dp `line` border in dark, the
 * theme's shadow layers, clipped to [shape]. Menus, dialogs, toasts and tooltips use it; use it
 * for a popover of your own.
 */
@Composable
fun Modifier.raisedSurface(shape: Shape): Modifier {
    val colors = LocalMikeColors.current
    return this
        .drawBehind {
            val outline = shape.createOutline(size, layoutDirection, this)
            drawIntoCanvas { canvas ->
                for (shadow in colors.shadows) {
                    val paint = Paint().apply { color = shadow.color }
                    paint.asFrameworkPaint().maskFilter = MaskFilter.makeBlur(FilterBlurMode.NORMAL, shadow.blur.toPx() / 2)
                    canvas.save()
                    canvas.translate(shadow.x.toPx(), shadow.y.toPx())
                    canvas.drawOutline(outline, paint)
                    canvas.restore()
                }
            }
        }
        .background(colors.raised, shape)
        .border(MikeDimens.border, colors.raisedBorder, shape)
        .clip(shape)
}

private data class OverlayAnchorElement(val tag: String) : ModifierNodeElement<OverlayAnchorNode>() {
    override fun create() = OverlayAnchorNode(tag)

    override fun update(node: OverlayAnchorNode) {
        node.tag = tag
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "overlayAnchor"
        properties["tag"] = tag
    }
}

private class OverlayAnchorNode(var tag: String) :
    Modifier.Node(), GlobalPositionAwareModifierNode, CompositionLocalConsumerModifierNode {
    private var registered: OverlayState? = null

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val state = currentValueOf(LocalOverlay) ?: return
        registered = state
        val bounds = coordinates.boundsInRoot()
        if (state.anchors[tag] != bounds) state.anchors[tag] = bounds
    }

    override fun onDetach() {
        registered?.anchors?.remove(tag)
        registered = null
    }
}
