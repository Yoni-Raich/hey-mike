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

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import dev.androidagent.app.ui.theme.MikeColors

/**
 * Pulse uses a 24 dp grid and the dots from Mike's orb. Use Color.Unspecified
 * for the original colors. Small labels and stateful controls can tint the
 * whole vector, just like a Material icon.
 */
internal object PulseIcons {
    // Core 16 icons
    val Menu by lazy {
        pulse("Menu") {
            line("M3 5.5H19 M3 12H11 M3 18.5H15")
            dot(15f, 12f, 1.45f)
            dot(19.5f, 12f, 1f)
        }
    }

    val NewChat by lazy { newChat(light = false) }
    val NewChatOnLight by lazy { newChat(light = true) }

    private fun newChat(light: Boolean) = pulse("NewChat", light) {
        line("M11 3C5.4 3 2.5 6.7 2.5 11.5Q2.5 15.8 6.5 18L5 21.5L12.5 19.5Q20.8 18.8 21 12")
        line("M18 2V8M15 5H21", accent, 2.1f)
        dot(7f, 11.6f, 0.72f)
        dot(10.5f, 11.6f, 1.08f)
        dot(14.7f, 11.6f, 1.5f)
    }

    val Add by lazy {
        pulse("Add") {
            line("M12 4V20M4 12H14")
            dot(17.5f, 12f, 1.29f)
            dot(21f, 12f, 0.73f)
        }
    }

    val Voice by lazy {
        pulse("Voice") {
            line("M6 9V15M10 5V19M14 8V16M18 10V14", width = 2.45f)
            dot(2f, 12f, 1f)
            dot(22f, 12f, 1f)
            dot(14f, 4f, 1.35f)
        }
    }

    val Camera by lazy {
        pulse("Camera") {
            line("M16.4 6H18Q22 6 22 10V16Q22 20 18 20H6Q2 20 2 16V10Q2 6 6 6L8.3 3.5H13.8L16.4 6")
            line("M15.6 10.5A4.4 4.4 0 1 1 10.6 8.8")
            dot(13.1f, 12.2f, 1.5f)
            dot(10.3f, 14.1f, 0.74f)
        }
    }

    val Media by lazy {
        pulse("Media") {
            line("M14 3H7Q3 3 3 7V16Q3 21 8 21H17Q21 21 21 17V13M3.8 17L8 12.6Q9.4 11 11 13L15.5 18.5")
            fill("M16 4Q16 2.5 17.3 3.3L22.2 6.5Q23.1 7.1 22 8L17.4 10.6Q16 11.4 16 10Z", accent)
            dot(8f, 7.7f, 1.35f)
        }
    }

    val Files by lazy {
        pulse("Files") {
            line("M2.5 16V7Q2.5 4 5.5 4H9L12 6.5H18Q22 6.5 22 10.6M3 17L6 12Q6.8 10.6 9 10.6H12M22 14L20.6 17.6Q19.6 20.3 16 20.3H5.3Q2.5 20.3 2.5 17.1V15.6")
            dot(15.8f, 10.6f, 1.38f)
            dot(19.1f, 10.6f, 0.75f)
        }
    }

    val Search by lazy {
        pulse("Search") {
            line("M16.8 13A7.6 7.6 0 1 0 13 16.8M16.1 16.1L21.5 21.5")
            dot(7f, 10f, 0.75f)
            dot(10f, 10f, 1f)
            dot(13.6f, 10f, 1.35f)
        }
    }

    val Pin by lazy {
        pulse("Pin") {
            line("M4 20L9 15 M4 10.5L13.5 20L14 15L19 10L21.5 10L14 2.5L14 5L9 10Z")
            dot(13f, 10.8f, 1.3f)
        }
    }

    val Share by lazy {
        pulse("Share") {
            line("M9.2 12A3.3 3.3 0 1 1 2.6 12A3.3 3.3 0 1 1 9.2 12M9 14L15.5 17.8M21 19A2.8 2.8 0 1 1 15.4 19A2.8 2.8 0 1 1 21 19")
            dot(10.6f, 9f, 0.78f)
            dot(14f, 7.1f, 1.2f)
            dot(18.5f, 4.6f, 2.5f)
        }
    }

