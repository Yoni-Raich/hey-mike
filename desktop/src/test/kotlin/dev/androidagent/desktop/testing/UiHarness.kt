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

package dev.androidagent.desktop.testing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

/** A picture of [content] at [widthPx] x [heightPx] and [density], after effects and flows have settled, with all animation frozen at time 0. */
fun renderToPng(widthPx: Int, heightPx: Int, density: Float = 1f, content: @Composable () -> Unit): ByteArray {
    var png = ByteArray(0)
    uiTest(widthPx, heightPx, density) {
        setContent(content)
        png = png()
    }
    return png
}

/**
 * A UI test with no window: virtual time, a virtual clock for animations. [UiTest.advance] moves both clocks together.
 *
 * Nothing moves on its own: not a `delay`, not an animation, not a recomposition. After a
 * `perform…` call or a change made from the test, call `advance(0)` before asserting.
 * A failure on [UiTest.scope] fails the test, even when it happens after the block's last `advance`.
 */
fun uiTest(widthPx: Int = 1440, heightPx: Int = 900, density: Float = 1f, block: UiTest.() -> Unit) {
    val test = DesktopComposeUiTest(widthPx, heightPx, density = Density(density))
    test.runTest {
        mainClock.autoAdvance = false
        val harness = Harness(test)
        try {
            harness.block()
            // A failure on the node scope after the block's last advance would otherwise be lost.
            harness.advance(0)
        } finally {
            harness.scope.cancel()
        }
    }
}

/**
 * The rules of a UI test:
 * - After every click, typed text or state change made from the test, call `advance(0)` before
 *   asserting. Nothing redraws on its own.
 * - Inside one [advance], what is due on the node scope runs first; only then does the Compose
 *   clock move and the frames render.
 * - Settling renders at most 10 frames at one time. An endless animation stops there, unchanged,
 *   because the time does not move.
 */
interface UiTest {
    /** Sets the content and lets its first effects and frames settle, at the current time. */
    fun setContent(content: @Composable () -> Unit)

    /** The Compose test scope, for `onNodeWithTag`, `performClick` and the asserts. */
    val compose: ComposeUiTest

    /** Give this to a ScriptedNode; its delays run on virtual time. */
    val scope: CoroutineScope

    /** Node time and animation time together, then idle. `advance(0)` only settles. */
    fun advance(millis: Long)

    /** The current picture, for a failing test's report. */
    fun png(): ByteArray
}

/**
 * Two clocks: [nodeTime] behind [scope], and the Compose main clock behind effects and animations.
 * [advance] moves the node first, then Compose, then renders frames at the new time until nothing
 * is left to do.
 */
@OptIn(ExperimentalCoroutinesApi::class)
private class Harness(private val test: DesktopComposeUiTest) : UiTest {
    private val nodeTime = TestCoroutineScheduler()
    private val failures = mutableListOf<Throwable>()

    override val compose: ComposeUiTest get() = test

    override val scope = CoroutineScope(
        StandardTestDispatcher(nodeTime) + SupervisorJob() + CoroutineExceptionHandler { _, e -> failures += e },
    )

    override fun setContent(content: @Composable () -> Unit) {
        test.setContent(content)
        settle()
    }

    override fun advance(millis: Long) {
        require(millis >= 0) { "time only moves forward: $millis" }
        nodeTime.advanceTimeBy(millis)
        nodeTime.runCurrent()
        failures.firstOrNull()?.let { throw AssertionError("a coroutine on the node scope failed", it) }
        test.mainClock.advanceTimeBy(millis, ignoreFrameDuration = true)
        settle()
    }

    override fun png(): ByteArray {
        settle()
        val bitmap = test.onRoot().captureToImage().asSkiaBitmap()
        return Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.PNG)!!.bytes
    }

    /**
     * Renders frames at the current time until no recomposition, layout or draw is pending. An
     * endless animation is always pending; [MAX_FRAMES] stops there, with its value unchanged
     * because the time does not move.
     */
    // `scene.hasInvalidations()` is internal: it is the only way to ask whether a frame is pending.
    // On a Compose upgrade, check that it still exists and still covers recomposition, layout and draw.
    @OptIn(InternalComposeUiApi::class)
    private fun settle() {
        repeat(MAX_FRAMES) {
            Snapshot.sendApplyNotifications()
            test.waitForIdle()
            if (!test.runOnUiThread { test.scene.hasInvalidations() }) return
            renderFrame()
        }
    }

    /**
     * With autoAdvance off, `waitUntil` renders one frame at the current time per failed check.
     * Its limit is real time: the first frame of a whole window in a cold JVM can take more than
     * the default second, so it gets [FRAME_LIMIT_MILLIS].
     */
    private fun renderFrame() {
        var checked = false
        test.waitUntil(timeoutMillis = FRAME_LIMIT_MILLIS) { checked.also { checked = true } }
    }

    private companion object {
        const val MAX_FRAMES = 10
        const val FRAME_LIMIT_MILLIS = 20_000L
    }
}
