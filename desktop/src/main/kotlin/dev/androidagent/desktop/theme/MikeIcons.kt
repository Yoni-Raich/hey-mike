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

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.ViewSidebar
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Every icon the design draws (DESIGN §10.5, the mockups), from Material Icons Extended
 * (ruling 8). Directional icons are the AutoMirrored ones: they flip in a right-to-left layout
 * by themselves (DESIGN §5.10). Sizes: `MikeDimens.iconButton`, `iconRow`, `iconChip`.
 */
object MikeIcons {
    // Directional: these flip in a right-to-left layout.
    val back: ImageVector = Icons.AutoMirrored.Outlined.ArrowBack
    val forward: ImageVector = Icons.AutoMirrored.Outlined.ArrowForward
    val chevronStart: ImageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft
    val chevronEnd: ImageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight

    /** The side area, and "send to the side". */
    val sideArea: ImageVector = Icons.AutoMirrored.Outlined.ViewSidebar

    /** Queue: list-plus, on the primary button and the queue segment. */
    val queue: ImageVector = Icons.AutoMirrored.Outlined.PlaylistAdd

    // Not directional: these never flip.
    /** Stop: the square. */
    val stop: ImageVector = Icons.Outlined.Stop

    /** Steer: the bolt. */
    val steer: ImageVector = Icons.Outlined.Bolt

    /** Send: the arrow up. */
    val send: ImageVector = Icons.Outlined.ArrowUpward
    val clock: ImageVector = Icons.Outlined.Schedule
    val check: ImageVector = Icons.Outlined.Check
    val close: ImageVector = Icons.Outlined.Close
    val add: ImageVector = Icons.Outlined.Add
    val more: ImageVector = Icons.Outlined.MoreHoriz
    val expand: ImageVector = Icons.Outlined.ExpandMore
    val collapse: ImageVector = Icons.Outlined.ExpandLess
    val search: ImageVector = Icons.Outlined.Search
    val newChat: ImageVector = Icons.Outlined.Create
    /** The New chat card and the rail's All, as on the phone. */
    val compose: ImageVector = Icons.Outlined.EditNote
    val everything: ImageVector = Icons.Outlined.Layers
    val menu: ImageVector = Icons.Outlined.Menu
    val folder: ImageVector = Icons.Outlined.Folder
    val file: ImageVector = Icons.Outlined.Description
    val attach: ImageVector = Icons.Outlined.AttachFile
    val pin: ImageVector = Icons.Outlined.PushPin
    val edit: ImageVector = Icons.Outlined.Edit
    /** A chat that goes on in a new one. */
    val fork: ImageVector = Icons.AutoMirrored.Outlined.CallSplit
    val delete: ImageVector = Icons.Outlined.Delete
    val copy: ImageVector = Icons.Outlined.ContentCopy
    val paste: ImageVector = Icons.Outlined.ContentPaste
    /** Not mirrored: the mockups draw it the same way in both directions. */
    @Suppress("DEPRECATION") // Material deprecates it for the mirrored twin, which flips.
    val openExternal: ImageVector = Icons.Outlined.OpenInNew
    val refresh: ImageVector = Icons.Outlined.Refresh
    val download: ImageVector = Icons.Outlined.Download

    /** The permission chip (Ask first, Full access). */
    val permission: ImageVector = Icons.Outlined.Shield

    // Activity steps (DESIGN §4.2: thought, terminal, file, tool, web).
    val thought: ImageVector = Icons.Outlined.AutoAwesome
    val terminal: ImageVector = Icons.Outlined.Terminal
    val tool: ImageVector = Icons.Outlined.Build
    val web: ImageVector = Icons.Outlined.Public

    /** A failed step. */
    val warning: ImageVector = Icons.Outlined.WarningAmber

    // Settings pages and places.
    val settings: ImageVector = Icons.Outlined.Settings
    val engines: ImageVector = Icons.Outlined.Hub
    val account: ImageVector = Icons.Outlined.Person
    val memory: ImageVector = Icons.Outlined.Psychology
    val usage: ImageVector = Icons.Outlined.BarChart
    val keyboard: ImageVector = Icons.Outlined.Keyboard
    val computer: ImageVector = Icons.Outlined.DesktopWindows
    val phone: ImageVector = Icons.Outlined.Smartphone
    val privacy: ImageVector = Icons.Outlined.Lock
    val advanced: ImageVector = Icons.Outlined.Tune
    val info: ImageVector = Icons.Outlined.Info

    /** Every icon by its name here, for tests and the icon picture. */
    val all: Map<String, ImageVector> = linkedMapOf(
        "back" to back, "forward" to forward, "chevronStart" to chevronStart, "chevronEnd" to chevronEnd,
        "sideArea" to sideArea, "queue" to queue,
        "stop" to stop, "steer" to steer, "send" to send, "clock" to clock, "check" to check,
        "close" to close, "add" to add, "more" to more, "expand" to expand, "collapse" to collapse,
        "search" to search, "newChat" to newChat, "compose" to compose, "everything" to everything, "menu" to menu, "folder" to folder, "file" to file,
        "attach" to attach, "pin" to pin, "edit" to edit, "fork" to fork, "delete" to delete, "copy" to copy,
        "openExternal" to openExternal, "refresh" to refresh, "download" to download,
        "permission" to permission, "thought" to thought, "terminal" to terminal, "tool" to tool,
        "web" to web, "warning" to warning, "settings" to settings, "engines" to engines,
        "account" to account, "memory" to memory, "usage" to usage, "keyboard" to keyboard,
        "computer" to computer, "phone" to phone, "privacy" to privacy, "advanced" to advanced,
        "info" to info,
    )

    /** The icons that flip in a right-to-left layout. */
    val mirrored: Set<ImageVector> = setOf(back, forward, chevronStart, chevronEnd, sideArea, queue, fork)
}
