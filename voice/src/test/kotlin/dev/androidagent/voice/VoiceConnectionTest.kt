// Hey Mike. Copyright (C) 2025-2026 Yoni Raich. SPDX-License-Identifier: AGPL-3.0-only
package dev.androidagent.voice

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceConnectionTest {
    private val events = mutableListOf<String>()
    private fun TestScope.watch() = VoiceConnectionWatch(backgroundScope, 8_000,
        interrupted = { events += if (it) "broken" else "back" }, lost = { events += "lost" })

    @Test fun aShortBreakIsSurvived() = runTest {
        val watch = watch()
        watch.changed(MediaConnection.INTERRUPTED)
        advanceTimeBy(7_000)
        watch.changed(MediaConnection.CONNECTED)
        advanceTimeBy(60_000)
        assertEquals(listOf("broken", "back"), events)
    }

    @Test fun aBreakThatLastsEndsTheCallOnce() = runTest {
        val watch = watch()
        watch.changed(MediaConnection.INTERRUPTED)
        watch.changed(MediaConnection.INTERRUPTED)
        advanceTimeBy(8_001)
        watch.changed(MediaConnection.LOST)
        runCurrent()
        assertEquals(listOf("broken", "lost"), events)
    }

    @Test fun aFailureEndsTheCallAtOnceAndAClosedWatchSaysNothing() = runTest {
        watch().changed(MediaConnection.LOST)
        runCurrent()
        val closed = watch()
        closed.changed(MediaConnection.INTERRUPTED)
        closed.close()
        advanceTimeBy(20_000)
        assertEquals(listOf("lost", "broken"), events)
    }

    @Test fun anInterfaceThatNeverAnswersDoesNotHoldTheCall() = runTest {
        val first = CompletableDeferred<Unit>()
        launch { delay(40); first.complete(Unit) }
        awaitLocalCandidates(first, CompletableDeferred(), settleMs = 1_000)
        assertEquals(1_040, currentTime)
    }

    @Test fun gatheringThatEndsGoesOnAtOnceAndNoAddressIsAnError() = runTest {
        val complete = CompletableDeferred<Unit>()
        launch { delay(70); complete.complete(Unit) }
        awaitLocalCandidates(CompletableDeferred(Unit), complete)
        assertEquals(70, currentTime)
        val nothing = async { runCatching { awaitLocalCandidates(CompletableDeferred(), CompletableDeferred()) }.exceptionOrNull() }
        assertTrue(nothing.await() is TimeoutCancellationException)
    }
}
