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

package dev.androidagent.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import dev.androidagent.app.ui.theme.AndroidAgentTheme
import dev.androidagent.app.ui.theme.MikeColors
import dev.androidagent.core.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h911dp-420dpi")
class UsageSheetTest {
    private fun example(): AgentUiState {
        val now = System.currentTimeMillis()
        val saved = AccountVaultState(listOf(SavedAccount("a", "work@example.com", 1), SavedAccount("b", "personal@example.com", 2)), "a")
        fun limits(short: Double, week: Double, group: String = "") = listOf(
            UsageLimit(group + "5-hour", short, now / 1000 + 3600, 300),
            UsageLimit(group + "Weekly", week, now / 1000 + 4 * 86400, 10080))
        fun row(id: String, name: String, kind: EngineKind, limits: List<UsageLimit>): AccountUsageRow {
            val windows = UsageSummary.windows(limits, now / 1000)
            return AccountUsageRow(id, name, id == "a", UsageSummary.primary(windows), null, kind,
                windows = windows, readAtMillis = now - 180000)
        }
        val hosts = limits(0.0, 6.0, "Gemini · ") + limits(0.0, 0.0, "Claude & GPT · ")
        return AgentUiState(savedAccounts = saved, accountStatus = AccountStatus(true, "work"),
            usageLimits = limits(28.0, 35.0), usageOverview = listOf(
                row("b", "personal", EngineKind.CODEX, limits(100.0, 31.0)),
                row("claude", "personal", EngineKind.CLAUDE, limits(6.0, 87.0)),
                row("antigravity:pc", "Pc", EngineKind.ANTIGRAVITY, hosts),
                row("antigravity:server", "Server", EngineKind.ANTIGRAVITY, hosts)))
    }

    @Test fun aSwitchDoesNotAttributeThePreviousAccountsLimitsToTheNewLogin() {
        val before = example()
        val changing = before.copy(savedAccounts = before.savedAccounts.copy(activeId = "b"), isSwitchingAccount = true)
        val rows = usageRows(changing, System.currentTimeMillis())
        assertEquals("b", rows.first().accountId)
        assertEquals(1f, rows.first().window?.fraction)
        assertTrue(rows.first { it.accountId == "a" }.windows.isEmpty())
        assertEquals(5, rows.size)
    }

    @Test fun currentChatChoosesTheProviderAndHostEvenWithASignedInCodexAccount() {
        val fixture = example()
        val now = System.currentTimeMillis()
        val claude = fixture.copy(activeEngine = EngineKind.CLAUDE, usageLimits = emptyList())
        assertEquals("claude", usageRows(claude, now).first().accountId)
        val server = fixture.copy(activeEngine = EngineKind.ANTIGRAVITY, activeSessionId = "chat",
            remoteBindings = mapOf("chat" to dev.androidagent.remote.RemoteBinding("server", "/work",
                engine = EngineKind.ANTIGRAVITY)), usageLimits = emptyList())
        assertEquals("antigravity:server", usageRows(server, now).first().accountId)
        assertEquals(4, usageRows(server, now).first().windows.size)
        assertEquals("current", usageRows(AgentUiState(), now).single().accountId)
    }

    @Test fun countdownsAdvanceForTheChatAndSavedRowsWithoutAnotherReading() {
        val fixture = example()
        val reset = fixture.usageLimits.first().resetsAt!!
        val rows = usageRows(fixture, (reset - 900) * 1000)
        assertTrue(rows.all { it.windows.first().resetText == "Resets in 15m" })
        val after = usageRows(fixture, reset * 1000)
        assertTrue(after.all { it.windows.first().resetText == null && it.windows.first().fraction == 0f })
    }

    @Test fun accountDetailsOpenOneAtATimeAndSwitchingIsExplicit() {
        val taps = mutableListOf<String>()
        val model = androidx.compose.runtime.mutableStateOf(example())
        Robolectric.buildActivity(ComponentActivity::class.java).use { controller ->
            val activity = controller.setup().get()
            val root = activity.window.decorView
            activity.setContent {
                AndroidAgentTheme {
                    Surface(Modifier.fillMaxWidth(), color = MikeColors.surface) {
                        StatusContent(model.value, AgentUiActions(onSwitchAccount = { taps.add(it) })) {}
                    }
                }
            }
            fun nodes(): List<SemanticsNode> {
                finishComposeFrames()
                val owner = checkNotNull(root.composeRoot()).semanticsOwner
                return generateSequence(listOf(owner.rootSemanticsNode)) { level ->
                    level.flatMap { it.children }.takeIf { it.isNotEmpty() }
                }.flatten().toList()
            }
            fun SemanticsNode.label() = config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString()
            fun text() = nodes().joinToString { it.label() }
            fun click(label: String) {
                val node = nodes().first {
                    it.config.contains(SemanticsActions.OnClick) && (it.label() == label ||
                        it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { desc -> desc.startsWith(label) })
                }
                node.config[SemanticsActions.OnClick].action!!.invoke()
            }
            fun picture(name: String) {
                val folder = System.getenv("MIKE_USAGE_SHOTS")?.let(::File) ?: return
                val bottom = nodes().maxOf { it.boundsInWindow.bottom }.toInt()
                val bitmap = Bitmap.createBitmap(root.width, bottom.coerceAtMost(root.height), Bitmap.Config.ARGB_8888)
                root.draw(Canvas(bitmap))
                folder.mkdirs()
                File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            val initial = text()
            listOf("72% left", "65% left", "Resets in 1h", "Resets in 4d", "0%", "69%", "94%", "13%", "Server").forEach { assertTrue(initial, it in initial) }
            listOf("Add another", "Phone control", "Updated", "Gemini", "Switch account").forEach { assertFalse(initial, it in initial) }
            assertEquals(4, nodes().count { it.config.getOrNull(SemanticsProperties.StateDescription) == "Collapsed" })
            picture("summary")
            click("Pc, Antigravity")
            assertTrue(text(), "Claude & GPT" in text() && "Gemini" in text())
            assertTrue("72% left" in text())
            picture("expanded")
            click("Pc, Antigravity")
            assertFalse("Gemini" in text())
            click("personal, Codex")
            assertFalse(text(), "Gemini" in text())
            assertTrue(taps.isEmpty())
            click("Switch account")
            assertEquals(listOf("b"), taps)
            val fixture = model.value
            model.value = fixture.copy(savedAccounts = fixture.savedAccounts.copy(activeId = "b"), usageLimits = emptyList())
            assertTrue("0% left" in text() && "69% left" in text())
            assertFalse("Switch account" in text())
            model.value = fixture
            assertFalse("Switch account" in text())
            click("Controls")
            assertTrue("Phone control" in text())
            assertFalse("Weekly" in text())
            click("Usage left")
            assertFalse("Phone control" in text())
        }
        finishComposeFrames()
    }

    private fun View.composeRoot(): RootForTest? = this as? RootForTest ?: (this as? ViewGroup)?.let { group ->
        (0 until group.childCount).firstNotNullOfOrNull { group.getChildAt(it).composeRoot() }
    }
}
