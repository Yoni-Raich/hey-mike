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

internal fun pulseWifi() = pulse("Wifi") {
    line("M3 9.2A13 13 0 0 1 21 9.2M6.2 12.8A8.5 8.5 0 0 1 17.8 12.8M9.4 16.2A4 4 0 0 1 14.6 16.2")
    dot(12f, 19.2f, 1.65f)
}

internal fun pulseBluetooth() = pulse("Bluetooth") {
    line("M7 7.5L17 16.5L12 20.5V3.5L17 7.5L7 16.5")
    dot(19.2f, 12f, 1.3f)
}

internal fun pulseNotifications() = pulse("Notifications") {
    line("M6.5 15V10.5A5.5 5.5 0 0 1 17.5 10.5V15L19.5 17.5H4.5Z")
    line("M9.8 20.2A2.4 2.4 0 0 0 14.2 20.2")
    dot(17.8f, 6.2f, 1.45f)
}

internal fun pulseBolt() = pulse("Bolt") {
    line("M13.5 3L5.5 13.2H11.8L10.5 21L18.5 10.8H12.2Z")
    dot(18.8f, 5.2f, 1.35f)
}

internal fun pulseStar() = pulse("Star") {
    line("M12 3.2L14.6 8.6L20.5 9.4L16.2 13.5L17.3 19.4L12 16.5L6.7 19.4L7.8 13.5L3.5 9.4L9.4 8.6Z")
    dot(12f, 11.8f, 1.45f)
}

internal fun pulseHeart() = pulse("Heart") {
    line("M12 20.2C12 20.2 3.5 14.8 3.5 9.2A4.6 4.6 0 0 1 12 6.6A4.6 4.6 0 0 1 20.5 9.2C20.5 14.8 12 20.2 12 20.2Z")
    dot(12f, 12.4f, 1.45f)
}

internal fun pulseAlarm() = pulse("Alarm") {
    line("M4.2 6.2L7.4 3.5M19.8 6.2L16.6 3.5M12 8.5V13L15.2 14.8")
    line("M17.2 6.4A7.6 7.6 0 1 0 19.6 13")
    dot(19.2f, 9.6f, 1.32f)
}

internal fun pulseFlashlightOn() = pulse("FlashlightOn") {
    line("M7 5H17V8L15 10.8V19.5Q15 21 13.5 21H10.5Q9 21 9 19.5V10.8L7 8Z")
    dot(12f, 2.3f, 1.2f)
    dot(12f, 14.2f, 1.35f)
}

internal fun pulseFlashlightOff() = pulse("FlashlightOff") {
    line("M8.8 5H17V8L15 10.8V12.8M9 12.2V19.5Q9 21 10.5 21H13.5Q15 21 15 19.5V18.2")
    line("M4 4L20 20")
    dot(12f, 16.2f, 1.2f)
}

internal fun pulseSun() = pulse("Sun") {
    line("M16.2 12A4.2 4.2 0 1 1 7.8 12A4.2 4.2 0 1 1 16.2 12")
    line("M12 3V4.8M12 19.2V21M3 12H4.8M19.2 12H21M5.6 5.6L6.9 6.9M17.1 17.1L18.4 18.4M18.4 5.6L17.1 6.9M6.9 17.1L5.6 18.4")
    dot(12f, 12f, 1.5f)
}

internal fun pulseMoon() = pulse("Moon") {
    line("M19.6 14.5A7.8 7.8 0 0 1 9.5 4.4A8.2 8.2 0 1 0 19.6 14.5Z")
    dot(16.8f, 6.4f, 1.45f)
    dot(19.6f, 9.4f, 0.9f)
}

internal fun pulseMusic() = pulse("Music") {
    line("M10.5 17.2V6.2L19.5 4.2V14.8")
    dot(8.2f, 17.5f, 2.3f, ink)
    dot(17.2f, 15.2f, 2.3f)
}