    val Laptop by lazy {
        pulse("Laptop") {
            line("M4 14V7Q4 4 7 4H17Q20 4 20 7V14M1.5 17H9L10.5 18H13.5L15 17H22.5Q21 20 18 20H6Q3 20 1.5 17Z")
            dot(9f, 10f, 0.7f)
            dot(12f, 10f, 1f)
            dot(15.6f, 10f, 1.32f)
        }
    }

    val Phone by lazy {
        pulse("Phone") {
            line("M17.8 9V5Q17.8 2.3 15 2.3H9Q6.2 2.3 6.2 5V19Q6.2 21.7 9 21.7H15Q17.8 21.7 17.8 19V18M10.4 18H13.6")
            dot(17.8f, 12.4f, 1.35f)
            dot(17.8f, 15.8f, 0.72f)
        }
    }

    val Settings by lazy {
        pulse("Settings") {
            line("M3 6H10M18 6H21M3 12H5M13 12H21M3 18H12M20 18H21")
            dot(14f, 6f, 2.28f)
            dot(9f, 12f, 2.28f, ink)
            dot(16f, 18f, 2.28f, ink)
        }
    }

    val History by lazy {
        pulse("History") {
            line("M3 4V9H8M3.4 8.2A9 9 0 1 1 12 21M12 7V12L15.5 14")
            dot(8f, 20f, 1.32f)
            dot(4.8f, 17.6f, 0.92f)
            dot(3f, 14.4f, 0.66f)
        }
    }

    val Mic by lazy {
        pulse("Mic") {
            line("M8.5 11V6Q8.5 2.5 12 2.5Q15.5 2.5 15.5 6V11Q15.5 14.4 12 14.4Q8.5 14.4 8.5 11M5 11Q5.5 18 12 18Q18.5 18 19 11M12 18V21.8")
            dot(12f, 6.5f, 1.32f)
            dot(12f, 9.9f, 0.8f)
        }
    }

    val Send by lazy { send(light = false) }
    val SendOnLight by lazy { send(light = true) }

    private fun send(light: Boolean) = pulse("Send", light) {
        line("M4 11L12 3L20 11M12 4V13", width = 2.5f)
        dot(12f, 17f, 1.4f)
        dot(12f, 21f, 0.9f)
    }

    // Navigation, arrows & editing actions (PulseIconsNav.kt)
    val ArrowBack by lazy { pulseArrowBack() }
    val ArrowUp by lazy { pulseArrowUp() }
    val ChevronRight by lazy { pulseChevronRight() }
    val ChevronLeft by lazy { pulseChevronLeft() }
    val ExpandMore by lazy { pulseExpandMore() }
    val ExpandLess by lazy { pulseExpandLess() }
    val Close by lazy { pulseClose() }
    val Check by lazy { pulseCheck() }
    val Remove by lazy { pulseRemove() }
    val MoreHoriz by lazy { pulseMoreHoriz() }
    val OpenInNew by lazy { pulseOpenInNew() }
    val Edit by lazy { pulseEdit() }
    val Rename by lazy { pulseRename() }
    val Copy by lazy { pulseCopy() }
    val Delete by lazy { pulseDelete() }
    val Refresh by lazy { pulseRefresh() }
    val Autorenew by lazy { pulseAutorenew() }
    val Reset by lazy { pulseReset() }
    val Download by lazy { pulseDownload() }
    val CloudDownload by lazy { pulseCloudDownload() }
    val Attach by lazy { pulseAttach() }
    val CallSplit by lazy { pulseCallSplit() }
    val SelectAll by lazy { pulseSelectAll() }
    val SwapHoriz by lazy { pulseSwapHoriz() }
    val Compress by lazy { pulseCompress() }
    val PlaylistAdd by lazy { pulsePlaylistAdd() }
    val Checklist by lazy { pulseChecklist() }
    val Sparkle by lazy { pulseSparkle() }
    val Tune by lazy { pulseTune() }

