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

package dev.androidagent.desktop.env

import java.net.URI
import java.net.URISyntaxException

/**
 * What the app asks of the operating system (ruling 14). The window, the tray and real
 * notifications are plan 2E; a test uses `FakePlatform`.
 */
interface Platform {
    /** The folder dialog, starting in [start] when given; the absolute path picked, or null when cancelled. */
    suspend fun pickFolder(start: String?): String?

    /** The file dialog, several files allowed; the absolute paths picked, empty when cancelled. */
    suspend fun pickFiles(): List<String>

    /** Show [path] selected in the system's file manager (Explorer). */
    fun showInFolder(path: String)

    /**
     * Open [url] in the browser. Only an http or https link with a host opens
     * ([isOpenableLink]); anything else returns false and opens nothing. True when it was handed
     * to the browser.
     */
    fun openLink(url: String): Boolean

    /**
     * Put [text] on the clipboard. An addition to the brief's list: `Copy` is used by more than
     * one group and the clipboard is the operating system's.
     */
    fun copyText(text: String)

    /**
     * The text on the clipboard, or null when it holds none or cannot be read. The composer's
     * `+` menu, `Paste from clipboard` (DESIGN §4.2), reads it; added by task W.
     */
    fun clipboardText(): String? = null

    /** What a paste would take from the clipboard. Cheap: it reads the kinds on offer, not the content. */
    fun clipboardKind(): ClipboardKind = if (clipboardText().isNullOrEmpty()) ClipboardKind.NONE else ClipboardKind.TEXT

    /** The absolute paths of the files copied in the file manager; empty when there are none. */
    suspend fun clipboardFiles(): List<String> = emptyList()

    /** The picture on the clipboard (a screenshot, an image copied in a browser) as PNG bytes, or null. */
    suspend fun clipboardPicture(): ByteArray? = null
}

/**
 * What is on the clipboard, as a paste sees it. Files come first. Then text: Word and Excel put a
 * picture of the copied text beside it, and the text is what was meant.
 */
enum class ClipboardKind { NONE, TEXT, FILES, PICTURE }

/**
 * Whether [url] may be opened: an absolute http or https URI with a host, and no white space or
 * control character anywhere. Every other scheme (`file:`, `javascript:`, a bare path, a
 * Windows drive) is refused, so text from a chat can never start a program.
 */
fun isOpenableLink(url: String): Boolean {
    if (url.isEmpty() || url.any { it.isWhitespace() || it.isISOControl() }) return false
    val uri = try {
        URI(url)
    } catch (_: URISyntaxException) {
        return false
    }
    val scheme = uri.scheme?.lowercase() ?: return false
    if (scheme != "http" && scheme != "https") return false
    return !uri.host.isNullOrEmpty()
}