internal fun pulseMessage() = pulse("Message") {
    line("M5.5 4H18.5Q21 4 21 6.5V14.5Q21 17 18.5 17H9.5L4.5 20.5V17Q3 17 3 14.5V6.5Q3 4 5.5 4Z")
    dot(8.4f, 10.5f, 0.9f)
    dot(12f, 10.5f, 1.2f)
    dot(15.8f, 10.5f, 1.5f)
}

internal fun pulseLocation() = pulse("Location") {
    line("M12 21.2C12 21.2 18.8 14.8 18.8 9.8A6.8 6.8 0 1 0 5.2 9.8C5.2 14.8 12 21.2 12 21.2Z")
    dot(12f, 9.8f, 2.15f)
}

internal fun pulseHome() = pulse("Home") {
    line("M3.5 11.2L12 3.8L20.5 11.2M6 9.5V19Q6 20.5 7.5 20.5H16.5Q18 20.5 18 19V9.5")
    dot(12f, 14.8f, 1.6f)
}

internal fun pulsePower() = pulse("Power") {
    line("M12 3.2V11.2M7.2 6.6A7.8 7.8 0 1 0 16.8 6.6")
    dot(12f, 14.5f, 1.45f)
}

internal fun pulseLightbulb() = pulse("Lightbulb") {
    line("M9.2 16.8H14.8M10 20.2H14M8.8 16.8C8.6 14.6 6.2 13.1 6.2 9.8A5.8 5.8 0 1 1 17.8 9.8C17.8 13.1 15.4 14.6 15.2 16.8")
    dot(12f, 9.8f, 1.65f)
}

internal fun pulseFan() = pulse("Fan") {
    line("M3.5 8.5H14.5A2.5 2.5 0 1 0 12 6M3.5 12.5H18.5A2.5 2.5 0 1 1 16 15M3.5 16.5H10.5A2 2 0 1 1 8.5 18.5")
    dot(19.5f, 8.5f, 1.35f)
}

internal fun pulseTv() = pulse("Tv") {
    line("M5.5 4.5H18.5Q21 4.5 21 7V15Q21 17.5 18.5 17.5H5.5Q3 17.5 3 15V7Q3 4.5 5.5 4.5ZM8.5 20.5H15.5")
    dot(9.4f, 11f, 0.9f)
    dot(12f, 11f, 1.2f)
    dot(15f, 11f, 1.5f)
}

internal fun pulseCar() = pulse("Car") {
    line("M5.2 11L7.2 6.2Q7.8 5 9.2 5H14.8Q16.2 5 16.8 6.2L18.8 11")
    line("M4 11H20Q21 11 21 12.2V17Q21 18 20 18H19V19.5H16.5V18H7.5V19.5H5V18H4Q3 18 3 17V12.2Q3 11 4 11Z")
    dot(7.5f, 14.5f, 1.35f)
    dot(16.5f, 14.5f, 1.35f)
}

internal fun pulseRotate() = pulse("Rotate") {
    line("M7.5 8.5L13.5 2.5Q14.5 1.5 15.5 2.5L21.5 8.5Q22.5 9.5 21.5 10.5L15.5 16.5Q14.5 17.5 13.5 16.5L7.5 10.5Q6.5 9.5 7.5 8.5Z")
    line("M3.5 13A8.8 8.8 0 0 0 11 20.5")
    dot(14.5f, 9.5f, 1.4f)
}

internal fun pulseAirplane() = pulse("Airplane") {
    line("M12 3.2V20.2M12 9.2L4 13.8V15.5L12 13L20 15.5V13.8Z M9 20L12 18.4L15 20")
    dot(12f, 6.2f, 1.3f)
}

internal fun pulseBattery() = pulse("Battery") {
    line("M9.5 3H14.5M7 5.5H17Q18.5 5.5 18.5 7V19Q18.5 20.5 17 20.5H7Q5.5 20.5 5.5 19V7Q5.5 5.5 7 5.5Z")
    dot(12f, 10f, 1.3f)
    dot(12f, 13.5f, 1.3f)
    dot(12f, 17f, 1.3f)
}
