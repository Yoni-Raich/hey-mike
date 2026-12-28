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


package dev.androidagent.desktop.composer

/**
 * The test tags of the composer (task B7): `<word>:<name>` or `<word>:<name>:<id>`, lower camel
 * case, ids last. A tag is written only here; `SlotsTest` checks that no other group's tags
 * start with the same word.
 */
object ComposerTags {
    /** The root of the [Composer] of the pane at [paneIndex]. */
    fun composer(paneIndex: Int): String = "composer:$paneIndex"

    /** Its text field. `KeyRouterTest` types into it. */
    fun field(paneIndex: Int): String = "composer:field:$paneIndex"

    /** The round primary button: Send, Steer, Queue or Answer. */
    fun send(paneIndex: Int): String = "composer:send:$paneIndex"

    /** The round Stop button, while the chat can stop or is stopping. */
    fun stop(paneIndex: Int): String = "composer:stop:$paneIndex"

    /** The attach button (`+`). */
    fun attach(paneIndex: Int): String = "composer:attach:$paneIndex"

    /** The `+` button's menu: item 0 Attach files…, item 1 Paste from clipboard. */
    fun attachMenu(paneIndex: Int): String = "composer:attachMenu:$paneIndex"

    /** The Steer / Queue switch, and its two choices. */
    fun switch(paneIndex: Int): String = "composer:switch:$paneIndex"
    fun steer(paneIndex: Int): String = "composer:steer:$paneIndex"
    fun queue(paneIndex: Int): String = "composer:queue:$paneIndex"

    /** The note beside the switch: what Enter does, or why Steer is off. */
    fun note(paneIndex: Int): String = "composer:note:$paneIndex"

    /** The hint `Ctrl Enter Queue instead` (or `Steer instead`). */
    fun hint(paneIndex: Int): String = "composer:hint:$paneIndex"

    /** Why sending is off (`ComposerState.blocked`). */
    fun blocked(paneIndex: Int): String = "composer:blocked:$paneIndex"

    /** The node's message of a refused intent, under the field. */
    fun refusal(paneIndex: Int): String = "composer:refusal:$paneIndex"

    /** The staged file chip of [path] (`FileRef.path`), and its remove button. */
    fun staged(paneIndex: Int, path: String): String = "composer:staged:$paneIndex:$path"
    fun unstage(paneIndex: Int, path: String): String = "composer:unstage:$paneIndex:$path"

    /** The line over the field while an earlier message is edited, and its cancel button. */
    fun editing(paneIndex: Int): String = "composer:editing:$paneIndex"
    fun cancelEdit(paneIndex: Int): String = "composer:cancelEdit:$paneIndex"

    /** The drop zone shown while files are dragged over the composer. */
    fun dropZone(paneIndex: Int): String = "composer:dropZone:$paneIndex"

    /** The host label shown near the composer when the device has paired nodes. */
    fun host(paneIndex: Int): String = "composer:host:$paneIndex"
}
