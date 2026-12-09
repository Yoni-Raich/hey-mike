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

/** The folder [main] claims, in the environment: Windows hands `main` its arguments in the ANSI code page, which may not hold Hebrew letters. */
const val HOLD_FOLDER_ENV = "MIKE_HOLD_INSTANCE_FOLDER"

/**
 * A child JVM for [SingleInstanceTest]: claims the folder named by [HOLD_FOLDER_ENV] (or the first argument),
 * prints `held` (or `not held`), prints `shown` on each show request, and waits until its standard input ends
 * (the test closed it, or the test JVM died), at most five minutes.
 */
fun main(args: Array<String>) {
    val folder = File(System.getenv(HOLD_FOLDER_ENV) ?: args.first())
    val instance = SingleInstance(folder)
    val first = instance.claim {
        synchronized(System.out) {
            println("shown")
            System.out.flush()
        }
    }
    synchronized(System.out) {
        println(if (first) "held" else "not held")
        System.out.flush()
    }
    val reader = Thread {
        try {
            while (System.`in`.read() >= 0) Unit
        } catch (_: Exception) {
        }
    }.apply { isDaemon = true; start() }
    reader.join(5 * 60 * 1000L)
    instance.close()
}
