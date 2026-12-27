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

import dev.androidagent.desktop.theme.MikeScales
import dev.androidagent.desktop.theme.MikeType
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The Theme setting (DESIGN §4.6): follow Windows, or always dark or light. */
enum class ThemeChoice { SYSTEM, DARK, LIGHT }

/** The Show work setting (DESIGN §4.6). */
enum class ShowWork { ALL_STEPS, SUMMARY, ANSWERS_ONLY }

/**
 * The three notification switches of DESIGN §4.6 and §7, and the tray's `Pause notifications for
 * 1 hour`: none is shown before [pausedUntil] (`AppEnvironment.clock`), null when not paused.
 */
@Serializable
data class NotificationPrefs(
    val needsYou: Boolean = true,
    val finished: Boolean = true,
    val failed: Boolean = true,
    val pausedUntil: Long? = null,
) {
    /** Notifications are paused at [now]. */
    fun paused(now: Long): Boolean = pausedUntil?.let { now < it } == true
}

/**
 * What the app remembers that is only the UI's: settings that are not the node's, and the
 * layout of the window. Every field has a default, so a file from an older version loads; an
 * unknown key (such as the `language` an earlier version kept) or an unknown enum value is ignored, so a file from a newer one loads too.
 * Values out of range are brought into range on load ([normalized]).
 */
@Serializable
data class UiPrefs(
    val theme: ThemeChoice = ThemeChoice.SYSTEM,
    /** The zoom of the whole window (Ctrl+= / Ctrl+-), within `MikeScales`. */
    val zoom: Float = 1f,
    /** The message text size in sp, within `MikeType.messageSizes`. */
    val messageTextSize: Int = 15,
    /** While a chat works, Enter steers the running turn; false queues the next turn (DESIGN §5.2). */
    val enterSteers: Boolean = true,
    /** Send with Ctrl+Enter, Enter making a new line. */
    val sendWithCtrlEnter: Boolean = false,
    val showWork: ShowWork = ShowWork.ALL_STEPS,
    /** The close button keeps Mike running in the tray; false quits. */
    val closeToTray: Boolean = true,
    val startWithWindows: Boolean = false,
    val notifications: NotificationPrefs = NotificationPrefs(),
    /** The notice "Mike is still running in the tray" was shown once; it is not shown again (DESIGN §7). */
    val trayNoticeShown: Boolean = false,
    /** The chat list groups chats by project folder. */
    val groupByProject: Boolean = false,
    /** Remember a manual choice to use dates even when phone projects are shared. */
    val preferDates: Boolean = false,
    /** The chat list shows helper chats under their parents. */
    val showHelpers: Boolean = false,
    /** Width of the chat list in dp (DESIGN §3.2). */
    val listWidth: Int = DEFAULT_LIST_WIDTH,
    /** Width of the side area in dp (DESIGN §3.2). */
    val sideWidth: Int = DEFAULT_SIDE_WIDTH,
    val listVisible: Boolean = true,
    val sideOpen: Boolean = false,
    /** The chats open in panes, in order, at most three (DESIGN §3.4: the layout is restored at start). */
    val openPanes: List<String> = emptyList(),
    /** The index in [openPanes] of the focused pane. */
    val focusedPane: Int = 0,
    /** Keys the user changed: a `Command` name to a chord's text form (`Chord.text`). Defaults are not stored. */
    val keyBindings: Map<String, String> = emptyMap(),
) {
    /** These values with each brought into its range: zoom, sizes, widths, at most three distinct panes and a focus among them. */
    fun normalized(): UiPrefs {
        val panes = openPanes.distinct().take(MAX_PANES)
        return copy(
            zoom = if (zoom.isNaN()) 1f else zoom.coerceIn(MikeScales),
            messageTextSize = messageTextSize.coerceIn(MikeType.messageSizes),
            listWidth = listWidth.coerceIn(LIST_WIDTHS),
            sideWidth = sideWidth.coerceIn(SIDE_WIDTHS),
            openPanes = panes,
            focusedPane = focusedPane.coerceIn(0, (panes.size - 1).coerceAtLeast(0)),
        )
    }

    companion object {
        const val MAX_PANES = 3
        const val DEFAULT_LIST_WIDTH = 320
        const val DEFAULT_SIDE_WIDTH = 360
        /** The rail (56) is part of it; at 320 two panes still fit a window of 1280. */
        val LIST_WIDTHS = 320..456
        val SIDE_WIDTHS = 300..560
    }
}

/** Where [UiPrefs] are kept. */
interface UiPrefsStore {
    /** The saved preferences, or the defaults when there are none or they cannot be read. Never throws. */
    fun load(): UiPrefs

    /** Keep [prefs]. Throws `IOException` when it cannot; what was saved before is then still whole. */
    fun save(prefs: UiPrefs)
}

/**
 * [UiPrefs] as JSON in [file]. A save writes a temporary file beside it and renames it over the
 * old one, so a failed or interrupted save never leaves a half-written file. A file that cannot
 * be read as preferences is moved aside to `<file>.broken` (replacing an older one) and the
 * defaults are used. Loads and saves of one store run one at a time; the folder is made on the
 * first save. Any path works, with spaces or Hebrew letters.
 */
class FileUiPrefsStore(private val file: File) : UiPrefsStore {
    @Synchronized
    override fun load(): UiPrefs {
        if (!file.isFile) return UiPrefs()
        val text = try {
            file.readText(Charsets.UTF_8)
        } catch (_: IOException) {
            return UiPrefs()
        }
        return try {
            json.decodeFromString(UiPrefs.serializer(), text).normalized()
        } catch (_: IllegalArgumentException) {
            // SerializationException is an IllegalArgumentException: the file is not our JSON.
            keepBroken()
            UiPrefs()
        }
    }

    @Synchronized
    override fun save(prefs: UiPrefs) {
        val folder = file.absoluteFile.parentFile
        if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) throw IOException("Cannot make the folder $folder")
        val bytes = json.encodeToString(UiPrefs.serializer(), prefs).toByteArray(Charsets.UTF_8)
        val temp = File.createTempFile(file.name.padEnd(3, '_'), ".tmp", folder)
        try {
            FileOutputStream(temp).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            try {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temp.delete()
        }
    }

    private fun keepBroken() {
        try {
            Files.move(file.toPath(), File(file.path + ".broken").toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (_: IOException) {
            // Kept where it is; the defaults are used all the same.
        }
    }

    private companion object {
        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = true
            prettyPrint = true
        }
    }
}
