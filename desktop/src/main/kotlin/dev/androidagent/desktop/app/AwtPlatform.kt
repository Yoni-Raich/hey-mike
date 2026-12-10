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


package dev.androidagent.desktop.app

import dev.androidagent.desktop.env.Platform
import dev.androidagent.desktop.env.isOpenableLink
import java.awt.Component
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.io.File
import java.net.URI
import javax.swing.JFileChooser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext

/**
 * The [Platform] of a real window on Windows, with AWT and Swing: the folder and file choosers,
 * Explorer for "show in folder", the browser for a link that passes [isOpenableLink], the system
 * clipboard. [parent] gives the window the dialogs belong to. Never used by a test (tests use
 * `FakePlatform`); `runSample` uses it.
 */
class AwtPlatform(private val parent: () -> Component? = { null }) : Platform {
    override suspend fun pickFolder(start: String?): String? = withContext(Dispatchers.Swing) {
        val chooser = JFileChooser(start?.let(::File)?.takeIf { it.isDirectory }).apply {
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            isAcceptAllFileFilterUsed = false
        }
        if (chooser.showOpenDialog(parent()) == JFileChooser.APPROVE_OPTION) chooser.selectedFile?.absolutePath else null
    }

    override suspend fun pickFiles(): List<String> = withContext(Dispatchers.Swing) {
        val chooser = JFileChooser().apply {
            fileSelectionMode = JFileChooser.FILES_ONLY
            isMultiSelectionEnabled = true
        }
        if (chooser.showOpenDialog(parent()) == JFileChooser.APPROVE_OPTION) chooser.selectedFiles.map { it.absolutePath } else emptyList()
    }

    /**
     * Explorer with [path] selected (`explorer /select, <path>`), or its folder opened when it is
     * not a file. The path goes as its own argument, never through a shell. Off Windows, the
     * folder opens through [Desktop].
     */
    override fun showInFolder(path: String) {
        val file = File(path).absoluteFile
        if (!file.exists()) return
        val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")
        runCatching {
            if (windows) {
                val args = if (file.isFile) listOf("explorer.exe", "/select,", file.path) else listOf("explorer.exe", file.path)
                ProcessBuilder(args).start()
            } else if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(if (file.isDirectory) file else file.parentFile)
            }
        }
    }

    override fun openLink(url: String): Boolean {
        if (!isOpenableLink(url)) return false
        if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) return false
        return runCatching { Desktop.getDesktop().browse(URI(url)) }.isSuccess
    }

    override fun copyText(text: String) {
        runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
    }

    override fun clipboardText(): String? = runCatching {
        val clipboard = Toolkit.getDefaultToolkit().systemClipboard
        if (clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) clipboard.getData(DataFlavor.stringFlavor) as? String else null
    }.getOrNull()
}
