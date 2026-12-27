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

internal fun pulseArrowBack() = pulse("ArrowBack", autoMirror = true) {
    line("M11 5L4 12L11 19M5 12H14", width = 2.0f)
    dot(17.5f, 12f, 1.32f)
    dot(21f, 12f, 0.8f)
}

internal fun pulseArrowUp() = pulse("ArrowUp") {
    line("M5 11L12 4L19 11M12 5V14", width = 2.0f)
    dot(12f, 17.5f, 1.32f)
    dot(12f, 21f, 0.8f)
}

internal fun pulseChevronRight() = pulse("ChevronRight", autoMirror = true) {
    line("M9.5 5.5L16 12L9.5 18.5", width = 2.0f)
    dot(8.5f, 12f, 1.35f)
}

internal fun pulseChevronLeft() = pulse("ChevronLeft", autoMirror = true) {
    line("M14.5 5.5L8 12L14.5 18.5", width = 2.0f)
    dot(15.5f, 12f, 1.35f)
}

internal fun pulseExpandMore() = pulse("ExpandMore") {
    line("M5.5 9.5L12 16L18.5 9.5", width = 2.0f)
    dot(12f, 8.5f, 1.35f)
}

internal fun pulseExpandLess() = pulse("ExpandLess") {
    line("M5.5 14.5L12 8L18.5 14.5", width = 2.0f)
    dot(12f, 15.5f, 1.35f)
}

internal fun pulseClose() = pulse("Close") {
    line("M6 6L14 14M18 6L6 18", width = 2.05f)
    dot(17.7f, 17.7f, 1.42f)
}

internal fun pulseCheck() = pulse("Check") {
    line("M4.5 12.5L9.5 17.5L16 9.8", width = 2.1f)
    dot(19.3f, 6.2f, 1.45f)
}

internal fun pulseRemove() = pulse("Remove") {
    line("M4 12H14", width = 2.0f)
    dot(17.5f, 12f, 1.3f)
    dot(21f, 12f, 0.78f)
}

internal fun pulseMoreHoriz() = pulse("MoreHoriz") {
    dot(5.5f, 12f, 1.75f, ink)
    dot(12f, 12f, 1.75f, ink)
    dot(18.5f, 12f, 1.85f, accent)
}

internal fun pulseOpenInNew() = pulse("OpenInNew", autoMirror = true) {
    line("M12 4H6.5Q4 4 4 6.5V17.5Q4 20 6.5 20H17.5Q20 20 20 17.5V12")
    line("M14.5 4H20V9.5M14.5 9.5L19.6 4.4")
    dot(11.6f, 12.4f, 1.3f)
    dot(9.2f, 14.8f, 0.78f)
}

internal fun pulseEdit() = pulse("Edit") {
    line("M14.5 4.8L19.2 9.5L9.6 19.1L4 20.5L5.4 14.9Z")
    line("M12.6 6.7L17.3 11.4")
    dot(14.5f, 20.2f, 1.35f)
    dot(18.5f, 20.2f, 0.85f)
}

internal fun pulseRename() = pulse("Rename") {
    line("M14 4L18.4 8.4L10 16.8L5.2 17.6L6 12.8Z")
    line("M3.5 20.5H13")
    dot(16.6f, 20.5f, 1.35f)
    dot(20.2f, 20.5f, 0.82f)
}

internal fun pulseCopy() = pulse("Copy") {
    line("M9.5 14V6.5Q9.5 4 12 4H17.5Q20 4 20 6.5V14Q20 16.5 17.5 16.5H12Q9.5 16.5 9.5 14Z")
    line("M6.5 8.5Q4.5 8.5 4.5 11V17.5Q4.5 20 7 20H13")
    dot(16.4f, 20f, 1.3f)
    dot(19.6f, 20f, 0.78f)
}

internal fun pulseDelete() = pulse("Delete") {
    line("M4.5 6.5H19.5M9 6.5V4.5Q9 3.5 10 3.5H14Q15 3.5 15 4.5V6.5")
    line("M6.5 6.5L7.4 18.2Q7.6 20.5 9.8 20.5H14.2Q16.4 20.5 16.6 18.2L17.5 6.5")
    line("M10 10.5V16.5")
    dot(14f, 11.5f, 1.25f)
    dot(14f, 15.3f, 0.82f)
}

internal fun pulseRefresh() = pulse("Refresh") {
    line("M20 4.5V9.5H15M19.5 9A8.2 8.2 0 1 0 18.5 16.8")
    dot(19.8f, 13.8f, 1.32f)
    dot(19.9f, 10.6f, 0.72f)
}

