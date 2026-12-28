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

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.IntSize
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeDimens

/**
 * The design's focus ring (DESIGN §12): 2 dp of `focus`, 2 dp outside the control, following
 * [shape]. It shows only for keyboard focus: after a mouse press it stays hidden until the next
 * key (like the browser's `:focus-visible`).
 *
 * Put it **before** the focusable or clickable modifier of the control
 * (`Modifier.focusRing().clickable { … }`), so it sees that control's focus. Every component of
 * this package carries it already.
 *
 * It also lets the overlay layer give the focus back: when a menu, a dialog or an anchored
 * surface closes, the last control with a focus ring that had the focus under it gets it again.
 * A focusable of your own that does not carry a focus ring is not given the focus back.
 */
fun Modifier.focusRing(shape: Shape = RoundedCornerShape(MikeDimens.radius8)): Modifier = this then FocusRingElement(shape)

/**
 * Which input moved last, for the focus ring: a key (true) or a pointer press (false). One per
 * [OverlayHost]; it starts as the keyboard, like Compose's own input mode on the desktop.
 */
@Stable
internal class InputModality {
    var keyboard by mutableStateOf(true)
}

internal val LocalInputModality = staticCompositionLocalOf<InputModality?> { null }

/** The controls of one layer (the shell, or one overlay entry), and the last of them with the focus. */
internal class FocusLayer {
    var last: FocusRingNode? = null

    /** Gives the focus back to [last], if it is still on the screen. */
    fun restore(): Boolean = last?.takeIf { it.isAttached }?.requestFocus() ?: false
}

internal val LocalFocusLayer = staticCompositionLocalOf<FocusLayer?> { null }

private data class FocusRingElement(val shape: Shape) : ModifierNodeElement<FocusRingNode>() {
    override fun create() = FocusRingNode(shape)

    override fun update(node: FocusRingNode) {
        node.shape = shape
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "focusRing"
        properties["shape"] = shape
    }
}

/**
 * Set on every node that carries [focusRing]: true while its ring is drawn (the control has the
 * focus, from the keyboard), false otherwise. A test walks the semantics tree with it: a focusable
 * node without the key has no ring (task C3, rule 54).
 */
internal val FocusRingShown = SemanticsPropertyKey<Boolean>("FocusRingShown")

internal class FocusRingNode(var shape: Shape) :
    Modifier.Node(),
    DrawModifierNode,
    FocusEventModifierNode,
    FocusRequesterModifierNode,
    PointerInputModifierNode,
    SemanticsModifierNode,
    CompositionLocalConsumerModifierNode {

    private var focused = false

    /** With no [OverlayHost] above: the focus came from a press on this control. */
    private var byPointer = false

    override fun onFocusEvent(focusState: FocusState) {
        val now = focusState.isFocused
        if (now && !focused) currentValueOf(LocalFocusLayer)?.last = this
        if (!now) byPointer = false
        focused = now
        invalidateDraw()
        invalidateSemantics()
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        this[FocusRingShown] = focused && (currentValueOf(LocalInputModality)?.keyboard ?: !byPointer)
    }

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass == PointerEventPass.Initial && pointerEvent.type == PointerEventType.Press) {
            byPointer = true
            invalidateDraw()
            invalidateSemantics()
        }
    }

    override fun onCancelPointerInput() = Unit

    override fun ContentDrawScope.draw() {
        drawContent()
        if (!focused) return
        val keyboard = currentValueOf(LocalInputModality)?.keyboard ?: !byPointer
        if (!keyboard) return
        val ring = MikeDimens.focusRing.toPx()
        val inset = MikeDimens.focusGap.toPx() + ring / 2
        val outline = shape.createOutline(Size(size.width + 2 * inset, size.height + 2 * inset), layoutDirection, this)
        translate(-inset, -inset) {
            drawOutline(outline, currentValueOf(LocalMikeColors).focus, style = Stroke(ring))
        }
    }
}
