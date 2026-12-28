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

package dev.androidagent.desktopapp.shell

import java.io.File
import java.util.UUID

/**
 * Roots for the shell's tests: a new folder under the module's `build\e11-roots`, never the temp folder (which
 * [AppFolders.resolve] refuses), named with spaces and Hebrew letters. The whole folder goes with `gradlew clean`.
 */
object TestRoots {
    fun make(name: String = "שורש של Mike"): File =
        File(File(File("build", "e11-roots"), UUID.randomUUID().toString()), name).absoluteFile.apply { mkdirs() }
}
