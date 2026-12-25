package dev.androidagent.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrontWindowsTest {
    /** Equal to every other one: only the window itself may count, never what it says about itself. */
    private class Window { override fun equals(other: Any?) = other is Window; override fun hashCode() = 1 }

    @Test fun `a window that opens over another keeps mike in front`() {
        val windows = FrontWindows(); val old = Window(); val new = Window()
        windows.started(old)
        windows.started(new)
        assertFalse("the old window stops after the new one started", windows.stopped(old))
        assertTrue(windows.stopped(new))
    }

    @Test fun `going back to the window below keeps mike in front`() {
        val windows = FrontWindows(); val below = Window(); val top = Window()
        windows.started(below); windows.started(top); windows.stopped(below)
        windows.started(below)
        assertFalse(windows.stopped(top))
        assertTrue(windows.stopped(below))
    }

    @Test fun `one window that leaves takes mike with it, every time`() {
        val windows = FrontWindows(); val only = Window()
        repeat(3) { windows.started(only); assertTrue(windows.stopped(only)) }
        assertTrue("a second stop changes nothing", windows.stopped(only))
    }
}
