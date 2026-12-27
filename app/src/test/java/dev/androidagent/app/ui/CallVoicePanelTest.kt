// Hey Mike. Copyright (C) 2025-2026 Yoni Raich. SPDX-License-Identifier: AGPL-3.0-only
package dev.androidagent.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import dev.androidagent.app.GeminiVoiceStatus
import dev.androidagent.app.ui.theme.AndroidAgentTheme
import java.io.File
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowDialog

/** Settings > Voice for calls. Set MIKE_SHOTS to a folder for pictures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h911dp-420dpi")
class CallVoicePanelTest {
    private val chosen = mutableListOf<Boolean>()

    @Composable private fun panel(status: GeminiVoiceStatus) = CallVoicePanel(status, { chosen += it }, {}, {})

    /** One test: Compose's main dispatcher stays with the first test of a class. */
    @Test fun theVoiceForCallsIsReadAndChosen() {
        everyStateCanBeRead()
        geminiWithNoKeyAsksForOneAndChangesNothing("dialog", 1f)
        RuntimeEnvironment.setQualifiers("+h480dp")
        geminiWithNoKeyAsksForOneAndChangesNothing("dialog-large-text", 1.5f)
        RuntimeEnvironment.setQualifiers("+h911dp")
        aSavedKeyIsUsedWithOneTap()
    }

    private fun everyStateCanBeRead() = shown("states", {
        GeminiVoiceStatus.entries.forEach { panel(it) }
    }) { root ->
        val texts = root.nodes().texts()
        assertEquals(4, texts.count { it == "Gemini Live" })
        assertEquals(1, texts.count { it.startsWith("The saved Gemini key can no longer be read") })
    }

    private fun geminiWithNoKeyAsksForOneAndChangesNothing(name: String, font: Float) = shown("empty", { panel(GeminiVoiceStatus.EMPTY) }, font) { root ->
        tap(root, "Gemini Live")
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull("the key dialog", dialog)
        val window = checkNotNull(dialog.window).decorView
        assertTrue(window.nodes().texts().any { it.startsWith("During a call, Google gets your voice") })
        assertTrue("the text can scroll", window.nodes().any { it.config.getOrNull(SemanticsActions.ScrollBy) != null })
        draw(name, window)
        assertTrue(chosen.isEmpty())
    }

    private fun aSavedKeyIsUsedWithOneTap() = shown("off", { panel(GeminiVoiceStatus.OFF) }) { root ->
        tap(root, "Gemini Live")
        assertEquals(listOf(true), chosen)
    }

    private fun shown(name: String, content: @Composable () -> Unit, font: Float = 1f, check: (View) -> Unit) {
        Robolectric.buildActivity(ComponentActivity::class.java).use { controller ->
            ShadowChoreographer.setPaused(true)
            ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
            RuntimeEnvironment.setFontScale(font)
            val activity = controller.setup().get()
            activity.setContent {
                AndroidAgentTheme { Surface { Column(Modifier.padding(16.dp), Arrangement.spacedBy(24.dp)) { content() } } }
            }
            frames()
            val root = activity.window.decorView
            draw(name, root)
            check(root)
        }
    }

    private fun frames() = repeat(30) { shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }

    private fun tap(root: View, text: String) {
        val row = root.nodes().first { node ->
            node.config.getOrNull(SemanticsActions.OnClick) != null && listOf(node).withChildren().texts().any { it == text }
        }
        row.config[SemanticsActions.OnClick].action?.invoke()
        frames()
    }

    private fun View.nodes(): List<SemanticsNode> =
        listOf((find { it is RootForTest } as RootForTest).semanticsOwner.unmergedRootSemanticsNode).withChildren()

    private fun List<SemanticsNode>.withChildren(): List<SemanticsNode> =
        generateSequence(this) { level -> level.flatMap { it.children }.takeIf { it.isNotEmpty() } }.flatten().toList()

    private fun List<SemanticsNode>.texts() = flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }

    private fun View.find(test: (View) -> Boolean): View? = if (test(this)) this
        else (this as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { group.getChildAt(it).find(test) } }

    private fun draw(name: String, root: View) {
        val picture = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(picture))
        val folder = System.getenv("MIKE_SHOTS")?.let(::File) ?: return
        folder.mkdirs()
        File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
