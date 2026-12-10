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

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.AcceptConsent
import dev.androidagent.node.Consent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsentTest {
    private val firstRun: (CoroutineScope) -> ScriptedNode = { SampleNodes.firstRun() }

    private fun AppTest.openConsent() {
        click(FirstRunTags.getStarted)
        shows(FirstRunTags.consent)
    }

    @Test
    fun `I agree is disabled until all three are ticked`() = appTest(firstRun) {
        openConsent()
        on(FirstRunTags.agree).assertIsNotEnabled()
        click(FirstRunTags.tick(0))
        click(FirstRunTags.tick(1))
        on(FirstRunTags.agree).assertIsNotEnabled()
        click(FirstRunTags.tick(2))
        on(FirstRunTags.agree).assertIsEnabled()
        click(FirstRunTags.tick(1))
        on(FirstRunTags.agree).assertIsNotEnabled()
        // A disabled I agree sends nothing.
        compose.onNodeWithTag(FirstRunTags.agree).performClick()
        advance(0)
        assertTrue(sent().none { it is AcceptConsent })
        // The three statements are the design's, in order.
        on(FirstRunTags.tick(0)).assertTextEquals(FirstRunStringsEn.consentRisk)
        on(FirstRunTags.tick(1)).assertTextEquals(FirstRunStringsEn.consentMistakes)
        on(FirstRunTags.tick(2)).assertTextEquals(FirstRunStringsEn.consentData)
    }

    @Test
    fun `it sends AcceptConsent with the node's text version, once`() =
        appTest({ SampleNodes.firstRun().apply { setState { it.copy(consent = Consent(textVersion = 3)) } } }) {
            openConsent()
            (0..2).forEach { click(FirstRunTags.tick(it)) }
            compose.onNodeWithTag(FirstRunTags.agree).performClick()
            compose.onNodeWithTag(FirstRunTags.agree).performClick()
            advance(0)
            compose.onNodeWithTag(FirstRunTags.agree).let { if (exists(FirstRunTags.agree)) it.performClick() }
            advance(0)
            val sent = sent().filterIsInstance<AcceptConsent>()
            assertEquals(1, sent.size)
            assertEquals(3, sent.single().textVersion)
            shows(FirstRunTags.engines)
        }

    @Test
    fun `a refused AcceptConsent stays on the step and shows the message`() = appTest(firstRun) {
        node.onIntent { intent ->
            if (intent is AcceptConsent) IntentResult.Refused(intent.id, RefusalCode.FAILED, "The consent could not be saved.") else null
        }
        openConsent()
        (0..2).forEach { click(FirstRunTags.tick(it)) }
        click(FirstRunTags.agree)
        shows(FirstRunTags.consent)
        assertFalse(exists(FirstRunTags.engines))
        on(FirstRunTags.consentRefusal).assertTextEquals("The consent could not be saved.")
        assertEquals("said once, in the step: no toast (task W, A7)", emptyList<String>(), ui.toasts.map { it.text })
        on(FirstRunTags.agree).assertIsEnabled()
        assertEquals("first run stays, on the consent step (task W, B7)", Screen.FirstRun(FirstRunStep.CONSENT), ui.screen)
        assertFalse(node.state.value.consent.accepted)
    }
}
