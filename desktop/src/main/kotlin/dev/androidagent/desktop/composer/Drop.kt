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

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.node.StageFiles
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.io.File

/**
 * Files dropped on the composer (DESIGN §5.8, C16). Everything but the modifier is [dropped], a
 * plain function a test calls: it stages [paths], as they are, on the chat [chatId] that was
 * under the pointer.
 */
class FileDrop(private val client: NodeClient, private val env: AppEnvironment) {
    /** Stage [paths] on [chatId]: one `StageFiles`; nothing for no paths. */
    fun dropped(paths: List<String>, chatId: String) {
        if (paths.isEmpty()) return
        client.perform(StageFiles(env.newId(), chatId, paths))
    }
}

/** The absolute paths of the files in [transferable] (the system's file list), empty when it holds none. */
fun droppedPaths(transferable: Transferable): List<String> {
    if (!transferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) return emptyList()
    val list = runCatching { transferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<*> }.getOrNull() ?: return emptyList()
    return list.filterIsInstance<File>().map { it.absolutePath }
}

/**
 * The drop target of Compose Multiplatform 1.8 (`Modifier.dragAndDropTarget`, the AWT
 * `Transferable` of the event): [onActive] is true while files hover over this node and false
 * when they leave or land; [onDrop] gets their paths.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun Modifier.fileDropTarget(onActive: (Boolean) -> Unit, onDrop: (List<String>) -> Unit): Modifier {
    val active by rememberUpdatedState(onActive)
    val drop by rememberUpdatedState(onDrop)
    val target = remember {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) = active(true)
            override fun onExited(event: DragAndDropEvent) = active(false)
            override fun onEnded(event: DragAndDropEvent) = active(false)
            override fun onDrop(event: DragAndDropEvent): Boolean {
                active(false)
                val paths = droppedPaths(event.awtTransferable)
                if (paths.isEmpty()) return false
                drop(paths)
                return true
            }
        }
    }
    return dragAndDropTarget(
        shouldStartDragAndDrop = { event -> event.awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor) },
        target = target,
    )
}