    // Media, status, visibility & security (PulseIconsMediaStatus.kt)
    val Play by lazy { pulsePlay() }
    val Pause by lazy { pulsePause() }
    val Stop by lazy { pulseStop() }
    val SkipNext by lazy { pulseSkipNext() }
    val MicOff by lazy { pulseMicOff() }
    val VolumeUp by lazy { pulseVolumeUp() }
    val VolumeOff by lazy { pulseVolumeOff() }
    val Info by lazy { pulseInfo() }
    val CheckCircle by lazy { pulseCheckCircle() }
    val Warning by lazy { pulseWarning() }
    val Error by lazy { pulseError() }
    val InfoSolid by lazy { pulseInfoSolid() }
    val CheckCircleSolid by lazy { pulseCheckCircleSolid() }
    val WarningSolid by lazy { pulseWarningSolid() }
    val ErrorSolid by lazy { pulseErrorSolid() }
    val Visibility by lazy { pulseVisibility() }
    val VisibilityOff by lazy { pulseVisibilityOff() }
    val Lock by lazy { pulseLock() }
    val LockOpen by lazy { pulseLockOpen() }
    val Key by lazy { pulseKey() }
    val Shield by lazy { pulseShield() }
    val VerifiedShield by lazy { pulseVerifiedShield() }

    // Files, library, accounts & system tools (PulseIconsFilesSystem.kt)
    val Document by lazy { pulseDocument() }
    val TextFile by lazy { pulseTextFile() }
    val ImageFile by lazy { pulseImageFile() }
    val PdfFile by lazy { pulsePdfFile() }
    val AudioFile by lazy { pulseAudioFile() }
    val VideoFile by lazy { pulseVideoFile() }
    val ArchiveFile by lazy { pulseArchiveFile() }
    val NewFolder by lazy { pulseNewFolder() }
    val Forum by lazy { pulseForum() }
    val Layers by lazy { pulseLayers() }
    val SearchOff by lazy { pulseSearchOff() }
    val Schedule by lazy { pulseSchedule() }
    val Timer by lazy { pulseTimer() }
    val TimerOff by lazy { pulseTimerOff() }
    val Hourglass by lazy { pulseHourglass() }
    val Account by lazy { pulseAccount() }
    val PersonAdd by lazy { pulsePersonAdd() }
    val Login by lazy { pulseLogin() }
    val Logout by lazy { pulseLogout() }
    val Terminal by lazy { pulseTerminal() }
    val Brain by lazy { pulseBrain() }
    val Wrench by lazy { pulseWrench() }
    val Subagents by lazy { pulseSubagents() }
    val Accessibility by lazy { pulseAccessibility() }
    val Assistant by lazy { pulseAssistant() }
    val FloatingWindow by lazy { pulseFloatingWindow() }
    val Link by lazy { pulseLink() }
    val Globe by lazy { pulseGlobe() }

    // Connectivity, device & action tiles (PulseIconsDevice.kt)
    val Wifi by lazy { pulseWifi() }
    val Bluetooth by lazy { pulseBluetooth() }
    val Notifications by lazy { pulseNotifications() }
    val Bolt by lazy { pulseBolt() }
    val Star by lazy { pulseStar() }
    val Heart by lazy { pulseHeart() }
    val Alarm by lazy { pulseAlarm() }
    val FlashlightOn by lazy { pulseFlashlightOn() }
    val FlashlightOff by lazy { pulseFlashlightOff() }
    val Sun by lazy { pulseSun() }
    val Moon by lazy { pulseMoon() }
    val Music by lazy { pulseMusic() }
    val Message by lazy { pulseMessage() }
    val Location by lazy { pulseLocation() }
    val Home by lazy { pulseHome() }
    val Power by lazy { pulsePower() }
    val Lightbulb by lazy { pulseLightbulb() }
    val Fan by lazy { pulseFan() }
    val Tv by lazy { pulseTv() }
    val Car by lazy { pulseCar() }
    val Rotate by lazy { pulseRotate() }
    val Airplane by lazy { pulseAirplane() }
    val Battery by lazy { pulseBattery() }

