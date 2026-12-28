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

import dev.androidagent.desktop.composer.droppedPaths
import dev.androidagent.desktop.env.ClipboardKind
import dev.androidagent.desktop.env.Platform
import dev.androidagent.desktop.env.isOpenableLink
import java.awt.Component
import java.awt.Desktop
import java.awt.Image
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import javax.imageio.ImageIO
import javax.swing.ImageIcon
import javax.swing.JFileChooser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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

    override fun clipboardKind(): ClipboardKind = runCatching {
        val clipboard = Toolkit.getDefaultToolkit().systemClipboard
        clipboardKindOf(clipboard::isDataFlavorAvailable)
    }.getOrDefault(ClipboardKind.NONE)

    override suspend fun clipboardFiles(): List<String> = withContext(Dispatchers.IO) {
        fromClipboard { droppedPaths(it) }.orEmpty()
    }

    override suspend fun clipboardPicture(): ByteArray? = withContext(Dispatchers.IO) {
        fromClipboard { contents ->
            if (contents.isDataFlavorSupported(DataFlavor.imageFlavor)) contents.getTransferData(DataFlavor.imageFlavor) as? Image else null
        }?.let(::pngOf)
    }

    /** Windows lets one program at a time open the clipboard, so a busy one is asked again a few times. */
    private suspend fun <T> fromClipboard(read: (Transferable) -> T?): T? {
        repeat(CLIPBOARD_TRIES) {
            try {
                return Toolkit.getDefaultToolkit().systemClipboard.getContents(null)?.let(read)
            } catch (_: IllegalStateException) {
                delay(CLIPBOARD_WAIT_MILLIS)
            } catch (_: Exception) {
                return null
            }
        }
        return null
    }

    private companion object {
        const val CLIPBOARD_TRIES = 5
        const val CLIPBOARD_WAIT_MILLIS = 60L
    }
}

/** The kind of a clipboard that offers what [has] says; the order is [ClipboardKind]'s. */
internal fun clipboardKindOf(has: (DataFlavor) -> Boolean): ClipboardKind = when {
    has(DataFlavor.javaFileListFlavor) -> ClipboardKind.FILES
    has(DataFlavor.stringFlavor) -> ClipboardKind.TEXT
    has(DataFlavor.imageFlavor) -> ClipboardKind.PICTURE
    else -> ClipboardKind.NONE
}

/** [image] as PNG; null when it has no size or cannot be written. */
internal fun pngOf(image: Image): ByteArray? = runCatching {
    val picture = image as? BufferedImage ?: run {
        // ImageIcon waits until the picture is loaded.
        val loaded = ImageIcon(image)
        BufferedImage(loaded.iconWidth, loaded.iconHeight, BufferedImage.TYPE_INT_ARGB).also { copy ->
            val graphics = copy.createGraphics()
            graphics.drawImage(loaded.image, 0, 0, null)
            graphics.dispose()
        }
    }
    ByteArrayOutputStream().use { out -> if (ImageIO.write(picture, "png", out)) out.toByteArray() else null }
}.getOrNull()
