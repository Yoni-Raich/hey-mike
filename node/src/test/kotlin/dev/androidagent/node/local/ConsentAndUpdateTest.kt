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

package dev.androidagent.node.local

import dev.androidagent.node.AcceptConsent
import dev.androidagent.node.AppUpdate
import dev.androidagent.node.CheckForUpdate
import dev.androidagent.node.Consent
import dev.androidagent.node.DownloadUpdate
import dev.androidagent.node.InstallUpdate
import dev.androidagent.node.IntentResult
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.UpdatePhase
import dev.androidagent.node.WithdrawConsent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class ConsentAndUpdateTest {
    @get:Rule val temp = TemporaryFolder()

    private var opened: LocalNodeHarness? = null
    private var own: LocalMikeNode? = null

    private fun TestScope.harness(): LocalNodeHarness = LocalNodeHarness(this, temp.root, consent = false).also { opened = it }

    @After
    fun close() {
        own?.close()
        opened?.close()
    }

    @Test
    fun `accepting saves the version and time, withdrawing clears them, both are LOCAL_ONLY`() = runTest {
        val h = harness()
        h.quiet()
        h.advance(5_000)
        val at = h.now()
        assertEquals(IntentResult.Accepted("i1"), h.node.perform(AcceptConsent("i1", textVersion = 3)))
        h.quiet()
        assertEquals(Consent(accepted = true, acceptedAt = at, textVersion = 3), h.node.state.value.consent)
        val saved = Json.parseToJsonElement(File(h.dataRoot, "settings.json").readText(Charsets.UTF_8)).jsonObject
        assertEquals("3", saved.getValue("consentVersion").jsonPrimitive.content)
        assertEquals(at.toString(), saved.getValue("consentAt").jsonPrimitive.content)
        // It is kept across a restart.
        h.restart()
        h.quiet()
        assertEquals(Consent(accepted = true, acceptedAt = at, textVersion = 3), h.node.state.value.consent)

        assertEquals(IntentResult.Accepted("i2"), h.node.perform(WithdrawConsent("i2")))
        h.quiet()
        assertEquals(Consent(), h.node.state.value.consent)
        val cleared = Json.parseToJsonElement(File(h.dataRoot, "settings.json").readText(Charsets.UTF_8)).jsonObject
        assertFalse("consentVersion" in cleared)
        assertFalse("consentAt" in cleared)

        for (intent in listOf(AcceptConsent("r1", 4), WithdrawConsent("r2"))) {
            val refused = h.node.perform(intent, Origin.Remote("phone")) as IntentResult.Refused
            assertEquals(RefusalCode.LOCAL_ONLY, refused.code)
        }
        h.quiet()
        assertEquals(Consent(), h.node.state.value.consent)
    }

    @Test
    fun `with no updater the three intents are UNSUPPORTED and update stays idle`() = runTest {
        val h = harness()
        h.quiet()
        for (intent in listOf(CheckForUpdate("i1"), DownloadUpdate("i2"), InstallUpdate("i3"))) {
            val refused = h.node.perform(intent) as IntentResult.Refused
            assertEquals(RefusalCode.UNSUPPORTED, refused.code)
            assertFalse(refused.message == "Not built yet.")
        }
        h.quiet()
        assertEquals(AppUpdate(), h.node.state.value.update)
    }

    @Test
    fun `with a fake updater the state follows it`() = runTest {
        val h = harness()
        h.quiet()
        val updater = FakeUpdater()
        val node = h.nodeWith(updater)
        node.quietHere(this)

        assertEquals(IntentResult.Accepted("i1"), node.perform(CheckForUpdate("i1")))
        node.quietHere(this)
        assertEquals(listOf("check"), updater.calls)
        assertEquals(AppUpdate(UpdatePhase.AVAILABLE, version = "9.9.9"), node.state.value.update)

        assertEquals(IntentResult.Accepted("i2"), node.perform(DownloadUpdate("i2")))
        node.quietHere(this)
        assertEquals(AppUpdate(UpdatePhase.READY, version = "9.9.9", progress = 1f), node.state.value.update)

        assertEquals(IntentResult.Accepted("i3"), node.perform(InstallUpdate("i3")))
        node.quietHere(this)
        assertEquals(listOf("check", "download", "install"), updater.calls)

        // A failing updater does not fail the node; its own state says what happened.
        updater.fail = true
        assertEquals(IntentResult.Accepted("i4"), node.perform(CheckForUpdate("i4")))
        node.quietHere(this)
        assertEquals(UpdatePhase.FAILED, node.state.value.update.phase)

        // Download and install are LOCAL_ONLY, a check is not.
        assertEquals(RefusalCode.LOCAL_ONLY, (node.perform(DownloadUpdate("r1"), Origin.Remote("phone")) as IntentResult.Refused).code)
        assertEquals(RefusalCode.LOCAL_ONLY, (node.perform(InstallUpdate("r2"), Origin.Remote("phone")) as IntentResult.Refused).code)
        assertTrue(node.perform(CheckForUpdate("r3"), Origin.Remote("phone")) is IntentResult.Accepted)
    }

    /** A second node on the harness's folders with [updater]; the harness's own node is closed first. */
    private fun LocalNodeHarness.nodeWith(updater: NodeUpdater): LocalMikeNode {
        node.close()
        val p = platform
        return LocalMikeNode(
            NodePlatform(
                info = p.info, dataRoot = p.dataRoot, sessions = p.sessions, meta = p.meta, engines = p.engines,
                secrets = p.secrets, memory = p.memory, updater = updater, clock = p.clock, context = p.context,
                engineSettings = p.engineSettings, closeWaitMillis = p.closeWaitMillis,
            ),
        ).also { own = it }
    }

    private suspend fun LocalMikeNode.quietHere(test: TestScope) {
        test.testScheduler.advanceUntilIdle()
        settled()
    }

    private class FakeUpdater : NodeUpdater {
        private val mutable = MutableStateFlow(AppUpdate())
        override val state: StateFlow<AppUpdate> = mutable
        val calls = mutableListOf<String>()
        var fail = false

        override suspend fun check() {
            calls += "check"
            if (fail) {
                mutable.value = AppUpdate(UpdatePhase.FAILED, message = "Could not reach the update server.")
                error("offline")
            }
            mutable.value = AppUpdate(UpdatePhase.AVAILABLE, version = "9.9.9")
        }

        override suspend fun download() {
            calls += "download"
            mutable.value = AppUpdate(UpdatePhase.READY, version = "9.9.9", progress = 1f)
        }

        override suspend fun install() {
            calls += "install"
        }
    }
}
