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
package dev.androidagent.node.local

import dev.androidagent.core.EngineKind
import dev.androidagent.core.LimitTarget
import dev.androidagent.node.CodexAccounts
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.LimitOptionView
import dev.androidagent.node.SignIn

/**
 * The ways a chat can go on after a usage limit (`LimitView.options`), by the rules of the
 * phone's `AgentViewModel.projectLimits`:
 * - Codex, when it is ready: each saved account of the vault, the live one marked [current]
 *   for a Codex chat; with no saved account, the live sign-in as Codex with no account id.
 * - Claude, when it is ready, marked current for a Claude chat.
 * - An engine that is not ready, or that the platform does not have, is not offered.
 *
 * Each option has its label and when it frees up ([freeAt]: null when it has usage now). The
 * chat's own target is listed too: with nothing else to switch to, waiting for it is what is left.
 */
internal object LimitOptions {
    fun of(
        chatEngine: EngineKind,
        engines: List<EngineState>,
        accounts: CodexAccounts,
        freeAt: (LimitTarget) -> Long?,
    ): List<LimitOptionView> = buildList {
        val codex = engines.firstOrNull { it.kind == Engine.CODEX }?.takeIf { it.ready }
        if (codex != null) {
            if (accounts.accounts.isNotEmpty()) {
                for (account in accounts.accounts) {
                    val target = LimitTarget(EngineKind.CODEX, account.id)
                    add(option(target, account.label, freeAt(target), chatEngine == EngineKind.CODEX && account.id == accounts.activeId))
                }
            } else {
                val target = LimitTarget(EngineKind.CODEX)
                add(option(target, codex.label(), freeAt(target), chatEngine == EngineKind.CODEX))
            }
        }
        val claude = engines.firstOrNull { it.kind == Engine.CLAUDE }?.takeIf { it.ready }
        if (claude != null) {
            val target = LimitTarget(EngineKind.CLAUDE)
            add(option(target, claude.label(), freeAt(target), chatEngine == EngineKind.CLAUDE))
        }
    }

    private fun option(target: LimitTarget, account: String?, freeAt: Long?, current: Boolean) =
        LimitOptionView(target.toView(), account = account, freeAt = freeAt, current = current)

    private fun EngineState.label(): String? = (signIn as? SignIn.SignedIn)?.label?.takeIf { it.isNotBlank() }
}
