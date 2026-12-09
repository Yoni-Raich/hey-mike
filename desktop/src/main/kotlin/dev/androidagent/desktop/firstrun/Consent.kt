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

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.node.AcceptConsent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.NodeState

/**
 * Step 2 (DESIGN §4.5, mockup 11): `Before you start`, the three statements, each with its own
 * checkbox, and `I agree`, enabled only when all three are ticked.
 *
 * `I agree` sends `AcceptConsent` with the text version the node gives (`Consent.textVersion`),
 * once: it is disabled while the answer is on its way. From then on the window stays on first run
 * (`Screen.FirstRun`) until the place step is done or skipped, whatever the consent says. Taken,
 * the step moves on when the state says the consent is accepted; refused, the step stays and
 * shows the node's message. When the consent is accepted already (Back from the engines step),
 * it moves on and sends nothing.
 */
@Composable
internal fun Consent(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current.firstRun
    val model = ui.firstRunScreen
    val statements = listOf(strings.consentRisk, strings.consentMistakes, strings.consentData)
    val all = model.ticks.all { it }

    fun agree() {
        if (!all || model.consentSending) return
        if (node.consent.accepted) {
            model.step = FirstRunStep.ENGINES
            return
        }
        model.consentSending = true
        model.consentRefusal = null
        val before = ui.screen
        ui.screen = Screen.FirstRun
        val intent = AcceptConsent(env.newId(), node.consent.textVersion)
        // The step shows a refusal itself: no toast while first run is on the screen (task W, A7).
        ui.showsOwnRefusal(intent.id) { firstRunShown(client, ui) }
        client.perform(intent) { result ->
            when (result) {
                is IntentResult.Accepted -> model.consentTaken = true
                is IntentResult.Refused -> {
                    model.consentSending = false
                    model.consentRefusal = result.message
                    if (ui.screen == Screen.FirstRun) ui.screen = before
                }
                is IntentResult.Unrecognized -> model.consentSending = false
            }
        }
    }

    StepFrame(FirstRunStep.CONSENT, FirstRunTags.consent) {
        StepTitle(strings.consentTitle, strings.consentHint)
        statements.forEachIndexed { index, text ->
            TickRow(
                checked = model.ticks[index],
                onCheckedChange = { model.ticks[index] = it },
                text = text,
                tag = FirstRunTags.tick(index),
                modifier = Modifier.padding(bottom = MikeDimens.space8),
            )
        }
        model.consentRefusal?.let {
            NodeLine(it, FirstRunTags.consentRefusal, Modifier.padding(top = MikeDimens.space4), color = colors.failed)
        }
        StepFooter(onBack = { model.step = FirstRunStep.WELCOME }) {
            PrimaryButton(
                strings.iAgree,
                ::agree,
                Modifier.testTag(FirstRunTags.agree),
                enabled = all && !model.consentSending,
                reason = if (all) null else strings.consentHint,
            )
        }
    }
}
