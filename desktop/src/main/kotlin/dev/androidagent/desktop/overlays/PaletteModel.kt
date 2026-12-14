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

import androidx.compose.runtime.Immutable
import dev.androidagent.desktop.app.Chord
import dev.androidagent.desktop.app.Command
import dev.androidagent.node.ChatHit
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.NodeState

/** The groups of the palette, in the design's order (DESIGN §4.7). [key] names it in tags. */
enum class PaletteGroupKind(val key: String) {
    NEEDS_YOU("needsYou"), CHATS("chats"), FOLDERS("folders"), ACTIONS("actions"),
}

/** An action the palette offers: a [Command] with its [name] in the UI language and its current [chord]. */
@Immutable
data class PaletteAction(val command: Command, val name: String, val chord: Chord)

/** One row of the palette. A `match` is where the query was found in the text beside it, to draw in bold. */
sealed interface PaletteRow {
    /**
     * A chat. [title] and [line] are one line each, cut to a sane length; [line] is the matching
     * line of a message (a search hit), null when the title matched or nothing was asked.
     */
    @Immutable
    data class Chat(
        val chatId: String,
        val title: String,
        val titleMatch: IntRange?,
        val line: String?,
        val lineMatch: IntRange?,
        val status: ChatStatus,
        val unread: Boolean,
        val folder: String?,
        val lastActivityAt: Long,
    ) : PaletteRow

    /** A recent folder; choosing it starts a new chat there. */
    @Immutable
    data class Folder(val path: String, val name: String, val match: IntRange?) : PaletteRow

    @Immutable
    data class Action(val action: PaletteAction, val match: IntRange?) : PaletteRow

    /** The last row of a group cut at [PaletteModel.GROUP_LIMIT]: [hidden] more rows. */
    @Immutable
    data class ShowAll(val group: PaletteGroupKind, val hidden: Int) : PaletteRow
}

/** A group with its rows; a cut group ends with a [PaletteRow.ShowAll]. Never empty. */
@Immutable
data class PaletteGroup(val kind: PaletteGroupKind, val rows: List<PaletteRow>)

/**
 * What the palette lists for a query (DESIGN §4.7), pure: no time, no node call.
 *
 * - The groups come in the order Needs you · Chats · Folders · Actions; an empty group is left out.
 * - An empty query lists the top-level chats that need the user, then the other top-level chats
 *   (the node's order, latest activity first), then [actions].
 * - Text matches titles, folder names and action names at once, case by case of the letters
 *   (Hebrew included): a title that starts with it first, then one where a word starts with it,
 *   then one that only holds it. The node's search [hits] add the chats matched in a message,
 *   with the matching line, after the title matches; a chat comes once, in Needs you when it
 *   needs the user. A hit for a chat the state does not hold is dropped.
 * - `>` first lists [actions] only, filtered by the rest, and is never cut.
 * - Each group is cut at [GROUP_LIMIT] rows with a `Show all` row, unless it is in [expanded].
 *
 * Text from the node (titles, hits) is untrusted: it is made one line, with no control or
 * direction characters, and cut to [TITLE_MAX] / [LINE_MAX] characters ([oneLine]).
 */
