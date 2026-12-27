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

package dev.androidagent.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

/**
 * Material's roles, all from [MikeColors]. A role left out falls back to Material's own
 * purple-gray, so the ones Mike's components read are all set.
 */
private val AgentDarkColors = with(MikeColors) {
    darkColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = bubble,
        onPrimaryContainer = primary,
        secondary = accent,
        onSecondary = onAccent,
        secondaryContainer = doneBg,
        onSecondaryContainer = accent,
        tertiary = warm,
        onTertiary = onPrimary,
        tertiaryContainer = doneBg,
        onTertiaryContainer = text,
        background = canvas,
        onBackground = text,
        surface = surface,
        onSurface = text,
        surfaceVariant = raised,
        onSurfaceVariant = text2,
        surfaceDim = sunken,
        surfaceBright = lineRaised,
        surfaceContainerLowest = chrome,
        surfaceContainerLow = surface,
        surfaceContainer = raised,
        surfaceContainerHigh = raised,
        surfaceContainerHighest = lineRaised,
        surfaceTint = surface,
        inverseSurface = raised,
        inverseOnSurface = text,
        inversePrimary = accent,
        outline = lineStrong,
        outlineVariant = lineRaised,
        error = failed,
        onError = failedBg,
        errorContainer = failedBg,
        onErrorContainer = failed,
    )
}

internal fun agentTypography(): Typography = with(MikeType) {
    Typography(
        displayLarge = display, displayMedium = display, displaySmall = display,
        headlineLarge = display, headlineMedium = display, headlineSmall = titleLg,
        titleLarge = titleLg, titleMedium = title, titleSmall = label,
        bodyLarge = message, bodyMedium = body, bodySmall = caption,
        labelLarge = label, labelMedium = labelSm, labelSmall = labelSm,
    )
}

private val AgentShapes = Shapes(
    extraSmall = MikeShapes.small, small = MikeShapes.small, medium = MikeShapes.medium,
    large = MikeShapes.large, extraLarge = MikeShapes.sheet,
)

private val AgentTypography = agentTypography()

@Composable
fun AndroidAgentTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = AgentDarkColors, typography = AgentTypography, shapes = AgentShapes, content = content)
}
