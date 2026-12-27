package dev.androidagent.core

import kotlinx.serialization.Serializable
import java.util.UUID

/** Typed classification of engine and transport failures across all providers. */
@Serializable
enum class EngineFailureKind {
    NONE,
    TRANSPORT_LOST,
    TIMEOUT,
    IDLE_EXIT,
    SIGN_IN_REQUIRED,
    USAGE_LIMIT,
    MISSING_CLI,
    INCOMPATIBLE_VERSION,
    CATALOG_ERROR,
    PROCESS_ERROR,
}

/** Operation phase captured in structured engine traces. */
@Serializable
enum class EngineTracePhase {
    CONNECT,
    ACCOUNT,
    MODELS,
    USAGE,
    SESSION_OPEN,
    SESSION_LOAD,
    TURN,
    IDLE_CLEANUP,
    CANCEL,
}

/** Transport route used when contacting an engine host. */
@Serializable
enum class EngineRouteKind {
    LOCAL,
    NODE_DIRECT,
    NODE_SSH,
    SSH,
}

/**
 * Privacy-safe diagnostic trace for an engine operation.
 * Never carries chat text, raw stderr, keys, account identifiers, or private paths.
 */
@Serializable
data class EngineTraceEvent(
    val correlationId: String,
    val engine: EngineKind,
    val phase: EngineTracePhase,
    val durationMs: Long,
    val category: EngineFailureKind,
    val route: EngineRouteKind,
    val timestampMs: Long,
)

/**
 * Typed engine error separating auth, transport, timeout, idle exit, missing CLI,
 * usage limit, and incompatible version failures.
 */
open class EngineErrorException(
    val category: EngineFailureKind,
    message: String,
    val correlationId: String? = null,
    cause: Throwable? = null,
) : IllegalStateException(message, cause)

/** Bounded, thread-safe ring buffer of structured [EngineTraceEvent] records. */
class EngineTraceLog(private val capacity: Int = 128) {
    private val lock = Any()
    private val entries = ArrayDeque<EngineTraceEvent>(capacity.coerceAtLeast(1))

    init {
        require(capacity > 0) { "Trace log capacity must be positive." }
    }

    fun record(event: EngineTraceEvent): EngineTraceEvent {
        synchronized(lock) {
            if (entries.size >= capacity) entries.removeFirst()
            entries.addLast(event)
        }
        return event
    }

    fun snapshot(): List<EngineTraceEvent> = synchronized(lock) { entries.toList() }

    fun clear() = synchronized(lock) { entries.clear() }

    companion object {
        /** Short non-identifying correlation token for one operation or session attempt. */
        fun newCorrelationId(): String = UUID.randomUUID().toString().replace("-", "").substring(0, 8)
    }
}
