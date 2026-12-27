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

import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalReducedMotion
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.pulse.PulseIcon

// Buttons of the mockup CSS `.btn` (32 high, radius 8, padding 12, 13/18 Medium; `small`: 28,
// padding 10, 12.5) and `.ib` / `.round`. Every button:
// - role Button, its text or label as its name, "disabled" in semantics when not enabled;
// - a focus ring for keyboard focus, the focus on a mouse press;
// - hover and press you can see: a `tint` wash (twice `tint` pressed); a filled primary button
//   blends 8 % (pressed 16 %) of `on-primary` into its fill (DESIGN §11); 120 ms, instant with
//   reduced motion;
// - [key] draws the key that also runs it (`Ctrl Enter`), left to right;
// - [reason]: why it is disabled. A disabled button with a reason keeps the focus from the
//   keyboard, shows the reason as its tooltip on hover and on keyboard focus, and says it in its
//   semantics (the state description);
// - its text is plain: the button isolates it in its own direction (`Bidi.auto`).

/** The one main action of a place (`.btn.pri`): `primary` fill, `on-primary` text; disabled `disabled-fill`. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    key: String? = null,
    icon: PulseIcon? = null,
    small: Boolean = false,
    reason: String? = null,
    interactionSource: MutableInteractionSource? = null,
    pill: Boolean = false,
) = ButtonBase(ButtonKind.PRIMARY, text, onClick, modifier, enabled, key, icon, small, reason, interactionSource, pill)

/** An ordinary action (`.btn`): outlined in `line-strong`, `text` colour. A dialog's Cancel. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    key: String? = null,
    icon: PulseIcon? = null,
    small: Boolean = false,
    reason: String? = null,
    interactionSource: MutableInteractionSource? = null,
    pill: Boolean = false,
) = ButtonBase(ButtonKind.SECONDARY, text, onClick, modifier, enabled, key, icon, small, reason, interactionSource, pill)

/** A minor action with no border (`.btn.ghost`): `text-2` colour. `Later`, `Show all`. */
@Composable
fun QuietButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    key: String? = null,
    icon: PulseIcon? = null,
    small: Boolean = false,
    reason: String? = null,
    interactionSource: MutableInteractionSource? = null,
) = ButtonBase(ButtonKind.QUIET, text, onClick, modifier, enabled, key, icon, small, reason, interactionSource)

/** An action that destroys (`.btn.danger`, DESIGN §4.8): `failed` text with a `failed` outline. */
@Composable
fun DangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    key: String? = null,
    icon: PulseIcon? = null,
    small: Boolean = false,
    reason: String? = null,
    interactionSource: MutableInteractionSource? = null,
) = ButtonBase(ButtonKind.DANGER, text, onClick, modifier, enabled, key, icon, small, reason, interactionSource)

/**
 * A button that is only an icon (`.ib`): [size] square (32; 28 or 26 in rows and the queue),
 * radius 8, `text-2`; [selected] (a panel it opens is open) gives the `tint` fill and `text`.
 * [label] is its accessible name and its tooltip, with [key] in the tooltip; when it is disabled
 * with a [reason], the tooltip is the reason.
 */
