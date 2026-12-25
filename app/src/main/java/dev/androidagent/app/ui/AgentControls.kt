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

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.androidagent.core.SetupImportance
import dev.androidagent.core.SetupState
import kotlin.math.PI
import kotlin.math.cos
import kotlinx.coroutines.delay
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.IconButton
import androidx.compose.ui.semantics.heading
import dev.androidagent.app.ui.theme.MikeType
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

/** One fade out and back, and the time between two steps of it. */
private const val PULSE_MS = 1_800f
private const val PULSE_STEP_MS = 66L

// Small pieces the screen used to hand-roll in several places. Keeping one
// copy of each is what makes "green means done" mean the same thing
// everywhere in the app.

/**
 * Whether what is composed here can be seen. A closed drawer stays composed, and the pulse of a
 * running chat's row in it redrew the screen at the display's full rate for as long as the run took.
 */
internal val LocalOnScreen = compositionLocalOf { true }

/**
 * The readiness marker. [pulsing] is for states that are actively changing, so
 * a connecting or preparing step does not read as finished.
 */
@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier, size: Dp = 9.dp, pulsing: Boolean = false) {
    val pulse = if (pulsing && animationsEnabled() && LocalOnScreen.current) {
        val strength = remember { mutableFloatStateOf(1f) }
        LaunchedEffect(Unit) {
            // Ends here where endless animations are off, as in a UI test.
            withInfiniteAnimationFrameNanos { }
            val start = System.nanoTime()
            while (true) {
                // A slow fade needs few steps; it runs for as long as a task does.
                delay(PULSE_STEP_MS)
                val turn = (System.nanoTime() - start) / 1_000_000f / PULSE_MS
                strength.floatValue = 0.675f + 0.325f * cos(turn * 2f * PI.toFloat())
            }
        }
        strength
    } else null
    val dot = modifier.size(size)
    val animated = if (pulse == null) dot else dot.graphicsLayer { alpha = pulse.value }
    Box(animated.clip(CircleShape).background(color))
}

/** Teal when done, white while working, red when the system blocked it, grey when untouched. */
@Composable
fun readinessColor(state: SetupState): Color = when (state) {
    SetupState.DONE -> MaterialTheme.colorScheme.secondary
    SetupState.WORKING -> MaterialTheme.colorScheme.primary
    SetupState.BLOCKED -> MaterialTheme.colorScheme.error
    SetupState.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** Spoken form of a readiness state, so the dot is not the only carrier of meaning. */
fun readinessWord(state: SetupState): String = when (state) {
    SetupState.DONE -> "Done"
    SetupState.WORKING -> "In progress"
    SetupState.BLOCKED -> "Needs attention"
    SetupState.PENDING -> "Not set up"
}

/**
 * Button content that swaps its icon for a spinner while it works. Every
 * button that can be busy used to spell this out itself, with different
 * spacing each time.
 */
@Composable
fun RowScope.LoadingButtonContent(
    loading: Boolean,
    icon: ImageVector,
    label: String,
    loadingLabel: String = label,
    spinnerColor: Color? = null,
) {
    if (loading) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = spinnerColor ?: MaterialTheme.colorScheme.primary,
        )
    } else {
        Icon(icon, contentDescription = null)
    }
    Spacer(Modifier.width(8.dp))
    Text(if (loading) loadingLabel else label, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/**
 * A page whose own words are all English, laid out left to right on a Hebrew phone too: mirrored,
 * its lines stood on both sides by their length. What a person writes still takes its own direction.
 */
@Composable
internal fun EnglishPage(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
}

/** The one header of a page that fills the screen: the way back, the title, and at most a few actions. */
@Composable
internal fun PageHeader(title: String, back: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = back) }
        Text(title, Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, style = MikeType.titleLg)
        actions()
    }
}

/** One line of the settings hub: marker, what it is, where it stands, and a way in. */
@Composable
fun SettingsHubRow(
    icon: ImageVector,
    title: String,
    summary: String,
    onClick: () -> Unit,
    state: SetupState? = null,
    importance: SetupImportance = SetupImportance.REQUIRED,
    /** A short verb shown at the end, such as "Set up" or "Fix", in place of "Optional". */
    action: String? = null,
) {
    val spoken = state?.let { "${readinessWord(it)}. " }.orEmpty()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 4.dp, vertical = 8.dp)
            .semantics { contentDescription = "$title. $spoken$summary" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                // The dot marks only rows that need something. On every row
                // it said "on" a third time, next to the summary and "On".
                if (state != null && state != SetupState.DONE) {
                    StatusDot(
                        color = readinessColor(state),
                        size = 7.dp,
                        pulsing = state == SetupState.WORKING,
                        modifier = Modifier.padding(end = 6.dp),
                    )
                }
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state == SetupState.BLOCKED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (action != null) {
            Text(
                action,
                style = MaterialTheme.typography.labelLarge,
                color = when (state) {
                    SetupState.BLOCKED -> MaterialTheme.colorScheme.error
                    SetupState.DONE -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.secondary
                },
            )
        } else if (importance != SetupImportance.REQUIRED && state != null && state != SetupState.DONE) {
            Text(
                "Optional",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
