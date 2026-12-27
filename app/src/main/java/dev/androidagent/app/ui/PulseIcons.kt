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
import dev.androidagent.pulse.Pulse
import dev.androidagent.pulse.PulseIcon
import dev.androidagent.pulse.PulseShape
import dev.androidagent.pulse.PulseTone

/**
 * The shared Pulse drawings (`:pulse-icons`) in the phone's colors. Use Color.Unspecified
 * for the original colors. Small labels and stateful controls can tint the
 * whole vector, just like a Material icon.
 */
internal object PulseIcons {
    // Core 16 icons
    val Menu by lazy { Pulse.Menu.vector() }
    val NewChat by lazy { Pulse.NewChat.vector() }
    val NewChatOnLight by lazy { Pulse.NewChat.vector(light = true) }
    val Add by lazy { Pulse.Add.vector() }
    val Voice by lazy { Pulse.Voice.vector() }
    val Camera by lazy { Pulse.Camera.vector() }
    val Media by lazy { Pulse.Media.vector() }
    val Files by lazy { Pulse.Files.vector() }
    val Search by lazy { Pulse.Search.vector() }
    val Pin by lazy { Pulse.Pin.vector() }
    val Share by lazy { Pulse.Share.vector() }
    val Laptop by lazy { Pulse.Laptop.vector() }
    val Phone by lazy { Pulse.Phone.vector() }
    val Settings by lazy { Pulse.Settings.vector() }
    val History by lazy { Pulse.History.vector() }
    val Mic by lazy { Pulse.Mic.vector() }
    val Send by lazy { Pulse.Send.vector() }
    val SendOnLight by lazy { Pulse.Send.vector(light = true) }

    // Navigation, arrows & editing actions
    val ArrowBack by lazy { Pulse.ArrowBack.vector() }
    val ArrowUp by lazy { Pulse.ArrowUp.vector() }
    val ChevronRight by lazy { Pulse.ChevronRight.vector() }
    val ChevronLeft by lazy { Pulse.ChevronLeft.vector() }
    val ExpandMore by lazy { Pulse.ExpandMore.vector() }
    val ExpandLess by lazy { Pulse.ExpandLess.vector() }
    val Close by lazy { Pulse.Close.vector() }
    val Check by lazy { Pulse.Check.vector() }
    val Remove by lazy { Pulse.Remove.vector() }
    val MoreHoriz by lazy { Pulse.MoreHoriz.vector() }
    val OpenInNew by lazy { Pulse.OpenInNew.vector() }
    val Edit by lazy { Pulse.Edit.vector() }
    val Rename by lazy { Pulse.Rename.vector() }
    val Copy by lazy { Pulse.Copy.vector() }
    val Delete by lazy { Pulse.Delete.vector() }
    val Refresh by lazy { Pulse.Refresh.vector() }
    val Autorenew by lazy { Pulse.Autorenew.vector() }
    val Reset by lazy { Pulse.Reset.vector() }
    val Download by lazy { Pulse.Download.vector() }
    val CloudDownload by lazy { Pulse.CloudDownload.vector() }
    val Attach by lazy { Pulse.Attach.vector() }
    val CallSplit by lazy { Pulse.CallSplit.vector() }
    val SelectAll by lazy { Pulse.SelectAll.vector() }
    val SwapHoriz by lazy { Pulse.SwapHoriz.vector() }
    val Compress by lazy { Pulse.Compress.vector() }
    val PlaylistAdd by lazy { Pulse.PlaylistAdd.vector() }
    val Checklist by lazy { Pulse.Checklist.vector() }
    val Sparkle by lazy { Pulse.Sparkle.vector() }
    val Tune by lazy { Pulse.Tune.vector() }

    // Media, status, visibility & security
    val Play by lazy { Pulse.Play.vector() }
    val Pause by lazy { Pulse.Pause.vector() }
    val Stop by lazy { Pulse.Stop.vector() }
    val SkipNext by lazy { Pulse.SkipNext.vector() }
    val MicOff by lazy { Pulse.MicOff.vector() }
    val VolumeUp by lazy { Pulse.VolumeUp.vector() }
    val VolumeOff by lazy { Pulse.VolumeOff.vector() }
    val Info by lazy { Pulse.Info.vector() }
    val CheckCircle by lazy { Pulse.CheckCircle.vector() }
    val Warning by lazy { Pulse.Warning.vector() }
    val Error by lazy { Pulse.Error.vector() }
    val InfoSolid by lazy { Pulse.InfoSolid.vector() }
    val CheckCircleSolid by lazy { Pulse.CheckCircleSolid.vector() }
    val WarningSolid by lazy { Pulse.WarningSolid.vector() }
    val ErrorSolid by lazy { Pulse.ErrorSolid.vector() }
    val Visibility by lazy { Pulse.Visibility.vector() }
    val VisibilityOff by lazy { Pulse.VisibilityOff.vector() }
    val Lock by lazy { Pulse.Lock.vector() }
    val LockOpen by lazy { Pulse.LockOpen.vector() }
    val Key by lazy { Pulse.Key.vector() }
    val Shield by lazy { Pulse.Shield.vector() }
    val VerifiedShield by lazy { Pulse.VerifiedShield.vector() }

