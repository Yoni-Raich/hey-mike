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

import dev.androidagent.core.EngineCapabilities
import dev.androidagent.core.EngineKind
import dev.androidagent.core.capabilities
import dev.androidagent.node.AddCodexAccount
import dev.androidagent.node.CancelSignIn
import dev.androidagent.node.CodexAccounts
import dev.androidagent.node.CommandView
import dev.androidagent.node.CompleteSignIn
import dev.androidagent.node.EngineState
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.RefreshAccount
import dev.androidagent.node.RefreshModels
import dev.androidagent.node.RefreshUsage
import dev.androidagent.node.RemoveCodexAccount
import dev.androidagent.node.RenameNode
import dev.androidagent.node.SetDefaultEngine
import dev.androidagent.node.SetDefaultPermission
import dev.androidagent.node.SetEngineDefault
import dev.androidagent.node.SetLongContext
import dev.androidagent.node.SignIn
import dev.androidagent.node.SignOut
import dev.androidagent.node.SkillView
import dev.androidagent.node.StartSignIn
import dev.androidagent.node.SwitchCodexAccount
import dev.androidagent.node.TokenUsageView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Engines, sign-in, Codex accounts, usage, catalogs and the node's settings, rows 38–53 of
 * facts §1 (task 13). The handler of the account switch sets `core.switchCodexAccount`.
 *
 * What this group adds to the state lives here, and `ChatStates` already reads it:
 * - [engines] is `NodeState.engines`; a chat's engine is ready (`ChatFacts.engineReady`) when its
 *   entry is `ready`, and every entry's `models` is each chat's `selection.catalog`. Until this
 *   task fills it, each platform engine shows its runtime as it was at start, and the sign-in and
 *   models read once at start-up ([start]).
 * - [accounts] is `NodeState.codexAccounts`.
 * - [capabilities] is what each engine can do (`engineCanSteer`, `engineCanPlan`,
 *   `engineCanCompact`); at first each kind's own `EngineKind.capabilities`.
 * - [skills], [commands] and [usage] are, per chat, `ChatState.skills`, the engine's own
 *   commands after the built-in ones in `ChatState.commands`, and `ChatState.usage`.
 */
internal class EngineIntents(private val core: NodeCore) {
    val engines = MutableStateFlow(
        core.platform.engines.map { (kind, engine) -> EngineState(kind = kind.toEngine(), runtime = engine.runtime.value.toView()) },
    )

    val accounts = MutableStateFlow(CodexAccounts())

    val capabilities = MutableStateFlow<Map<EngineKind, EngineCapabilities>>(EngineKind.entries.associateWith { it.capabilities })

    val skills = MutableStateFlow<Map<String, List<SkillView>>>(emptyMap())

    val commands = MutableStateFlow<Map<String, List<CommandView>>>(emptyMap())

    val usage = MutableStateFlow<Map<String, TokenUsageView>>(emptyMap())

    /**
     * Called once at start-up, after the node fixed the runs Mike closed under, before the first
     * projection. Until task 13 replaces it: one reading of each engine's sign-in and model
     * catalog, so chats can run before the engines' state is built. A reading that fails leaves
     * that part unknown (signed in: unknown; models: none).
     */
    suspend fun start() {
        engines.value = core.platform.engines.map { (kind, engine) ->
            EngineState(
                kind = kind.toEngine(),
                runtime = engine.runtime.value.toView(),
                signIn = reading { engine.engine.account(kind).toSignIn(kind) } ?: SignIn.Unknown,
                models = reading { engine.engine.modelCatalog().map { it.toView() } }.orEmpty(),
            )
        }
    }

    private suspend fun <T> reading(read: suspend () -> T): T? = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** Called once by `LocalMikeNode.close`, before the node's scope ends and before the engines are closed. */
    suspend fun close() = Unit

    suspend fun perform(intent: Intent, origin: Origin): IntentResult = when (intent) {
        is SetDefaultEngine, is SetEngineDefault, is SetLongContext, is SetDefaultPermission, is RenameNode, is PrepareEngine,
        is StartSignIn, is CompleteSignIn, is CancelSignIn, is SignOut, is AddCodexAccount, is SwitchCodexAccount,
        is RemoveCodexAccount, is RefreshAccount, is RefreshUsage, is RefreshModels -> notBuilt(intent)
        else -> notThisGroup(intent)
    }
}
