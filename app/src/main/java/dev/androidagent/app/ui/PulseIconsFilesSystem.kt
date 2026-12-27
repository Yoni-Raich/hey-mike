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

internal fun pulseDocument() = pulse("Document", autoMirror = true) {
    line("M13.5 3H7.5Q5 3 5 5.5V18.5Q5 21 7.5 21H16.5Q19 21 19 18.5V8.5Z")
    line("M13.5 3V8.5H19")
    dot(9.4f, 14.5f, 1.15f)
    dot(13.2f, 14.5f, 0.8f)
}

internal fun pulseTextFile() = pulse("TextFile") {
    line("M13.5 3H7.5Q5 3 5 5.5V18.5Q5 21 7.5 21H16.5Q19 21 19 18.5V8.5Z")
    line("M13.5 3V8.5H19M8.5 12.2H15.5M8.5 15.8H12.5")
    dot(15.4f, 15.8f, 1.15f)
}

internal fun pulseImageFile() = pulse("ImageFile") {
    line("M6 3.5H18Q20.5 3.5 20.5 6V18Q20.5 20.5 18 20.5H6Q3.5 20.5 3.5 18V6Q3.5 3.5 6 3.5Z")
    line("M4.2 17.5L9 12.4Q10.3 11 11.7 12.4L15 15.8L17.2 13.6L20 16.5")
    dot(8.5f, 8.5f, 1.55f)
}

internal fun pulsePdfFile() = pulse("PdfFile") {
    line("M13.5 3H7.5Q5 3 5 5.5V18.5Q5 21 7.5 21H16.5Q19 21 19 18.5V8.5Z")
    line("M13.5 3V8.5H19")
    line("M8.6 17V11.8H11Q12.6 11.8 12.6 13.3Q12.6 14.8 11 14.8H8.6", width = 1.65f)
    dot(15.5f, 16.2f, 1.35f)
}

internal fun pulseAudioFile() = pulse("AudioFile") {
    line("M13.5 3H7.5Q5 3 5 5.5V18.5Q5 21 7.5 21H16.5Q19 21 19 18.5V8.5Z")
    line("M13.5 3V8.5H19M12.5 16V11.2L15.8 10.5")
    dot(10.8f, 16.2f, 1.65f)
}

internal fun pulseVideoFile() = pulse("VideoFile") {
    line("M13.5 3H7.5Q5 3 5 5.5V18.5Q5 21 7.5 21H16.5Q19 21 19 18.5V8.5Z")
    line("M13.5 3V8.5H19")
    fill("M10 11.2Q10 10.2 10.9 10.7L15 13.1Q15.8 13.6 15 14.2L10.9 16.6Q10 17.1 10 16.1Z", accent)
}

internal fun pulseArchiveFile() = pulse("ArchiveFile") {
    line("M3 7Q3 4.5 5.5 4.5H9.2L11.5 6.8H18.5Q21 6.8 21 9.3V17Q21 19.5 18.5 19.5H5.5Q3 19.5 3 17Z")
    dot(12f, 10f, 1.15f)
    dot(12f, 13f, 1.15f)
    dot(12f, 16f, 1.15f)
}

internal fun pulseNewFolder() = pulse("NewFolder") {
    line("M3 7Q3 4.5 5.5 4.5H9.2L11.5 6.8H18.5Q21 6.8 21 9.3V17Q21 19.5 18.5 19.5H5.5Q3 19.5 3 17Z")
    line("M12 10.2V16.2M9 13.2H15", accent, 1.95f)
}

internal fun pulseForum() = pulse("Forum") {
    line("M4 13.5V6.5Q4 4.5 6 4.5H14.5Q16.5 4.5 16.5 6.5V11.5Q16.5 13.5 14.5 13.5H7.5L4 16Z")
    line("M16.8 9.2H18.5Q20.5 9.2 20.5 11.2V18.5L17.5 16.5H10.5Q8.8 16.5 8.8 14.8")
    dot(8.2f, 9f, 1f)
    dot(11.8f, 9f, 1.35f)
}

