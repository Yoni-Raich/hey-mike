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
package dev.androidagent.core

/**
 * The names that never reach a `claude` process Mike starts, on the phone or on a computer: neither Mike nor an
 * engine can pass an API key, a token, a base URL, a cloud provider switch, custom headers or an entrypoint to
 * `claude`. Sign-in is only ever the user's own, inside `claude`.
 */
object ClaudeEnvScrub {
    /**
     * Exact keys removed from the child env (compliance rule 5, plus header and entrypoint spoofing). The refresh
     * token and its scopes make `claude auth login` sign in with a token instead of the user's own browser sign-in.
     * `CLAUDE_CODE_PROVIDER_MANAGED_BY_HOST` makes `claude` ignore the user's provider and sign-in settings, as an
     * embedding host would. `CLAUDE_CODE_SIMPLE` stops it reading the user's OAuth sign-in.
     */
    val SCRUBBED_KEYS: Set<String> = setOf(
        "ANTHROPIC_API_KEY",
        "ANTHROPIC_AUTH_TOKEN",
        "ANTHROPIC_BASE_URL",
        "ANTHROPIC_CUSTOM_HEADERS",
        "CLAUDE_CODE_OAUTH_TOKEN",
        "CLAUDE_CODE_OAUTH_REFRESH_TOKEN",
        "CLAUDE_CODE_OAUTH_SCOPES",
        "CLAUDE_CODE_ENTRYPOINT",
        "CLAUDE_CODE_PROVIDER_MANAGED_BY_HOST",
        "CLAUDE_CODE_SIMPLE",
    )

    /** Every `ANTHROPIC_*` and `CLAUDE_CODE_USE_*` (Bedrock, Vertex, ...) key is removed too. */
    val SCRUBBED_PREFIXES: List<String> = listOf("ANTHROPIC_", "CLAUDE_CODE_USE_")

    /** True when [key], in any letter case, is one of [SCRUBBED_KEYS] or starts with one of [SCRUBBED_PREFIXES]. */
    fun isScrubbed(key: String): Boolean {
        val upper = key.uppercase()
        return upper in SCRUBBED_KEYS || SCRUBBED_PREFIXES.any { upper.startsWith(it) }
    }
}
