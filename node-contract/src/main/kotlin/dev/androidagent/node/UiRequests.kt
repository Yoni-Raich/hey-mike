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

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Something the node asks a UI to do. The UI that handles it performs [AcknowledgeRequest] with its [id]. */
@Serializable
sealed interface UiRequest {
    val id: String
    /** Show the chat [chatId]. */
    @Serializable @SerialName("openChat") data class OpenChat(override val id: String, val chatId: String) : UiRequest
    /** Put [text] in the chat's composer. The node has already raised the draft's version. */
    @Serializable @SerialName("seedDraft") data class SeedDraft(override val id: String, val chatId: String, val text: String) : UiRequest
    /** Show the settings page named [page], one of [SettingsPage] today. */
    @Serializable @SerialName("openSettings") data class OpenSettings(override val id: String, val page: String) : UiRequest
    /**
     * Something the node tells the user once, for example why an accepted intent failed later;
     * [intentId] names that intent. [message] is English text from the node, a fallback; a UI
     * builds its own sentence from the other fields where it can.
     */
    @Serializable @SerialName("notice")
    data class Notice(override val id: String, val message: String, val chatId: String? = null, val intentId: String? = null) : UiRequest
    /** A kind this reader does not know. A UI acknowledges it by its [id]. */
    @Serializable @SerialName("unrecognized") data class Unrecognized(override val id: String) : UiRequest
}

/** The values of [UiRequest.OpenSettings.page] the app writes today. A newer node may send another value. */
object SettingsPage {
    const val GENERAL = "general"
    const val ENGINES = "engines"
    const val ACCOUNTS = "accounts"
    const val MEMORY = "memory"
    const val DEVICES = "devices"
    const val ABOUT = "about"
}
