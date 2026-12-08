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

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * Spacing, radii and component sizes. DESIGN §10.3 and the sizes DESIGN gives (§3.2, §4.x, §12)
 * win; the mockup CSS fills what DESIGN does not give (ruling 10). Paddings of four sides follow
 * the CSS order top, end, bottom, start.
 */
object MikeDimens {
    // Spacing scale (§10.3).
    val space2 = 2.dp
    val space4 = 4.dp
    val space8 = 8.dp
    val space12 = 12.dp
    val space16 = 16.dp
    val space20 = 20.dp
    val space24 = 24.dp
    val space32 = 32.dp
    val space40 = 40.dp
    val space56 = 56.dp

    // Radii (§10.3): 6 inline code and small inner chips; 8 buttons and inputs; 12 rows, menu
    // items, code blocks; 16 cards, dock, dialogs, palette; 20 bubbles and composer; full for
    // dots, round buttons and chips.
    val radius6 = 6.dp
    val radius8 = 8.dp
    val radius12 = 12.dp
    val radius16 = 16.dp
    val radius20 = 20.dp
    val radiusFull: Shape = CircleShape

    // Icons (§10.5).
    val iconButton = 20.dp
    val iconRow = 16.dp
    val iconChip = 12.dp

    // Targets and focus (§12).
    val minTarget = 32.dp
    val denseTarget = 24.dp
    val focusRing = 2.dp
    val focusGap = 2.dp

    // Window and list (§4.1; mockup).
    val titleBar = 32.dp
    val listHeader = 52.dp
    val searchButton = 36.dp
    val searchButtonRadius = 10.dp
    val filterChip = 28.dp
    val filterChipRadius = 14.dp
    val sectionHeader = 28.dp
    val row = 56.dp
    val rowRadius = 12.dp
    val rowInset = 8.dp
    val rowPaddingTop = 8.dp
    val rowPaddingInline = 8.dp
    val rowPaddingBottom = 9.dp
    val listContentPadding = 12.dp
    val listFooter = 48.dp
    val folderChipMax = 120.dp

    // Pane (§3.2, §4.2; mockup).
    val paneHeader = 56.dp
    val paneHeaderPaddingStart = 20.dp
    val paneHeaderPaddingEnd = 10.dp
    val runPill = 28.dp
    val button = 32.dp
    val buttonRadius = 8.dp
    val buttonSmall = 28.dp
    val roundButton = 36.dp
    val jumpButton = 36.dp
    val messageColumnMax = 760.dp
    val messageColumnPadding = 32.dp
    val messageColumnPaddingNarrow = 16.dp
    /** Below this pane width the column padding is [messageColumnPaddingNarrow]. */
    val messageColumnNarrowBelow = 600.dp
    val bubbleRadius = 20.dp
    val bubblePaddingVertical = 12.dp
    val bubblePaddingHorizontal = 16.dp
    /** A bubble is at most this share of the column. */
    const val bubbleMaxFraction = 0.8f
    val codeBlockRadius = 12.dp
    val codeBlockHeader = 32.dp
    val activityHeader = 36.dp
    val activityStep = 30.dp
    val findBar = 40.dp

    // Composer and dock (§4.2; mockup).
    val composerMinField = 56.dp
    /** The field grows to at most this share of the pane height. */
    const val composerMaxFraction = 0.4f
    val composerRadius = 20.dp
    val composerPaddingTop = 12.dp
    val composerPaddingEnd = 10.dp
    val composerPaddingBottom = 8.dp
    val composerPaddingStart = 16.dp
    val segment = 28.dp
    val segmentRadius = 10.dp
    val chip = 28.dp
    val attachmentChip = 32.dp
    val attachmentChipRadius = 10.dp
    val cardRadius = 16.dp
    val cardPaddingVertical = 14.dp
    val cardPaddingHorizontal = 16.dp
    val commandBlockRadius = 10.dp
    val optionRow = 36.dp
    val queueHeader = 38.dp

    // Side area (§3.2; mockup).
    val sideArea = 360.dp
    val sideAreaMin = 300.dp
    val sideAreaMax = 560.dp
    val sideTabs = 44.dp
    val sideTabGap = 18.dp

    // Overlays (§4.7, §4.8; mockup).
    val menuRadius = 12.dp
    val menuPadding = 6.dp
    val menuItem = 34.dp
    val menuItemRadius = 8.dp
    val dialog = 440.dp
    val dialogPaddingTop = 22.dp
    val dialogPaddingInline = 24.dp
    val dialogPaddingBottom = 18.dp
    val palette = 640.dp
    /** The palette's top edge sits at this share of the window height. */
    const val paletteTopFraction = 0.12f
    val paletteRadius = 16.dp
    val paletteInput = 48.dp
    val toast = 40.dp
    val toastRadius = 12.dp
}
