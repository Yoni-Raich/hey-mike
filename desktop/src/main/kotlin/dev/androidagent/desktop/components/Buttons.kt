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

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalReducedMotion
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.desktop.theme.MikeType

// Buttons of the mockup CSS `.btn` (32 high, radius 8, padding 12, 13/18 Medium; `small`: 28,
// padding 10, 12.5) and `.ib` / `.round`. Every button: role Button, its text or label as its
// name, "disabled" in semantics when not enabled, a focus ring for keyboard focus, the focus on
// a mouse press, a `tint` wash on hover and a stronger one while pressed (120 ms, instant with
// reduced motion). [key] draws the key that also runs it (`Ctrl Enter`), left to right.

/** The one main action of a place (`.btn.pri`): `primary` fill, `on-primary` text; disabled `disabled-fill`. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    key: String? = null,
    icon: ImageVector? = null,
    small: Boolean = false,
    interactionSource: MutableInteractionSource? = null,
) = ButtonBase(ButtonKind.PRIMARY, text, onClick, modifier, enabled, key, icon, small, interactionSource)

/** An ordinary action (`.btn`): outlined in `line-strong`, `text` colour. A dialog's Cancel. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    key: String? = null,
    icon: ImageVector? = null,
    small: Boolean = false,
    interactionSource: MutableInteractionSource? = null,
) = ButtonBase(ButtonKind.SECONDARY, text, onClick, modifier, enabled, key, icon, small, interactionSource)

/** A minor action with no border (`.btn.ghost`): `text-2` colour. `Later`, `Show all`. */
@Composable
fun QuietButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    key: String? = null,
    icon: ImageVector? = null,
    small: Boolean = false,
    interactionSource: MutableInteractionSource? = null,
) = ButtonBase(ButtonKind.QUIET, text, onClick, modifier, enabled, key, icon, small, interactionSource)

/** An action that destroys (`.btn.danger`, DESIGN §4.8): `failed` text with a `failed` outline. */
@Composable
fun DangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    key: String? = null,
    icon: ImageVector? = null,
    small: Boolean = false,
    interactionSource: MutableInteractionSource? = null,
) = ButtonBase(ButtonKind.DANGER, text, onClick, modifier, enabled, key, icon, small, interactionSource)

/**
 * A button that is only an icon (`.ib`): [size] square (32; 28 or 26 in rows and the queue),
 * radius 8, `text-2`; [selected] (a panel it opens is open) gives the `tint` fill and `text`.
 * [label] is its accessible name and its tooltip, with [key] in the tooltip.
 */
@Composable
fun IconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    key: String? = null,
    size: Dp = MikeDimens.button,
    tint: Color? = null,
    interactionSource: MutableInteractionSource? = null,
) {
    val colors = LocalMikeColors.current
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(MikeDimens.buttonRadius)
    val wash by washColor(source, base = if (selected) colors.tint else Color.Transparent)
    val ink = tint ?: if (selected) colors.text else colors.text2
    Box(
        modifier
            .tooltip(label, key)
            .size(size)
            .alpha(if (enabled) 1f else MikeColors.disabledAlpha)
            .control(shape, enabled, Modifier.clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick))
            .semantics {
                contentDescription = label
                if (selected) this.selected = true
            }
            .background(wash, shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(if (size >= MikeDimens.button) MikeDimens.iconButton else MikeDimens.iconRow))
    }
}

enum class RoundButtonStyle {
    /** `.round.pri`: `primary` fill (Send, Steer). */
    PRIMARY,

    /** `.round.out`: a `line-strong` ring (Stop while a message is typed). */
    OUTLINED,
}

/**
 * The 36 round button of the composer and the jump button (`.round`, DESIGN §4.2). Disabled it
 * is `disabled-fill` with `disabled-ink`. [label] is its name and its tooltip, with [key].
 */
