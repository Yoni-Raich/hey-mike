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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Language
import dev.androidagent.node.CancelSignIn
import dev.androidagent.node.CompleteSignIn
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.NodeState
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.RefreshAccount
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.SignIn
import dev.androidagent.node.StartSignIn
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineStepTest {
    private val firstRun: (CoroutineScope) -> ScriptedNode = { SampleNodes.firstRun() }
    private val codex = Engine.CODEX
    private val claude = Engine.CLAUDE
    private val en = FirstRunStringsEn

    private fun NodeState.codex(runtime: RuntimeView = RuntimeView(RuntimeStage.READY, version = "1.0.0"), signIn: SignIn) =
        engine(Engine.CODEX) { it.copy(runtime = runtime, signIn = signIn) }

    private fun NodeState.claude(runtime: RuntimeView = RuntimeView(RuntimeStage.READY, version = "1.0.0"), signIn: SignIn) =
        engine(Engine.CLAUDE) { it.copy(runtime = runtime, signIn = signIn) }

    private fun AppTest.text(tag: String, text: String) = on(tag).assertTextEquals(text)

    @Test
    fun `Codex preparing shows a bar, the percent and the node's message, and sign-in is not blocked`() = appTest(firstRun) {
        onEngines { it.codex(RuntimeView(RuntimeStage.PREPARING, message = "Preparing Codex", progress = 0.38f), SignIn.SignedOut) }
        shows(FirstRunTags.progress(codex))
        text(FirstRunTags.runtimeLine(codex), en.preparingRuntime("38%"))
        text(FirstRunTags.runtimeMessage(codex), "Preparing Codex")
        text(FirstRunTags.status(codex), en.tagSignedOut)
        click(FirstRunTags.signIn(codex))
        assertEquals(codex, lastSent<StartSignIn>().engine)
    }

    @Test
    fun `Codex not downloaded offers Download, which sends PrepareEngine`() = appTest(firstRun) {
        onEngines()
        text(FirstRunTags.runtimeLine(codex), en.runtimeMissing)
        click(FirstRunTags.download(codex))
        assertEquals(codex, lastSent<PrepareEngine>().engine)
    }

    @Test
    fun `Codex ready and signed out offers Sign in, which sends StartSignIn`() = appTest(firstRun) {
        onEngines { it.codex(signIn = SignIn.SignedOut) }
        assertFalse(exists(FirstRunTags.runtimeLine(codex)))
        shows(FirstRunTags.note(codex))
        text(FirstRunTags.note(codex), en.vaultNote)
        click(FirstRunTags.signIn(codex))
        assertEquals(codex, lastSent<StartSignIn>().engine)
        // The fake answers with a device code: the card shows it.
        shows(FirstRunTags.code(codex))
        text(FirstRunTags.status(codex), en.tagWaiting)
    }

    @Test
    fun `a sign-in in progress shows the code, Copy code, Open sign-in page and Cancel`() = appTest(firstRun) {
        onEngines { it.codex(signIn = SignIn.InProgress(loginUrl = "https://example.invalid/sign-in", userCode = "K7QF-92XM")) }
        text(FirstRunTags.code(codex), Bidi.ltr("K7QF-92XM"))
        shows(FirstRunTags.copyCode(codex))
        shows(FirstRunTags.openSignInPage(codex))
        text(FirstRunTags.waiting(codex), en.waitingForSignIn)
        assertFalse(exists(FirstRunTags.signIn(codex)))
        click(FirstRunTags.cancelSignIn(codex))
        assertEquals(codex, lastSent<CancelSignIn>().engine)
        assertTrue("nothing opens by itself", platform.opened.isEmpty())
    }

    @Test
    fun `the code is left-to-right and Copy code copies exactly it`() = appTest(firstRun, language = Language.HEBREW) {
        onEngines { it.codex(signIn = SignIn.InProgress(loginUrl = "https://example.invalid/sign-in", userCode = "K7QF-92XM")) }
        // Isolated left to right inside the Hebrew window.
        text(FirstRunTags.code(codex), Bidi.ltr("K7QF-92XM"))
        click(FirstRunTags.copyCode(codex))
        assertEquals(listOf("K7QF-92XM"), platform.copied)
    }

    @Test
    fun `Open sign-in page opens the node's URL, and a URL that is not http or https is not opened`() = appTest(firstRun) {
        onEngines { it.codex(signIn = SignIn.InProgress(loginUrl = "https://example.invalid/sign-in", userCode = "K7QF-92XM")) }
        click(FirstRunTags.openSignInPage(codex))
        assertEquals(listOf("https://example.invalid/sign-in"), platform.opened)
        for (bad in listOf("file:///C:/Windows/System32/calc.exe", "javascript:alert(1)", "ms-settings:privacy", "http://", " https://example.invalid")) {
            node.setState { it.codex(signIn = SignIn.InProgress(loginUrl = bad, userCode = "K7QF-92XM")) }
            advance(0)
            assertFalse(bad, exists(FirstRunTags.openSignInPage(codex)))
            shows(FirstRunTags.code(codex))
        }
        assertEquals(listOf("https://example.invalid/sign-in"), platform.opened)
    }

    @Test
    fun `a sign-in that asks for a pasted code sends it with CompleteSignIn`() = appTest(firstRun) {
        onEngines { it.codex(signIn = SignIn.InProgress(loginUrl = "https://example.invalid/sign-in", needsPastedCode = true)) }
        assertFalse(exists(FirstRunTags.code(codex)))
        on(FirstRunTags.completeSignIn(codex)).assertIsNotEnabled()
        compose.onNodeWithTag(FirstRunTags.pastedCode(codex)).performTextInput("  abc-123  ")
        advance(0)
        on(FirstRunTags.completeSignIn(codex)).assertIsEnabled()
        click(FirstRunTags.completeSignIn(codex))
        val sent = lastSent<CompleteSignIn>()
        assertEquals(codex, sent.engine)
        assertEquals("abc-123", sent.code)
        // The fake signs in: the card says so.
        text(FirstRunTags.signedIn(codex), en.readySignedIn("Codex"))
    }

    @Test
    fun `Codex signed in says it is ready and shows the account`() = appTest(firstRun) {
        onEngines { it.codex(signIn = SignIn.SignedIn("personal")) }
        text(FirstRunTags.signedIn(codex), en.readySignedIn("Codex"))
        text(FirstRunTags.account(codex), "personal")
        text(FirstRunTags.status(codex), en.tagReady)
        assertFalse(exists(FirstRunTags.signIn(codex)))
        // Signed in while the runtime is still being prepared: signed in, not ready yet.
        node.setState { it.codex(RuntimeView(RuntimeStage.PREPARING, progress = 0.5f), SignIn.SignedIn("personal")) }
        advance(0)
        text(FirstRunTags.signedIn(codex), en.signedIn)
        text(FirstRunTags.status(codex), en.tagPreparing)
    }

    @Test
    fun `a failed sign-in shows the node's message and Try again sends StartSignIn`() = appTest(firstRun) {
        onEngines { it.codex(signIn = SignIn.Failed("The sign-in page did not answer. Try again.")) }
        text(FirstRunTags.failure(codex), "The sign-in page did not answer. Try again.")
        text(FirstRunTags.status(codex), en.tagFailed)
        click(FirstRunTags.tryAgain(codex))
        assertEquals(codex, lastSent<StartSignIn>().engine)
    }

    @Test
    fun `a runtime error shows the node's message and Download again sends PrepareEngine`() =
        appTest({ SampleNodes.runtimeError() }) {
            onEngines()
            text(FirstRunTags.runtimeMessage(codex), "The Codex package did not pass its checksum. Download it again.")
            text(FirstRunTags.status(codex), en.tagRuntimeError)
            click(FirstRunTags.downloadAgain(codex))
            assertEquals(codex, lastSent<PrepareEngine>().engine)
        }

    @Test
    fun `Claude not installed offers the install page and Check again`() = appTest(firstRun) {
        onEngines()
        text(FirstRunTags.note(claude), en.claudeMissing)
        text(FirstRunTags.status(claude), en.tagNotInstalled)
        click(FirstRunTags.openInstallPage(claude))
        assertEquals(listOf(CLAUDE_INSTALL_PAGE), platform.opened)
        click(FirstRunTags.checkAgain(claude))
        assertEquals(claude, lastSent<RefreshAccount>().engine)
        assertFalse(exists(FirstRunTags.signIn(claude)))
    }

    @Test
    fun `Claude found and signed out asks to sign in inside Claude Code, with Check again`() =
        appTest({ SampleNodes.signedOut() }) {
            onEngines()
            text(FirstRunTags.note(claude), en.claudeSignIn)
            text(FirstRunTags.status(claude), en.tagSignedOut)
            assertFalse(exists(FirstRunTags.openInstallPage(claude)))
            assertFalse(exists(FirstRunTags.signIn(claude)))
            click(FirstRunTags.checkAgain(claude))
            assertEquals(claude, lastSent<RefreshAccount>().engine)
        }

    @Test
    fun `Claude signed in says it is ready`() = appTest(firstRun) {
        onEngines { it.claude(signIn = SignIn.SignedIn("personal")) }
        text(FirstRunTags.signedIn(claude), en.readySignedIn("Claude"))
        text(FirstRunTags.account(claude), "personal")
        text(FirstRunTags.status(claude), en.tagReady)
        assertFalse(exists(FirstRunTags.checkAgain(claude)))
    }

    @Test
    fun `Continue is enabled by a ready signed-in engine and by nothing else`() = appTest(firstRun) {
        onEngines()
        fun state(change: (NodeState) -> NodeState, enabled: Boolean) {
            node.setState { change(SampleNodes.firstRun().state.value).copy(consent = it.consent) }
            advance(0)
            if (enabled) on(FirstRunTags.continueButton).assertIsEnabled() else on(FirstRunTags.continueButton).assertIsNotEnabled()
        }
        state({ it }, enabled = false)
        state({ it.codex(signIn = SignIn.SignedOut) }, enabled = false)
        state({ it.codex(signIn = SignIn.InProgress(userCode = "K7QF-92XM")) }, enabled = false)
        state({ it.codex(RuntimeView(RuntimeStage.PREPARING, progress = 0.4f), SignIn.SignedIn("personal")) }, enabled = false)
        state({ it.codex(RuntimeView(RuntimeStage.ERROR, message = "Broken"), SignIn.SignedIn("personal")) }, enabled = false)
        state({ it.codex(RuntimeView(RuntimeStage.MISSING), SignIn.SignedIn("personal")) }, enabled = false)
        state({ it.codex(signIn = SignIn.Failed("No")) }, enabled = false)
        state({ it.codex(signIn = SignIn.Unrecognized) }, enabled = false)
        state({
            it.copy(engines = it.engines + EngineState(Engine.ANTIGRAVITY, RuntimeView(RuntimeStage.READY), SignIn.SignedIn("personal")))
        }, enabled = false)
        state({ it.copy(engines = it.engines + EngineState(Engine.UNKNOWN, RuntimeView(RuntimeStage.READY), SignIn.SignedIn("personal"))) }, enabled = false)
        state({ it.codex(signIn = SignIn.SignedIn("personal")) }, enabled = true)
        state({ it.claude(RuntimeView(RuntimeStage.RUNNING), SignIn.SignedIn("personal")) }, enabled = true)
        click(FirstRunTags.continueButton)
        shows(FirstRunTags.place)
    }

    @Test
    fun `Skip for now is always there and goes to the place step`() = appTest(firstRun) {
        onEngines()
        on(FirstRunTags.continueButton).assertIsNotEnabled()
        on(FirstRunTags.skip).assertIsEnabled()
        click(FirstRunTags.skip)
        shows(FirstRunTags.place)
    }

    @Test
    fun `an engine other than Codex and Claude has no card`() = appTest(firstRun) {
        onEngines {
            it.copy(
                engines = listOf(
                    EngineState(Engine.ANTIGRAVITY, RuntimeView(RuntimeStage.READY), SignIn.SignedIn("personal")),
                    EngineState(Engine.UNKNOWN, RuntimeView(RuntimeStage.READY), SignIn.SignedOut),
                ) + it.engines,
            )
        }
        val cards = compose.onAllNodes(tagStartsWith("firstRun:card:"), useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(2, cards.size)
        assertFalse(exists(FirstRunTags.card(Engine.ANTIGRAVITY)))
        assertFalse(exists(FirstRunTags.card(Engine.UNKNOWN)))
        // Codex comes first, whatever the order of the node's list.
        assertTrue(bounds(FirstRunTags.card(codex)).top < bounds(FirstRunTags.card(claude)).top)
        // An offered engine the node does not list has no card either.
        node.setState { it.copy(engines = it.engines.filter { e -> e.kind != Engine.CLAUDE }) }
        advance(0)
        assertFalse(exists(FirstRunTags.card(claude)))
        shows(FirstRunTags.card(codex))
    }

    @Test
    fun `a sign-in state this build does not know shows one neutral line and Check again`() = appTest(firstRun) {
        for (signIn in listOf(SignIn.Unrecognized, SignIn.Unknown)) {
            onEngines { it.codex(signIn = signIn) }
            text(FirstRunTags.neutral(codex), en.unknownSignIn)
            text(FirstRunTags.status(codex), en.tagUnknown)
            assertFalse(exists(FirstRunTags.signIn(codex)))
            assertFalse(exists(FirstRunTags.cancelSignIn(codex)))
            click(FirstRunTags.checkAgain(codex))
            assertEquals(codex, lastSent<RefreshAccount>().engine)
        }
    }

    @Test
    fun `every enum's UNKNOWN and an unknown string draws the neutral branch`() = appTest(firstRun) {
        // RuntimeStage.UNKNOWN: one neutral line, nothing to download, sign-in still offered.
        onEngines { it.codex(RuntimeView(RuntimeStage.UNKNOWN, message = "Something new"), SignIn.SignedOut) }
        text(FirstRunTags.runtimeLine(codex), en.unknownRuntime)
        assertFalse(exists(FirstRunTags.download(codex)))
        assertFalse(exists(FirstRunTags.downloadAgain(codex)))
        on(FirstRunTags.continueButton).assertIsNotEnabled()
        // Claude's runtime in a stage this build does not know: a neutral line and Check again.
        node.setState { it.claude(RuntimeView(RuntimeStage.UNKNOWN), SignIn.SignedOut) }
        advance(0)
        text(FirstRunTags.neutral(claude), en.unknownRuntime)
        click(FirstRunTags.checkAgain(claude))
        assertEquals(claude, lastSent<RefreshAccount>().engine)
        // Engine.UNKNOWN has no card (above); a node message in a language of its own is shown as it is.
        node.setState { it.codex(signIn = SignIn.Failed("שגיאה לא ידועה")) }
        advance(0)
        text(FirstRunTags.failure(codex), "שגיאה לא ידועה")
        compose.onNodeWithText(en.unknownSignIn).assertDoesNotExist()
    }
}
