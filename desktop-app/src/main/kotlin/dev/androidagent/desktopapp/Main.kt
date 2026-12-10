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

package dev.androidagent.desktopapp

import dev.androidagent.desktopapp.shell.ErrorBox
import dev.androidagent.desktopapp.shell.ProductApp
import kotlin.system.exitProcess

/**
 * The program's entry point. `--self-check <file>` checks the runtime with no window and exits 0
 * when every check passed, 1 otherwise; anything else starts the app ([ProductApp.run]). Arguments
 * Mike cannot use (a relative `--root`, an option with no value) are the start's message box and exit 2.
 */
fun main(args: Array<String>) {
    val launch = try {
        LaunchArgs.parse(args)
    } catch (e: IllegalArgumentException) {
        val strings = ErrorBox.systemStrings()
        ErrorBox.show(strings.cannotStartTitle, strings.rootProblem(e.message.orEmpty()), strings)
        exitProcess(2)
    }
    val selfCheck = launch.selfCheck
    if (selfCheck != null) {
        // Before any AWT class loads: the check draws off screen and must never open a window.
        System.setProperty("java.awt.headless", "true")
        exitProcess(if (SelfCheck.run(selfCheck)) 0 else 1)
    }
    ProductApp.run(launch)
}
