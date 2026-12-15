package dev.androidagent.node.local

import dev.androidagent.node.CreateChat
import dev.androidagent.node.IntentResult
import dev.androidagent.node.NodePhase
import dev.androidagent.node.Submit
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Baseline verification that Windows MikeNode works fully standalone with zero paired devices. */
@OptIn(ExperimentalCoroutinesApi::class)
class StandaloneNodeBaselineTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun standaloneWindowsNodeRunsLocalChatWithZeroPairedPeers() = runTest {
        val harness = LocalNodeHarness(this, tmp.newFolder())
        try {
            harness.quiet()
            val state = harness.node.state.value
            assertEquals(NodePhase.READY, state.phase)
            assertTrue("Standalone node starts with no paired devices", state.nodes.isEmpty())

            val created = harness.node.perform(CreateChat("standalone-create")) as IntentResult.Accepted
            val chatId = requireNotNull(created.value)
            harness.script(chatId, ScriptedRun.build { reply("Standalone PC reply") })
            val submitted = harness.node.perform(Submit("standalone-submit", chatId, "Hello local PC"))
            assertTrue(submitted is IntentResult.Accepted)
            harness.quiet()

            val chat = harness.node.chat(chatId).first()
            assertEquals(2, chat.messages.size)
            assertEquals("Hello local PC", chat.messages[0].text)
            assertEquals("Standalone PC reply", chat.messages[1].text)
            assertTrue(harness.node.state.value.nodes.isEmpty())
        } finally {
            harness.close()
        }
    }
}
