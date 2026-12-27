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

package dev.androidagent.pulse

// Symbols that only the Windows app shows today.

internal fun pulseArrowForward() = pulse("ArrowForward", autoMirror = true) {
    line("M13 5L20 12L13 19M19 12H10", width = 2.0f)
    dot(6.5f, 12f, 1.32f)
    dot(3f, 12f, 0.8f)
}

internal fun pulseSideArea() = pulse("SideArea", autoMirror = true) {
    line("M14.5 19.5H5.5Q3 19.5 3 17V7Q3 4.5 5.5 4.5H18.5Q21 4.5 21 7V17Q21 19.5 18.5 19.5H14.5V4.5")
    dot(17.8f, 9f, 1.3f)
    dot(17.8f, 12.6f, 0.85f)
}

internal fun pulsePaste() = pulse("Paste") {
    line("M8.5 5H7Q4.5 5 4.5 7.5V18.5Q4.5 21 7 21H17Q19.5 21 19.5 18.5V7.5Q19.5 5 17 5H15.5")
    line("M10 3H14Q15.5 3 15.5 4.5V5.5Q15.5 7 14 7H10Q8.5 7 8.5 5.5V4.5Q8.5 3 10 3Z")
    line("M8.5 12H15.5M8.5 16H12")
    dot(15.4f, 16f, 1.15f)
}

internal fun pulseUsage() = pulse("Usage") {
    line("M5.5 20V14.5M12 20V5M18.5 20V12.5", width = 2.45f)
    dot(18.5f, 8.2f, 1.4f)
    dot(18.5f, 4.8f, 0.85f)
}

internal fun pulseKeyboard() = pulse("Keyboard") {
    line("M5 5.5H19Q21.5 5.5 21.5 8V16Q21.5 18.5 19 18.5H5Q2.5 18.5 2.5 16V8Q2.5 5.5 5 5.5ZM8.5 15H15.5")
    dot(7.4f, 10.2f, 0.85f)
    dot(11.8f, 10.2f, 1.1f)
    dot(16.6f, 10.2f, 1.35f)
}

internal fun pulseHub() = pulse("Hub") {
    line("M12 9V6.5M9.6 13.7L7 15.6M14.4 13.7L17 15.6")
    dot(12f, 4.2f, 2.1f, ink)
    dot(5.1f, 17f, 2.1f, ink)
    dot(18.9f, 17f, 2.1f, ink)
    dot(12f, 12f, 2.4f)
}
