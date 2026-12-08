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

package dev.androidagent.desktop.text

/** The interface languages. Hebrew mirrors the window (DESIGN §5.10). */
enum class Language(val rtl: Boolean) { ENGLISH(false), HEBREW(true) }

/**
 * Every text the user reads, one member per group (ruling 5): an interface per group with an
 * English and a Hebrew object. A group reuses a word of [core] instead of writing it again.
 * Read it through `LocalStrings`. Texts with a number in them are functions.
 */
class MikeStrings(val language: Language, val core: CoreStrings) {
    companion object {
        private val english = MikeStrings(Language.ENGLISH, CoreStringsEn)
        private val hebrew = MikeStrings(Language.HEBREW, CoreStringsHe)

        fun of(language: Language): MikeStrings = when (language) {
            Language.ENGLISH -> english
            Language.HEBREW -> hebrew
        }
    }
}
