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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.env.language
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.node.NodeState

/*
 * The slots of this group (task A7). Each signature is fixed: the shell calls it, and a phase-B
 * task fills the body but never changes the parameters. `act` in the brief is the three
 * parameters `client`, `ui`, `env`; a body that needs the shared actions makes
 * `AppActions(client, ui, env)`.
 */

/**
 * First run (DESIGN §4.5), the whole window while `node.consent.accepted` is false; nothing of
 * the shell is behind it. Four steps, one centred column each, with the step line and Back:
 * [Welcome], [Consent], [Engines], [FirstPlaceStep]. The step shown is the screen's,
 * `Screen.FirstRun(step)` (also `ui.firstRunScreen.step`).
 *
 * - The texts follow the language of the preferences at once, so the welcome step's language
 *   menu changes the step under it in the same frame, whatever language the caller gave.
 * - A node whose terms are not accepted shows first run from its first step (`Screen.FirstRun()`,
 *   set by `MikeApp`); after `I agree` the window stays here until the place step is done or
 *   skipped.
 * - If the consent is withdrawn elsewhere while a later step shows, the consent step comes back.
 */
@Composable
fun FirstRun(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val model = ui.firstRunScreen
    val language = env.language(ui.prefs)
    FirstRunEffects(node, ui, model)
    CompositionLocalProvider(
        LocalStrings provides MikeStrings.of(language),
        LocalLayoutDirection provides if (language.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
    ) {
        Box(modifier.fillMaxSize().background(LocalMikeColors.current.canvas).testTag(FirstRunTags.firstRun)) {
            when (model.step) {
                FirstRunStep.WELCOME -> Welcome(ui, env)
                FirstRunStep.CONSENT -> Consent(node, client, ui, env)
                FirstRunStep.ENGINES -> Engines(node, client, ui, env)
                FirstRunStep.PLACE -> FirstPlaceStep(node, client, ui, env)
            }
        }
    }
}

/** What first run does beside drawing: it follows the consent in the state, and opens the chat `Start` made once it is there. */
@Composable
private fun FirstRunEffects(node: NodeState, ui: AppState, model: FirstRunScreen) {
    val accepted = node.consent.accepted
    LaunchedEffect(accepted, model.consentTaken, model.step) {
        when {
            model.consentTaken && accepted -> {
                model.consentTaken = false
                model.consentSending = false
                model.step = FirstRunStep.ENGINES
            }
            !accepted && !model.consentTaken && !model.consentSending && model.step > FirstRunStep.CONSENT -> model.step = FirstRunStep.CONSENT
        }
    }
    val waiting = model.awaitingChat
    val here = waiting != null && node.chats.any { it.id == waiting }
    LaunchedEffect(waiting, here) {
        if (waiting == null || !here) return@LaunchedEffect
        leaveFirstRun(ui)
        ui.openChat(waiting)
    }
}
