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

package dev.androidagent.desktop.env

import dev.androidagent.desktop.text.Language
import kotlinx.coroutines.flow.StateFlow

/**
 * How the system is set up to look (ruling 14): what "System" means for the theme and the
 * language settings, the system's text scale, and whether it asks for less motion. Reading
 * Windows is plan 2E; a test uses `FakeSystemLook`.
 */
interface SystemLook {
    /** The system uses a dark theme. */
    val dark: StateFlow<Boolean>

    /** The system's text scale, 1 for 100 %. */
    val textScale: StateFlow<Float>

    /** The system asks for less motion. */
    val reducedMotion: StateFlow<Boolean>

    /** The system's display language, as one of the interface languages; English for any other. */
    val language: Language
}
