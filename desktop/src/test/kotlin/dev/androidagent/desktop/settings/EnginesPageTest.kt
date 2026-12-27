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


package dev.androidagent.desktop.settings

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.onNodeWithTag
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.IntentResult
import dev.androidagent.node.NodeKind
import dev.androidagent.node.PairedNode
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RemoveCodexAccount
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.SetDefaultEngine
import dev.androidagent.node.SignIn
import dev.androidagent.node.SignOut
import dev.androidagent.node.SwitchCodexAccount
import dev.androidagent.node.UpdatePhase
import dev.androidagent.node.UsageLimitView
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnginesPageTest {
    @Test
    fun `phone sign in requires a user click and targets only the paired phone`() = appTest(busy) {
        val requests = mutableListOf<String>()
        env.usePhoneCodex = { requests.add(it); "Denied" }
        node.setState { state -> state.copy(
            nodes = listOf(PairedNode("mobile", "Mobile", NodeKind.PHONE, reachable = true, liveEnabled = true)),
            engines = state.engines.map {
                if (it.kind == Engine.CODEX) it.copy(signIn = SignIn.SignedOut) else it
            },
        ) }
        openSettings(SettingsTab.ENGINES)
        assertTrue(requests.isEmpty())
        click("codex:usePhone")
        advance(0)
        assertEquals(listOf("mobile"), requests)
    }

    @Test
    fun `Codex settings show the official page and copy only the requested code`() = appTest(busy) {
        val url = "https://auth.openai.com/codex/device"
        fun pending(page: String?) {
            node.setState { state -> state.copy(engines = state.engines.map {
                if (it.kind == Engine.CODEX) it.copy(signIn = SignIn.InProgress(page, "TEST-CODE")) else it
            }) }
        }
        pending(url)
        openSettings(SettingsTab.ENGINES)
        assertTrue(exists("codex:qr"))
        assertTrue(platform.opened.isEmpty())
        click("codex:copyCode")
        assertEquals(listOf("TEST-CODE"), platform.copied)
        click("codex:open")
        assertEquals(listOf(url), platform.opened)
        pending("https://auth.openai.com.evil.invalid/codex/device")
        advance(0)
        assertFalse(exists("codex:qr"))
        assertFalse(exists("codex:open"))
        pending(null)
        advance(0)
        assertTrue(exists("codex:qr"))
        click(SettingsTags.cancelSignIn(Engine.CODEX))
        assertFalse(exists("codex:qr"))
    }

    private fun AppTest.dialogOpen(): Boolean = exists(ComponentTags.dialogPrimary(SettingsTags.dialog))

    @Test
    fun `the version line is built from the node's fields`() = appTest(busy) {
        node.setState { state ->
            state.copy(
                engines = state.engines.map {
                    when (it.kind) {
                        Engine.CODEX -> it.copy(runtime = RuntimeView(stage = RuntimeStage.READY, version = "0.166.0"))
                        Engine.CLAUDE -> it.copy(runtime = RuntimeView(stage = RuntimeStage.RUNNING, version = "2.4.1"))
                        else -> it
                    }
                },
            )
        }
        openSettings(SettingsTab.ENGINES)
        assertEquals("Runtime 0.166.0 · sha256 verified", textOf(SettingsTags.engineVersion(Engine.CODEX)))
        assertEquals("Claude Code 2.4.1", textOf(SettingsTags.engineVersion(Engine.CLAUDE)))

        node.setState { state -> state.copy(engines = state.engines.map { if (it.kind == Engine.CODEX) it.copy(runtime = RuntimeView(RuntimeStage.PREPARING, progress = 0.38f)) else it }) }
        advance(0)
        assertEquals("Preparing · 38%", textOf(SettingsTags.engineVersion(Engine.CODEX)))
    }

    @Test
    fun `Sign out asks, then sends SignOut for that engine`() = appTest(busy) {
        openSettings(SettingsTab.ENGINES)
        click(SettingsTags.signOut(Engine.CLAUDE))
        assertTrue(dialogOpen())
        assertTrue(sent().none { it is SignOut })
        click(ComponentTags.dialogPrimary(SettingsTags.dialog))
        assertEquals(Engine.CLAUDE, lastSent<SignOut>().engine)
        settle()
        assertFalse(dialogOpen())
    }

    @Test
    fun `Remove account asks, Switch does not`() = appTest(busy) {
        openSettings(SettingsTab.ENGINES)
        click(SettingsTags.switchAccount("account-work"))
        assertEquals("account-work", lastSent<SwitchCodexAccount>().accountId)
        assertFalse(dialogOpen())

        click(SettingsTags.removeAccount("account-work"))
        assertTrue(dialogOpen())
        assertTrue(sent().none { it is RemoveCodexAccount })
        click(ComponentTags.dialogSecondary(SettingsTags.dialog))
        settle()
        assertTrue(sent().none { it is RemoveCodexAccount })

        click(SettingsTags.removeAccount("account-work"))
        click(ComponentTags.dialogPrimary(SettingsTags.dialog))
        assertEquals("account-work", lastSent<RemoveCodexAccount>().accountId)
    }

    @Test
    fun `only Codex and Claude have a section`() = appTest(busy) {
        node.setState { it.copy(engines = it.engines + EngineState(kind = Engine.UNKNOWN)) }
        openSettings(SettingsTab.ENGINES)
        assertTrue(exists(SettingsTags.engineCard(Engine.CODEX)))
        assertTrue(exists(SettingsTags.engineCard(Engine.CLAUDE)))
        assertFalse(exists(SettingsTags.engineCard(Engine.ANTIGRAVITY)))
        assertFalse(exists(SettingsTags.engineCard(Engine.UNKNOWN)))
        assertFalse(exists(SettingsTags.model(Engine.ANTIGRAVITY)))
        click(SettingsTags.navItem(SettingsTab.USAGE))
        assertTrue(exists(SettingsTags.usage(Engine.CODEX)))
        assertTrue(exists(SettingsTags.usage(Engine.CLAUDE)))
        assertFalse(exists(SettingsTags.usage(Engine.ANTIGRAVITY)))
        assertFalse(exists(SettingsTags.usage(Engine.UNKNOWN)))
    }

    @Test
    fun `a control the node refuses shows the node's message beside it`() = appTest(
        { SampleNodes.busy().apply { onIntent { if (it is SetDefaultEngine) IntentResult.Refused(it.id, RefusalCode.FAILED, "Claude is not ready on this computer.") else null } } },
    ) {
        openSettings(SettingsTab.ENGINES)
        assertFalse(exists(SettingsTags.refusal(SettingsTags.defaultEngine)))
        click(ComponentTags.segment(1, SettingsTags.defaultEngine))
        assertEquals(Engine.CLAUDE, lastSent<SetDefaultEngine>().engine)
        assertEquals("Claude is not ready on this computer.", textOf(SettingsTags.refusal(SettingsTags.defaultEngine)))
        assertTrue(
            "the node's value stays chosen",
            compose.onNodeWithTag(ComponentTags.segment(0, SettingsTags.defaultEngine)).fetchSemanticsNode().config.getOrElse(SemanticsProperties.Selected) { false },
        )
    }

    @Test
    fun `every enum's UNKNOWN and an unknown string draws the neutral branch`() = appTest(busy) {
        node.setState { state ->
            state.copy(
                engines = state.engines.map {
                    if (it.kind == Engine.CODEX) {
                        it.copy(
                            runtime = RuntimeView(stage = RuntimeStage.UNKNOWN, version = "9.9.9"),
                            signIn = SignIn.Unrecognized,
                            usage = listOf(UsageLimitView(name = "fortnight-ish", usedPercent = null)),
                        )
                    } else {
                        it
                    }
                },
                settings = state.settings.copy(defaultEngine = Engine.UNKNOWN, defaultPermission = PermissionLevel.UNKNOWN),
                nodes = listOf(PairedNode("n1", "Lab box", NodeKind.UNKNOWN, reachable = true)),
                update = state.update.copy(phase = UpdatePhase.UNKNOWN),
            )
        }
        openSettings(SettingsTab.ENGINES)
        assertEquals(SettingsStringsEn.runtimeUnknown, textOf(SettingsTags.engineVersion(Engine.CODEX)))
        assertFalse("no action for an unknown runtime", exists(SettingsTags.prepare(Engine.CODEX)))
        assertFalse(exists(SettingsTags.signIn(Engine.CODEX)))
        assertFalse(exists(SettingsTags.signOut(Engine.CODEX)))
        for (i in 0..1) {
            assertFalse(compose.onNodeWithTag(ComponentTags.segment(i, SettingsTags.defaultEngine)).fetchSemanticsNode().config.getOrElse(SemanticsProperties.Selected) { false })
        }
        click(SettingsTags.navItem(SettingsTab.CHATS))
        for (i in 0..1) {
            assertFalse(compose.onNodeWithTag(ComponentTags.segment(i, SettingsTags.defaultPermission)).fetchSemanticsNode().config.getOrElse(SemanticsProperties.Selected) { false })
        }
        click(SettingsTags.navItem(SettingsTab.USAGE))
        assertTrue(textOf(SettingsTags.usageWindow(Engine.CODEX, 0)).contains("fortnight-ish"))
        assertTrue(textOf(SettingsTags.usageWindow(Engine.CODEX, 0)).contains(SettingsStringsEn.unknownUse))
        click(SettingsTags.navItem(SettingsTab.DEVICES))
        assertTrue(textOf(SettingsTags.pairedNode("n1")).contains(SettingsStringsEn.kindUnknown))
        click(SettingsTags.navItem(SettingsTab.ABOUT))
        assertTrue(exists(SettingsTags.appVersion))
        assertFalse(exists(SettingsTags.updateStatus))
        assertFalse(exists(SettingsTags.updateAction))
    }
}
