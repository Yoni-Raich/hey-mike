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


package dev.androidagent.desktopapp.shell

import dev.androidagent.desktop.attention.TrayNotice
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktopapp.tray.TrayPort
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.logging.Level

/** What the close button does. */
enum class CloseAction { HIDE, HIDE_WITH_NOTICE, QUIT }

/**
 * The close button (DESIGN §7): `closeToTray` and a tray that works hide the window, with the one-time notice when it
 * was not shown yet; otherwise Mike quits ([QuitFlow]).
 */
object CloseRules {
    fun onClose(prefs: UiPrefs, traySupported: Boolean, noticeShown: Boolean): CloseAction = when {
        !prefs.closeToTray || !traySupported -> CloseAction.QUIT
        noticeShown -> CloseAction.HIDE
        else -> CloseAction.HIDE_WITH_NOTICE
    }
}

/**
 * The "closed to the tray, notice shown once" flag. One seam: `UiPrefs` has no field for it yet; when it gets one,
 * the shell's [FileTrayNoticeFlag] is replaced by one that reads and sets that field.
 */
interface TrayNoticeFlag {
    /** False when the flag cannot be read. */
    fun isShown(): Boolean

    /** Sets the flag; a failure is logged, never thrown. */
    fun markShown()
}

/**
 * [TrayNoticeFlag] as a file (`<root>\desktop\tray-notice-shown`): the flag is set when the file exists. It is written
 * to a temporary file next to it and moved into place, so a half-written file is never read. Any thread; the file
 * system orders the calls.
 */
class FileTrayNoticeFlag(private val file: File) : TrayNoticeFlag {
    override fun isShown(): Boolean = try {
        file.isFile
    } catch (_: SecurityException) {
        false
    }

    override fun markShown() {
        try {
            val folder = file.absoluteFile.parentFile
            folder.mkdirs()
            val temp = File(folder, file.name + ".tmp")
            temp.writeText(SHOWN, Charsets.UTF_8)
            try {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } finally {
                temp.delete()
            }
        } catch (e: IOException) {
            log.log(Level.WARNING, "The tray notice flag could not be saved", e)
        } catch (e: SecurityException) {
            log.log(Level.WARNING, "The tray notice flag could not be saved", e)
        }
    }

    private companion object {
        const val SHOWN = "shown\n"
        val log = MikeLog.logger("mike.tray")
    }
}

/**
 * The window's close button acted out ([CloseRules]): hide; hide and show `Mike is still running in the tray` once
 * (plan 2D's [TrayNotice], straight on the tray, so a pause of notifications does not swallow it) and set [flag];
 * or quit. UI thread.
 *
 * @param trayShown the tray works and its icon is there now (the shell adds it at the node's first READY state); a
 *   window hidden with no icon could only come back through a second start, so without one the button quits.
 */
class CloseButton(
    private val flag: TrayNoticeFlag,
    private val strings: () -> MikeStrings,
    private val port: TrayPort,
    private val hide: () -> Unit,
    private val trayShown: () -> Boolean = { port.supported },
) {
    /** [quit] is the quit request ([QuitFlow]) with the state the window shows. */
    fun onClose(prefs: UiPrefs, quit: () -> Unit) {
        when (CloseRules.onClose(prefs, trayShown(), flag.isShown())) {
            CloseAction.QUIT -> quit()
            CloseAction.HIDE -> hide()
            CloseAction.HIDE_WITH_NOTICE -> {
                hide()
                val notice = TrayNotice(strings(), shown = false).closedToTray()
                if (notice != null) runCatching { port.message(notice.title, notice.body) }
                flag.markShown()
            }
        }
    }
}
