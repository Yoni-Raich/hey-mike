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


package dev.androidagent.desktop.overlays

/**
 * The test tags of the palette, the key map and the dialogs (task B12): `<word>:<name>` or `<word>:<name>:<id>`, lower camel
 * case, ids last. A tag is written only here; `SlotsTest` checks that no other group's tags
 * start with the same word. The words of this group are `palette`, `keyMap` and `overlays`.
 */
object OverlaysTags {
    /** The root of [Palette]. */
    const val palette = "palette"

    /** The palette's search field. */
    const val paletteInput = "palette:input"

    /** The line shown when nothing matches. */
    const val paletteEmpty = "palette:empty"

    /** The note shown while the node is searching the messages. */
    const val paletteSearching = "palette:searching"

    /** The palette's footer with its key hints. */
    const val paletteFooter = "palette:footer"

    /** The header of a group: `needsYou`, `chats`, `folders`, `actions`. */
    fun paletteGroup(kind: String): String = "palette:group:$kind"

    /** The row of a chat. */
    fun paletteChat(chatId: String): String = "palette:chat:$chatId"

    /** The row of a recent folder, by its path. */
    fun paletteFolder(path: String): String = "palette:folder:$path"

    /** The row of an action (a [Command] by its name). */
    fun paletteAction(command: String): String = "palette:action:$command"

    /** The `Show all` row of a group. */
    fun paletteShowAll(kind: String): String = "palette:showAll:$kind"

    /** The root of [KeyMapSheet]. */
    const val keyMapSheet = "keyMap:sheet"

    /** The key map's filter field. */
    const val keyMapFilter = "keyMap:filter"

    /** The key map's close button. */
    const val keyMapClose = "keyMap:close"

    /** The link to Settings → Keyboard. */
    const val keyMapSettings = "keyMap:settings"

    /** The line shown when the filter matches no key. */
    const val keyMapEmpty = "keyMap:empty"

    /** A column of the key map: `global`, `chat`, `cards`, `list`. */
    fun keyMapGroup(group: String): String = "keyMap:group:$group"

    /** A row of the key map, by the name of its first [Command]. */
    fun keyMapRow(command: String): String = "keyMap:row:$command"

    /** The root of the dialogs [Dialogs] draws (the tag of the first one in a frame, for a whole-group lookup). */
    const val dialogs = "overlays:dialogs"

    /** `Stop N working chats?` */
    const val stopAllDialog = "overlays:stopAll"

    /** `Delete "<title>"?` */
    const val deleteDialog = "overlays:delete"

    /** `Quit Mike?` */
    const val quitDialog = "overlays:quit"

    /** `Restart to update?` */
    const val restartDialog = "overlays:restart"
}
