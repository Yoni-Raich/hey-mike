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
    /** The rail of places at the list's start edge; it is inside the list's width. */
    val rail = 56.dp
    val searchButton = 36.dp
    val searchButtonRadius = 10.dp
    val newChatCard = 42.dp
    val placeBadge = 24.dp
    val filterChip = 28.dp
    val filterChipRadius = 14.dp
    val sectionHeader = 28.dp
    /** The least height of a row, and the unit of its slide. */
    val row = 44.dp
    val rowRadius = 12.dp
    val rowInset = 8.dp
    val rowPaddingVertical = 5.dp
    val rowPaddingInline = 8.dp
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
    val composerRadius = 26.dp
    val heroOrb = 160.dp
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

    // Shared components (task A5; mockup CSS unless said otherwise).
    /** Mockup `.btn`: padding-inline 12; `.btn.sm` 10. */
    val buttonPadding = 12.dp
    val buttonSmallPadding = 10.dp
    /** Mockup `.mi`, `.chip`, `.btn`: the gap between an icon and its text. */
    val gapIconText = 6.dp
    /** Mockup `.menu`: the narrowest menu (the list menu, `width:200px`). */
    val menuMinWidth = 200.dp
    /** Mockup `.mi`: padding 6/10 and gap 10. */
    val menuItemPaddingVertical = 6.dp
    val menuItemPaddingHorizontal = 10.dp
    /** Mockup `.mi` check and icon slot (`width:14px`); the check icon is drawn this size. */
    val menuCheck = 14.dp
    /** Between an anchor and the surface beside it, and the surface's margin from the window edges. Not in the design. */
    val anchorGap = 4.dp
    val overlayMargin = 8.dp
    /** Mockup `.toastin`: `bottom:20px`, padding-inline 14/8, gap 12. */
    val toastBottom = 20.dp
    val toastPaddingStart = 14.dp
    val toastPaddingEnd = 8.dp
    /** Mockup `kbd`: radius 4, padding-inline 5; `.k` (a key inside a button) padding-inline 4. */
    val keyCapRadius = 4.dp
    val keyCapPadding = 5.dp
    val keyCapSmallPadding = 4.dp
    /** Mockup settings toggle: 36x20, knob 16; in a menu 30x18, knob 14. */
    val toggleWidth = 36.dp
    val toggleHeight = 20.dp
    val toggleKnob = 16.dp
    val toggleSmallWidth = 30.dp
    val toggleSmallHeight = 18.dp
    val toggleSmallKnob = 14.dp
    /** Mockup 08 radio: 18 with a 2 border and an 8 dot. The checkbox takes the same box (not in the design). */
    val radio = 18.dp
    val radioBorder = 2.dp
    val radioDot = 8.dp
    val checkboxRadius = 4.dp
    /** Mockup `.opt`: radius 10, padding 6/10. */
    val optionRowRadius = 10.dp
    val optionRowPaddingVertical = 6.dp
    val optionRowPaddingHorizontal = 10.dp
    /** Mockup `.tabs`: padding-inline 16/8; a tab's underline 2. */
    val tabsPaddingStart = 16.dp
    val tabsPaddingEnd = 8.dp
    val tabUnderline = 2.dp
    /** Mockup `.seg`: padding 2, radius 12; a segment's padding-inline 9/10. */
    val segmentGroupPadding = 2.dp
    val segmentGroupRadius = 12.dp
    val segmentPaddingStart = 9.dp
    val segmentPaddingEnd = 10.dp
    /** Mockup settings row: padding 12/0, gap 16. */
    val settingRowPadding = 12.dp
    val settingRowGap = 16.dp
    /** Text fields: 32 high like a button (DESIGN §10.3 radius 8), padding-inline 10. */
    val fieldPadding = 10.dp
    /** The scrollbar: not in the design; a thin bar on the end edge. */
    val scrollbar = 6.dp
    val scrollbarMinThumb = 24.dp
    /** The scrollbar's gap from the end edge. Not in the design. */
    val scrollbarInset = 2.dp
    /** The widest toast before its text is cut. Not in the design. */
    val toastMaxWidth = 560.dp
    /** Tooltips: not in the design; padding 4/8, radius 6, at most this wide. */
    val tooltipPaddingVertical = 4.dp
    val tooltipPaddingHorizontal = 8.dp
    val tooltipMaxWidth = 320.dp
    /** The 1 dp border of controls and raised layers. */
    val border = 1.dp
    /** Status glyphs (DESIGN §4.1): 16. */
    val glyph = 16.dp

    // Sizes the groups kept as private constants until task W (tier C3).

    /** The model menu's columns (DESIGN §5.7): engines 200, models 300. */
    val modelMenuStart = 200.dp
    val modelMenuEnd = 300.dp

    /** The permission menu (mockup 07-D). */
    val permissionMenu = 340.dp

    /** The slash menu, and the most its list grows before it scrolls. */
    val slashMenu = 360.dp
    val slashListMax = 360.dp

    /** The column of the place picker and of first run (mockups 08, 11). */
    val placePicker = 560.dp
    val firstRunColumn = 560.dp

    /** The find bar (mockup 14 `.find`): the field 180 plus its icon, radius 10. */
    val findField = 204.dp
    val findBarRadius = 10.dp

    /** The run pill's mini orb (DESIGN §4.2). */
    val runPillGlyph = 14.dp
}
