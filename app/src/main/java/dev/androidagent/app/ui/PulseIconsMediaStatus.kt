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

internal fun pulsePlay() = pulse("Play", autoMirror = true) {
    line("M7 5.2Q7 3.6 8.5 4.4L19.4 10.8Q20.7 11.6 19.4 12.6L8.5 19.4Q7 20.3 7 18.6Z", width = 1.95f)
    dot(11.4f, 12f, 1.65f)
}

internal fun pulsePause() = pulse("Pause") {
    line("M8 5.4V18.6", ink, 2.75f)
    line("M16 5.4V18.6", accent, 2.75f)
}

internal fun pulseStop() = pulse("Stop") {
    line("M14 5H7.5Q5 5 5 7.5V16.5Q5 19 7.5 19H16.5Q19 19 19 16.5V10.5", width = 2.1f)
    dot(18.2f, 6.2f, 1.65f)
}

internal fun pulseSkipNext() = pulse("SkipNext", autoMirror = true) {
    line("M5.5 6.2Q5.5 4.8 6.8 5.6L14.8 11.1Q15.8 11.8 14.8 12.6L6.8 18.3Q5.5 19.1 5.5 17.7Z")
    line("M18.5 5.5V18.5", accent, 2.35f)
}

internal fun pulseMicOff() = pulse("MicOff") {
    line("M8.6 9.8V6Q8.6 2.8 12 2.8Q15.4 2.8 15.4 6V11.2Q15.4 13.6 13.5 14.3")
    line("M5.2 11.2Q5.7 17.8 12 17.8Q14.5 17.8 16.3 16.6M12 17.8V21.5")
    line("M4 4L20 20", width = 1.95f)
    dot(12f, 6.2f, 1.22f)
}

internal fun pulseVolumeUp() = pulse("VolumeUp", autoMirror = true) {
    line("M4 9.5H7.5L12.5 5.2V18.8L7.5 14.5H4Q3 14.5 3 13.5V10.5Q3 9.5 4 9.5Z")
    line("M15.8 8.8A4.8 4.8 0 0 1 15.8 15.2")
    dot(19.6f, 8.2f, 1.15f)
    dot(20.6f, 12f, 1.45f)
    dot(19.6f, 15.8f, 1.15f)
}

internal fun pulseVolumeOff() = pulse("VolumeOff", autoMirror = true) {
    line("M4 9.5H7.5L12.5 5.2V18.8L7.5 14.5H4Q3 14.5 3 13.5V10.5Q3 9.5 4 9.5Z")
    line("M16 9.5L21 14.5M21 9.5L17.4 13.1")
    dot(16f, 14.8f, 1.25f)
}

internal fun pulseInfo() = pulse("Info") {
    line("M16.5 4.3A8.8 8.8 0 1 0 19.7 7.5M12 11.5V16.8")
    dot(12f, 8f, 1.35f)
    dot(19.3f, 4.7f, 1.1f)
}

internal fun pulseCheckCircle() = pulse("CheckCircle") {
    line("M17.2 4.8A8.8 8.8 0 1 0 20.6 10.2")
    line("M8.2 12.4L11 15.2L16.2 9.4")
    dot(19.6f, 6.5f, 1.45f)
}

internal fun pulseWarning() = pulse("Warning") {
    line("M10.4 4.2Q12 1.8 13.6 4.2L20.8 17.5Q22 19.8 19.3 19.8H4.7Q2 19.8 3.2 17.5Z")
    line("M12 9.2V13.8")
    dot(12f, 16.9f, 1.32f)
}

internal fun pulseError() = pulse("Error") {
    line("M16.5 4.3A8.8 8.8 0 1 0 19.7 7.5M12 7.5V13.2")
    dot(12f, 16.6f, 1.38f)
    dot(19.3f, 4.7f, 1.1f)
}

internal fun pulseInfoSolid() = pulse("InfoSolid") {
    fill(
        "M15.6 3.5A9.2 9.2 0 1 0 20.5 8.4A3.55 3.55 0 0 1 15.6 3.5Z " +
            "M11 10.8H13V17H11Z M11 7.2H13V9.2H11Z",
        evenOdd = true,
    )
    dot(18.6f, 5.4f, 1.85f)
}

