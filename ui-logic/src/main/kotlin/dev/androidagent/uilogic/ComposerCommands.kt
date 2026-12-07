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

package dev.androidagent.uilogic

import dev.androidagent.core.AgentCommand
import dev.androidagent.core.AgentSkill

// What `/` offers besides skills. Codex has no call that lists its own slash
// commands (its terminal keeps them in its own code), so this is the app's
// set, each one backed by something the app or app-server can really do.
enum class ComposerCommand(val id: String, val label: String, val description: String) {
    NEW("new", "New chat", "Start fresh in a new chat"),
    COMPACT("compact", "Compact", "Summarize the chat to free up context"),
    PLAN("plan", "Plan mode", "Agree on a plan before it touches your phone"),
    MODEL("model", "Model", "Choose model and reasoning"),
    RENAME("rename", "Rename", "Give this chat a new name"),
    STATUS("status", "Status", "Model, limits and phone connection"),
    LIMITS("limits", "Usage limits", "What this chat does when it hits a usage limit"),
}

/** What a leading `/` (skills and commands) or `$` (skills only) is searching for. */
data class MenuQuery(val text: String, val skillsOnly: Boolean)

/** The open menu's query, or null when the draft is not a single `/word` or `$word`. */
fun menuQuery(draft: String): MenuQuery? {
    val lead = draft.firstOrNull() ?: return null
    if (lead != '/' && lead != '$') return null
    val rest = draft.substring(1)
    if (rest.any { it.isWhitespace() }) return null
    return MenuQuery(rest, skillsOnly = lead == '$')
}

fun AgentSkill.matches(query: String): Boolean =
    query.isEmpty() || label.contains(query, ignoreCase = true) || name.contains(query, ignoreCase = true)

fun ComposerCommand.matches(query: String): Boolean =
    query.isEmpty() || label.contains(query, ignoreCase = true) || id.contains(query, ignoreCase = true)

fun AgentCommand.matches(query: String): Boolean =
    query.isEmpty() || name.contains(query, ignoreCase = true) || aliases.any { it.contains(query, ignoreCase = true) }

/** A command that is only a word runs at once; one with arguments waits in the field for them. */
fun AgentCommand.runsAtOnce(): Boolean = argumentHint.isBlank()

fun AgentCommand.draft(): String = if (runsAtOnce()) "/$name" else "/$name "

/** The command a whole draft names, such as "/compact", or null. */
fun exactCommand(draft: String): ComposerCommand? =
    ComposerCommand.values().firstOrNull { "/${it.id}".equals(draft.trim(), ignoreCase = true) }

/** A picked skill's default prompt replaces an empty field or the query that found it; typed words stay. */
fun draftAfterPicking(skill: AgentSkill, draft: String): String =
    if (draft.isBlank() || menuQuery(draft) != null) skill.defaultPrompt.orEmpty() else draft

/** Codex wants `$name` in the text beside the skill item, as its terminal sends it. */
fun withSkill(skill: AgentSkill?, text: String): String =
    if (skill == null) text else "\$${skill.name} $text".trimEnd()

/** Where [query] sits in [text], ignoring case, so the menu can light it. */
fun matchRange(text: String, query: String): IntRange? {
    if (query.isEmpty()) return null
    val at = text.indexOf(query, ignoreCase = true)
    return if (at < 0) null else at until at + query.length
}

/** A skill's `#RRGGBB` brand colour as opaque ARGB, or null when it has none. */
fun brandArgb(hex: String?): Long? {
    val digits = hex?.trim()?.removePrefix("#") ?: return null
    if (digits.length != 6) return null
    return digits.toLongOrNull(16)?.let { 0xFF000000L or it }
}
