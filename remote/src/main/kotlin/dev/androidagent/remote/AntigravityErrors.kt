package dev.androidagent.remote

import dev.androidagent.core.EngineErrorException
import dev.androidagent.core.EngineFailureKind
import dev.androidagent.core.SecretRedactor
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Narrow, tested classification of Antigravity CLI and ACP failures.
 *
 * Only confirmed Antigravity account rejections produce [EngineFailureKind.SIGN_IN_REQUIRED]
 * and suggest running `agy acp --login` on the host. Timeouts, SSH/proxy errors, idle exits,
 * usage limits, and incompatible versions stay distinct.
 */
internal object AntigravityErrors {
    private val SSH_OR_TRANSPORT_AUTH = listOf(
        "ssh authentication",
        "proxy authentication",
        "host key",
        "permission denied (publickey",
        "connection reset",
        "connection refused",
        "broken pipe",
        "channel is not opened",
        "session is down",
        "timed out",
        "timeout",
    )

    private val CONFIRMED_SIGN_IN = listOf(
        "agy acp --login",
        "not authenticated",
        "authentication required",
        "unauthenticated",
        "login required",
        "not logged in",
        "please sign in",
        "sign in required",
        "sign in to antigravity",
        "oauth token expired",
        "credentials expired",
        "invalid credentials",
    )

    private val USAGE_LIMIT = listOf(
        "rate limit",
        "usage limit",
        "quota exceeded",
        "quota exhausted",
        "too many requests",
        "resource_exhausted",
        "resource exhausted",
        "429",
    )

    private val INCOMPATIBLE_VERSION = listOf(
        "unsupported protocol",
        "incompatible version",
        "unsupported antigravity acp version",
        "unknown flag",
        "unknown command",
        "unrecognized option",
    )

    private val MISSING_CLI = listOf(
        "command not found",
        "not recognized as an internal or external command",
        "is not recognized as the name of a cmdlet",
        "no such file or directory",
    )

    fun classifyRpcError(error: JsonObject, hostLabel: String? = null, correlationId: String? = null): EngineErrorException {
        val code = (error["code"] as? JsonPrimitive)?.intOrNull
        val rawMessage = SecretRedactor.redact((error["message"] as? JsonPrimitive)?.contentOrNull.orEmpty()).trim().take(400)
        val dataObj = error["data"] as? JsonObject
        val typedReason = listOfNotNull(
            (dataObj?.get("reason") as? JsonPrimitive)?.contentOrNull,
            (dataObj?.get("code") as? JsonPrimitive)?.contentOrNull,
            (dataObj?.get("status") as? JsonPrimitive)?.contentOrNull,
        ).joinToString(" ").lowercase()
        val lower = "$typedReason ${rawMessage.lowercase()}"
        val target = hostLabel?.takeIf { it.isNotBlank() } ?: "this computer"

        val category = when {
            code == -32001 || code == 401 || "unauthenticated" in typedReason || "auth_required" in typedReason ->
                EngineFailureKind.SIGN_IN_REQUIRED
            code == 429 || "resource_exhausted" in typedReason || "rate_limit" in typedReason ->
                EngineFailureKind.USAGE_LIMIT
            code == -32601 || INCOMPATIBLE_VERSION.any { it in lower } ->
                EngineFailureKind.INCOMPATIBLE_VERSION
            "timed out" in lower || "timeout" in lower || "deadline_exceeded" in lower ->
                EngineFailureKind.TIMEOUT
            SSH_OR_TRANSPORT_AUTH.any { it in lower } ->
                EngineFailureKind.TRANSPORT_LOST
            CONFIRMED_SIGN_IN.any { it in lower } ->
                EngineFailureKind.SIGN_IN_REQUIRED
            USAGE_LIMIT.any { it in lower } ->
                EngineFailureKind.USAGE_LIMIT
            else -> EngineFailureKind.PROCESS_ERROR
        }

        val message = when (category) {
            EngineFailureKind.SIGN_IN_REQUIRED ->
                if (hostLabel != null) "Sign in on $target with agy acp --login."
                else "Sign in with agy on this computer, then send again."
            EngineFailureKind.USAGE_LIMIT -> "Antigravity usage limit reached on $target."
            EngineFailureKind.INCOMPATIBLE_VERSION -> "Antigravity CLI version on $target is not compatible with Mike."
            EngineFailureKind.TIMEOUT -> "Antigravity timed out on $target. Check the connection and try again."
            EngineFailureKind.TRANSPORT_LOST -> "Lost connection to Antigravity on $target. Check the connection before retrying."
            else -> if (rawMessage.isNotEmpty()) "Antigravity: $rawMessage" else "Antigravity returned an error on $target."
        }
        return EngineErrorException(category, message, correlationId)
    }

