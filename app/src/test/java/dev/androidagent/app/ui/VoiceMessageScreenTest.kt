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
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import dev.androidagent.core.AccountStatus
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.ChatSession
import dev.androidagent.core.EngineKind
import dev.androidagent.core.Onboarding
import dev.androidagent.core.OnboardingProgress
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.RecordingShape
import dev.androidagent.core.VoiceNote
import dev.androidagent.core.VoiceNoteState
import dev.androidagent.core.VoiceNotes
import dev.androidagent.uilogic.Recording
import dev.androidagent.uilogic.RecordingMeter
import dev.androidagent.uilogic.RecordingPhase
import java.io.File
import java.time.Duration
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer

/** A voice message from the finger on the button to its bubble, on the whole chat screen. Set MIKE_SHOTS to a folder for pictures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h911dp-420dpi")
class VoiceMessageScreenTest {
    @get:Rule val folder = TemporaryFolder()

    // One test: Compose keeps its frame clock in a static that does not survive Robolectric's reset between tests.
    @Test fun aVoiceMessageIsHeldLockedCancelledAndShown() {
        for (rtl in listOf(false, true)) {
            val name = if (rtl) "rtl" else "ltr"
            lettingGoSends(name, rtl)
            upLocksIt(name, rtl)
            sidewaysDeletesIt(name, rtl)
        }
        aTapIsStillACall()
        aShortHoldSaysWhatToDo()
        theSystemTakingTheTouchSendsNothing()
        withoutAFingerItIsLocked()
        aRefusedStartHoldsNothing()
        largeTextFits()
        bubbles()
        playing()
        theMotion()
    }

    /** Frame by frame, to lay beside the recording of a messenger it is measured from. */
    private fun theMotion() = scene(rtl = true) {
        press(); film("grow", 26)
        until { did.isNotEmpty() } // without pictures the frames are over before the real clock has held long enough
        assertEquals(listOf("start"), did)
        repeat(15) { moveBy(0f, -125f / 15, steps = 1); film("up", 1, first = it) }
        assertEquals("lock", did.last())
        film("badge", 60); lift()
        tap("Send voice message"); film("back", 10); pass(600)
        hold(); lift(); film("release", 34)
        assertNotNull("the button is its own again", voiceButton())
        state = state.copy(voiceNotes = listOf(VoiceNote("0f8fad5b-d9cb-469f-a165-708677289509", "chat", recording(9, 4_000), 5, 50, QueuedTurn(sessionId = "chat", prompt = ""), VoiceNoteState.SENDING, null, null)))
        film("sent", 26)
        assertNotNull(text("Sending…"))
    }

    private fun lettingGoSends(name: String, rtl: Boolean) = scene(rtl = rtl) {
        hold()
        assertEquals(listOf("start"), did)
        assertEquals(RecordingPhase.HOLDING, state.recording?.phase)
        assertNotNull("said once", label("Recording a voice message"))
        draw("hold-$name")
        moveBy(aside * 60f, 0f); draw("hold-aside-$name")
        moveBy(aside * -60f, -72f); draw("hold-up-$name")
        moveBy(0f, 72f); lift()
        assertEquals(listOf("start", "release"), did)
        pass(500)
        assertTrue("no call was started", calls == 0)
        assertNotNull("the field is back", field())
    }

    private fun upLocksIt(name: String, rtl: Boolean) = scene(rtl = rtl) {
        hold(); moveBy(0f, -125f)
        assertEquals(listOf("start", "lock"), did)
        lift(); pass(400)
        assertEquals("letting go does nothing now", listOf("start", "lock"), did)
        draw("locked-$name")
        tap("Pause"); pass(300); draw("paused-$name")
        tap("Continue"); pass(100)
        tap("Send voice message")
        assertEquals(listOf("start", "lock", "pause", "resume", "send"), did)
        pass(300)
        hold(); moveBy(0f, -125f); lift(); pass(300)
        tap("Delete recording")
        assertEquals("cancel", did.last())
    }

    private fun sidewaysDeletesIt(name: String, rtl: Boolean) = scene(rtl = rtl) {
        hold(); moveBy(aside * 120f, -10f)
        assertEquals(name, listOf("start", "cancel"), did)
        lift(); pass(400)
        assertEquals(listOf("start", "cancel"), did)
        assertEquals(0, calls)
        assertNotNull(field())
    }

    private fun aTapIsStillACall() = scene {
        press(); pass(60); lift(); pass(300)
        assertEquals(1, calls)
        assertTrue(did.isEmpty())
    }

    private fun aShortHoldSaysWhatToDo() = scene {
        long = false
        hold(); lift(); pass(200)
        assertEquals(listOf("start", "release"), did)
        assertNotNull(text(HINT)); draw("hint")
        until { text(HINT) == null }
    }

    private fun theSystemTakingTheTouchSendsNothing() = scene {
        hold(); send(MotionEvent.ACTION_CANCEL); pass(200)
        assertEquals(listOf("start", "interrupt"), did)
        assertNotNull(text("Continue"))
    }

    private fun withoutAFingerItIsLocked() = scene {
        checkNotNull(voiceButton().config.getOrNull(SemanticsActions.OnLongClick)).action!!.invoke(); pass(200)
        assertEquals(listOf("start", "lock"), did)
    }

    private fun aRefusedStartHoldsNothing() = scene {
        allowed = false
        hold(); moveBy(0f, -125f); lift(); pass(200)
        assertEquals(listOf("start"), did)
        assertEquals("and it is not a tap", 0, calls)
    }

    private fun largeTextFits() = scene(font = 1.5f) {
        hold(); draw("hold-large-text"); moveBy(0f, -125f); lift(); pass(300)
        state = state.copy(recording = state.recording!!.copy(phase = RecordingPhase.PAUSED, full = true)); pass(300)
        draw("full-large-text")
    }

    private fun bubbles() {
        val notes = VoiceNoteState.entries.mapIndexed { at, of ->
            VoiceNote("0f8fad5b-d9cb-469f-a165-70867728950$at", "chat", recording(at, 4_000L + at * 31_000), 1, 10L + at, QueuedTurn(sessionId = "chat", prompt = ""), of,
                "תבדוק את הבנייה האחרונה".takeIf { _ -> of == VoiceNoteState.SENDING }, "The recording could not be written down. Check the connection.".takeIf { _ -> of == VoiceNoteState.FAILED })
        }
        val sent = ChatMessage("m", "chat", "user", "תפתח את הפרויקט ותגיד לי מה מצב הבנייה, ואז run the tests", 3, attachmentPaths = listOf(recording(7, 12_000)))
        val gone = ChatMessage("g", "chat", "user", "This one was recorded on another phone", 4, attachmentPaths = listOf("/gone/voice-0f8fad5b-d9cb-469f-a165-708677289508.m4a"))
        scene(edit = { it.copy(messages = listOf(sent, ChatMessage("a", "chat", "assistant", "הבנייה עברה. מריץ את הבדיקות.", 3), gone), voiceNotes = notes) }) {
            pass(800)
            draw("bubbles")
            assertNotNull(text("Transcribing…")); assertNotNull(text("Sending…"))
            tap("Try again voice message"); assertEquals("retry", did.last())
            tap("Delete voice message"); assertEquals("discard", did.last())
        }
    }

    private fun playing() {
        val path = recording(7, 12_000)
        val sent = ChatMessage("m", "chat", "user", "תפתח את הפרויקט ותגיד לי מה מצב הבנייה, ואז run the tests", 3, attachmentPaths = listOf(path))
        scene(edit = { it.copy(messages = listOf(sent, ChatMessage("a", "chat", "assistant", "הבנייה עברה. מריץ את הבדיקות.", 3))) }) {
            until { label("Play voice message, 0:12") != null }
            tap("Play voice message, 0:12"); assertEquals("toggle", did.last())
            play.value = VoicePlayback(path, true, 5_000, 12_000); pass(100)
            draw("playing")
            assertNotNull(label("Pause voice message"))
        }
    }

    private fun recording(at: Int, millis: Long): String {
        val file = VoiceNotes.file(folder.root, "0f8fad5b-d9cb-469f-a165-70867728950$at").apply { writeText("sound") }
        VoiceNotes.saveShape(file, RecordingShape(millis, levels(120)))
        return file.path
    }

    private fun levels(count: Int) = List(count) { (abs(sin(it * 0.9) * sin(it * 0.13)) * 100).toInt() }

    private inner class Scene(val root: View, val density: Float, rtl: Boolean, val ui: androidx.compose.runtime.MutableState<AgentUiState>) : RecordingControls {
        /** Away from the button, over the field. */
        val aside = if (rtl) 1f else -1f
        var state by ui
        val did = mutableListOf<String>()
        var calls = 0
        var allowed = true
        var long = true
        val play = MutableStateFlow<VoicePlayback?>(null)
        val player = object : VoicePlayer {
            override val now = play
            override fun toggle(path: String) { did += "toggle" }
            override fun seek(path: String, part: Float) { did += "seek" }
            override fun pause() { did += "pausePlayer" }
        }
        private var finger = Offset.Zero
        private var downAt = 0L

        override val meter = MutableStateFlow(RecordingMeter(7_400, levels(90)))
        private fun phase(phase: RecordingPhase?) { state = state.copy(recording = phase?.let { Recording("r", "chat", it) }) }
        override fun start(): Boolean { did += "start"; if (allowed) phase(RecordingPhase.HOLDING); return allowed }
        override fun release(): Boolean { did += "release"; phase(null); return long }
        override fun lock() { did += "lock"; phase(RecordingPhase.LOCKED) }
        override fun cancel() { did += "cancel"; phase(null) }
        override fun pause() { did += "pause"; phase(RecordingPhase.PAUSED) }
        override fun resume() { did += "resume"; phase(RecordingPhase.LOCKED) }
        override fun send() { did += "send"; phase(null) }
        override fun interrupt() { did += "interrupt"; phase(RecordingPhase.PAUSED) }
        override fun retry(id: String) { did += "retry" }
        override fun discard(id: String) { did += "discard" }

        fun pass(millis: Long) = repeat((millis / 16).toInt() + 1) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }

        fun nodes(): List<SemanticsNode> = generateSequence(listOf((root.find { it is RootForTest } as RootForTest).semanticsOwner.unmergedRootSemanticsNode)) { level ->
            level.flatMap { it.children }.takeIf { it.isNotEmpty() }
        }.flatten().toList()
        fun label(of: String) = nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(of) == true }
        fun text(of: String) = nodes().firstOrNull { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == of } == true }
        fun field() = nodes().firstOrNull { it.config.contains(SemanticsActions.SetText) }
        fun voiceButton() = nodes().first { it.config.contains(SemanticsActions.OnLongClick) && it.config.getOrNull(SemanticsActions.OnLongClick)?.label == "Record a voice message" }
        fun tap(what: String) {
            val at = checkNotNull(label(what) ?: text(what)) { "no $what in ${nodes().mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription) }}" }
            checkNotNull(generateSequence(at) { it.parent }.first { SemanticsActions.OnClick in it.config }.config[SemanticsActions.OnClick].action).invoke(); pass(60)
        }

        fun press() {
            lay(); pass(50)
            finger = voiceButton().boundsInWindow.center
            downAt = SystemClock.uptimeMillis()
            send(MotionEvent.ACTION_DOWN)
        }
        fun hold() { press(); until { did.lastOrNull() == "start" }; pass(200) }
        /** Compose's delays run on the real clock here. */
        fun until(done: () -> Boolean) {
            val end = System.nanoTime() + 5_000_000_000
            while (!done()) { check(System.nanoTime() < end) { "it did not come" }; Thread.sleep(10); pass(1) }
        }
        /** In steps, as a finger moves. */
        fun moveBy(x: Float, y: Float, steps: Int = 6) = repeat(steps) { finger += Offset(x, y) * (density / steps); send(MotionEvent.ACTION_MOVE); pass(16) }
        fun lift() = send(MotionEvent.ACTION_UP)
        fun send(action: Int) = MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action, finger.x, finger.y, 0).let { it.source = android.view.InputDevice.SOURCE_TOUCHSCREEN; root.dispatchTouchEvent(it); it.recycle() }

        fun lay() = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }

        /** One picture for each frame. */
        fun film(name: String, frames: Int, first: Int = 0) = repeat(frames) { at ->
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            save("film/$name-%02d".format(first + at), lay())
        }

        fun draw(name: String) { pass(200); lay(); pass(50); save(name, lay()) }

        private fun save(name: String, picture: Bitmap) {
            val folder = File(System.getenv("MIKE_SHOTS") ?: return, name).parentFile!!
            folder.mkdirs()
            File(folder, "${name.substringAfterLast('/')}.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun scene(rtl: Boolean = false, font: Float = 1f, edit: (AgentUiState) -> AgentUiState = { it }, check: Scene.() -> Unit) {
        Robolectric.buildActivity(ComponentActivity::class.java).use { controller ->
            ShadowChoreographer.setPaused(true)
            ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
            val activity = controller.setup().get()
            val ui = mutableStateOf(edit(AgentUiState(
                sessions = listOf(ChatSession("chat", "מצב הבנייה", 0, 0, engine = EngineKind.CLAUDE)),
                activeSessionId = "chat", activeSessionTitle = "מצב הבנייה", activeEngine = EngineKind.CLAUDE,
                messages = listOf(ChatMessage("u", "chat", "user", "מה מצב הבנייה?", 1), ChatMessage("m", "chat", "assistant", "הבנייה עברה, והקובץ כבר בטלפון. אפשר להתקין אותו מתי שנוח.", 2)),
                accountStatus = AccountStatus(true, "Fixture"),
                onboarding = OnboardingProgress(welcomed = true, consentVersion = Onboarding.CONSENT_VERSION, finished = true),
            )))
            val scene = Scene(activity.window.decorView, activity.resources.displayMetrics.density, rtl, ui)
            val actions = AgentUiActions(recording = scene, onVoiceToggle = { scene.calls++ })
            activity.setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, font), LocalVoicePlayer provides scene.player,
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) { AndroidAgentScreen(ui.value, actions) }
            }
            // The clock is paused, so only a draw lays the screen out.
            repeat(3) { scene.pass(200); scene.lay() }
            scene.check()
        }
        finishComposeFrames()
    }

    private fun View.find(test: (View) -> Boolean): View? = if (test(this)) this
        else (this as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { group.getChildAt(it).find(test) } }

    private companion object { const val HINT = "Hold to record, release to send" }
}
