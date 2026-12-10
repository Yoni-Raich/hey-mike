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


package dev.androidagent.desktop.status

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.style.ResolvedTextDirection
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.desktop.text.Language
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.Engine
import dev.androidagent.node.PickModel
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.SignIn
import dev.androidagent.node.StartSignIn
import dev.androidagent.node.testkit.SampleIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineNoticeTest {
    private val chat = SampleIds.IDLE // a Codex chat
    private val notice = StatusTags.engineNotice(chat)

    private fun AppTest.open(chatId: String = chat) {
        ui.openChat(chatId)
        advance(0)
    }

    private fun AppTest.has(text: String, inTag: String = notice): Boolean =
        compose.onAllNodes(hasText(text) and hasAnyAncestor(hasTestTag(inTag))).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `a ready engine draws no notice`() = appTest {
        open()
        assertFalse(exists(StatusTags.noticeText(chat)))
        assertEquals(emptyList<String>(), buttonsIn(notice))
    }

    @Test
    fun `signed out says so, and Sign in and Use Claude send StartSignIn and PickModel`() {
        // Each button on a fresh node: the live node answers StartSignIn by starting a sign-in.
        appTest {
            engine(Engine.CODEX) { it.copy(signIn = SignIn.SignedOut) }
            open()
            assertEquals("Codex is signed out on this computer.", textOf(StatusTags.noticeText(chat)))
            assertTrue(has("Sign in to send. Your chats and drafts are kept."))
            assertEquals(listOf("Sign in", "Use Claude for this chat"), buttonsIn(notice))
            compose.onNodeWithTag(StatusTags.noticeSignIn(chat)).performClick()
            advance(0)
            assertEquals(Engine.CODEX, lastSent<StartSignIn>().engine)
        }
        appTest {
            engine(Engine.CODEX) { it.copy(signIn = SignIn.SignedOut) }
            open()
            compose.onNodeWithTag(StatusTags.noticeUseOther(chat)).performClick()
            advance(0)
            val pick = lastSent<PickModel>()
            assertEquals(chat, pick.chatId)
            assertEquals(Engine.CLAUDE, pick.engine)
            assertEquals("the engine's default model", null, pick.model)
        }
    }

    @Test
    fun `signed out offers no other engine when Claude is not ready`() = appTest {
        engine(Engine.CODEX) { it.copy(signIn = SignIn.SignedOut) }
        engine(Engine.CLAUDE) { it.copy(signIn = SignIn.SignedOut) }
        open()
        assertTrue(exists(StatusTags.noticeSignIn(chat)))
        assertFalse(exists(StatusTags.noticeUseOther(chat)))
    }

    @Test
    fun `preparing says it sends when Codex is ready, with the percent`() = appTest {
        engine(Engine.CODEX) { it.copy(runtime = RuntimeView(stage = RuntimeStage.PREPARING, message = "Preparing Codex", progress = 0.38f)) }
        open()
        assertEquals("Sends when Codex is ready", textOf(StatusTags.noticeText(chat)))
        assertTrue(has("38%"))
        assertEquals(emptyList<String>(), buttonsIn(notice))
    }

    @Test
    fun `a runtime error shows the node's message left-to-right, and Download again sends PrepareEngine`() = appTest(language = Language.HEBREW) {
        val message = "The Codex package did not pass its checksum. Download it again."
        engine(Engine.CODEX) { it.copy(runtime = RuntimeView(stage = RuntimeStage.ERROR, message = message)) }
        open()
        assertEquals(message, textOf(StatusTags.noticeMessage(chat)))
        assertEquals(ResolvedTextDirection.Ltr, paragraphDirection(StatusTags.noticeMessage(chat)))
        assertEquals(listOf("הורדה מחדש"), buttonsIn(notice))
        compose.onNodeWithTag(StatusTags.noticeDownload(chat)).performClick()
        advance(0)
        assertEquals(Engine.CODEX, lastSent<PrepareEngine>().engine)
    }

    @Test
    fun `a node message is one clean line, cut to a sane length`() = appTest {
        val long = "Bad\u0007 thing‮ happened\n" + "x".repeat(2_000)
        engine(Engine.CODEX) { it.copy(runtime = RuntimeView(stage = RuntimeStage.ERROR, message = long)) }
        open()
        val shown = textOf(StatusTags.noticeMessage(chat))
        assertTrue(shown.startsWith("Bad thing happened x"))
        assertTrue(shown.length < 400)
        assertTrue(shown.endsWith("…"))
        assertTrue(shown.none { it.isISOControl() || it in '‪'..'‮' || it in '⁦'..'⁩' })
    }

    @Test
    fun `a sign-in or runtime state this build does not know draws one neutral line and no button`() = appTest {
        val neutral = "Mike cannot tell whether Codex can run this chat."
        open()
        for (signIn in listOf(SignIn.Unknown, SignIn.Unrecognized)) {
            engine(Engine.CODEX) { it.copy(signIn = signIn) }
            advance(0)
            assertEquals("$signIn", neutral, textOf(StatusTags.noticeText(chat)))
            assertEquals("$signIn", emptyList<String>(), buttonsIn(notice))
        }
        engine(Engine.CODEX) { it.copy(signIn = SignIn.SignedIn("personal"), runtime = RuntimeView(stage = RuntimeStage.UNKNOWN)) }
        advance(0)
        assertEquals(neutral, textOf(StatusTags.noticeText(chat)))
        assertEquals(emptyList<String>(), buttonsIn(notice))
    }

    @Test
    fun `an engine that is not offered shows its name and that it is not available`() = appTest {
        open(SampleIds.NO_ENGINE) // an Antigravity chat
        val tag = StatusTags.engineNotice(SampleIds.NO_ENGINE)
        assertTrue(has("Antigravity", tag))
        assertEquals("This engine is not available on this computer.", textOf(StatusTags.noticeText(SampleIds.NO_ENGINE)))
        assertEquals(emptyList<String>(), buttonsIn(tag))
    }

    @Test
    fun `no button is offered that the composer state forbids`() = appTest {
        engine(Engine.CODEX) { it.copy(signIn = SignIn.SignedOut) }
        node.setChat(chat) { it.copy(composer = it.composer.copy(canSubmit = false, blocked = ComposerBlock.NO_ENGINE_READY, canStop = false)) }
        open()
        assertEquals(listOf("Sign in", "Use Claude for this chat"), buttonsIn(notice))

        engine(Engine.CODEX) { it.copy(signIn = SignIn.SignedIn("personal"), runtime = RuntimeView(stage = RuntimeStage.ERROR, message = "Broken.")) }
        advance(0)
        assertEquals(listOf("Download again"), buttonsIn(notice))

        engine(Engine.CODEX) { it.copy(runtime = RuntimeView(stage = RuntimeStage.PREPARING, progress = 0.5f)) }
        advance(0)
        assertEquals(emptyList<String>(), buttonsIn(notice))
    }
}
