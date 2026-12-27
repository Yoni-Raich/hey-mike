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

/**
 * Mike's icons, for the phone and Windows: a 24 dp grid and the dots from Mike's orb. Change a
 * drawing here and both apps change. docs/ICON_REVIEW.md lists them and the rules.
 */
object Pulse {
    // Core 16 icons
    val Menu = pulse("Menu") {
        line("M3 5.5H19 M3 12H11 M3 18.5H15")
        dot(15f, 12f, 1.45f)
        dot(19.5f, 12f, 1f)
    }

    val NewChat = pulse("NewChat") {
        line("M11 3C5.4 3 2.5 6.7 2.5 11.5Q2.5 15.8 6.5 18L5 21.5L12.5 19.5Q20.8 18.8 21 12")
        line("M18 2V8M15 5H21", accent, 2.1f)
        dot(7f, 11.6f, 0.72f)
        dot(10.5f, 11.6f, 1.08f)
        dot(14.7f, 11.6f, 1.5f)
    }

    val Add = pulse("Add") {
        line("M12 4V20M4 12H14")
        dot(17.5f, 12f, 1.29f)
        dot(21f, 12f, 0.73f)
    }

    val Voice = pulse("Voice") {
        line("M6 9V15M10 5V19M14 8V16M18 10V14", width = 2.45f)
        dot(2f, 12f, 1f)
        dot(22f, 12f, 1f)
        dot(14f, 4f, 1.35f)
    }

    val Camera = pulse("Camera") {
        line("M16.4 6H18Q22 6 22 10V16Q22 20 18 20H6Q2 20 2 16V10Q2 6 6 6L8.3 3.5H13.8L16.4 6")
        line("M15.6 10.5A4.4 4.4 0 1 1 10.6 8.8")
        dot(13.1f, 12.2f, 1.5f)
        dot(10.3f, 14.1f, 0.74f)
    }

    val Media = pulse("Media") {
        line("M14 3H7Q3 3 3 7V16Q3 21 8 21H17Q21 21 21 17V13M3.8 17L8 12.6Q9.4 11 11 13L15.5 18.5")
        fill("M16 4Q16 2.5 17.3 3.3L22.2 6.5Q23.1 7.1 22 8L17.4 10.6Q16 11.4 16 10Z", accent)
        dot(8f, 7.7f, 1.35f)
    }

    val Files = pulse("Files") {
        line("M2.5 16V7Q2.5 4 5.5 4H9L12 6.5H18Q22 6.5 22 10.6M3 17L6 12Q6.8 10.6 9 10.6H12M22 14L20.6 17.6Q19.6 20.3 16 20.3H5.3Q2.5 20.3 2.5 17.1V15.6")
        dot(15.8f, 10.6f, 1.38f)
        dot(19.1f, 10.6f, 0.75f)
    }

    val Search = pulse("Search") {
        line("M16.8 13A7.6 7.6 0 1 0 13 16.8M16.1 16.1L21.5 21.5")
        dot(7f, 10f, 0.75f)
        dot(10f, 10f, 1f)
        dot(13.6f, 10f, 1.35f)
    }

    val Pin = pulse("Pin") {
        line("M4 20L9 15 M4 10.5L13.5 20L14 15L19 10L21.5 10L14 2.5L14 5L9 10Z")
        dot(13f, 10.8f, 1.3f)
    }

    val Share = pulse("Share") {
        line("M9.2 12A3.3 3.3 0 1 1 2.6 12A3.3 3.3 0 1 1 9.2 12M9 14L15.5 17.8M21 19A2.8 2.8 0 1 1 15.4 19A2.8 2.8 0 1 1 21 19")
        dot(10.6f, 9f, 0.78f)
        dot(14f, 7.1f, 1.2f)
        dot(18.5f, 4.6f, 2.5f)
    }

    val Laptop = pulse("Laptop") {
        line("M4 14V7Q4 4 7 4H17Q20 4 20 7V14M1.5 17H9L10.5 18H13.5L15 17H22.5Q21 20 18 20H6Q3 20 1.5 17Z")
        dot(9f, 10f, 0.7f)
        dot(12f, 10f, 1f)
        dot(15.6f, 10f, 1.32f)
    }

