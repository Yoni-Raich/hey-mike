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

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.roundToIntRect
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalReducedMotion
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeMotion
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.MaskFilter
import kotlin.math.max

/**
 * The state of one [OverlayHost]: what is open above the shell. Read it through [LocalOverlay].
 *
 * **Order**, from the bottom up: the anchored surfaces and menus of the shell; then a dialog
 * with its scrim; then toasts; then the tooltip. A surface opened from inside another (a select
 * or a tooltip inside a dialog, a menu from a menu) is drawn right above the one it came from
 * and belongs to it: it gets keys before that one's own handlers, Esc and an outside click close
 * only it, and it goes when its owner goes.
 *
 * **Dialogs wait in turn.** Only one dialog shows at a time: a [DialogFrame] that comes while
 * another shows waits, unseen, until the first one leaves the composition, then shows. A dialog
 * takes the keyboard: while one shows, nothing under it gets a key or a click.
 *
 * **Motion.** Every surface fades in in `MikeMotion.menuIn` (decelerate) and out in
 * `MikeMotion.menuOut` (accelerate), at once with reduced motion. While it leaves it is still
 * drawn but takes no click, has no semantics (a test no longer finds it) and cannot take focus.
 *
 * **Focus.** When a surface that takes the focus opens, the host remembers which node had the
 * focus, whatever it is. When the surface closes, that node gets it back. If that node is gone,
 * the focus goes to the first control of the layer it was in (the shell, or the dialog it was
 * in): never to nothing.
 */
@Stable
class OverlayState internal constructor() {
    internal val entries = mutableStateListOf<OverlayEntry>()
    internal val anchors = mutableStateMapOf<String, AnchorSlot>()
    internal var origin by mutableStateOf(Offset.Zero)
    internal val shellLayer = FocusLayer()
    internal val shellFocus = FocusRequester()
    internal var focusManager: FocusManager? = null

    /** True while a dialog shows. A shortcut of the shell should do nothing then. */
    val hasDialog: Boolean get() = entries.any { it.kind == OverlayKind.DIALOG && !it.leaving }

    /** True while an anchored surface (a menu, a popover) is open. */
    val hasAnchored: Boolean get() = entries.any { it.kind == OverlayKind.ANCHORED && !it.leaving }

    /** True while a tooltip shows or fades: the next tooltip shows without waiting. */
    internal val tooltipShowing: Boolean get() = entries.any { it.kind == OverlayKind.TOOLTIP }

    /** Frame time (ms) at which the last tooltip was hidden; the next one within the delay shows at once. */
    internal var tooltipLeftAt: Long = Long.MIN_VALUE / 2

    internal fun add(entry: OverlayEntry) {
        if (entry.kind.takesFocus) remember(entry)
        entries += entry
    }

    /** The caller took [entry] out of the composition: it fades out, and the focus goes back. */
    internal fun leave(entry: OverlayEntry) {
        if (entry !in entries) return
        entry.leaving = true
        for (other in entries) {
            if (other.returnEntry === entry) {
                other.returnTo = entry.returnTo
                other.returnRing = entry.returnRing
                other.returnEntry = entry.returnEntry
            }
        }
        val owner = entry.owner
        if (owner != null && entry.kind != OverlayKind.DIALOG && (owner.leaving || owner !in entries)) {
            // Its owner is already going: it is not drawn, so nothing would ever finish it.
            finish(entry)
        }
        if (entry.kind.takesFocus && (holdsFocus(entry) || activeTarget() == null)) restore(entry)
    }

    /** It has faded out: it and everything that belongs to it go. */
    internal fun finish(entry: OverlayEntry) {
        entries.filter { it.owner === entry && it.kind != OverlayKind.DIALOG }.forEach(::finish)
        entries.remove(entry)
    }

