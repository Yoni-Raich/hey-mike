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

import dev.androidagent.pulse.Pulse
import dev.androidagent.pulse.PulseIcon

/**
 * Every icon the design draws (DESIGN §10.5, the mockups), from the Pulse set the phone uses too
 * (`:pulse-icons`). Draw them with [MikeIcon]. Directional icons flip in a right-to-left layout by
 * themselves (DESIGN §5.10). Sizes: `MikeDimens.iconButton`, `iconRow`, `iconChip`.
 */
object MikeIcons {
    // Directional: these flip in a right-to-left layout.
    val back: PulseIcon = Pulse.ArrowBack
    val forward: PulseIcon = Pulse.ArrowForward
    val chevronStart: PulseIcon = Pulse.ChevronLeft
    val chevronEnd: PulseIcon = Pulse.ChevronRight

    /** The side area, and "send to the side". */
    val sideArea: PulseIcon = Pulse.SideArea

    /** Queue: list-plus, on the primary button and the queue segment. */
    val queue: PulseIcon = Pulse.PlaylistAdd

    // Not directional: these never flip.
    /** Stop: the square. */
    val stop: PulseIcon = Pulse.Stop

    /** Steer: the bolt. */
    val steer: PulseIcon = Pulse.Bolt

    /** Send: the arrow up. */
    val send: PulseIcon = Pulse.Send
    val clock: PulseIcon = Pulse.Schedule
    val check: PulseIcon = Pulse.Check
    val close: PulseIcon = Pulse.Close
    val add: PulseIcon = Pulse.Add
    val more: PulseIcon = Pulse.MoreHoriz
    val expand: PulseIcon = Pulse.ExpandMore
    val collapse: PulseIcon = Pulse.ExpandLess
    val search: PulseIcon = Pulse.Search
    val newChat: PulseIcon = Pulse.NewChat
    /** The New chat card and the rail's All, as on the phone. */
    val compose: PulseIcon = Pulse.NewChat
    val everything: PulseIcon = Pulse.Layers
    val menu: PulseIcon = Pulse.Menu
    val folder: PulseIcon = Pulse.Files
    val file: PulseIcon = Pulse.TextFile
    val attach: PulseIcon = Pulse.Attach
    val pin: PulseIcon = Pulse.Pin
    val edit: PulseIcon = Pulse.Edit
    /** A chat that goes on in a new one. */
    val fork: PulseIcon = Pulse.CallSplit
    val delete: PulseIcon = Pulse.Delete
    val copy: PulseIcon = Pulse.Copy
    val paste: PulseIcon = Pulse.Paste
    /** Not mirrored: the mockups draw it the same way in both directions. */
    val openExternal: PulseIcon = Pulse.OpenInNew.copy(autoMirror = false)
    val refresh: PulseIcon = Pulse.Refresh
    val download: PulseIcon = Pulse.Download

    /** The permission chip (Ask first, Full access). */
    val permission: PulseIcon = Pulse.Shield

    // Activity steps (DESIGN §4.2: thought, terminal, file, tool, web).
    val thought: PulseIcon = Pulse.Sparkle
    val terminal: PulseIcon = Pulse.Terminal
    val tool: PulseIcon = Pulse.Wrench
    val web: PulseIcon = Pulse.Globe

    /** A failed step. */
    val warning: PulseIcon = Pulse.Warning

    // Settings pages and places.
    val settings: PulseIcon = Pulse.Settings
    val engines: PulseIcon = Pulse.Hub
    val subagents: PulseIcon = Pulse.Subagents
    val account: PulseIcon = Pulse.Account
    val memory: PulseIcon = Pulse.Brain
    val usage: PulseIcon = Pulse.Usage
    val keyboard: PulseIcon = Pulse.Keyboard
    val computer: PulseIcon = Pulse.Laptop
    val phone: PulseIcon = Pulse.Phone
    val privacy: PulseIcon = Pulse.Lock
    val advanced: PulseIcon = Pulse.Tune
    val info: PulseIcon = Pulse.Info

    /** Every icon by its name here, for tests and the icon picture. */
    val all: Map<String, PulseIcon> = linkedMapOf(
        "back" to back, "forward" to forward, "chevronStart" to chevronStart, "chevronEnd" to chevronEnd,
        "sideArea" to sideArea, "queue" to queue,
        "stop" to stop, "steer" to steer, "send" to send, "clock" to clock, "check" to check,
        "close" to close, "add" to add, "more" to more, "expand" to expand, "collapse" to collapse,
        "search" to search, "newChat" to newChat, "compose" to compose, "everything" to everything, "menu" to menu, "folder" to folder, "file" to file,
        "attach" to attach, "pin" to pin, "edit" to edit, "fork" to fork, "delete" to delete, "copy" to copy, "paste" to paste,
        "openExternal" to openExternal, "refresh" to refresh, "download" to download,
        "permission" to permission, "thought" to thought, "terminal" to terminal, "tool" to tool,
        "web" to web, "warning" to warning, "settings" to settings, "engines" to engines, "subagents" to subagents,
        "account" to account, "memory" to memory, "usage" to usage, "keyboard" to keyboard,
        "computer" to computer, "phone" to phone, "privacy" to privacy, "advanced" to advanced,
        "info" to info,
    )

    /** The icons that flip in a right-to-left layout. */
    val mirrored: Set<PulseIcon> = setOf(back, forward, chevronStart, chevronEnd, sideArea, queue, fork)
}
