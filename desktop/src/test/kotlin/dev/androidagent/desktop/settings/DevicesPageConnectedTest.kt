/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.desktop.settings

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onRoot
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.dock.DockTags
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.bringIntoView
import dev.androidagent.node.ApprovalCard
import dev.androidagent.node.ApprovalKind
import dev.androidagent.node.NodeKind
import dev.androidagent.node.PairedNode
import dev.androidagent.desktop.dock.open
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.problems.SyncHealth
import dev.androidagent.problems.SyncProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import dev.androidagent.desktop.app.Screen
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.input.key.Key

/**
 * Commit 7 Desktop UI tests:
 * - Paired Devices page shows route, honest offline notice ("Open Mike on your phone"),
 *   "What this device shares" vs "What I can use on Mobile", Live control switch,
 *   mixed-direction (Hebrew/English) project names, active remote work + local Stop,
 *   Reconnect, and Unpair — cleanly laid out even in a narrow 600dp window.
 * - Unpaired standalone chat shows zero host/connection warnings; paired chat shows host label
 *   near composer and target device on tool approvals.
 */
class DevicesPageConnectedTest {
    @Test
    fun `a paired phone shows its last sync what waits and what to do about a failure`() {
        val health = kotlinx.coroutines.flow.MutableStateFlow(SyncHealth(SampleNodes.NOW, waiting = 4, problem = SyncProblem.SAVE_HERE))
        appTest(node = { SampleNodes.busy() }) {
            env.pairedPhone = kotlinx.coroutines.flow.MutableStateFlow(true)
            env.syncHealth = health
            openSettings(SettingsTab.DEVICES)
            val shown = textOf("settings-sync-health")
            assertTrue(shown, shown.contains("Last synced just now · 4 messages wait"))
            assertTrue(shown, shown.contains(SyncProblem.SAVE_HERE.what("your phone")))
            assertTrue(shown, shown.contains(SyncProblem.SAVE_HERE.next("your phone")))
            health.value = SyncHealth(SampleNodes.NOW)
            advance(100)
            assertFalse(textOf("settings-sync-health").contains("Free some space"))
        }
    }

    @Test
    fun `paired device card shows directional grants route offline notice and actions in narrow window`() {
        val toggled = mutableListOf<Pair<String, Boolean>>()
        val reconnected = mutableListOf<String>()
        val unpaired = mutableListOf<String>()
        val stopped = mutableListOf<String>()

        appTest(
            node = {
                SampleNodes.busy().apply {
                    setState {
                        it.copy(
                            nodes = listOf(
                                PairedNode(
                                    id = "phone-1",
                                    name = "Mobile · שיאומי",
                                    kind = NodeKind.PHONE,
                                    reachable = false,
                                    route = "Direct",
                                    liveEnabled = true,
                                    sharedByThisDevice = listOf("Live chats", "Start runs"),
                                    usableOnPeer = listOf("Device status"),
                                    allowedProjects = listOf("C:\\work\\פרויקט-demo"),
                                    activeRemoteWork = listOf("Running gradle check"),
                                ),
                            ),
                        )
                    }
                }
            },
            widthPx = 600,
            heightPx = 820,
            prefs = UiPrefs(zoom = 1.25f),
        ) {
            env.toggleLiveLink = { id, on -> toggled += id to on }
            env.reconnectPeer = { id -> reconnected += id }
            env.unpairPeer = { id -> unpaired += id }
            env.stopRemoteWork = { id -> stopped += id }

            openSettings(SettingsTab.DEVICES)
            assertEquals("Open Mike on your phone", textOf(SettingsTags.pairedStatusNote("phone-1")))
            assertEquals("Route: Direct", textOf(SettingsTags.pairedRoute("phone-1")))
            assertTrue(textOf(SettingsTags.pairedShares("phone-1")).contains("What this device shares"))
            assertTrue(textOf(SettingsTags.pairedShares("phone-1")).contains("Live chats"))
            assertTrue(textOf(SettingsTags.pairedUsable("phone-1")).contains("What I can use on Mobile"))
            assertTrue(textOf(SettingsTags.pairedUsable("phone-1")).contains("Device status"))

            // Every clickable control fits cleanly inside the narrow 600dp window without clipping.
            val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
            val controls = SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick) and
                hasAnyAncestor(hasTestTag(SettingsTags.page(SettingsTab.DEVICES)))
            val count = compose.onAllNodes(controls).fetchSemanticsNodes().size
            assertTrue(count >= 4)
            for (i in 0 until count) {
                val control = compose.onAllNodes(controls)[i]
                bringIntoView(control)
                control.assertIsDisplayed()
                val bounds = control.fetchSemanticsNode().boundsInRoot
                assertTrue("Control $i clipped in narrow window: $bounds", bounds.left >= -1f && bounds.right <= root.right + 1f)
            }

            click(SettingsTags.pairedLiveSwitch("phone-1"))
            click(SettingsTags.pairedStopWork("phone-1"))
            click(SettingsTags.pairedReconnect("phone-1"))
            click(SettingsTags.pairedUnpair("phone-1"))

            assertEquals(listOf("phone-1" to false), toggled)
            assertEquals(listOf("phone-1"), stopped)
            assertEquals(listOf("phone-1"), reconnected)
            assertEquals(listOf("phone-1"), unpaired)
        }
    }

    @Test
    fun `the keys still work after unpairing took the focused button away`() {
        val phone = PairedNode(id = "phone-1", name = "Phone", kind = NodeKind.PHONE, reachable = true, route = "Direct", liveEnabled = true)
        appTest(node = { SampleNodes.busy().apply { setState { it.copy(nodes = listOf(phone)) } } }) {
            env.unpairPeer = { node.setState { it.copy(nodes = emptyList()) } }
            openSettings(SettingsTab.DEVICES)
            compose.onNodeWithTag(SettingsTags.pairedUnpair("phone-1")).requestFocus()
            press(Key.Enter)
            repeat(8) { advance(16) }
            assertFalse(exists(SettingsTags.pairedUnpair("phone-1")))
            press(Key.Escape)
            assertEquals(Screen.Main, ui.screen)
        }
    }

    @Test
    fun `unpaired chat hides host label while paired chat labels host and approval names target`() {
        appTest(
            node = {
                SampleNodes.busy().apply {
                    setState { it.copy(nodes = emptyList()) }
                }
            },
        ) {
            open(SampleIds.IDLE)
            assertFalse("Unpaired standalone chat must not show host/peer label", exists(ComposerTags.host(0)))

            node.setState {
                it.copy(
                    nodes = listOf(
                        PairedNode(id = "phone-1", name = "Mobile", kind = NodeKind.PHONE, reachable = true),
                    ),
                )
            }
            advance(0)
            assertTrue("Paired chat shows host label near composer", exists(ComposerTags.host(0)))
            assertTrue(textOf(ComposerTags.host(0)).startsWith("Host:"))

            val chatId = ui.panes[0].chatId
            node.setChat(chatId) { chat ->
                chat.copy(
                    run = chat.run.copy(
                        approval = ApprovalCard(
                            id = "apr-mobile-1",
                            kind = ApprovalKind.TOOL,
                            title = "Tap button",
                            summary = "Tap Send on Mobile",
                            targetDeviceName = "Mobile",
                        ),
                    ),
                )
            }
            advance(0)
            assertTrue("Cross-device approval card names target device", exists(DockTags.approvalTarget))
            assertEquals("Mobile", textOf(DockTags.approvalTarget))
        }
    }
}
