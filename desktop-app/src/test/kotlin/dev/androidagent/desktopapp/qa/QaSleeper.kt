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

package dev.androidagent.desktopapp.qa

import java.io.File

/** The child process a QA engine keeps beside it: it only sleeps, so QA can see that stopping Mike ends it. */
fun main() {
    while (true) Thread.sleep(60_000)
}

/** Where [main] above lives, for [QaProcesses]. */
internal object QaSleeper {
    const val MAIN_CLASS = "dev.androidagent.desktopapp.qa.QaSleeperKt"

    /** The class path of a child: the folder or jar holding [main] and the Kotlin library. */
    fun classPath(): String =
        listOf(Class.forName(MAIN_CLASS), Unit::class.java)
            .map { File(it.protectionDomain.codeSource.location.toURI()).path }
            .distinct()
            .joinToString(File.pathSeparator)
}