    /** What is drawn, bottom first. */
    internal fun visible(): List<OverlayEntry> {
        val live = entries.toList()
        val newestTooltip = live.lastOrNull { it.kind == OverlayKind.TOOLTIP && !it.leaving }
        val out = mutableListOf<OverlayEntry>()
        fun tree(entry: OverlayEntry) {
            if (entry.kind == OverlayKind.TOOLTIP && !entry.leaving && entry !== newestTooltip) return
            out += entry
            if (!entry.leaving) live.filter { it.owner === entry && it.kind != OverlayKind.DIALOG }.forEach(::tree)
        }
        val roots = live.filter { it.owner == null || it.kind == OverlayKind.DIALOG || it.owner !in live }
        roots.filter { it.kind == OverlayKind.ANCHORED }.forEach(::tree)
        val dialogs = roots.filter { it.kind == OverlayKind.DIALOG }
        dialogs.filter { it.leaving }.forEach(::tree)
        dialogs.firstOrNull { !it.leaving }?.let(::tree)
        roots.filter { it.kind == OverlayKind.TOAST }.forEach(::tree)
        roots.filter { it.kind == OverlayKind.TOOLTIP }.forEach(::tree)
        return out
    }

    /** True while [entry] has a surface of its own open that takes the focus (a select's menu in a dialog). */
    internal fun hasOpenChild(entry: OverlayEntry): Boolean =
        entries.any { it.owner === entry && !it.leaving && it.kind.takesFocus }

    /** [Rect] in root pixels to the host's own pixels. */
    internal fun local(rect: Rect): IntRect = rect.translate(-origin).roundToIntRect()

    /** Notes where the focus is, for when [entry] closes. */
    private fun remember(entry: OverlayEntry) {
        val holder = entries.lastOrNull { it.kind.takesFocus && it.hasFocus }
        if (holder != null && holder.leaving) {
            entry.returnTo = holder.returnTo
            entry.returnRing = holder.returnRing
            entry.returnEntry = holder.returnEntry
        } else {
            entry.returnTo = activeTarget()
            entry.returnRing = (holder?.focusLayer ?: shellLayer).last
            entry.returnEntry = holder
        }
    }

    private fun holdsFocus(entry: OverlayEntry): Boolean =
        entry.hasFocus || entries.any { it.owner === entry && it.kind != OverlayKind.DIALOG && holdsFocus(it) }

    /** Gives the focus back after [entry]: to the node that had it, else to the first control of its layer. */
    private fun restore(entry: OverlayEntry) {
        val target = entry.returnTo
        if (target != null && target.node.isAttached && target.requestFocus()) return
        if (entry.returnRing?.let { it.isAttached && it.requestFocus() } == true) return
        val home = entry.returnEntry?.takeIf { it in entries && !it.leaving }
            ?: entry.owner?.takeIf { it in entries && !it.leaving }
        val group = home?.group ?: shellFocus
        val entered = runCatching { group.requestFocus(FocusDirection.Enter) }.getOrDefault(false)
        if (!entered) focusManager?.moveFocus(FocusDirection.Next)
    }

    /**
     * The node that has the focus now, from the focus owner. Compose has no public way to ask
     * this; `FocusOwner.getActiveFocusTargetNode` is public in the bytecode of ui-desktop 1.8.2
     * (checked with javap) and returns a [FocusTargetModifierNode], a public type. If a Compose
     * upgrade removes it, this returns null and the focus-ring fallback takes over;
     * `OverlayTest` then fails on the plain focusable, which says to look here.
     */
    internal fun activeTarget(): FocusTargetModifierNode? {
        val owner = focusManager ?: return null
        return runCatching {
            owner.javaClass.getMethod("getActiveFocusTargetNode").invoke(owner) as? FocusTargetModifierNode
        }.getOrNull()
    }
}

/** The [OverlayState] of the [OverlayHost] around, or null outside one. */
val LocalOverlay = staticCompositionLocalOf<OverlayState?> { null }

/** The overlay entry whose content is being composed, so a surface opened inside it belongs to it. */
internal val LocalOverlayEntry = staticCompositionLocalOf<OverlayEntry?> { null }

internal enum class OverlayKind(val takesFocus: Boolean) {
    ANCHORED(true), DIALOG(true), TOAST(false), TOOLTIP(false)
}

internal class AnchorSlot(val owner: Any, val bounds: Rect)

internal class OverlayEntry(
    val kind: OverlayKind,
    val content: State<@Composable () -> Unit>,
    val onDismiss: State<() -> Unit>,
    /** Where it belongs, in root pixels: the anchor of a surface or tooltip, the region of a toast stack. */
    val anchor: State<() -> Rect?>,
    /** The entry it was opened from, or null for the shell. */
    val owner: OverlayEntry?,
    /** The [overlayAnchor] tag it is drawn beside, for [Anchored]. */
    val anchorTag: String?,
) {
    val focusLayer = FocusLayer()
    val group = FocusRequester()
    var leaving by mutableStateOf(false)
    var hasFocus = false
    var returnTo: FocusTargetModifierNode? = null
    var returnRing: FocusRingNode? = null
    var returnEntry: OverlayEntry? = null
}

