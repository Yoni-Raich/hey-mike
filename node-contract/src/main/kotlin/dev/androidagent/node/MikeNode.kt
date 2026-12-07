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

package dev.androidagent.node

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

/**
 * The version of this contract. Raised when the contract changes in a way an older UI cannot
 * read. How two versions meet is defined with the link between nodes.
 */
const val CONTRACT_VERSION = 1

/**
 * One Mike node, as a UI sees it. The same interface is used by a UI in the
 * node's own process and, later, by a UI on another machine.
 *
 * [perform] returns when the node has checked the intent and taken it on. It
 * never waits for a turn, a sign-in or a download to finish; their progress is
 * in [state] and [chat]. An intent id is acted on once: performing an id the
 * node has already seen returns the first result again and does nothing else.
 * A caller that does not know whether an intent arrived asks with
 * [Query.Outcome]; it never performs the intent again under a new id.
 */
interface MikeNode {
    val info: NodeInfo
    val state: StateFlow<NodeState>
    /** One chat in full, while collected. A chat that is deleted or unknown gives one value with `gone = true`. */
    fun chat(chatId: String): Flow<ChatState>
    /**
     * What the node asks a UI to do. The UI that handles one performs [AcknowledgeRequest].
     * Each UI holds its own `MikeNode`; the node decides which of them gets a request.
     */
    val requests: Flow<UiRequest>
    suspend fun perform(intent: Intent): IntentResult
    /** A read with no side effect. */
    suspend fun ask(query: Query): QueryResult
}

/** What a UI in the node's own process may also do. Never offered to a UI on another machine. */
interface LocalNode : MikeNode {
    /** The file [ref] names, on this machine; null when it is gone or outside the chat's folders. */
    fun localFile(ref: FileRef): java.io.File?
}

/** What kind of machine a node runs on. */
@Serializable enum class NodeKind { PHONE, DESKTOP, SERVER }

/** Who a node is. [capabilities] holds [NodeCapability] names. */
@Serializable
data class NodeInfo(
    val id: String,
    val kind: NodeKind,
    val appVersion: String,
    val contractVersion: Int = CONTRACT_VERSION,
    val capabilities: Set<String> = emptySet(),
)

/** What a node can do beyond chats. A UI hides what the node lacks. */
object NodeCapability {
    const val PROJECT_FOLDERS = "project-folders"
    const val DEVICE_TOOLS = "device-tools"
    const val VOICE = "voice"
    const val SSH_COMPUTERS = "ssh-computers"
    const val RULES = "rules"
}
