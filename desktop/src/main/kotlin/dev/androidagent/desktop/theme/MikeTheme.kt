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

package dev.androidagent.desktop.theme

import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.text.MikeStrings

/** The colours of the current theme. Read outside [MikeTheme], it fails. */
val LocalMikeColors: ProvidableCompositionLocal<MikeColors> =
    staticCompositionLocalOf { error("LocalMikeColors is read outside MikeTheme") }

/** True when motion is reduced: no pulse, no slide, spinners become still glyphs. */
val LocalReducedMotion: ProvidableCompositionLocal<Boolean> = staticCompositionLocalOf { false }

/** The texts of the current language. Read outside [MikeTheme], it fails. */
val LocalStrings: ProvidableCompositionLocal<MikeStrings> =
    staticCompositionLocalOf { error("LocalStrings is read outside MikeTheme") }

/**
 * The message text size of the settings (`UiPrefs.messageTextSize`, 14 to 17), in sp. The
 * messages list provides it from the preferences; the Markdown renderer and the message rows
 * draw their text with `MikeType.forMessage` at this size.
 */
val LocalMessageTextSize: ProvidableCompositionLocal<Int> = staticCompositionLocalOf { MikeType.MESSAGE_SIZE_DEFAULT }

/** The smallest and the largest [MikeTheme] scale. */
val MikeScales = 0.8f..2.0f

/**
 * The whole look of Mike: colours of [mode], the layout direction of [language], the density
 * times [scale] (kept to [MikeScales]), the font scale times [textScale] (the system's text size,
 * so only text grows), and a Material 3 theme filled from the tokens so a stock Material
 * component inside takes the design's colours and Heebo.
 */
@Composable
fun MikeTheme(
    mode: ThemeMode,
    language: Language,
    scale: Float = 1f,
    reducedMotion: Boolean = false,
    textScale: Float = 1f,
    content: @Composable () -> Unit,
) {
    val colors = MikeColors.of(mode)
    val outer = LocalDensity.current
    val factor = scale.coerceIn(MikeScales)
    val density = remember(outer, factor, textScale) { Density(outer.density * factor, outer.fontScale * textScale) }
    val scheme = remember(colors) { materialScheme(colors) }
    MaterialTheme(colorScheme = scheme, typography = materialTypography) {
        CompositionLocalProvider(
            LocalMikeColors provides colors,
            LocalStrings provides MikeStrings.of(language),
            LocalReducedMotion provides reducedMotion,
            LocalLayoutDirection provides if (language.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            LocalDensity provides density,
            LocalContentColor provides colors.text,
            LocalTextStyle provides MikeType.body,
            LocalTextSelectionColors provides TextSelectionColors(colors.accent, colors.accent.copy(alpha = 0.4f)),
            content = content,
        )
    }
}

/** Material 3 roles from the tokens (DESIGN §10.1), and every other role too, so nothing is Material's purple. */
private fun materialScheme(c: MikeColors) = ColorScheme(
    primary = c.primary,
    onPrimary = c.onPrimary,
    primaryContainer = c.bubble,
    onPrimaryContainer = c.text,
    inversePrimary = c.accent,
    secondary = c.accent,
    onSecondary = c.onAccent,
    secondaryContainer = c.doneBg,
    onSecondaryContainer = c.accent,
    tertiary = c.warm,
    onTertiary = c.canvas,
    tertiaryContainer = c.needsBg,
    onTertiaryContainer = c.needs,
    background = c.canvas,
    onBackground = c.text,
    surface = c.surface,
    onSurface = c.text,
    surfaceVariant = c.surface,
    onSurfaceVariant = c.text2,
    surfaceTint = c.surface,
    inverseSurface = c.primary,
    inverseOnSurface = c.onPrimary,
    error = c.failed,
    onError = c.canvas,
    errorContainer = c.failedBg,
    onErrorContainer = c.failed,
    outline = c.lineStrong,
    outlineVariant = c.line,
    scrim = c.scrim,
    surfaceBright = c.raised,
    surfaceContainer = c.surface,
    surfaceContainerHigh = c.raised,
    surfaceContainerHighest = c.raised,
    surfaceContainerLow = c.sunken,
    surfaceContainerLowest = c.canvas,
    surfaceDim = c.canvas,
)

private val materialTypography = Typography(
    displayLarge = MikeType.display,
    displayMedium = MikeType.display,
    displaySmall = MikeType.display,
    headlineLarge = MikeType.titleLg,
    headlineMedium = MikeType.titleLg,
    headlineSmall = MikeType.titleLg,
    titleLarge = MikeType.titleLg,
    titleMedium = MikeType.title,
    titleSmall = MikeType.label,
    bodyLarge = MikeType.bodyLg,
    bodyMedium = MikeType.body,
    bodySmall = MikeType.caption,
    labelLarge = MikeType.label,
    labelMedium = MikeType.label,
    labelSmall = MikeType.caption,
)