    // Files, library, accounts & system tools
    val Document by lazy { Pulse.Document.vector() }
    val TextFile by lazy { Pulse.TextFile.vector() }
    val ImageFile by lazy { Pulse.ImageFile.vector() }
    val PdfFile by lazy { Pulse.PdfFile.vector() }
    val AudioFile by lazy { Pulse.AudioFile.vector() }
    val VideoFile by lazy { Pulse.VideoFile.vector() }
    val ArchiveFile by lazy { Pulse.ArchiveFile.vector() }
    val NewFolder by lazy { Pulse.NewFolder.vector() }
    val Forum by lazy { Pulse.Forum.vector() }
    val Layers by lazy { Pulse.Layers.vector() }
    val SearchOff by lazy { Pulse.SearchOff.vector() }
    val Schedule by lazy { Pulse.Schedule.vector() }
    val Timer by lazy { Pulse.Timer.vector() }
    val TimerOff by lazy { Pulse.TimerOff.vector() }
    val Hourglass by lazy { Pulse.Hourglass.vector() }
    val Account by lazy { Pulse.Account.vector() }
    val PersonAdd by lazy { Pulse.PersonAdd.vector() }
    val Login by lazy { Pulse.Login.vector() }
    val Logout by lazy { Pulse.Logout.vector() }
    val Terminal by lazy { Pulse.Terminal.vector() }
    val Brain by lazy { Pulse.Brain.vector() }
    val Wrench by lazy { Pulse.Wrench.vector() }
    val Subagents by lazy { Pulse.Subagents.vector() }
    val Accessibility by lazy { Pulse.Accessibility.vector() }
    val Assistant by lazy { Pulse.Assistant.vector() }
    val FloatingWindow by lazy { Pulse.FloatingWindow.vector() }
    val Link by lazy { Pulse.Link.vector() }
    val Globe by lazy { Pulse.Globe.vector() }

    // Connectivity, device & action tiles
    val Wifi by lazy { Pulse.Wifi.vector() }
    val Bluetooth by lazy { Pulse.Bluetooth.vector() }
    val Notifications by lazy { Pulse.Notifications.vector() }
    val Bolt by lazy { Pulse.Bolt.vector() }
    val Star by lazy { Pulse.Star.vector() }
    val Heart by lazy { Pulse.Heart.vector() }
    val Alarm by lazy { Pulse.Alarm.vector() }
    val FlashlightOn by lazy { Pulse.FlashlightOn.vector() }
    val FlashlightOff by lazy { Pulse.FlashlightOff.vector() }
    val Sun by lazy { Pulse.Sun.vector() }
    val Moon by lazy { Pulse.Moon.vector() }
    val Music by lazy { Pulse.Music.vector() }
    val Message by lazy { Pulse.Message.vector() }
    val Location by lazy { Pulse.Location.vector() }
    val Home by lazy { Pulse.Home.vector() }
    val Power by lazy { Pulse.Power.vector() }
    val Lightbulb by lazy { Pulse.Lightbulb.vector() }
    val Fan by lazy { Pulse.Fan.vector() }
    val Tv by lazy { Pulse.Tv.vector() }
    val Car by lazy { Pulse.Car.vector() }
    val Rotate by lazy { Pulse.Rotate.vector() }
    val Airplane by lazy { Pulse.Airplane.vector() }
    val Battery by lazy { Pulse.Battery.vector() }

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

/** The drawing as a Compose vector; [light] is for an icon on a filled primary control. */
private fun PulseIcon.vector(light: Boolean = false): ImageVector {
    val ink = if (light) MikeColors.onPrimary else MikeColors.text
    val accent = if (light) lerp(MikeColors.onAccent, MikeColors.accent, 0.3f) else MikeColors.accent
    val builder = ImageVector.Builder(
        name = "Pulse.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = autoMirror,
    )
    for (shape in shapes) {
        val paint = SolidColor(if (shape.tone == PulseTone.INK) ink else accent)
        when (shape) {
            is PulseShape.Line -> builder.addPath(
                pathData = addPathNodes(shape.path),
                stroke = paint,
                strokeLineWidth = shape.width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            is PulseShape.Fill -> builder.addPath(
                pathData = addPathNodes(shape.path),
                pathFillType = if (shape.evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
                fill = paint,
            )
            is PulseShape.Dot -> builder.path(fill = paint) {
                val r = shape.radius
                moveTo(shape.x - r, shape.y)
                arcToRelative(r, r, 0f, false, true, r * 2, 0f)
                arcToRelative(r, r, 0f, false, true, -r * 2, 0f)
                close()
            }
        }
    }
    return builder.build()
}
