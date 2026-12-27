package dev.androidagent.app.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import dev.androidagent.app.ui.theme.AndroidAgentTheme
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RunState
import dev.androidagent.uilogic.OutgoingMessage
import dev.androidagent.uilogic.settleOutgoing
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer

/** A synthetic chat, frame by frame: what the list does from the tap on Send. Not how smooth a phone draws it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w400dp-h800dp")
class SendMotionTest {
    private val sent = OutgoingMessage("out", "qa", "A new message", sentAt = 10)
    private fun history(turns: Int) = (0 until turns).flatMap { i ->
        listOf(ChatMessage("u$i", "qa", "user", "Prompt $i", 0), ChatMessage("a$i", "qa", "assistant", "Answer $i\n\nשלום 123", 0))
    }

    // One test: Compose keeps its frame clock in a static that does not survive Robolectric's reset between tests.
    @Test fun aSentMessageComesUpOnce() {
        play("long chat", history(40), scrollUp = false)
        play("from far up", history(40), scrollUp = true)
        play("short chat", history(1), scrollUp = false)
        play("first message", emptyList(), scrollUp = false)
    }

    private fun play(name: String, history: List<ChatMessage>, scrollUp: Boolean) {
        var done = false
        val ends = mutableListOf<Int>()
        var shownAfterFrames = -1
        var beforeSwap: List<Pair<Any, Int>> = emptyList()
        var afterSwap: List<Pair<Any, Int>> = emptyList()
        var atEnd = false
        Robolectric.buildActivity(ComponentActivity::class.java).use { controller ->
            // Frames come from the test clock, one every 16 ms.
            ShadowChoreographer.setPaused(true)
            ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
            controller.setup().get().let { activity ->
                activity.setContent {
                    val list = rememberLazyListState()
                    var state by remember { mutableStateOf(AgentUiState(activeSessionId = "qa", messages = history)) }
                    val actions = remember { AgentUiActions() }
                    AndroidAgentTheme { ProvideChatMarkdown { AgentChatContent(state, actions, listState = list) } }
                    LaunchedEffect(Unit) {
                        frames(63)
                        if (scrollUp) { list.scrollToItem(0); frames(19) }
                        state = state.copy(outgoing = listOf(sent))
                        repeat(90) { frame ->
                            withFrameNanos {}
                            list.row("out")?.let {
                                if (shownAfterFrames < 0) shownAfterFrames = frame
                                ends += it.second
                            }
                        }
                        // The run starts while the bubble is still pending, then the message is stored.
                        state = state.copy(runState = RunState(RunPhase.THINKING, "qa", "Working"))
                        frames(44)
                        beforeSwap = list.rows()
                        val stored = history + ChatMessage("stored", "qa", "user", sent.text, 20)
                        state = state.copy(messages = stored, outgoing = settleOutgoing(state.outgoing, "qa", stored))
                        frames(3)
                        afterSwap = list.rows()
                        frames(19)
                        val last = list.layoutInfo.visibleItemsInfo.last()
                        atEnd = last.index == list.layoutInfo.totalItemsCount - 1
                        done = true
                    }
                }
            }
            val looper = shadowOf(android.os.Looper.getMainLooper())
            var steps = 0
            while (!done && steps++ < 1000) looper.idleFor(Duration.ofMillis(16))
            assertTrue("$name: Chat did not finish", done)
        }
        finishComposeFrames()
        println("$name first=$shownAfterFrames ends=${ends.distinct()}")
        assertTrue("$name: Bubble shown after $shownAfterFrames frames", shownAfterFrames in 0..4)
        assertTrue("$name: Moved back down: $ends", ends.zipWithNext().all { (a, b) -> b <= a + 1 })
        if (history.size > 2) assertTrue("$name: Jumped into place: $ends", ends.distinct().size > 4)
        assertTrue("$name: End not in view", atEnd)
        assertTrue("$name: bubble left early", beforeSwap.any { it.first == "out" })
        assertEquals("$name: Storing the message moved the chat", beforeSwap, afterSwap)
    }

    private suspend fun frames(count: Int) = repeat(count) { withFrameNanos {} }
    private fun LazyListState.rows() = layoutInfo.visibleItemsInfo.map { it.key to it.offset }
    private fun LazyListState.row(key: String) = rows().firstOrNull { it.first == key }
}