    /** Every distinct symbol in the Pulse catalog, for verification and previews. */
    val catalog: List<Pair<String, ImageVector>> by lazy {
        listOf(
            "Menu" to Menu, "NewChat" to NewChat, "Add" to Add, "Voice" to Voice,
            "Camera" to Camera, "Media" to Media, "Files" to Files, "Search" to Search,
            "Pin" to Pin, "Share" to Share, "Laptop" to Laptop, "Phone" to Phone,
            "Settings" to Settings, "History" to History, "Mic" to Mic, "Send" to Send,
            "ArrowBack" to ArrowBack, "ArrowUp" to ArrowUp, "ChevronRight" to ChevronRight, "ChevronLeft" to ChevronLeft,
            "ExpandMore" to ExpandMore, "ExpandLess" to ExpandLess, "Close" to Close, "Check" to Check,
            "Remove" to Remove, "MoreHoriz" to MoreHoriz, "OpenInNew" to OpenInNew, "Edit" to Edit,
            "Rename" to Rename, "Copy" to Copy, "Delete" to Delete, "Refresh" to Refresh,
            "Autorenew" to Autorenew, "Reset" to Reset, "Download" to Download, "CloudDownload" to CloudDownload,
            "Attach" to Attach, "CallSplit" to CallSplit, "SelectAll" to SelectAll, "SwapHoriz" to SwapHoriz,
            "Compress" to Compress, "PlaylistAdd" to PlaylistAdd, "Checklist" to Checklist, "Sparkle" to Sparkle,
            "Tune" to Tune, "Play" to Play, "Pause" to Pause, "Stop" to Stop,
            "SkipNext" to SkipNext, "MicOff" to MicOff, "VolumeUp" to VolumeUp, "VolumeOff" to VolumeOff,
            "Info" to Info, "CheckCircle" to CheckCircle, "Warning" to Warning, "Error" to Error,
            "InfoSolid" to InfoSolid, "CheckCircleSolid" to CheckCircleSolid, "WarningSolid" to WarningSolid, "ErrorSolid" to ErrorSolid,
            "Visibility" to Visibility, "VisibilityOff" to VisibilityOff, "Lock" to Lock, "LockOpen" to LockOpen,
            "Key" to Key, "Shield" to Shield, "VerifiedShield" to VerifiedShield, "Document" to Document,
            "TextFile" to TextFile, "ImageFile" to ImageFile, "PdfFile" to PdfFile, "AudioFile" to AudioFile,
            "VideoFile" to VideoFile, "ArchiveFile" to ArchiveFile, "NewFolder" to NewFolder, "Forum" to Forum,
            "Layers" to Layers, "SearchOff" to SearchOff, "Schedule" to Schedule, "Timer" to Timer,
            "TimerOff" to TimerOff, "Hourglass" to Hourglass, "Account" to Account, "PersonAdd" to PersonAdd,
            "Login" to Login, "Logout" to Logout, "Terminal" to Terminal, "Brain" to Brain,
            "Wrench" to Wrench, "Subagents" to Subagents, "Accessibility" to Accessibility, "Assistant" to Assistant,
            "FloatingWindow" to FloatingWindow, "Link" to Link, "Globe" to Globe, "Wifi" to Wifi,
            "Bluetooth" to Bluetooth, "Notifications" to Notifications, "Bolt" to Bolt, "Star" to Star,
            "Heart" to Heart, "Alarm" to Alarm, "FlashlightOn" to FlashlightOn, "FlashlightOff" to FlashlightOff,
            "Sun" to Sun, "Moon" to Moon, "Music" to Music, "Message" to Message,
            "Location" to Location, "Home" to Home, "Power" to Power, "Lightbulb" to Lightbulb,
            "Fan" to Fan, "Tv" to Tv, "Car" to Car, "Rotate" to Rotate,
            "Airplane" to Airplane, "Battery" to Battery,
        )
    }
}

internal inline fun pulse(
    name: String,
    light: Boolean = false,
    autoMirror: Boolean = false,
    draw: PulseDrawing.() -> Unit,
): ImageVector {
    val builder = ImageVector.Builder(
        name = "Pulse.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = autoMirror,
    )
    PulseDrawing(builder, light).draw()
    return builder.build()
}

internal class PulseDrawing(private val builder: ImageVector.Builder, light: Boolean) {
    val ink = if (light) MikeColors.onPrimary else MikeColors.text
    val accent = if (light) lerp(MikeColors.onAccent, MikeColors.accent, 0.3f) else MikeColors.accent

    fun line(data: String, color: Color = ink, width: Float = 1.85f) {
        builder.addPath(
            pathData = addPathNodes(data),
            stroke = SolidColor(color),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }

    fun fill(data: String, color: Color = ink, evenOdd: Boolean = false) {
        builder.addPath(
            pathData = addPathNodes(data),
            pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
            fill = SolidColor(color),
        )
    }

    fun dot(x: Float, y: Float, radius: Float, color: Color = accent) {
        builder.path(fill = SolidColor(color)) {
            moveTo(x - radius, y)
            arcToRelative(radius, radius, 0f, false, true, radius * 2, 0f)
            arcToRelative(radius, radius, 0f, false, true, -radius * 2, 0f)
            close()
        }
    }
}
