package dev.androidagent.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.Random

class EngineLifecycleTest {
    @Test fun tracksReachabilityAvailabilityAccountCatalogAndUsageIndependently() {
        var now = 10_000L
        val tracker = EngineLifecycleTracker(
            hostId = "pc-1",
            engine = EngineKind.ANTIGRAVITY,
            initialReachability = HostReachability.ONLINE,
            clock = { now },
        )

        // Unknown is a valid initial account state and does not trigger login.
        assertEquals(EngineAccountState.Unknown, tracker.state.value.account)
        assertEquals(HostReachability.ONLINE, tracker.state.value.reachability)

        tracker.recordAccount(EngineAccountState.SignedIn("alice@example.com", "acc-1"))
        val models = listOf(AgentModel("agy/gemini-4", "Gemini 4", engine = EngineKind.ANTIGRAVITY))
        tracker.recordCatalogSuccess(models)
        tracker.recordUsageSuccess(listOf(UsageLimit("5-hour", 25.0, resetsAt = 20_000L, windowMinutes = 300)))
        assertEquals(10_000L, tracker.state.value.catalog.refreshedAtMs)
        assertFalse(tracker.state.value.catalog.stale)

        // Idle exit changes availability only; account and catalog stay intact.
        tracker.recordIdleExit()
        assertEquals(EngineAvailability.IDLE, tracker.state.value.availability)
        assertEquals(EngineAccountState.SignedIn("alice@example.com", "acc-1"), tracker.state.value.account)
        assertEquals(models, tracker.state.value.catalog.models)
        assertFalse(tracker.state.value.catalog.stale)

        // Usage limit keeps account signed in separately.
        tracker.recordFailure(EngineFailureKind.USAGE_LIMIT, "Quota reached")
        assertEquals(EngineAccountState.SignedIn("alice@example.com", "acc-1"), tracker.state.value.account)
        assertEquals(EngineFailureKind.USAGE_LIMIT, tracker.state.value.lastFailure)

        // Missing CLI and incompatible version keep account separate while setting availability.
        tracker.recordFailure(EngineFailureKind.MISSING_CLI, "Install CLI")
        assertEquals(EngineAvailability.MISSING, tracker.state.value.availability)
        assertEquals(EngineAccountState.SignedIn("alice@example.com", "acc-1"), tracker.state.value.account)

        tracker.recordFailure(EngineFailureKind.INCOMPATIBLE_VERSION, "CLI too old")
        assertEquals(EngineAvailability.INCOMPATIBLE, tracker.state.value.availability)
        assertEquals(EngineAccountState.SignedIn("alice@example.com", "acc-1"), tracker.state.value.account)

        // Failed catalog refresh retains last list marked stale for the same account.
        now = 20_000L
        tracker.recordCatalogFailure(EngineFailureKind.TIMEOUT, "Timed out")
        assertEquals(models, tracker.state.value.catalog.models)
        assertTrue(tracker.state.value.catalog.stale)
        assertEquals(10_000L, tracker.state.value.catalog.refreshedAtMs)

        // Switching to a different account clears stale catalog and usage.
        tracker.recordAccount(EngineAccountState.SignedIn("bob@example.com", "acc-2"))
        assertTrue(tracker.state.value.catalog.models.isEmpty())
        assertTrue(tracker.state.value.usage.limits.isEmpty())

        // Explicit account rejection sets SignInRequired and clears cached models.
        tracker.recordCatalogSuccess(models)
        tracker.recordFailure(EngineFailureKind.SIGN_IN_REQUIRED, "Sign in with agy acp --login.")
        assertTrue(tracker.state.value.account is EngineAccountState.SignInRequired)
        assertTrue(tracker.state.value.catalog.models.isEmpty())
    }

    @Test fun retrySafeReadUsesBoundedBackoffAndJitterOnlyForTransientFailures() = runBlocking {
        val sleeps = mutableListOf<Long>()
        var attempts = 0
        val result = EngineLifecycleTracker.retrySafeRead(
            maxAttempts = 3,
            baseDelayMs = 100L,
            maxDelayMs = 250L,
            jitterFraction = 0.2,
            random = Random(42L),
            sleep = { sleeps += it },
        ) { attempt ->
            attempts = attempt
            if (attempt < 3) throw IOException("connection reset")
            "ok"
        }
        assertEquals("ok", result)
        assertEquals(3, attempts)
        assertEquals(2, sleeps.size)
        assertTrue("First backoff bounded around 100ms: ${sleeps[0]}", sleeps[0] in 80L..120L)
        assertTrue("Second backoff bounded around 200ms: ${sleeps[1]}", sleeps[1] in 160L..240L)

        // Non-retryable errors (sign-in required, usage limit, missing CLI, incompatible version) fail immediately.
        for (kind in listOf(
            EngineFailureKind.SIGN_IN_REQUIRED,
            EngineFailureKind.USAGE_LIMIT,
            EngineFailureKind.MISSING_CLI,
            EngineFailureKind.INCOMPATIBLE_VERSION,
        )) {
            var tries = 0
            val thrown = runCatching {
                EngineLifecycleTracker.retrySafeRead(maxAttempts = 3, sleep = { fail("Must not sleep on $kind") }) {
                    tries++
                    throw EngineErrorException(kind, "Non-retryable $kind")
                }
            }.exceptionOrNull() as EngineErrorException
            assertEquals(1, tries)
            assertEquals(kind, thrown.category)
        }
    }
}
