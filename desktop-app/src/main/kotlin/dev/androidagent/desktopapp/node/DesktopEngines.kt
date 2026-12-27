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

package dev.androidagent.desktopapp.node

import dev.androidagent.core.AgentEngine
import dev.androidagent.core.ClaudeProcessHost
import dev.androidagent.core.EngineRouteKind
import dev.androidagent.core.RuntimeHost
import dev.androidagent.core.UserMemoryStore
import dev.androidagent.engineclaude.ClaudeCodeEngine
import dev.androidagent.engineclaude.ClaudeComputer
import dev.androidagent.enginecodex.CodexEngine
import dev.androidagent.enginecodex.EngineProfile
import dev.androidagent.enginecodex.ExternalChatgptTokens
import dev.androidagent.node.local.NodeInstructions
import dev.androidagent.remote.AntigravityEngine
import dev.androidagent.remote.PhoneAccountTokens
import java.io.File

/** What plan 2C's task 13 provides; task E8 passes the real ones. */
class NodeParts(
    val codexPair: (
        account: AgentEngine,
        chat: AgentEngine,
        signIn: suspend (Boolean, String?) -> ExternalChatgptTokens,
        supply: suspend (ExternalChatgptTokens, suspend (String?) -> ExternalChatgptTokens) -> Unit,
    ) -> AgentEngine,
    val codexInstructions: (nodeName: String) -> String,
    val claudeInstructions: (nodeName: String) -> String,
)

/** The two engines of this computer, built on [DesktopHosts]. Building starts nothing. */
object DesktopEngines {
    /** The chat profile's sandbox and approvals; a chat's own level (ASK or FULL) decides per chat. */
    internal const val CHAT_SANDBOX = "workspace-write"
    internal const val CHAT_APPROVALS = "on-request"
    internal const val MAX_LIVE_CLAUDE_CHATS = 4

    /** The account engine (on codexAccount, EngineProfile(developerInstructions = "")) and the chat engine (on codexChat, plan 2C's chat profile with codexInstructions(nodeName), memory::promptBlock and externalAuthOnly), joined by parts.codexPair with PhoneAccountTokens(account, <codexHome>\auth.json)::current and chat::ensureExternalAuth. */
    fun codex(
        hosts: DesktopHosts,
        parts: NodeParts,
        memory: UserMemoryStore,
        nodeName: String,
        newEngine: (RuntimeHost, EngineProfile) -> CodexEngine = { h, p -> CodexEngine(h, p) },
    ): AgentEngine {
        val account = newEngine(hosts.codexAccount, EngineProfile(developerInstructions = ""))
        val chat = newEngine(
            hosts.codexChat,
            EngineProfile(
                developerInstructions = parts.codexInstructions(nodeName),
                sandbox = CHAT_SANDBOX,
                approvalPolicy = CHAT_APPROVALS,
                permissionPerChat = true,
                dynamicInstructions = memory::promptBlock,
                // A chat server started again gets Mike's last token before any thread or turn request,
                // and one that holds none refuses them: it never answers on the computer's own login.
                externalAuthOnly = true,
                // ASK is read-only with on-request approvals: every write asks. Under workspace-write Codex keeps
                // only an existing .git, .agents, .codex and .aws read-only, never .claude or .mcp.json.
                askReadOnly = true,
            ),
        )
        // Mike's own sign-in, read from Mike's own Codex home only.
        val tokens = PhoneAccountTokens(account, File(hosts.paths.codexHome, AUTH_FILE))
        return parts.codexPair(
            account,
            chat,
            { refresh, previousAccountId -> tokens.current(refresh, previousAccountId) },
            { given, refresh -> chat.ensureExternalAuth(given, refresh) },
        )
    }

    /** ClaudeCodeEngine(hosts.claude, NoToolServers, maxLiveChats = 4, computer = DesktopClaudeComputer(…), userMemory = memory::promptBlock). */
    fun claude(
        hosts: DesktopHosts,
        parts: NodeParts,
        memory: UserMemoryStore,
        nodeName: () -> String,
        newEngine: (ClaudeProcessHost, ClaudeComputer, () -> String?) -> AgentEngine = { host, computer, userMemory ->
            ClaudeCodeEngine(host, NoToolServers, maxLiveChats = MAX_LIVE_CLAUDE_CHATS, computer = computer, userMemory = userMemory)
        },
    ): AgentEngine {
        val computer = DesktopClaudeComputer(
            instructionsNow = { parts.claudeInstructions(nodeName()) },
            status = { hosts.claude.status.value },
            // At ASK, Mike's ask rules for the files an engine loads as settings from the project folder.
            start = ClaudeAskSettings.wrap(hosts.claudeStartChat),
        )
        return newEngine(hosts.claude, computer, memory::promptBlock)
    }

    /** Local Antigravity ACP engine on this computer, reusing [AntigravityEngine] over [DesktopHosts.antigravity]. */
    fun antigravity(
        hosts: DesktopHosts,
        memory: UserMemoryStore,
        nodeName: () -> String,
    ): AgentEngine {
        val host = checkNotNull(hosts.antigravity) { "Antigravity host is not configured on this computer." }
        return AntigravityEngine(
            instructions = {
                listOfNotNull(
                    NodeInstructions.antigravity(nodeName()),
                    memory.promptBlock()?.trim()?.takeIf { it.isNotEmpty() },
                ).joinToString("\n\n")
            },
            routeKind = { EngineRouteKind.LOCAL },
            hostId = "local",
            hostLabel = nodeName().ifBlank { "this computer" },
            probeInstall = { host.prepare(); host.status.value },
            probeAccount = { host.probeAccount() },
            listModels = { host.listModels() },
            readUsage = { host.readUsage() },
            launchWithSandbox = { cwd, sandbox -> host.startAcp(cwd, sandbox) },
        )
    }

    private const val AUTH_FILE = "auth.json"
}