@Composable
fun RoundButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: RoundButtonStyle = RoundButtonStyle.PRIMARY,
    enabled: Boolean = true,
    key: String? = null,
    interactionSource: MutableInteractionSource? = null,
) {
    val colors = LocalMikeColors.current
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val shape = MikeDimens.radiusFull
    val (fill, ink) = when {
        !enabled -> colors.disabledFill to colors.disabledInk
        style == RoundButtonStyle.PRIMARY -> colors.primary to colors.onPrimary
        else -> Color.Transparent to colors.text
    }
    val wash by washColor(source, base = Color.Transparent)
    Box(
        modifier
            .tooltip(label, key)
            .size(MikeDimens.roundButton)
            .control(shape, enabled, Modifier.clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick))
            .semantics { contentDescription = label }
            .background(fill, shape)
            .background(wash, shape)
            .then(if (style == RoundButtonStyle.OUTLINED && enabled) Modifier.border(MikeDimens.border, colors.lineStrong, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(MikeDimens.iconButton))
    }
}

private enum class ButtonKind { PRIMARY, SECONDARY, QUIET, DANGER }

@Composable
private fun ButtonBase(
    kind: ButtonKind,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    key: String?,
    icon: ImageVector?,
    small: Boolean,
    interactionSource: MutableInteractionSource?,
) {
    val colors = LocalMikeColors.current
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(MikeDimens.buttonRadius)
    val fill: Color
    val ink: Color
    val line: Color
    when (kind) {
        ButtonKind.PRIMARY -> {
            fill = if (enabled) colors.primary else colors.disabledFill
            ink = if (enabled) colors.onPrimary else colors.disabledInk
            line = Color.Transparent
        }
        ButtonKind.SECONDARY -> { fill = Color.Transparent; ink = colors.text; line = colors.lineStrong }
        ButtonKind.QUIET -> { fill = Color.Transparent; ink = colors.text2; line = Color.Transparent }
        ButtonKind.DANGER -> { fill = Color.Transparent; ink = colors.failed; line = colors.failed }
    }
    val wash by washColor(source, base = Color.Transparent)
    // `.btn.dis` fades the whole button; the primary one has its own disabled colours instead.
    val fade = if (enabled || kind == ButtonKind.PRIMARY) 1f else MikeColors.disabledAlpha
    Row(
        modifier
            .height(if (small) MikeDimens.buttonSmall else MikeDimens.button)
            .alpha(fade)
            .control(shape, enabled, Modifier.clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick))
            .background(fill, shape)
            .background(wash, shape)
            .border(MikeDimens.border, line, shape)
            .padding(horizontal = if (small) MikeDimens.buttonSmallPadding else MikeDimens.buttonPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(MikeDimens.iconRow))
        Text(text, style = if (small) MikeType.labelSm else MikeType.label, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (key != null) KeyCap(key, inButton = true, color = ink)
    }
}

/**
 * The hover and press wash over [base]: `tint` on hover, twice `tint` while pressed. Changes
 * take 120 ms, none with reduced motion.
 */
@Composable
internal fun washColor(source: MutableInteractionSource, base: Color): State<Color> {
    val colors = LocalMikeColors.current
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val target = when {
        pressed -> colors.tint.copy(alpha = (colors.tint.alpha * 2).coerceAtMost(1f))
        hovered -> colors.tint
        else -> base
    }
    return animateColorAsState(target, tween(MikeMotion.duration(MikeMotion.hover, LocalReducedMotion.current), easing = MikeMotion.standard))
}

/**
 * What every control of this package carries, outermost first: the focus ring in [shape], the
 * focus on a pointer press (as a Windows button takes it), and [action] (a `clickable`,
 * `toggleable` or `selectable` with its role), which makes it focusable and gives the semantics.
 */
@Composable
internal fun Modifier.control(shape: Shape, enabled: Boolean, action: Modifier): Modifier {
    val requester = remember { FocusRequester() }
    return this
        .focusRing(shape)
        .focusRequester(requester)
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                requester.requestFocus()
            }
        }
        .then(action)
}