internal fun pulseLayers() = pulse("Layers") {
    line("M12 3.5L20.5 8L12 12.5L3.5 8Z")
    line("M3.5 12.2L12 16.7L20.5 12.2M3.5 16.4L10 19.8")
    dot(13.8f, 19.5f, 1.25f)
    dot(17.5f, 17.6f, 0.85f)
}

internal fun pulseSearchOff() = pulse("SearchOff") {
    line("M14.5 15.8A6.8 6.8 0 0 1 4.4 7.6M7.4 4.2A6.8 6.8 0 0 1 16.8 13.2M15.8 15.8L20.8 20.8")
    line("M3.5 3.5L20.5 20.5")
    dot(10.5f, 10.5f, 1.3f)
}

internal fun pulseSchedule() = pulse("Schedule") {
    line("M17.2 4.8A8.8 8.8 0 1 0 20.8 12M12 7.2V12L15.4 14")
    dot(20.1f, 8.2f, 1.35f)
    dot(12f, 12f, 1.1f)
}

internal fun pulseTimer() = pulse("Timer") {
    line("M9.5 3H14.5M12 3V5.5M17.4 7.6L19.2 5.8")
    line("M16.5 6.8A7.6 7.6 0 1 0 19.6 13M12 9.2V13.4L14.8 15")
    dot(19.2f, 9.6f, 1.3f)
}

internal fun pulseTimerOff() = pulse("TimerOff") {
    line("M9.5 3H14.5M7.2 7.2A7.6 7.6 0 0 0 16.8 18.8M10.4 5.8A7.6 7.6 0 0 1 19.2 14.6")
    line("M4 4L20 20")
    dot(12f, 13.4f, 1.3f)
}

internal fun pulseHourglass() = pulse("Hourglass") {
    line("M6 3.5H18M6 20.5H18M7.5 3.5V6.5Q7.5 9.8 12 12Q16.5 9.8 16.5 6.5V3.5")
    line("M7.5 20.5V17.5Q7.5 14.2 12 12Q16.5 14.2 16.5 17.5V20.5")
    dot(12f, 7.6f, 1.35f)
    dot(12f, 16.8f, 1.05f)
}

internal fun pulseAccount() = pulse("Account") {
    line("M16.8 4.6A8.8 8.8 0 1 0 20.5 9.8")
    line("M14.8 9.2A2.8 2.8 0 1 1 9.2 9.2A2.8 2.8 0 1 1 14.8 9.2M6.8 18.2Q8.5 14.8 12 14.8Q15.5 14.8 17.2 18.2")
    dot(19.5f, 6.4f, 1.4f)
}

internal fun pulsePersonAdd() = pulse("PersonAdd") {
    line("M12.8 8.2A3.3 3.3 0 1 1 6.2 8.2A3.3 3.3 0 1 1 12.8 8.2M3.5 19.5Q4.2 14.8 9.5 14.8Q14.8 14.8 15.5 19.5")
    line("M18.5 8V14M15.5 11H21.5", accent, 2.0f)
}

internal fun pulseLogin() = pulse("Login", autoMirror = true) {
    line("M11 4H17.5Q20 4 20 6.5V17.5Q20 20 17.5 20H11")
    line("M11 8L15 12L11 16M7 12H14.5")
    dot(3.8f, 12f, 1.35f)
}

internal fun pulseLogout() = pulse("Logout", autoMirror = true) {
    line("M13 4H6.5Q4 4 4 6.5V17.5Q4 20 6.5 20H13")
    line("M16 8L20 12L16 16M12.5 12H19.5")
    dot(9.4f, 12f, 1.35f)
}

