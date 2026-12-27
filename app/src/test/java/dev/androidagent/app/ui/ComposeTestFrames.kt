// Hey Mike. Copyright (C) 2025-2026 Yoni Raich. SPDX-License-Identifier: AGPL-3.0-only
package dev.androidagent.app.ui

import android.os.Looper
import java.time.Duration
import org.robolectric.Shadows.shadowOf

/**
 * Call this after a test closes its activity. Compose's main dispatcher is one for all tests in the
 * process: a frame that it still waits for is dropped between tests, and then it never asks again.
 */
internal fun finishComposeFrames() = repeat(30) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }
