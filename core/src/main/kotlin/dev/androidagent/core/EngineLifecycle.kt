package dev.androidagent.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.Random

/** Reachability of the host machine independently of any engine or provider account. */
enum class HostReachability {
    LOCAL,
    ONLINE,
    RECONNECTING,
    OFFLINE,
}

/** Availability of one engine worker/binary on a host, separate from account status. */
enum class EngineAvailability {
    UNKNOWN,
    READY,
    IDLE,
    MISSING,
    INCOMPATIBLE,
    ERROR,
}

/** Account state for one host and engine. [Unknown] is valid and must not trigger login. */
sealed interface EngineAccountState {
    data object Unknown : EngineAccountState
    data object SignedOut : EngineAccountState
    data object InProgress : EngineAccountState
    data class SignedIn(val label: String, val accountKey: String = label) : EngineAccountState
    data class SignInRequired(val actionHint: String) : EngineAccountState
    data class Error(val category: EngineFailureKind, val message: String) : EngineAccountState
}

/** Model catalog state with staleness and account scoping. */
data class EngineCatalogState(
    val models: List<AgentModel> = emptyList(),
    val refreshedAtMs: Long? = null,
    val stale: Boolean = false,
    val accountKey: String? = null,
    val lastError: String? = null,
    val lastFailureKind: EngineFailureKind = EngineFailureKind.NONE,
)

/** Usage quota state with staleness and account scoping. */
data class EngineUsageState(
    val limits: List<UsageLimit> = emptyList(),
    val resetCredits: ResetCredits? = null,
    val refreshedAtMs: Long? = null,
    val stale: Boolean = false,
    val accountKey: String? = null,
    val lastError: String? = null,
)

/** Unified health snapshot per (host, engine) with independent reachability, availability, account, catalog, and usage. */
data class EngineHealthSnapshot(
    val hostId: String,
    val engine: EngineKind,
    val reachability: HostReachability = HostReachability.LOCAL,
    val availability: EngineAvailability = EngineAvailability.UNKNOWN,
    val account: EngineAccountState = EngineAccountState.Unknown,
    val catalog: EngineCatalogState = EngineCatalogState(),
    val usage: EngineUsageState = EngineUsageState(),
    val supportsSignIn: Boolean = true,
    val supportsResume: Boolean = true,
    val supportsUsage: Boolean = true,
    val lastFailure: EngineFailureKind = EngineFailureKind.NONE,
    val lastMessage: String? = null,
)

/**
 * Shared lifecycle state machine for one (host, engine) pair across Codex, Claude, and Antigravity.
 *
 * Rules:
 * - Idle worker cleanup marks [EngineAvailability.IDLE] without touching [EngineAccountState].
 * - Usage limits, missing CLI, and incompatible versions record specific explanations without altering account sign-in state.
 * - Failed catalog/usage refreshes retain the last successful data marked stale for the same account and host,
 *   and clear it when the account changes or signs out.
 * - Safe read retries use bounded exponential backoff with jitter on [EngineFailureKind.TRANSPORT_LOST] and [EngineFailureKind.TIMEOUT] only.
 */
