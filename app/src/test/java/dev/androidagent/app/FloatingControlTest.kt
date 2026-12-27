/* Copyright (C) 2025-2026 Yoni Raich. SPDX-License-Identifier: AGPL-3.0-only */
package dev.androidagent.app

import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inspector.WindowInspector
import dev.androidagent.overlay.FloatingControlOverlay
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h891dp-mdpi")
class FloatingControlTest {
    private fun root() = WindowInspector.getGlobalWindowViews().singleOrNull {
        (it.layoutParams as? WindowManager.LayoutParams)?.title == "AndroidAgentControl"
    }
    private fun View.findDescription(prefix: String): View? {
        if (contentDescription?.startsWith(prefix) == true) return this
        if (this is ViewGroup) for (index in 0 until childCount) getChildAt(index).findDescription(prefix)?.let { return it }
        return null
    }

    @Test fun idleWindowCannotReturnAndDockedControlsCanBeRestored() = runBlocking {
        ShadowSettings.setCanDrawOverlays(true)
        var stops = 0
        val overlay = FloatingControlOverlay(RuntimeEnvironment.getApplication(), { stops++ }, {}, {})
        fun tick(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        suspend fun show() {
            val shown = async(Dispatchers.Main.immediate) { overlay.show("Controlling · tap") }
            tick(100)
            assertTrue("Window did not attach", shown.isCompleted)
            shown.await()
        }
        fun drag(target: Float) {
            val handle = checkNotNull(root()?.findDescription("Expand agent controls"))
            listOf(MotionEvent.ACTION_DOWN to 150f, MotionEvent.ACTION_MOVE to target, MotionEvent.ACTION_UP to target)
                .forEach { (action, x) ->
                    val motion = MotionEvent.obtain(1, 2, action, x, 24f, 0)
                    handle.dispatchTouchEvent(motion)
                    motion.recycle()
                }
            tick(40)
        }
        try {
            show()
            val full = checkNotNull(root()).width
            checkNotNull(root()?.findDescription("Expand agent controls")).performClick()
            tick(400)
            checkNotNull(root()?.findDescription("Dock agent controls")).performClick()
            tick(550)
            assertTrue(checkNotNull(root()).width in 48 until full)
            checkNotNull(root()?.findDescription("Show Stop")).performClick()
            tick(50)
            assertEquals(full, root()?.width)
            drag(4f)
            val bubble = checkNotNull(root())
            assertTrue(bubble.width in 48 until full)
            assertTrue((bubble.layoutParams as WindowManager.LayoutParams).x < 10)
            overlay.screenIdle()
            // Reproduce a controller deciding what to do next for several seconds.
            tick(4_000)
            assertSame(bubble, root())
            show()
            tick(5_000) // the old timer must not remove an active control
            assertSame(bubble, root())
            overlay.screenIdle()
            tick(6_000)
            assertSame(bubble, root())
            show()
            overlay.endScreenSequence()
            assertSame(bubble, root()) // cannot interrupt an active action
            overlay.screenIdle()
            overlay.endScreenSequence()
            assertNull(root()) // unrelated work skips the grace period
            show()
            overlay.screenIdle()
            tick(8_200)
            assertNull(root())
            overlay.setAppForeground(true)
            overlay.setAppForeground(false)
            overlay.refreshWindowHost()
            assertNull(root())
            show()
            checkNotNull(root()?.findDescription("Show Stop")).performClick()
            tick(50)
            assertEquals(full, root()?.width)
            drag(409f)
            assertTrue((checkNotNull(root()).layoutParams as WindowManager.LayoutParams).x > 300)
            checkNotNull(root()?.findDescription("Show Stop")).performClick()
            tick(50)
            checkNotNull(root()?.findDescription("Stop run")).performClick()
            assertEquals(1, stops)
            checkNotNull(root()?.findDescription("Expand agent controls")).performClick()
            tick(400)
            (checkNotNull(root()?.findDescription("Steer or reply")) as android.widget.EditText).setText("Wait")
            overlay.screenIdle()
            tick(8_200)
            assertNull(root())
            show()
            fun draft() = (checkNotNull(root()?.findDescription("Steer or reply")) as android.widget.EditText).text.toString()
            assertEquals("Wait", draft())
            overlay.screenIdle()
            tick(8_200)
            overlay.hide()
            show()
            assertEquals("", draft())
            overlay.screenIdle()
            overlay.setAppForeground(true)
            overlay.setAppForeground(false)
            assertNull(root())
            show()
            overlay.setAppForeground(true)
            overlay.screenIdle()
            overlay.setAppForeground(false)
            assertNull(root())
        } finally {
            overlay.hide()
            ShadowSettings.setCanDrawOverlays(false)
        }
    }
}
