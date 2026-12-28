package dev.androidagent.a11y

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ScreenReactionTest {
    /** HOME from Mike's own page was read after 11 ms, before the launcher came: only the status bar was in it. */
    @Test fun waitsForTheAppBehindOurOwnPage() = runTest {
        awaitReaction(changed = { currentTime >= 120 }, ownFront = { currentTime < 300 })
        assertTrue("$currentTime", currentTime in 300..350)
    }

    @Test fun goesOnAsSoonAsTheScreenReacts() = runTest {
        awaitReaction(changed = { currentTime >= 100 }, ownFront = { false })
        assertTrue("$currentTime", currentTime in 100..125)
    }

    @Test fun anActionThatChangedTheScreenItselfWaitsForNothing() = runTest {
        awaitReaction(changed = { true }, ownFront = { false })
        assertEquals(0L, currentTime)
    }

    @Test fun anActionThatChangesNothingCostsAShortWaitOnly() = runTest {
        awaitReaction(changed = { false }, ownFront = { false })
        assertEquals(REACTION_MS, currentTime)
    }

    @Test fun givesUpWhenOurPageStays() = runTest {
        awaitReaction(changed = { false }, ownFront = { true })
        assertEquals(REACTION_MS + LEAVE_MS, currentTime)
    }
}
