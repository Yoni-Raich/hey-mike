package dev.androidagent.app

/**
 * Which of Mike's own windows are on screen. When a second one opens over the first, Android starts the new one before
 * it stops the old one, so "stopped" alone does not mean that Mike left the screen. Main thread only.
 */
class FrontWindows {
    private val started = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Any, Boolean>())

    fun started(window: Any) { started += window }

    /** True when no window of Mike is left on screen. */
    fun stopped(window: Any): Boolean { started -= window; return started.isEmpty() }
}