    val Phone = pulse("Phone") {
        line("M17.8 9V5Q17.8 2.3 15 2.3H9Q6.2 2.3 6.2 5V19Q6.2 21.7 9 21.7H15Q17.8 21.7 17.8 19V18M10.4 18H13.6")
        dot(17.8f, 12.4f, 1.35f)
        dot(17.8f, 15.8f, 0.72f)
    }

    val Settings = pulse("Settings") {
        line("M3 6H10M18 6H21M3 12H5M13 12H21M3 18H12M20 18H21")
        dot(14f, 6f, 2.28f)
        dot(9f, 12f, 2.28f, ink)
        dot(16f, 18f, 2.28f, ink)
    }

    val History = pulse("History") {
        line("M3 4V9H8M3.4 8.2A9 9 0 1 1 12 21M12 7V12L15.5 14")
        dot(8f, 20f, 1.32f)
        dot(4.8f, 17.6f, 0.92f)
        dot(3f, 14.4f, 0.66f)
    }

    val Mic = pulse("Mic") {
        line("M8.5 11V6Q8.5 2.5 12 2.5Q15.5 2.5 15.5 6V11Q15.5 14.4 12 14.4Q8.5 14.4 8.5 11M5 11Q5.5 18 12 18Q18.5 18 19 11M12 18V21.8")
        dot(12f, 6.5f, 1.32f)
        dot(12f, 9.9f, 0.8f)
    }

    val Send = pulse("Send") {
        line("M4 11L12 3L20 11M12 4V13", width = 2.5f)
        dot(12f, 17f, 1.4f)
        dot(12f, 21f, 0.9f)
    }

    // Navigation, arrows & editing actions (PulseIconsNav.kt)
    val ArrowBack = pulseArrowBack()
    val ArrowUp = pulseArrowUp()
    val ChevronRight = pulseChevronRight()
    val ChevronLeft = pulseChevronLeft()
    val ExpandMore = pulseExpandMore()
    val ExpandLess = pulseExpandLess()
    val Close = pulseClose()
    val Check = pulseCheck()
    val Remove = pulseRemove()
    val MoreHoriz = pulseMoreHoriz()
    val OpenInNew = pulseOpenInNew()
    val Edit = pulseEdit()
    val Rename = pulseRename()
    val Copy = pulseCopy()
    val Delete = pulseDelete()
    val Refresh = pulseRefresh()
    val Autorenew = pulseAutorenew()
    val Reset = pulseReset()
    val Download = pulseDownload()
    val CloudDownload = pulseCloudDownload()
    val Attach = pulseAttach()
    val CallSplit = pulseCallSplit()
    val SelectAll = pulseSelectAll()
    val SwapHoriz = pulseSwapHoriz()
    val Compress = pulseCompress()
    val PlaylistAdd = pulsePlaylistAdd()
    val Checklist = pulseChecklist()
    val Sparkle = pulseSparkle()
    val Tune = pulseTune()

    // Media, status, visibility & security (PulseIconsMediaStatus.kt)
    val Play = pulsePlay()
    val Pause = pulsePause()
    val Stop = pulseStop()
    val SkipNext = pulseSkipNext()
    val MicOff = pulseMicOff()
    val VolumeUp = pulseVolumeUp()
    val VolumeOff = pulseVolumeOff()
    val Info = pulseInfo()
    val CheckCircle = pulseCheckCircle()
    val Warning = pulseWarning()
    val Error = pulseError()
    val InfoSolid = pulseInfoSolid()
    val CheckCircleSolid = pulseCheckCircleSolid()
    val WarningSolid = pulseWarningSolid()
    val ErrorSolid = pulseErrorSolid()
    val Visibility = pulseVisibility()
    val VisibilityOff = pulseVisibilityOff()
    val Lock = pulseLock()
    val LockOpen = pulseLockOpen()
    val Key = pulseKey()
    val Shield = pulseShield()
    val VerifiedShield = pulseVerifiedShield()

