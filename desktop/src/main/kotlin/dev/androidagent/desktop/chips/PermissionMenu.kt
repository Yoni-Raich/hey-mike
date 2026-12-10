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

package dev.androidagent.desktop.chips

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.DialogAction
import dev.androidagent.desktop.components.DialogFrame
import dev.androidagent.desktop.components.DialogText
import dev.androidagent.desktop.components.raisedSurface
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.node.ChatState
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.SetPermission

/**
 * The permission menu (DESIGN §5.7, mockup 07-D; no shortcut on purpose): `Ask first` and
 * `Full access`, one line of explanation each, the chat's own level checked (none for a level
 * this build does not know). `Ask first` sends `SetPermission` at once. `Full access` asks first
 * with [FullAccessDialog], once per chat in this window ([ChipsWindow.confirmedFullAccess]); only
 * the dialog's confirm sends it. The chip and the check show what the node says, never the pick.
 */
@Composable
internal fun PermissionMenu(chat: ChatState, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val strings = LocalStrings.current.chips
    val core = LocalStrings.current.core
    val colors = LocalMikeColors.current
    val ask = remember { FocusRequester() }
    val full = remember { FocusRequester() }
    // The menu itself takes the focus, with no ring; the first arrow key goes to the chat's level.
    val root = remember { FocusRequester() }
    var onRoot by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { runCatching { root.requestFocus() } }

    fun choose(level: PermissionLevel) {
        when {
            level == chat.permission -> ui.closeSurface()
            level == PermissionLevel.FULL && chat.chatId !in chipsWindow(ui).confirmedFullAccess -> ui.open(Surface.Dialog(FullAccessDialog(chat.chatId)))
            else -> {
                client.perform(SetPermission(env.newId(), chat.chatId, level))
                ui.closeSurface()
            }
        }
    }

    Column(
        Modifier
            .testTag(ChipsTags.permissionMenu)
            .width(PERMISSION_MENU)
            .raisedSurface(RoundedCornerShape(MikeDimens.menuRadius))
            .padding(MikeDimens.menuPadding)
            .selectableGroup()
            .onKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                when {
                    onRoot && it.key in setOf(Key.DirectionDown, Key.DirectionUp, Key.MoveHome, Key.MoveEnd) ->
                        runCatching { if (chat.permission == PermissionLevel.FULL) full.requestFocus() else ask.requestFocus() }
                    it.key == Key.DirectionDown || it.key == Key.MoveEnd -> runCatching { full.requestFocus() }
                    it.key == Key.DirectionUp || it.key == Key.MoveHome -> runCatching { ask.requestFocus() }
                    else -> return@onKeyEvent false
                }
                true
            }
            .focusRequester(root)
            .onFocusChanged { onRoot = it.isFocused }
            .focusable(),
    ) {
        MenuSection(strings.permissions)
        MenuRow(
            title = AnnotatedString(core.askFirst),
            onClick = { choose(PermissionLevel.ASK) },
            modifier = Modifier.testTag(ChipsTags.permissionAsk),
            detail = strings.askFirstNote,
            on = chat.permission == PermissionLevel.ASK,
            checkAt = CheckAt.START,
            requester = ask,
        )
        MenuRow(
            title = AnnotatedString(core.fullAccess),
            onClick = { choose(PermissionLevel.FULL) },
            modifier = Modifier.testTag(ChipsTags.permissionFull),
            detail = strings.fullAccessNote,
            titleColor = colors.full,
            on = chat.permission == PermissionLevel.FULL,
            checkAt = CheckAt.START,
            requester = full,
        )
    }
}

/**
 * Asks before [chatId] gets full access. Cancel, the safe button, has the focus; the confirm is
 * drawn as the danger button. Only the confirm sends `SetPermission(FULL)`, and this chat is not
 * asked again in this window.
 */
@Composable
internal fun FullAccessAsk(chatId: String, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val strings = LocalStrings.current.chips
    val core = LocalStrings.current.core
    fun close() {
        if ((ui.surface as? Surface.Dialog)?.kind == FullAccessDialog(chatId)) ui.closeSurface()
    }
    DialogFrame(
        title = strings.fullAccessTitle,
        onDismiss = ::close,
        primary = DialogAction(strings.allowFullAccess, {
            chipsWindow(ui).confirmedFullAccess += chatId
            client.perform(SetPermission(env.newId(), chatId, PermissionLevel.FULL))
            close()
        }),
        secondary = DialogAction(core.cancel, ::close),
        destructive = true,
        tag = ChipsTags.fullAccessDialog,
    ) {
        DialogText(strings.fullAccessText)
        DialogText(strings.fullAccessBack)
    }
}

/** Mockup 07-D: the permission menu is 340 wide. Not in `MikeDimens` yet (see the task B8 report). */
private val PERMISSION_MENU = MikeDimens.permissionMenu
