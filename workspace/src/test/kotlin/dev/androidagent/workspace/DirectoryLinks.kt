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

package dev.androidagent.workspace

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files

/**
 * Make [link] a link to the folder [target]: a symbolic link where this account
 * may make one, otherwise on Windows a directory junction, which needs no
 * special right and which Java reports as a plain folder. Skips the test when
 * neither can be made.
 */
internal fun makeDirectoryLink(link: File, target: File) {
    link.parentFile?.mkdirs()
    if (runCatching { Files.createSymbolicLink(link.toPath(), target.toPath()) }.isSuccess) return
    val junction = System.getProperty("os.name").startsWith("Windows") && runCatching {
        ProcessBuilder("cmd", "/c", "mklink", "/J", link.path, target.path).redirectErrorStream(true).start().waitFor() == 0
    }.getOrDefault(false)
    assumeTrue("This system lets the test make neither a link nor a junction.", junction)
}

/**
 * Make [link] a link to the file [target]: a symbolic link where this account
 * may make one, otherwise on Windows a hard link (no special right needed),
 * which shares the target's content just as a write through a link would.
 * Skips the test when neither can be made.
 */
internal fun makeFileLink(link: File, target: File) {
    link.parentFile?.mkdirs()
    if (runCatching { Files.createSymbolicLink(link.toPath(), target.toPath()) }.isSuccess) return
    val hard = runCatching { Files.createLink(link.toPath(), target.toPath()) }.isSuccess
    assumeTrue("This system lets the test make neither a symbolic nor a hard link.", hard)
}

/** True when [file] is there, link or not, without following a link. */
internal fun existsNoFollow(file: File): Boolean = Files.exists(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)