    // Files, library, accounts & system tools (PulseIconsFilesSystem.kt)
    val Document = pulseDocument()
    val TextFile = pulseTextFile()
    val ImageFile = pulseImageFile()
    val PdfFile = pulsePdfFile()
    val AudioFile = pulseAudioFile()
    val VideoFile = pulseVideoFile()
    val ArchiveFile = pulseArchiveFile()
    val NewFolder = pulseNewFolder()
    val Forum = pulseForum()
    val Layers = pulseLayers()
    val SearchOff = pulseSearchOff()
    val Schedule = pulseSchedule()
    val Timer = pulseTimer()
    val TimerOff = pulseTimerOff()
    val Hourglass = pulseHourglass()
    val Account = pulseAccount()
    val PersonAdd = pulsePersonAdd()
    val Login = pulseLogin()
    val Logout = pulseLogout()
    val Terminal = pulseTerminal()
    val Brain = pulseBrain()
    val Wrench = pulseWrench()
    val Subagents = pulseSubagents()
    val Accessibility = pulseAccessibility()
    val Assistant = pulseAssistant()
    val FloatingWindow = pulseFloatingWindow()
    val Link = pulseLink()
    val Globe = pulseGlobe()

    // Connectivity, device & action tiles (PulseIconsDevice.kt)
    val Wifi = pulseWifi()
    val Bluetooth = pulseBluetooth()
    val Notifications = pulseNotifications()
    val Bolt = pulseBolt()
    val Star = pulseStar()
    val Heart = pulseHeart()
    val Alarm = pulseAlarm()
    val FlashlightOn = pulseFlashlightOn()
    val FlashlightOff = pulseFlashlightOff()
    val Sun = pulseSun()
    val Moon = pulseMoon()
    val Music = pulseMusic()
    val Message = pulseMessage()
    val Location = pulseLocation()
    val Home = pulseHome()
    val Power = pulsePower()
    val Lightbulb = pulseLightbulb()
    val Fan = pulseFan()
    val Tv = pulseTv()
    val Car = pulseCar()
    val Rotate = pulseRotate()
    val Airplane = pulseAirplane()
    val Battery = pulseBattery()

    // Only in the Windows app today (PulseIconsDesktop.kt)
    val ArrowForward = pulseArrowForward()
    val SideArea = pulseSideArea()
    val Paste = pulsePaste()
    val Usage = pulseUsage()
    val Keyboard = pulseKeyboard()
    val Hub = pulseHub()

    /** Every icon, for tests and icon sheets. */
    val all: List<PulseIcon> = listOf(
        Menu, NewChat, Add, Voice, Camera, Media,
        Files, Search, Pin, Share, Laptop, Phone,
        Settings, History, Mic, Send, ArrowBack, ArrowUp,
        ChevronRight, ChevronLeft, ExpandMore, ExpandLess, Close, Check,
        Remove, MoreHoriz, OpenInNew, Edit, Rename, Copy,
        Delete, Refresh, Autorenew, Reset, Download, CloudDownload,
        Attach, CallSplit, SelectAll, SwapHoriz, Compress, PlaylistAdd,
        Checklist, Sparkle, Tune, Play, Pause, Stop,
        SkipNext, MicOff, VolumeUp, VolumeOff, Info, CheckCircle,
        Warning, Error, InfoSolid, CheckCircleSolid, WarningSolid, ErrorSolid,
        Visibility, VisibilityOff, Lock, LockOpen, Key, Shield,
        VerifiedShield, Document, TextFile, ImageFile, PdfFile, AudioFile,
        VideoFile, ArchiveFile, NewFolder, Forum, Layers, SearchOff,
        Schedule, Timer, TimerOff, Hourglass, Account, PersonAdd,
        Login, Logout, Terminal, Brain, Wrench, Subagents,
        Accessibility, Assistant, FloatingWindow, Link, Globe, Wifi,
        Bluetooth, Notifications, Bolt, Star, Heart, Alarm,
        FlashlightOn, FlashlightOff, Sun, Moon, Music, Message,
        Location, Home, Power, Lightbulb, Fan, Tv,
        Car, Rotate, Airplane, Battery, ArrowForward, SideArea,
        Paste, Usage, Keyboard, Hub,
    )
}