internal fun pulseTerminal() = pulse("Terminal") {
    line("M5.5 4H18.5Q21 4 21 6.5V17.5Q21 20 18.5 20H5.5Q3 20 3 17.5V6.5Q3 4 5.5 4Z")
    line("M7 9.5L10.5 12.2L7 15")
    dot(13.2f, 15f, 1.35f)
    dot(16.8f, 15f, 0.9f)
}

internal fun pulseBrain() = pulse("Brain") {
    line("M12 5.2C10.2 3.8 7.5 5 7.5 7.6C5 8 3.8 10.2 4.4 12.4C3.8 14.8 5.2 17 7.6 17.2C8.2 19.3 10.4 20.2 12 19")
    line("M12 5.2C13.8 3.8 16.5 5 16.5 7.6C19 8 20.2 10.2 19.6 12.4C20.2 14.8 18.8 17 16.4 17.2C15.8 19.3 13.6 20.2 12 19")
    line("M12 6.8V17.4M8.5 12.2H6.8M15.5 12.2H17.2")
    dot(9.4f, 9.4f, 1.15f)
    dot(14.6f, 9.4f, 1.15f)
    dot(14.6f, 14.8f, 0.9f)
}

internal fun pulseWrench() = pulse("Wrench") {
    line("M14.7 6.3A4.6 4.6 0 0 0 9.4 12.6L4.2 17.8A1.8 1.8 0 0 0 6.7 20.3L11.9 15.1A4.6 4.6 0 0 0 18.2 9.8L15.6 12.4L12.1 8.9Z")
    dot(18.5f, 5.5f, 1.4f)
}

internal fun pulseSubagents() = pulse("Subagents") {
    line("M7.5 6H12V18H16M12 12H15.5")
    dot(5.2f, 6f, 2.2f, ink)
    dot(18.5f, 12f, 2.15f)
    dot(18.5f, 18f, 2.15f, ink)
}

internal fun pulseAccessibility() = pulse("Accessibility") {
    line("M4.5 9.2H19.5M12 9.2V14.5L9 20.2M12 14.5L15 20.2")
    dot(12f, 5.2f, 2.05f)
}

internal fun pulseAssistant() = pulse("Assistant") {
    line("M5.5 3.5H18.5Q20.5 3.5 20.5 5.5V15Q20.5 17 18.5 17H14.5L12 20.5L9.5 17H5.5Q3.5 17 3.5 15V5.5Q3.5 3.5 5.5 3.5Z")
    dot(8.5f, 10.2f, 0.9f)
    dot(12f, 10.2f, 1.5f)
    dot(15.5f, 10.2f, 0.9f)
}

internal fun pulseFloatingWindow() = pulse("FloatingWindow") {
    line("M5.5 4.5H18.5Q21 4.5 21 7V11M3 12V7Q3 4.5 5.5 4.5M3 12V17Q3 19.5 5.5 19.5H10")
    line("M13 13H19.5Q21 13 21 14.5V18Q21 19.5 19.5 19.5H13Q11.5 19.5 11.5 18V14.5Q11.5 13 13 13Z", accent)
    dot(7.4f, 9f, 1.15f)
}

internal fun pulseLink() = pulse("Link") {
    line("M10 15.8L8.4 17.4A3.8 3.8 0 0 1 3 12L6.6 8.4A3.8 3.8 0 0 1 12 8.4")
    line("M14 8.2L15.6 6.6A3.8 3.8 0 0 1 21 12L17.4 15.6A3.8 3.8 0 0 1 12 15.6")
    dot(10.5f, 13.5f, 1.15f)
    dot(13.5f, 10.5f, 1.15f)
}

internal fun pulseGlobe() = pulse("Globe") {
    line("M17.2 4.8A8.8 8.8 0 1 0 20.8 12M3.4 12H16.5M12 3.2C8.8 6.5 8.8 17.5 12 20.8C15.2 17.5 15.2 6.5 12 3.2")
    dot(19.8f, 8.2f, 1.35f)
    dot(19.6f, 12f, 1.05f)
}
