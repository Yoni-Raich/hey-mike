/* Copyright (C) 2025-2026 Yoni Raich. SPDX-License-Identifier: AGPL-3.0-only */
package dev.androidagent.app.ui

import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import dev.androidagent.core.AccountStatus
import dev.androidagent.core.AccountVaultState
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RunState
import dev.androidagent.core.SavedAccount
import dev.androidagent.core.VoicePhase
import dev.androidagent.core.VoiceState
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AccountSwitcherTest {
    @Test fun switchHintTracksBackgroundRunsAndVoice() {
        val idle = AgentUiState(
            savedAccounts = AccountVaultState(listOf(SavedAccount("a", "A", 1), SavedAccount("b", "B", 2)), "a"),
            accountStatus = AccountStatus(true, "A"),
            usageLimits = listOf(dev.androidagent.core.UsageLimit("Weekly", 28.0)),
            usageOverview = listOf(dev.androidagent.core.AccountUsageRow("b", "B", false,
                dev.androidagent.core.UsageSummary.windows(listOf(dev.androidagent.core.UsageLimit("Weekly", 94.0)), 0).single(), null)),

        )
        val other = RunState(RunPhase.THINKING, "other", "Working", startedAt = 1)
        val state = mutableStateOf(idle.copy(runs = mapOf("other" to other)))
        val taps = mutableListOf<String>()
        Robolectric.buildActivity(ComponentActivity::class.java).use { controller ->
            val activity = controller.setup().get()
            val actions = AgentUiActions(onSwitchAccount = { taps.add(it) })
            activity.setContent { AccountSwitcher(state.value, actions, showUsage = true) }
            fun nodes(): List<SemanticsNode> {
                finishComposeFrames()
                val root = checkNotNull(activity.window.decorView.composeRoot())
                return generateSequence(listOf(root.semanticsOwner.unmergedRootSemanticsNode)) { level ->
                    level.flatMap { it.children }.takeIf { it.isNotEmpty() }
                }.flatten().toList()
            }
            fun row() = nodes().first { it.config.getOrNull(SemanticsProperties.Selected) == false }
            fun text() = nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.joinToString()
            assertTrue(row().config.contains(SemanticsProperties.Disabled))
            assertTrue(text(), text().contains("72% left"))
            assertTrue(text(), text().contains("6% left"))
            assertFalse(text(), text().contains("Tap to switch"))
            assertTrue(text(), text().contains("chat", ignoreCase = true))
            state.value = idle.copy(voiceState = VoiceState(VoicePhase.LISTENING))
            assertTrue(row().config.contains(SemanticsProperties.Disabled))
            assertTrue(text(), text().contains("voice", ignoreCase = true))
            state.value = idle
            assertTrue(text(), text().contains("Tap to switch"))
            val ready = row()
            assertFalse(ready.config.contains(SemanticsProperties.Disabled))
            ready.config[SemanticsActions.OnClick].action!!.invoke()
            assertEquals(listOf("b"), taps)
        }
        finishComposeFrames()
    }

    private fun View.composeRoot(): RootForTest? = this as? RootForTest ?: (this as? ViewGroup)?.let { group ->
        (0 until group.childCount).firstNotNullOfOrNull { group.getChildAt(it).composeRoot() }
    }
}
