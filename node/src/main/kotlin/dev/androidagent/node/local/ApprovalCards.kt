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

import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.node.ApprovalCard

/**
 * The approval [event] of the chat [chatId], which runs on [kind], as its card. The kind, title,
 * summary, command and choices come from `toCard` (`Mapping.kt`, with `:ui-logic`'s
 * `ApprovalSummary`); the choices are ALLOW and DENY, as no engine can carry "for this chat".
 *
 * Every path the engine gave goes through [FileRefs.shown]: one inside a root of the chat is
 * written relative to it ("." for the root itself), any other is left out of the fields and of
 * the summary's own lines. The summary then ends with "and N paths outside this chat's folders:"
 * and those paths in full, one per line: in an ASK chat the card is the one safeguard, and the
 * user must see where a write or a grant goes (review I4). That block is for a UI on this
 * computer only; [forRemoteUi] cuts it to the count for a UI on another machine. The command is
 * the engine's text, unchanged. [waitingSince] is epoch milliseconds.
 */
internal fun approvalCard(event: EngineEvent.Approval, kind: EngineKind, chatId: String, refs: FileRefs, waitingSince: Long): ApprovalCard {
    val outside = linkedSetOf<String>()
    val card = event.toCard(kind, waitingSince) { path ->
        refs.shown(chatId, path).also { if (it == null && path.isNotBlank()) outside += path.trim() }
    }
    val summary = when (outside.size) {
        0 -> card.summary
        else -> {
            val sentence = outsideSentence(outside.size) + OUTSIDE_LIST_MARK + outside.joinToString("\n")
            if (card.summary.isBlank()) sentence else "${card.summary}\n$sentence"
        }
    }
    return card.copy(
        summary = summary,
        workingFolder = card.workingFolder?.ifEmpty { "." },
        files = card.files.map { it.ifEmpty { "." } }.distinct(),
    )
}

/** "and N paths outside this chat's folders": what a card says of the paths it does not show relative to a root. */
private fun outsideSentence(count: Int): String = "and $count ${if (count == 1) "path" else "paths"} outside this chat's folders"

/** Between [outsideSentence] and the outside paths in full: the sentence's end, a colon and a new line. */
private const val OUTSIDE_LIST_MARK = ":\n"

/** Where the outside block begins; the first one, so text before it that looks the same cuts more, never less. */
private const val OUTSIDE_BLOCK = "outside this chat's folders:\n"

/**
 * [this] card as a UI on another machine may see it: the outside paths in full are cut, the count
 * stays. A server that hands a `ChatState` to a remote UI passes its card through this (plan 2E or
 * the stage that builds that server).
 */
fun ApprovalCard.forRemoteUi(): ApprovalCard {
    val at = summary.indexOf(OUTSIDE_BLOCK)
    if (at < 0) return this
    return copy(summary = summary.substring(0, at + OUTSIDE_BLOCK.length - OUTSIDE_LIST_MARK.length))
}
