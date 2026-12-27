package dev.androidagent.core

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class EngineDiagnosticsTest {
    @Test fun traceLogBoundsCapacityAndKeepsOnlyStructuredFields() {
        val log = EngineTraceLog(capacity = 3)
        repeat(5) { idx ->
            log.record(
                EngineTraceEvent(
                    correlationId = "corr000$idx",
                    engine = EngineKind.ANTIGRAVITY,
                    phase = EngineTracePhase.TURN,
                    durationMs = 10L * idx,
                    category = if (idx == 4) EngineFailureKind.TIMEOUT else EngineFailureKind.NONE,
                    route = EngineRouteKind.SSH,
                    timestampMs = 1_000L + idx,
                ),
            )
        }
        val entries = log.snapshot()
        assertEquals(3, entries.size)
        assertEquals(listOf("corr0002", "corr0003", "corr0004"), entries.map { it.correlationId })
        assertEquals(EngineFailureKind.TIMEOUT, entries.last().category)

        val wire = Json.encodeToString(entries.last())
        assertTrue(wire.contains("\"correlationId\":\"corr0004\""))
        assertTrue(wire.contains("\"phase\":\"TURN\""))
        assertTrue(wire.contains("\"category\":\"TIMEOUT\""))
        assertTrue(wire.contains("\"route\":\"SSH\""))
        assertFalse(wire.contains("stderr"))
        assertFalse(wire.contains("prompt"))
        assertFalse(wire.contains("secret"))
    }

    @Test fun correlationIdsAreShortNonBlankHexTokens() {
        val first = EngineTraceLog.newCorrelationId()
        val second = EngineTraceLog.newCorrelationId()
        assertEquals(8, first.length)
        assertTrue(first.all { it in '0'..'9' || it in 'a'..'f' })
        assertNotEquals(first, second)
    }
}