internal fun pulseAutorenew() = pulse("Autorenew") {
    line("M19.5 5.5V9.5H15.5M4.5 18.5V14.5H8.5")
    line("M19 9A7.8 7.8 0 0 0 6.2 7M5 15A7.8 7.8 0 0 0 17.8 17")
    dot(12f, 12f, 1.75f)
}

internal fun pulseReset() = pulse("Reset") {
    line("M4.5 4.5V9.5H9.5M5 9A8 8 0 1 1 5.8 16.8")
    dot(12f, 12f, 1.85f)
}

internal fun pulseDownload() = pulse("Download") {
    line("M12 10V16.5M8 12.8L12 16.8L16 12.8M4.5 20H19.5")
    dot(12f, 6.8f, 1.32f)
    dot(12f, 3.6f, 0.8f)
}

internal fun pulseCloudDownload() = pulse("CloudDownload") {
    line("M7.2 15.8H6Q3 15.8 3 12.8Q3 10.3 5.4 9.8Q6 5.6 10.5 5.2Q14.6 4.8 16.4 8.2Q21 8.5 21 12.4Q21 15.8 17.5 15.8H16.8")
    line("M12 13.2V20.5M9.2 17.8L12 20.6L14.8 17.8")
    dot(12f, 9.8f, 1.35f)
}

internal fun pulseAttach() = pulse("Attach") {
    line("M16.5 7.5L9.4 14.6A2.2 2.2 0 1 0 12.5 17.7L19.6 10.6A4.2 4.2 0 0 0 13.7 4.7L6.3 12.1A6 6 0 0 0 10.2 21.3")
    dot(14.5f, 20.5f, 1.35f)
    dot(17.5f, 18.6f, 0.8f)
}

internal fun pulseCallSplit() = pulse("CallSplit", autoMirror = true) {
    line("M12 20.2V13.4L5.6 7M4.8 10.8V5.8H9.8")
    line("M15.8 9.2L18.6 6.4M14.2 5.8H19.2V10.8")
    dot(12f, 13.4f, 1.5f)
    dot(14f, 11.2f, 0.9f)
}

internal fun pulseSelectAll() = pulse("SelectAll") {
    line("M4 7.5V5.5Q4 4 5.5 4H7.5M16.5 4H18.5Q20 4 20 5.5V7.5M20 16.5V18.5Q20 20 18.5 20H16.5M7.5 20H5.5Q4 20 4 18.5V16.5")
    line("M8 8.5H16M8 12H13M8 15.5H14.5")
    dot(16.4f, 12f, 1.3f)
}

internal fun pulseSwapHoriz() = pulse("SwapHoriz") {
    line("M15 4.5L19.5 8.5L15 12.5M19 8.5H10")
    line("M9 11.5L4.5 15.5L9 19.5M5 15.5H14")
    dot(6.4f, 8.5f, 1.25f)
    dot(17.6f, 15.5f, 1.25f)
}

internal fun pulseCompress() = pulse("Compress") {
    line("M8 4.5L12 8.5L16 4.5M12 3V8.2")
    line("M8 19.5L12 15.5L16 19.5M12 21V15.8")
    line("M4 12H8.5M15.5 12H20")
    dot(12f, 12f, 1.55f)
}

internal fun pulsePlaylistAdd() = pulse("PlaylistAdd", autoMirror = true) {
    line("M3.5 6.5H15.5M3.5 11.5H13M3.5 16.5H10.5")
    line("M17.5 12.5V20M13.8 16.2H21.2", accent, 2.0f)
    dot(16.6f, 11.5f, 1.2f)
}

internal fun pulseChecklist() = pulse("Checklist") {
    line("M3.5 7.5L5.6 9.6L9.2 5.6M12.5 7.5H20.5")
    line("M3.5 16L5.6 18.1L9.2 14.1M12.5 16H15.2")
    dot(18f, 16f, 1.3f)
    dot(20.9f, 16f, 0.8f)
}

internal fun pulseSparkle() = pulse("Sparkle") {
    line("M11 3.2L12.9 8.7L18.4 10.6L12.9 12.5L11 18L9.1 12.5L3.6 10.6L9.1 8.7Z")
    dot(18.6f, 5.2f, 1.55f)
    dot(18.6f, 17.5f, 1.15f)
    dot(5.2f, 18f, 0.85f)
}

internal fun pulseTune() = pulse("Tune") {
    line("M6 3.5V9M6 15V20.5M12 3.5V14.5M12 20V20.5M18 3.5V5M18 11V20.5")
    dot(6f, 12f, 2.15f, ink)
    dot(12f, 17.4f, 2.15f)
    dot(18f, 8f, 2.15f, ink)
}