internal fun pulseCheckCircleSolid() = pulse("CheckCircleSolid") {
    fill(
        "M15.6 3.5A9.2 9.2 0 1 0 20.5 8.4A3.55 3.55 0 0 1 15.6 3.5Z " +
            "M7.4 12.2L8.9 10.7L11 12.8L15.4 8.2L16.9 9.7L11 15.8Z",
        evenOdd = true,
    )
    dot(18.6f, 5.4f, 1.85f)
}

internal fun pulseWarningSolid() = pulse("WarningSolid") {
    fill(
        "M10.3 3.6Q12 1.2 13.7 3.6L21 17.4Q22.2 19.8 19.4 19.8H4.6Q1.8 19.8 3 17.4Z " +
            "M11 8.6H13V14H11Z M11 15.6H13V17.6H11Z",
        evenOdd = true,
    )
    dot(19.6f, 6.2f, 1.6f)
}

internal fun pulseErrorSolid() = pulse("ErrorSolid") {
    fill(
        "M15.6 3.5A9.2 9.2 0 1 0 20.5 8.4A3.55 3.55 0 0 1 15.6 3.5Z " +
            "M11 7H13V13.2H11Z M11 14.9H13V16.9H11Z",
        evenOdd = true,
    )
    dot(18.6f, 5.4f, 1.85f)
}

internal fun pulseVisibility() = pulse("Visibility") {
    line("M2.4 12C5 6.8 8.5 5.2 12 5.2C15.5 5.2 19 6.8 21.6 12C19 17.2 15.5 18.8 12 18.8C8.5 18.8 5 17.2 2.4 12Z")
    line("M14.7 10.3A3.2 3.2 0 1 1 10.6 9.1")
    dot(12f, 12f, 1.6f)
}

internal fun pulseVisibilityOff() = pulse("VisibilityOff") {
    line("M3.4 10.2C2.9 10.8 2.6 11.4 2.4 12C5 17.2 8.5 18.8 12 18.8C13.6 18.8 15.2 18.3 16.8 17.3")
    line("M9.8 5.5C10.5 5.3 11.3 5.2 12 5.2C15.5 5.2 19 6.8 21.6 12C21 13.1 20.3 14.1 19.6 14.9")
    line("M4 4L20 20")
    dot(12f, 12f, 1.45f)
}

internal fun pulseLock() = pulse("Lock") {
    line("M7.5 10.5V7.5A4.5 4.5 0 0 1 16.5 7.5V10.5")
    line("M19 13V18Q19 20.5 16.5 20.5H7.5Q5 20.5 5 18V13Q5 10.5 7.5 10.5H16.5Q19 10.5 19 13Z")
    dot(12f, 14.8f, 1.55f)
    dot(12f, 17.9f, 0.85f)
}

internal fun pulseLockOpen() = pulse("LockOpen") {
    line("M8 10.5V7.5A4.4 4.4 0 0 1 16.2 5.4")
    line("M19 13V18Q19 20.5 16.5 20.5H7.5Q5 20.5 5 18V13Q5 10.5 7.5 10.5H16.5Q19 10.5 19 13Z")
    dot(12f, 15.4f, 1.55f)
    dot(16.6f, 7.6f, 0.9f)
}

internal fun pulseKey() = pulse("Key") {
    line("M11.6 12A4.3 4.3 0 1 1 3 12A4.3 4.3 0 1 1 11.6 12M11.8 12H21M18.2 12V15.5M21 12V14.5")
    dot(7.3f, 12f, 1.45f)
}

internal fun pulseShield() = pulse("Shield") {
    line("M12 2.8L19.2 5.6V11.2C19.2 16 16.1 19.6 12 21.2C7.9 19.6 4.8 16 4.8 11.2V5.6Z")
    dot(12f, 10.2f, 1.45f)
    dot(12f, 14f, 0.9f)
}

internal fun pulseVerifiedShield() = pulse("VerifiedShield") {
    line("M12 2.8L19.2 5.6V11.2C19.2 16 16.1 19.6 12 21.2C7.9 19.6 4.8 16 4.8 11.2V5.6Z")
    line("M8.8 12.2L11 14.4L14.4 10.6")
    dot(16.2f, 8.6f, 1.25f)
}