/**
 * The one layer above the shell. Things drawn through it sit above everything, in the same
 * composition and the same root: no second window, so a picture shows them and a test finds them.
 * See [OverlayState] for the order, the motion and the focus.
 *
 * Put it right inside `MikeTheme`, around the whole window; the theme must be outside it, because
 * what the layer draws takes the theme's locals from here. Global shortcuts belong inside
 * [content], so that a dialog, which takes the keyboard, keeps them from firing.
 *
 * In a test, a surface that was closed is gone from the semantics at once, and from the picture
 * after `MikeMotion.menuOut` (call `advance(MikeMotion.menuOut.toLong())`).
 */
@Composable
fun OverlayHost(content: @Composable () -> Unit) {
    val state = remember { OverlayState() }
    val modality = remember { InputModality() }
    val focusManager = LocalFocusManager.current
    SideEffect { state.focusManager = focusManager }
    CompositionLocalProvider(LocalOverlay provides state, LocalInputModality provides modality, LocalOverlayEntry provides null) {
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
                Box(Modifier.fillMaxSize().focusRequester(state.shellFocus).focusGroup()) { content() }
            }
            for (entry in state.visible()) {
                key(entry) { EntryLayer(state, entry) }
            }
        }
    }
}

/**
 * Marks this node as the anchor named [tag] for [Anchored], and gives it the test tag [tag] too.
 * Put it on the control that opens the surface (a chip, a button, a row). A tag names one node at
 * a time: two anchors with the same tag on the screen at once is an error that names the tag. If
 * the anchor leaves the screen (a row scrolled out of a lazy list) while its surface is open, the
 * surface is dismissed through its `onDismiss`.
 */
fun Modifier.overlayAnchor(tag: String): Modifier = this.testTag(tag) then OverlayAnchorElement(tag)

/**
 * Draws [content] beside the node tagged [anchorTag] (with [overlayAnchor]): below it, start
 * edges aligned, moved to stay inside the window, mirrored in right-to-left; above it when there
 * is no room below. It fades in and out (`MikeMotion.menuIn`, `menuOut`).
 *
 * While it is open: it takes the focus (a [Menu] inside moves it to its first item); a click
 * anywhere outside calls [onDismiss] and reaches nothing else; Esc calls [onDismiss]. Closing it
 * is the caller's job: [onDismiss] must take it out of the composition. When it leaves, the focus
 * goes back to the node that had it before. Opened inside a [DialogFrame], it is drawn above
 * that dialog and belongs to it. It must be inside an [OverlayHost].
 */
@Composable
fun Anchored(anchorTag: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val state = LocalOverlay.current ?: error("Anchored is used outside OverlayHost")
    OverlayEntryEffect(
        OverlayKind.ANCHORED,
        anchor = { state.anchors[anchorTag]?.bounds },
        onDismiss = onDismiss,
        anchorTag = anchorTag,
        content = content,
    )
}

/** Puts an entry into the layer of the [OverlayHost] around while this is in the composition. */
@Composable
internal fun OverlayEntryEffect(
    kind: OverlayKind,
    anchor: () -> Rect?,
    onDismiss: () -> Unit,
    anchorTag: String? = null,
    content: @Composable () -> Unit,
) {
    val state = LocalOverlay.current ?: error("${kind.name.lowercase()} is used outside OverlayHost")
    val owner = LocalOverlayEntry.current
    val currentContent = rememberUpdatedState(content)
    val currentDismiss = rememberUpdatedState(onDismiss)
    val currentAnchor = rememberUpdatedState(anchor)
    val entry = remember(kind) { OverlayEntry(kind, currentContent, currentDismiss, currentAnchor, owner, anchorTag) }
    DisposableEffect(state, entry) {
        state.add(entry)
        onDispose { state.leave(entry) }
    }
}