class PaletteModel(
    val actions: List<PaletteAction> = emptyList(),
    val expanded: Set<PaletteGroupKind> = emptySet(),
) {
    fun results(query: String, node: NodeState, hits: List<ChatHit>): List<PaletteGroup> {
        val trimmed = query.trim()
        if (trimmed.startsWith(ACTIONS_ONLY)) {
            val rest = trimmed.removePrefix(ACTIONS_ONLY).trim()
            val rows = matchActions(rest)
            return if (rows.isEmpty()) emptyList() else listOf(PaletteGroup(PaletteGroupKind.ACTIONS, rows))
        }
        val groups = if (trimmed.isEmpty()) empty(node) else matching(trimmed, node, hits)
        return groups.mapNotNull { (kind, rows) -> cut(kind, rows) }
    }

    private fun empty(node: NodeState): List<Pair<PaletteGroupKind, List<PaletteRow>>> {
        val top = node.chats.filter { it.parentChatId == null }
        return listOf(
            PaletteGroupKind.NEEDS_YOU to top.filter { it.needsYou }.map { chatRow(it, null, null) },
            PaletteGroupKind.CHATS to top.filterNot { it.needsYou }.map { chatRow(it, null, null) },
            PaletteGroupKind.ACTIONS to actions.map { PaletteRow.Action(it, null) },
        )
    }

    private fun matching(text: String, node: NodeState, hits: List<ChatHit>): List<Pair<PaletteGroupKind, List<PaletteRow>>> {
        val byTitle = node.chats
            .mapNotNull { chat -> rank(oneLine(chat.title, TITLE_MAX), text)?.let { chat to it } }
            .sortedBy { it.second.score }
        val seen = HashSet<String>()
        val rows = mutableListOf<Pair<ChatSummary, PaletteRow.Chat>>()
        for ((chat, match) in byTitle) {
            if (seen.add(chat.id)) rows += chat to chatRow(chat, match.range, null)
        }
        val known = node.chats.associateBy { it.id }
        for (hit in hits) {
            val chat = known[hit.chatId] ?: continue
            if (!seen.add(chat.id)) continue
            val line = hit.snippet?.let { oneLine(it, LINE_MAX) }?.takeIf { it.isNotEmpty() }
            rows += chat to chatRow(chat, null, line?.let { find(it, text) }, line)
        }
        val folders = node.recentFolders
            .mapNotNull { folder ->
                val name = oneLine(folder.name, TITLE_MAX)
                val byName = rank(name, text)
                val byPath = if (byName == null && folder.path.contains(text, ignoreCase = true)) Match(Int.MAX_VALUE, null) else null
                (byName ?: byPath)?.let { PaletteRow.Folder(folder.path, name, it.range) to it.score }
            }
            .sortedBy { it.second }
            .map { it.first }
        return listOf(
            PaletteGroupKind.NEEDS_YOU to rows.filter { it.first.needsYou }.map { it.second },
            PaletteGroupKind.CHATS to rows.filterNot { it.first.needsYou }.map { it.second },
            PaletteGroupKind.FOLDERS to folders,
            PaletteGroupKind.ACTIONS to matchActions(text),
        )
    }

    private fun matchActions(text: String): List<PaletteRow> =
        if (text.isEmpty()) {
            actions.map { PaletteRow.Action(it, null) }
        } else {
            actions
                .mapNotNull { action -> rank(action.name, text)?.let { PaletteRow.Action(action, it.range) to it.score } }
                .sortedBy { it.second }
                .map { it.first }
        }

    private fun chatRow(chat: ChatSummary, titleMatch: IntRange?, lineMatch: IntRange?, line: String? = null) = PaletteRow.Chat(
        chatId = chat.id,
        title = oneLine(chat.title, TITLE_MAX),
        titleMatch = titleMatch,
        line = line,
        lineMatch = lineMatch,
        status = chat.status,
        unread = chat.unread,
        folder = chat.folder?.name?.let { oneLine(it, TITLE_MAX) },
        lastActivityAt = chat.lastActivityAt,
    )

    private fun cut(kind: PaletteGroupKind, rows: List<PaletteRow>): PaletteGroup? {
        if (rows.isEmpty()) return null
        if (rows.size <= GROUP_LIMIT || kind in expanded) return PaletteGroup(kind, rows)
        return PaletteGroup(kind, rows.take(GROUP_LIMIT) + PaletteRow.ShowAll(kind, rows.size - GROUP_LIMIT))
    }

    /** How well [text] holds [query]: 0 at its start, 1 at the start of a word, 2 inside one; null when it does not. */
    private data class Match(val score: Int, val range: IntRange?)

    private fun rank(text: String, query: String): Match? {
        if (query.isEmpty()) return Match(0, null)
        var at = text.indexOf(query, ignoreCase = true)
        if (at < 0) return null
        val first = at
        while (at >= 0) {
            if (at == 0) return Match(0, at until at + query.length)
            if (!text[at - 1].isLetterOrDigit()) return Match(1, at until at + query.length)
            at = text.indexOf(query, at + 1, ignoreCase = true)
        }
        return Match(2, first until first + query.length)
    }

    private fun find(text: String, query: String): IntRange? {
        val at = text.indexOf(query, ignoreCase = true)
        return if (at < 0) null else at until at + query.length
    }

    companion object {
        /** Rows a group shows before `Show all`. */
        const val GROUP_LIMIT = 5

        /** The longest title or name drawn. */
        const val TITLE_MAX = 120

        /** The longest matching line drawn. */
        const val LINE_MAX = 160

        /** A query that starts with this lists actions only. */
        const val ACTIONS_ONLY = ">"

        /**
         * [text] as one line for the palette: every control character, line or paragraph
         * separator and direction mark becomes a space (a direction mark from the node could
         * reorder what is drawn around it), runs of white space become one, the ends are
         * trimmed, and it is cut to [max] characters with `…`, never inside a surrogate pair.
         */
        fun oneLine(text: String, max: Int): String {
            val flat = buildString(text.length) {
                var space = false
                for (c in text) {
                    val blank = c.isWhitespace() || c.isISOControl() || c in DIRECTION_MARKS
                    if (blank) {
                        if (!space && isNotEmpty()) append(' ')
                        space = true
                    } else {
                        append(c)
                        space = false
                    }
                }
            }.trimEnd()
            if (flat.length <= max) return flat
            var end = (max - 1).coerceAtLeast(0)
            if (end > 0 && flat[end - 1].isHighSurrogate()) end--
            return flat.substring(0, end).trimEnd() + "…"
        }

        /** LRM, RLM, ALM, the embeddings and overrides, the isolates, and the line and paragraph separators. */
        private val DIRECTION_MARKS: Set<Char> = setOf(
            '‎', '‏', '؜',
            '‪', '‫', '‬', '‭', '‮',
            '⁦', '⁧', '⁨', '⁩',
            ' ', ' ',
        )
    }
}
