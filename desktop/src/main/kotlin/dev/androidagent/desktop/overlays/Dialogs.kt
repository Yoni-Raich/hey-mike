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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import dev.androidagent.desktop.app.AppActions
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.DeleteChatDialog
import dev.androidagent.desktop.app.DialogKind
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.QuitDialog
import dev.androidagent.desktop.app.StopAllDialog
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.DialogAction
import dev.androidagent.desktop.components.DialogFrame
import dev.androidagent.desktop.components.DialogText
import dev.androidagent.desktop.dock.LimitPlanAsk
import dev.androidagent.desktop.dock.LimitPlanDialog
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.messages.PictureDialog
import dev.androidagent.desktop.messages.PictureView
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.node.InstallUpdate
import dev.androidagent.node.IntentResult
import dev.androidagent.node.NodeState
import dev.androidagent.node.StopAll
import dev.androidagent.node.UpdatePhase

/**
 * Restart to install the update the node has ready (DESIGN §8, mockup 14). Defined here, with the
 * group that draws it; the list footer's update pill and Settings → About open it with
 * `ui.open(Surface.Dialog(RestartToUpdateDialog))` (see the report).
 */
data object RestartToUpdateDialog : DialogKind

/** The chats the node reports in progress, read when a dialog is drawn (a stop, a quit or a restart stops them). */
internal fun workingCount(node: NodeState): Int = node.chats.count { it.inProgress }

/**
 * The dialogs of this group. Each is a [DialogFrame] in its destructive form, like the
 * full-access dialog of the chips: the safe button (`Cancel`, `Later`) is drawn first, filled,
 * and has the focus when the dialog opens, so Enter on open never runs the action; the action is
 * the danger button at the end edge; Esc cancels; the focus goes back where it was.
 *
 * Every count is read from [node] each time the dialog is drawn. A dialog whose subject is gone
 * closes and sends nothing: Stop all and Quit when no chat is working any more, Delete when its
 * chat is gone, Restart when the update is no longer ready.
 */
@Composable
internal fun OverlayDialogs(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment) {
    when (val kind = (ui.surface as? Surface.Dialog)?.kind) {
        StopAllDialog -> StopAllAsk(node, client, ui, env)
        is DeleteChatDialog -> DeleteAsk(node, client, ui, env, kind.chatId)
        QuitDialog -> QuitAsk(node, client, ui, env)
        RestartToUpdateDialog -> RestartAsk(node, client, ui, env)
        is PictureDialog -> PictureView(kind, client, ui, env)
        is LimitPlanDialog -> LimitPlanAsk(kind.chatId, client, ui, env)
        else -> Unit
    }
}

/** Closes the dialog of [kind] when it is the one open; another surface is left alone. */
private fun AppState.closeDialog(kind: DialogKind) {
    if ((surface as? Surface.Dialog)?.kind == kind) closeSurface()
}

/** Closes the dialog of [kind] once [gone] holds, and tells the caller to draw nothing. */
@Composable
private fun closedWhen(ui: AppState, kind: DialogKind, gone: Boolean): Boolean {
    LaunchedEffect(gone) { if (gone) ui.closeDialog(kind) }
    return gone
}

@Composable
private fun StopAllAsk(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val all = LocalStrings.current
    val working = workingCount(node)
    if (closedWhen(ui, StopAllDialog, working == 0)) return
    DialogFrame(
        title = all.overlays.stopAllTitle(working),
        onDismiss = { ui.closeDialog(StopAllDialog) },
        primary = DialogAction(all.core.stopAll, { AppActions(client, ui, env).stopAll() }),
        secondary = DialogAction(all.core.cancel, { ui.closeDialog(StopAllDialog) }),
        destructive = true,
        tag = OverlaysTags.stopAllDialog,
    ) {
        DialogText(all.core.stepsAlreadyRanStay)
    }
}

@Composable
private fun DeleteAsk(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, chatId: String) {
    val all = LocalStrings.current
    val kind = DeleteChatDialog(chatId)
    val chat = node.chats.firstOrNull { it.id == chatId }
    if (closedWhen(ui, kind, chat == null) || chat == null) return
    DialogFrame(
        title = all.overlays.deleteTitle(PaletteModel.oneLine(chat.title, DELETE_TITLE_MAX)),
        onDismiss = { ui.closeDialog(kind) },
        // DeleteChat, then `Chat deleted` once the node took it on; a refusal is the shell's toast.
        primary = DialogAction(all.core.delete, { AppActions(client, ui, env).confirmDeleteChat(chatId) }),
        secondary = DialogAction(all.core.cancel, { ui.closeDialog(kind) }),
        destructive = true,
        tag = OverlaysTags.deleteDialog,
    ) {
        DialogText(all.overlays.deleteText)
    }
}

@Composable
private fun QuitAsk(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val all = LocalStrings.current
    val working = workingCount(node)
    if (closedWhen(ui, QuitDialog, working == 0)) return
    DialogFrame(
        title = all.overlays.quitTitle,
        onDismiss = { ui.closeDialog(QuitDialog) },
        primary = DialogAction(all.overlays.stopAllAndQuit, {
            ui.closeDialog(QuitDialog)
            // Quit once the node took the stop on. The window that owns the app takes the
            // offered QUIT and closes, as it does for Ctrl+Q with nothing working.
            client.perform(StopAll(env.newId())) { result ->
                if (result is IntentResult.Accepted) ui.offer(Command.QUIT)
            }
        }),
        secondary = DialogAction(all.core.cancel, { ui.closeDialog(QuitDialog) }),
        destructive = true,
        tag = OverlaysTags.quitDialog,
    ) {
        DialogText(all.overlays.quitText(working))
        DialogText(all.core.stepsAlreadyRanStay)
    }
}

@Composable
private fun RestartAsk(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val all = LocalStrings.current
    val update = node.update
    // UNKNOWN and every phase but READY: there is nothing to install; the neutral branch draws nothing.
    if (closedWhen(ui, RestartToUpdateDialog, update.phase != UpdatePhase.READY)) return
    val working = workingCount(node)
    DialogFrame(
        title = all.overlays.restartTitle,
        onDismiss = { ui.closeDialog(RestartToUpdateDialog) },
        primary = DialogAction(all.overlays.restart, {
            ui.closeDialog(RestartToUpdateDialog)
            client.perform(InstallUpdate(env.newId()))
        }),
        secondary = DialogAction(all.core.later, { ui.closeDialog(RestartToUpdateDialog) }),
        destructive = true,
        tag = OverlaysTags.restartDialog,
    ) {
        update.version?.let { DialogText(all.overlays.restartVersion(PaletteModel.oneLine(it, VERSION_MAX))) }
        DialogText(all.overlays.restartText(working))
        if (working > 0) DialogText(all.core.stepsAlreadyRanStay)
    }
}

/** The longest chat title a delete dialog names; the rest is cut with `…`. */
private const val DELETE_TITLE_MAX = 80

/** The longest version a restart dialog names. */
private const val VERSION_MAX = 40