/** One entry of the layer: its fade, its focus group, and its kind's drawing. */
@Composable
private fun EntryLayer(state: OverlayState, entry: OverlayEntry) {
    val reduced = LocalReducedMotion.current
    val shown = remember { Animatable(if (reduced) 1f else 0f) }
    val leaving = entry.leaving
    LaunchedEffect(leaving, reduced) {
        if (!leaving) {
            shown.animateTo(1f, tween(MikeMotion.duration(MikeMotion.menuIn, reduced), easing = MikeMotion.decelerate))
        } else {
            shown.animateTo(0f, tween(MikeMotion.duration(MikeMotion.menuOut, reduced), easing = MikeMotion.accelerate))
            state.finish(entry)
        }
    }
    CompositionLocalProvider(LocalFocusLayer provides entry.focusLayer, LocalOverlayEntry provides entry) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = shown.value }
                .then(if (leaving) Modifier.clearAndSetSemantics { } else Modifier)
                .onFocusChanged { entry.hasFocus = it.hasFocus }
                .focusRequester(entry.group)
                .focusProperties { onEnter = { if (entry.leaving) cancelFocusChange() } }
                .focusGroup(),
        ) {
            when (entry.kind) {
                OverlayKind.ANCHORED -> AnchoredLayer(state, entry, leaving)
                OverlayKind.DIALOG -> DialogLayer(entry, leaving)
                OverlayKind.TOAST -> PlacedLayer(state, entry, Placement.BOTTOM_CENTRE) { Box(Modifier.noClicksWhile(leaving)) { entry.content.value() } }
                OverlayKind.TOOLTIP -> PlacedLayer(state, entry, Placement.TOOLTIP) { entry.content.value() }
            }
        }
    }
}

/** While [leaving], every press on this node and its children is taken before them and does nothing. */
private fun Modifier.noClicksWhile(leaving: Boolean): Modifier =
    if (!leaving) {
        this
    } else {
        this.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
    }

@Composable
private fun AnchoredLayer(state: OverlayState, entry: OverlayEntry, leaving: Boolean) {
    // The anchor left the screen while the surface is open: dismiss it, never leave it blocking.
    LaunchedEffect(entry) {
        val tag = entry.anchorTag ?: return@LaunchedEffect
        var seen = false
        snapshotFlow { tag in state.anchors }.collect { present ->
            if (present) seen = true else if (seen && !entry.leaving) entry.onDismiss.value()
        }
    }
    if (!leaving) {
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
    }
    PlacedLayer(state, entry, Placement.BESIDE) {
        val requester = remember { FocusRequester() }
        var inside by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { if (!inside) requester.requestFocus() }
        Box(
            Modifier
                .testTag(ComponentTags.anchored)
                .noClicksWhile(leaving)
                // A press on the surface stays on it and never reaches the outside layer.
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
                .onFocusChanged { inside = it.hasFocus }
                .onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown && it.key == Key.Escape && !entry.leaving) {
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
private fun DialogLayer(entry: OverlayEntry, leaving: Boolean) {
    val colors = LocalMikeColors.current
    Box(
        Modifier
            .fillMaxSize()
            .then(
                if (leaving) {
                    Modifier
                } else {
                    Modifier.testTag(ComponentTags.scrim)
                        .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() } }
                },
            )
            .background(colors.scrim),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.noClicksWhile(leaving)) { entry.content.value() }
    }
}

internal enum class Placement { BESIDE, TOOLTIP, BOTTOM_CENTRE }

/** The entry's content placed by its anchor over the whole host, never mirrored by `place`. */
@Composable
private fun PlacedLayer(
    state: OverlayState,
    entry: OverlayEntry,
    placement: Placement,
    content: @Composable () -> Unit,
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
 * A floating surface of the design (DESIGN §10.3): `raised`, a 1 dp `line-raised` border in dark,
 * the theme's shadow layers, clipped to [shape]. Menus, dialogs, toasts and tooltips use it; use
 * it for a popover of your own. Draw its dividers in `line-raised` too.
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
        node.retag(tag)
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
        val slot = state.anchors[tag]
        check(slot == null || slot.owner === this) {
            "Two anchors carry the overlay anchor tag '$tag' at once; a tag must name one node at a time"
        }
        val bounds = coordinates.boundsInRoot()
        if (slot?.bounds != bounds) state.anchors[tag] = AnchorSlot(this, bounds)
    }

    fun retag(next: String) {
        if (next == tag) return
        release()
        tag = next
    }

    override fun onDetach() {
        release()
        registered = null
    }

    /** Removes this node's own entry, never another node's. */
    private fun release() {
        val state = registered ?: return
        if (state.anchors[tag]?.owner === this) state.anchors.remove(tag)
    }
}
