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


package dev.androidagent.desktop.firstrun

import dev.androidagent.node.Engine

/**
 * The test tags of first run (task B10): `<word>:<name>` or `<word>:<name>:<id>`, lower camel
 * case, ids last. A tag is written only here; `SlotsTest` checks that no other group's tags
 * start with the same word.
 */
object FirstRunTags {
    /** The root of [FirstRun]. */
    const val firstRun = "firstRun"

    // The steps
    const val welcome = "firstRun:welcome"
    const val consent = "firstRun:consent"
    const val engines = "firstRun:engines"
    const val place = "firstRun:place"

    /** The step line under every step, and its dots, 0 to 3. */
    const val stepLine = "firstRun:stepLine"
    fun stepDot(index: Int) = "firstRun:stepDot:$index"
    const val back = "firstRun:back"
    const val skip = "firstRun:skip"

    // 1 Welcome
    const val getStarted = "firstRun:getStarted"
    const val language = "firstRun:language"
    const val languageMenu = "firstRun:languageMenu"

    // 2 Consent: the three statements are ticks 0, 1, 2.
    fun tick(index: Int) = "firstRun:tick:$index"
    const val agree = "firstRun:agree"
    const val consentRefusal = "firstRun:consentRefusal"

    // 3 Engines: one card per engine, its parts tagged by the engine (`codex`, `claude`).
    fun card(engine: Engine) = "firstRun:card:${id(engine)}"
    fun status(engine: Engine) = "firstRun:status:${id(engine)}"
    fun progress(engine: Engine) = "firstRun:progress:${id(engine)}"
    fun runtimeLine(engine: Engine) = "firstRun:runtimeLine:${id(engine)}"
    fun runtimeMessage(engine: Engine) = "firstRun:runtimeMessage:${id(engine)}"
    fun download(engine: Engine) = "firstRun:download:${id(engine)}"
    fun downloadAgain(engine: Engine) = "firstRun:downloadAgain:${id(engine)}"
    fun signIn(engine: Engine) = "firstRun:signIn:${id(engine)}"
    fun code(engine: Engine) = "firstRun:code:${id(engine)}"
    fun copyCode(engine: Engine) = "firstRun:copyCode:${id(engine)}"
    fun openSignInPage(engine: Engine) = "firstRun:openSignInPage:${id(engine)}"
    fun waiting(engine: Engine) = "firstRun:waiting:${id(engine)}"
    fun pastedCode(engine: Engine) = "firstRun:pastedCode:${id(engine)}"
    fun completeSignIn(engine: Engine) = "firstRun:completeSignIn:${id(engine)}"
    fun cancelSignIn(engine: Engine) = "firstRun:cancelSignIn:${id(engine)}"
    fun signedIn(engine: Engine) = "firstRun:signedIn:${id(engine)}"
    fun account(engine: Engine) = "firstRun:account:${id(engine)}"
    fun failure(engine: Engine) = "firstRun:failure:${id(engine)}"
    fun tryAgain(engine: Engine) = "firstRun:tryAgain:${id(engine)}"
    fun neutral(engine: Engine) = "firstRun:neutral:${id(engine)}"
    fun note(engine: Engine) = "firstRun:note:${id(engine)}"
    fun checkAgain(engine: Engine) = "firstRun:checkAgain:${id(engine)}"
    fun openInstallPage(engine: Engine) = "firstRun:openInstallPage:${id(engine)}"
    fun openTerminal(engine: Engine) = "firstRun:openTerminal:${id(engine)}"
    fun terminalWaiting(engine: Engine) = "firstRun:terminalWaiting:${id(engine)}"
    fun terminalFailed(engine: Engine) = "firstRun:terminalFailed:${id(engine)}"
    const val continueButton = "firstRun:continue"

    // 4 First place
    const val engineLine = "firstRun:engineLine"
    fun recent(path: String) = "firstRun:recent:$path"
    const val chooseFolder = "firstRun:chooseFolder"
    const val chosenFolder = "firstRun:chosenFolder"
    const val general = "firstRun:general"
    const val keepInTray = "firstRun:keepInTray"
    const val startWithWindows = "firstRun:startWithWindows"
    const val start = "firstRun:start"
    const val placeRefusal = "firstRun:placeRefusal"

    private fun id(engine: Engine) = engine.name.lowercase()
}