@Composable
fun IconButton(
    icon: PulseIcon,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    key: String? = null,
    size: Dp = MikeDimens.button,
    tint: Color? = null,
    reason: String? = null,
    interactionSource: MutableInteractionSource? = null,
) {
    val colors = LocalMikeColors.current
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(MikeDimens.buttonRadius)
    val wash by washColor(source, base = if (selected) colors.tint else Color.Transparent)
    val ink = tint ?: if (selected) colors.text else colors.text2
    Box(
        modifier
            .size(size)
            .alpha(if (enabled) 1f else MikeColors.disabledAlpha)
            .control(
                shape, enabled,
                Modifier.clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
                reason = reason, tooltip = label, tooltipKey = key,
            )
            .semantics {
                contentDescription = label
                if (selected) this.selected = true
            }
            .background(wash, shape),
        contentAlignment = Alignment.Center,
    ) {
        MikeIcon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(if (size >= MikeDimens.button) MikeDimens.iconButton else MikeDimens.iconRow))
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
 * is `disabled-fill` with `disabled-ink`. [label] is its name and its tooltip, with [key]; a
 * disabled one with a [reason] shows the reason instead.
 */
@Composable
fun RoundButton(
    icon: PulseIcon,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: RoundButtonStyle = RoundButtonStyle.PRIMARY,
    enabled: Boolean = true,
    key: String? = null,
    reason: String? = null,
    interactionSource: MutableInteractionSource? = null,
) {
    val colors = LocalMikeColors.current
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val shape = MikeDimens.radiusFull
    val primaryFill by primaryFill(source)
    val (fill, ink) = when {
        !enabled -> colors.disabledFill to colors.disabledInk
        style == RoundButtonStyle.PRIMARY -> primaryFill to colors.onPrimary
        else -> Color.Transparent to colors.text
    }
    val wash by washColor(source, base = Color.Transparent)
    Box(
        modifier
            .size(MikeDimens.roundButton)
            .control(
                shape, enabled,
                Modifier.clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
                reason = reason, tooltip = label, tooltipKey = key,
            )
            .semantics { contentDescription = label }
            .background(fill, shape)
            .background(if (style == RoundButtonStyle.PRIMARY) Color.Transparent else wash, shape)
            .then(if (style == RoundButtonStyle.OUTLINED && enabled) Modifier.border(MikeDimens.border, colors.lineStrong, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        MikeIcon(icon, contentDescription = null, tint = ink, onFill = enabled && style == RoundButtonStyle.PRIMARY, modifier = Modifier.size(MikeDimens.iconButton))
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
    icon: PulseIcon?,
    small: Boolean,
    reason: String?,
    interactionSource: MutableInteractionSource?,
    pill: Boolean = false,
) {
    val colors = LocalMikeColors.current
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val shape = if (pill) MikeDimens.radiusFull else RoundedCornerShape(MikeDimens.buttonRadius)
    val primary by primaryFill(source)
    val wash by washColor(source, base = Color.Transparent)
    val fill: Color
    val ink: Color
    val line: Color
    when (kind) {
        ButtonKind.PRIMARY -> {
            fill = if (enabled) primary else colors.disabledFill
            ink = if (enabled) colors.onPrimary else colors.disabledInk
            line = Color.Transparent
        }
        ButtonKind.SECONDARY -> { fill = Color.Transparent; ink = colors.text; line = colors.lineStrong }
        ButtonKind.QUIET -> { fill = Color.Transparent; ink = colors.text2; line = Color.Transparent }
        ButtonKind.DANGER -> { fill = Color.Transparent; ink = colors.failed; line = colors.failed }
    }
    // `.btn.dis` fades the whole button; the primary one has its own disabled colours instead.
    val fade = if (enabled || kind == ButtonKind.PRIMARY) 1f else MikeColors.disabledAlpha
    Row(
        modifier
            .height(when { pill -> MikeDimens.space40; small -> MikeDimens.buttonSmall; else -> MikeDimens.button })
            .alpha(fade)
            .control(shape, enabled, Modifier.clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick), reason = reason)
            .background(fill, shape)
            .background(if (kind == ButtonKind.PRIMARY) Color.Transparent else wash, shape)
            .border(MikeDimens.border, line, shape)
            .padding(horizontal = when { pill -> MikeDimens.space16; small -> MikeDimens.buttonSmallPadding; else -> MikeDimens.buttonPadding }),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText),
    ) {
        if (icon != null) MikeIcon(icon, contentDescription = null, tint = ink, onFill = enabled && kind == ButtonKind.PRIMARY, modifier = Modifier.size(MikeDimens.iconRow))
        // A button's words are never part of a selection of the text around it (a reply, a card).
        DisableSelection {
            Label(text, if (small) MikeType.labelSm else MikeType.label, ink)
            if (key != null) KeyCap(key, inButton = true, color = ink)
        }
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
 * The fill of a filled primary control (DESIGN §11): `primary`, with 8 % of `on-primary` blended
 * in on hover and 16 % while pressed. 120 ms, none with reduced motion.
 */
@Composable
internal fun primaryFill(source: MutableInteractionSource): State<Color> {
    val colors = LocalMikeColors.current
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val target = when {
        pressed -> lerp(colors.primary, colors.onPrimary, MikeColors.primaryPressedBlend)
        hovered -> lerp(colors.primary, colors.onPrimary, MikeColors.primaryHoverBlend)
        else -> colors.primary
    }
    return animateColorAsState(target, tween(MikeMotion.duration(MikeMotion.hover, LocalReducedMotion.current), easing = MikeMotion.standard))
}

/**
 * What every control of this package carries, outermost first:
 * - a [tooltip] (with [tooltipKey]) if given; when the control is disabled with a [reason], the
 *   reason is the tooltip instead;
 * - the focus ring in [shape];
 * - the focus on a pointer press (as a Windows button takes it);
 * - for a disabled control with a [reason]: a focus target of its own, so the keyboard reaches it
 *   and the reason can be read, and the reason as its state description;
 * - [action] (a `clickable`, `toggleable` or `selectable` with its role), which gives the role
 *   and the semantics, and the focus when it is enabled.
 */
@Composable
internal fun Modifier.control(
    shape: Shape,
    enabled: Boolean,
    action: Modifier,
    reason: String? = null,
    tooltip: String? = null,
    tooltipKey: String? = null,
): Modifier {
    val requester = remember { FocusRequester() }
    val explain = !enabled && reason != null
    val tip = if (explain) reason else tooltip
    val focusOnPress = enabled || explain
    return this
        .then(if (tip != null) Modifier.tooltip(tip, if (explain) null else tooltipKey) else Modifier)
        .focusRing(shape)
        .focusRequester(requester)
        .pointerInput(focusOnPress) {
            if (!focusOnPress) return@pointerInput
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                requester.requestFocus()
            }
        }
        .then(if (explain) Modifier.semantics { stateDescription = reason!! }.focusable() else Modifier)
        .then(action)
}