class EngineLifecycleTracker(
    val hostId: String,
    val engine: EngineKind,
    initialReachability: HostReachability = HostReachability.LOCAL,
    supportsSignIn: Boolean = true,
    supportsResume: Boolean = true,
    supportsUsage: Boolean = true,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutable = MutableStateFlow(
        EngineHealthSnapshot(
            hostId = hostId,
            engine = engine,
            reachability = initialReachability,
            supportsSignIn = supportsSignIn,
            supportsResume = supportsResume,
            supportsUsage = supportsUsage,
        ),
    )
    val state: StateFlow<EngineHealthSnapshot> = mutable.asStateFlow()

    fun setReachability(reachability: HostReachability) {
        mutable.update { it.copy(reachability = reachability) }
    }

    fun recordReady(message: String? = null) {
        mutable.update {
            it.copy(
                availability = EngineAvailability.READY,
                lastFailure = EngineFailureKind.NONE,
                lastMessage = message,
            )
        }
    }

    /** Worker exited while idle: keep account and cached catalog intact; next turn resumes on demand. */
    fun recordIdleExit() {
        mutable.update {
            it.copy(
                availability = EngineAvailability.IDLE,
                lastFailure = EngineFailureKind.IDLE_EXIT,
                lastMessage = "Worker closed while idle; will reopen on demand.",
            )
        }
    }

    fun recordAccount(account: EngineAccountState) {
        mutable.update { current ->
            val oldKey = accountKeyOf(current.account)
            val newKey = accountKeyOf(account)
            val accountChanged = when {
                account is EngineAccountState.SignedOut || account is EngineAccountState.SignInRequired -> true
                oldKey != null && newKey != null && oldKey != newKey -> true
                else -> false
            }
            val nextCatalog = if (accountChanged) EngineCatalogState(accountKey = newKey) else current.catalog
            val nextUsage = if (accountChanged) EngineUsageState(accountKey = newKey) else current.usage
            current.copy(
                account = account,
                catalog = nextCatalog,
                usage = nextUsage,
                lastFailure = if (account is EngineAccountState.SignInRequired) EngineFailureKind.SIGN_IN_REQUIRED else current.lastFailure,
            )
        }
    }

    fun recordCatalogSuccess(models: List<AgentModel>, accountKey: String? = null) {
        val now = clock()
        mutable.update { current ->
            val key = accountKey ?: accountKeyOf(current.account)
            current.copy(
                availability = if (current.availability == EngineAvailability.UNKNOWN || current.availability == EngineAvailability.IDLE) {
                    EngineAvailability.READY
                } else {
                    current.availability
                },
                catalog = EngineCatalogState(
                    models = models,
                    refreshedAtMs = now,
                    stale = false,
                    accountKey = key,
                    lastError = null,
                    lastFailureKind = EngineFailureKind.NONE,
                ),
            )
        }
    }

    fun recordCatalogFailure(category: EngineFailureKind, message: String) {
        mutable.update { current ->
            val clearList = category == EngineFailureKind.SIGN_IN_REQUIRED || category == EngineFailureKind.MISSING_CLI
            val updatedCatalog = if (clearList) {
                EngineCatalogState(
                    models = emptyList(),
                    refreshedAtMs = null,
                    stale = false,
                    accountKey = accountKeyOf(current.account),
                    lastError = message,
                    lastFailureKind = category,
                )
            } else {
                current.catalog.copy(
                    stale = current.catalog.models.isNotEmpty(),
                    lastError = message,
                    lastFailureKind = category,
                )
            }
            applyFailureFields(current.copy(catalog = updatedCatalog), category, message)
        }
    }

    fun recordUsageSuccess(limits: List<UsageLimit>, resetCredits: ResetCredits? = null, accountKey: String? = null) {
        val now = clock()
        mutable.update { current ->
            val key = accountKey ?: accountKeyOf(current.account)
            current.copy(
                usage = EngineUsageState(
                    limits = limits,
                    resetCredits = resetCredits,
                    refreshedAtMs = now,
                    stale = false,
                    accountKey = key,
                    lastError = null,
                ),
            )
        }
    }

    fun recordUsageFailure(category: EngineFailureKind, message: String) {
        mutable.update { current ->
            val clearUsage = category == EngineFailureKind.SIGN_IN_REQUIRED || category == EngineFailureKind.MISSING_CLI
            val updatedUsage = if (clearUsage) {
                EngineUsageState(accountKey = accountKeyOf(current.account), lastError = message)
            } else {
                current.usage.copy(
                    stale = current.usage.limits.isNotEmpty(),
                    lastError = message,
                )
            }
            applyFailureFields(current.copy(usage = updatedUsage), category, message)
        }
    }

    fun recordFailure(category: EngineFailureKind, message: String) {
        mutable.update { current -> applyFailureFields(current, category, message) }
    }

    private fun applyFailureFields(current: EngineHealthSnapshot, category: EngineFailureKind, message: String): EngineHealthSnapshot =
        when (category) {
            EngineFailureKind.IDLE_EXIT -> current.copy(
                availability = EngineAvailability.IDLE,
                lastFailure = category,
                lastMessage = message,
            )
            EngineFailureKind.MISSING_CLI -> current.copy(
                availability = EngineAvailability.MISSING,
                lastFailure = category,
                lastMessage = message,
            )
            EngineFailureKind.INCOMPATIBLE_VERSION -> current.copy(
                availability = EngineAvailability.INCOMPATIBLE,
                lastFailure = category,
                lastMessage = message,
            )
            EngineFailureKind.USAGE_LIMIT -> current.copy(
                // Keep account state separate from quota exhaustion.
                lastFailure = category,
                lastMessage = message,
            )
            EngineFailureKind.SIGN_IN_REQUIRED -> current.copy(
                account = EngineAccountState.SignInRequired(message),
                catalog = EngineCatalogState(lastError = message, lastFailureKind = category),
                usage = EngineUsageState(lastError = message),
                lastFailure = category,
                lastMessage = message,
            )
            EngineFailureKind.TRANSPORT_LOST, EngineFailureKind.TIMEOUT -> current.copy(
                reachability = if (current.reachability == HostReachability.LOCAL) HostReachability.LOCAL else HostReachability.RECONNECTING,
                lastFailure = category,
                lastMessage = message,
            )
            else -> current.copy(
                availability = if (current.availability == EngineAvailability.UNKNOWN) EngineAvailability.ERROR else current.availability,
                lastFailure = category,
                lastMessage = message,
            )
        }

    companion object {
        private fun accountKeyOf(account: EngineAccountState): String? = when (account) {
            is EngineAccountState.SignedIn -> account.accountKey
            else -> null
        }

        /** Retry safe, idempotent reads with bounded exponential backoff and jitter on transient failures only. */
        suspend fun <T> retrySafeRead(
            maxAttempts: Int = 3,
            baseDelayMs: Long = 250L,
            maxDelayMs: Long = 4_000L,
            jitterFraction: Double = 0.25,
            random: Random = Random(),
            sleep: suspend (Long) -> Unit = { delay(it) },
            classify: (Throwable) -> EngineFailureKind = { EngineErrorClassifier.classify(it) },
            block: suspend (attempt: Int) -> T,
        ): T {
            require(maxAttempts >= 1) { "maxAttempts must be at least 1." }
            var lastError: Throwable? = null
            for (attempt in 1..maxAttempts) {
                try {
                    return block(attempt)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    lastError = error
                    val category = classify(error)
                    val retryable = category == EngineFailureKind.TRANSPORT_LOST || category == EngineFailureKind.TIMEOUT
                    if (!retryable || attempt >= maxAttempts) throw error
                    val exp = baseDelayMs * (1L shl (attempt - 1).coerceAtMost(10))
                    val bounded = exp.coerceAtMost(maxDelayMs).coerceAtLeast(1L)
                    val spread = (bounded * jitterFraction.coerceIn(0.0, 0.5)).toLong()
                    val jitter = if (spread > 0L) (random.nextDouble() * 2.0 * spread - spread).toLong() else 0L
                    sleep((bounded + jitter).coerceIn(1L, maxDelayMs))
                }
            }
            throw checkNotNull(lastError)
        }
    }
}

