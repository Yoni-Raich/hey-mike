package dev.androidagent.app.ui

import dev.androidagent.app.ui.theme.AndroidAgentTheme
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RunState
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

/** Real window, real frame clock, synthetic chat. No engine or session store. */
@SdkSuppress(minSdkVersion = 31)
class ChatFramesTest {
    @Test fun scrollHistory() = measure(streaming = false)
    @Test fun followReply() = measure(streaming = true)

    private data class Frame(val vsync: Long, val duration: Long, val deadline: Long, val dropped: Int,
        val phases: LongArray)

    private fun measure(streaming: Boolean) {
        val history = (0 until 1000).flatMap { i ->
            listOf(ChatMessage("u$i", "qa", "user", "Prompt $i", 0),
                ChatMessage("a$i", "qa", "assistant", "**Answer $i**\n\n- Text\n- שלום 123\n\n`val n = $i`", 0))
        } + ChatMessage("last", "qa", "user", "Next", 0)
        val reply = ChatMessage("reply", "qa", "assistant", "", 0, "streaming")
        val base = AgentUiState(activeSessionId = "qa", messages = history,
            runState = if (streaming) RunState(RunPhase.THINKING, "qa", "Working") else RunState())
        val done = CountDownLatch(1)
        var start = 0L
        var end = 0L
        var progressed = false
        val frames = mutableListOf<Frame>()
        val thread = HandlerThread("ChatFrames").apply { start() }
        val phases = linkedMapOf(
            "delay" to FrameMetrics.UNKNOWN_DELAY_DURATION,
            "animation" to FrameMetrics.ANIMATION_DURATION,
            "layout" to FrameMetrics.LAYOUT_MEASURE_DURATION,
            "draw" to FrameMetrics.DRAW_DURATION,
            "sync" to FrameMetrics.SYNC_DURATION,
            "issue" to FrameMetrics.COMMAND_ISSUE_DURATION,
            "gpu" to FrameMetrics.GPU_DURATION,
        )
        val ids = phases.values.toIntArray()
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, dropped ->
            val frame = Frame(metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP),
                metrics.getMetric(FrameMetrics.TOTAL_DURATION), metrics.getMetric(FrameMetrics.DEADLINE), dropped,
                LongArray(ids.size) { metrics.getMetric(ids[it]) })
            synchronized(frames) { frames.add(frame) }
        }
        try {
            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
                    activity.setContent {
                        val list = rememberLazyListState()
                        var state by remember { mutableStateOf(base) }
                        val actions = remember { AgentUiActions() }
                        AndroidAgentTheme {
                            ProvideChatMarkdown { AgentChatContent(state, actions, listState = list) }
                        }
                        LaunchedEffect(Unit) {
                            delay(1500)
                            val initial = list.firstVisibleItemIndex
                            start = withFrameNanos { it }
                            if (streaming) {
                                repeat(60) { step ->
                                    val text = "**Live reply**\n\n" + "Some text שלום 123. ".repeat(step + 1)
                                    state = base.copy(messages = history + reply.copy(text = text))
                                    delay(50)
                                }
                                progressed = list.layoutInfo.visibleItemsInfo.any { it.key == "reply" }
                            } else {
                                list.animateScrollBy(-8f * list.layoutInfo.viewportSize.height,
                                    tween(3000, easing = LinearEasing))
                                progressed = list.firstVisibleItemIndex < initial
                            }
                            end = withFrameNanos { it }
                            delay(500)
                            done.countDown()
                        }
                    }
                }
                assertTrue("Chat did not finish", done.await(25, TimeUnit.SECONDS))
                scenario.onActivity { it.window.removeOnFrameMetricsAvailableListener(listener) }
            }
        } finally {
            thread.quitSafely()
        }
        assertTrue("No scroll or visible reply", progressed)
        val sample = synchronized(frames) { frames.filter { it.vsync in start until end } }
        assertTrue("Missing window metrics", sample.size >= 20 && sample.all { it.duration > 0 && it.deadline > 0 })
        val p95 = sample.map { it.duration }.sorted()[ceil(sample.size * .95).toInt() - 1] / 1e6
        val missed = sample.count { it.duration > it.deadline }
        val lost = sample.sumOf { it.dropped }
        Log.i("MikeChatFrames", "streaming=$streaming frames=${sample.size} p95Ms=$p95 missed=$missed " +
            "lostReports=$lost windowFramesPerSecond=${sample.size * 1e9 / (end - start)}")
        // Phase times can overlap. Compare each phase on late and on-time frames separately.
        for ((late, group) in sample.groupBy { it.duration > it.deadline }) {
            val times = phases.keys.mapIndexed { index, name ->
                val values = group.map { it.phases[index] }.filter { it >= 0 }.sorted()
                if (values.isEmpty()) "$name=unknown" else {
                    val median = values[(values.size - 1) / 2] / 1e6
                    val tail = values[ceil(values.size * .95).toInt() - 1] / 1e6
                    "$name=$median/$tail"
                }
            }
            Log.i("MikeChatFrames", "late=$late frames=${group.size} median/p95Ms ${times.joinToString(" ")}")
        }
        assertTrue("Incomplete frame reports", lost == 0)
    }
}