    fun classifyCliResult(
        result: ExecResult,
        hostLabel: String,
        fallback: String,
        correlationId: String? = null,
    ): EngineErrorException {
        val combined = (result.stderr + "\n" + result.stdout).lowercase()
        val category = when {
            result.exitCode == 127 || (result.exitCode != 0 && MISSING_CLI.any { it in combined }) ->
                EngineFailureKind.MISSING_CLI
            INCOMPATIBLE_VERSION.any { it in combined } ->
                EngineFailureKind.INCOMPATIBLE_VERSION
            result.exitCode == 124 || "timed out" in combined || "deadline exceeded" in combined ||
                "timeout expired" in combined || "timeout reached" in combined || "request timeout" in combined ||
                "connection timeout" in combined ->
                EngineFailureKind.TIMEOUT
            SSH_OR_TRANSPORT_AUTH.any { it in combined } ->
                EngineFailureKind.TRANSPORT_LOST
            USAGE_LIMIT.any { it in combined } ->
                EngineFailureKind.USAGE_LIMIT
            CONFIRMED_SIGN_IN.any { it in combined } ->
                EngineFailureKind.SIGN_IN_REQUIRED
            else -> EngineFailureKind.CATALOG_ERROR
        }

        return when (category) {
            EngineFailureKind.MISSING_CLI -> AntigravityNotInstalledException("Install agy on $hostLabel and sign in.")
            EngineFailureKind.SIGN_IN_REQUIRED -> EngineErrorException(category, "Sign in on $hostLabel with agy acp --login.", correlationId)
            EngineFailureKind.TIMEOUT -> EngineErrorException(category, "Antigravity timed out on $hostLabel. Check the connection and try again.", correlationId)
            EngineFailureKind.TRANSPORT_LOST -> EngineErrorException(category, "Lost connection to $hostLabel while contacting Antigravity.", correlationId)
            EngineFailureKind.USAGE_LIMIT -> EngineErrorException(category, "Antigravity usage limit reached on $hostLabel.", correlationId)
            EngineFailureKind.INCOMPATIBLE_VERSION -> EngineErrorException(category, "Antigravity CLI version on $hostLabel is incompatible. Update agy and try again.", correlationId)
            else -> EngineErrorException(category, "$fallback on $hostLabel.", correlationId)
        }
    }

    fun classifyThrowable(error: Throwable, hostLabel: String, fallback: String, correlationId: String? = null): EngineErrorException {
        if (error is EngineErrorException) return error
        if (error is AntigravityNotInstalledException) {
            return EngineErrorException(EngineFailureKind.MISSING_CLI, error.message ?: "Install agy on $hostLabel and sign in.", correlationId, error)
        }
        val lower = error.message.orEmpty().lowercase()
        val category = when {
            error is java.net.SocketTimeoutException || error is kotlinx.coroutines.TimeoutCancellationException || "timed out" in lower || "timeout" in lower ->
                EngineFailureKind.TIMEOUT
            error is java.io.IOException || SSH_OR_TRANSPORT_AUTH.any { it in lower } ->
                EngineFailureKind.TRANSPORT_LOST
            else -> EngineFailureKind.CATALOG_ERROR
        }
        val message = when (category) {
            EngineFailureKind.TIMEOUT -> "Antigravity timed out on $hostLabel. Check the connection and try again."
            EngineFailureKind.TRANSPORT_LOST -> "Lost connection to $hostLabel while contacting Antigravity."
            else -> error.message ?: "$fallback on $hostLabel."
        }
        return EngineErrorException(category, message, correlationId, error)
    }
}