/** Provider-neutral classification of failures across Codex, Claude, and Antigravity. */
object EngineErrorClassifier {
    fun classify(error: Throwable): EngineFailureKind {
        if (error is EngineErrorException) return error.category
        val lower = error.message.orEmpty().lowercase()
        return when {
            error is SocketTimeoutException || error is kotlinx.coroutines.TimeoutCancellationException ||
                "timed out" in lower || "deadline exceeded" in lower -> EngineFailureKind.TIMEOUT
            "not installed" in lower || "command not found" in lower || "not found on this computer" in lower ||
                "download claude" in lower || "install agy" in lower ->
                EngineFailureKind.MISSING_CLI
            "too old" in lower || "incompatible" in lower || "unsupported" in lower && "version" in lower ->
                EngineFailureKind.INCOMPATIBLE_VERSION
            "usage limit" in lower || "rate limit" in lower || "quota exceeded" in lower || "429" in lower ->
                EngineFailureKind.USAGE_LIMIT
            "not signed in" in lower || "sign in required" in lower || "not authenticated" in lower ||
                "unauthenticated" in lower || "agy acp --login" in lower || "login required" in lower ->
                EngineFailureKind.SIGN_IN_REQUIRED
            error is IOException || "disconnected" in lower || "connection reset" in lower ||
                "broken pipe" in lower || "eof" in lower || "closed" in lower ->
                EngineFailureKind.TRANSPORT_LOST
            else -> EngineFailureKind.PROCESS_ERROR
        }
    }
}
