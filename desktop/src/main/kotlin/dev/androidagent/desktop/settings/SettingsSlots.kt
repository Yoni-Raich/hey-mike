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


package dev.androidagent.desktop.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.SettingsSection
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.DialogAction
import dev.androidagent.desktop.components.DialogFrame
import dev.androidagent.desktop.components.DialogText
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.node.ClearMemory
import dev.androidagent.node.Engine
import dev.androidagent.node.NodeState
import dev.androidagent.node.RemoveCodexAccount
import dev.androidagent.node.RestoreMemoryBackup
import dev.androidagent.node.SignOut
import dev.androidagent.node.WithdrawConsent

/**
 * The brief's name for a page of Settings: the type is `SettingsSection` of task A6 (the nine
 * pages of ruling 13), and this name stands for it.
 */
typealias SettingsTab = SettingsSection

/*
 * The slots of this group (task A7). Each signature is fixed: the shell calls it, and a phase-B
 * task fills the body but never changes the parameters. `act` in the brief is the three
 * parameters `client`, `ui`, `env`; a body that needs the shared actions makes
 * `AppActions(client, ui, env)`.
 */

/**
 * Settings (DESIGN §4.6, mockup 12), the whole window while `ui.screen` is `Screen.Settings`, on
 * [page]: the page list on the start side (a row of pages below 900 wide) and the page. Esc or
 * the back arrow goes back to the chats. The language and theme it draws in are the ones the
 * preferences choose now ([PrefsLook]). Its confirmations are `Surface.Dialog`s of kind
 * [SettingsConfirm], drawn here.
 */
@Composable
fun SettingsScreen(node: NodeState, page: SettingsTab, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val model = ui.settingsModel()
    SideEffect { model.lastPage = page }
    val ctx = SettingsContext(node, client.node.info, client, ui, env, model)
    PrefsLook(env, ui.prefs) {
        SettingsFrame(ctx, page, modifier)
        val confirm = (ui.surface as? Surface.Dialog)?.kind as? SettingsConfirm
        if (confirm != null) ConfirmDialog(ctx, confirm)
    }
}

/** The confirmation of [kind]: destructive, so the focus starts on Cancel (DESIGN §4.8). The intent goes only from its primary button. */
@Composable
private fun ConfirmDialog(ctx: SettingsContext, kind: SettingsConfirm) {
    val strings = LocalStrings.current
    val s = strings.settings
    val close = { ctx.ui.closeSurface() }
    val title: String
    val body: String
    val action: String
    val run: () -> Unit
    when (kind) {
        is SettingsConfirm.SignOutEngine -> {
            title = s.signOutTitle(engineName(s, kind.engine))
            body = s.signOutBody
            action = s.signOut
            run = { ctx.send(SettingsTags.engineCard(kind.engine), SignOut(ctx.id(), kind.engine)) }
        }
        is SettingsConfirm.RemoveAccount -> {
            val label = ctx.node.codexAccounts.accounts.firstOrNull { it.id == kind.accountId }?.label ?: kind.accountId
            title = s.removeAccountTitle(label)
            body = s.removeAccountBody
            action = s.remove
            run = { ctx.send(SettingsTags.engineCard(Engine.CODEX), RemoveCodexAccount(ctx.id(), kind.accountId)) }
        }
        SettingsConfirm.ClearMemory -> {
            title = s.clearMemoryTitle
            body = s.clearMemoryBody
            action = s.clearMemory
            run = { ctx.send(SettingsTags.memoryClear, ClearMemory(ctx.id())) { reloadProfileAfter(ctx, it) } }
        }
        is SettingsConfirm.RestoreBackup -> {
            title = s.restoreTitle
            body = s.restoreBody
            action = s.restore
            run = { ctx.send(SettingsTags.memoryRestore(kind.backupId), RestoreMemoryBackup(ctx.id(), kind.backupId)) { reloadProfileAfter(ctx, it) } }
        }
        SettingsConfirm.WithdrawConsent -> {
            title = s.withdrawTitle
            body = s.withdrawBody
            action = s.withdrawConsent
            run = { ctx.send(SettingsTags.withdrawConsent, WithdrawConsent(ctx.id())) }
        }
    }
    DialogFrame(
        title = title,
        onDismiss = close,
        primary = DialogAction(action, {
            close()
            run()
        }),
        secondary = DialogAction(strings.core.cancel, close),
        destructive = true,
        tag = SettingsTags.dialog,
    ) {
        DialogText(body)
    }
}

/** The name of an engine this page offers; another engine's name as the contract gives it (ruling 12). */
internal fun engineName(s: SettingsStrings, engine: Engine): String = when (engine) {
    Engine.CODEX -> s.codex
    Engine.CLAUDE -> s.claude
    else -> engine.name
}
