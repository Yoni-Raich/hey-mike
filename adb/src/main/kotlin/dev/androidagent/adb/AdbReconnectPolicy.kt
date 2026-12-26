/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 *
 * This file is part of Hey Mike, which is dual-licensed. You may use it under
 * the terms of the GNU Affero General Public License, version 3, as published
 * by the Free Software Foundation, or under a commercial license from the
 * copyright holder. See LICENSE, LICENSE-COMMERCIAL.md and NOTICE.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License
 * for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package dev.androidagent.adb

import dev.androidagent.core.AdbEndpoint

/** Pure decisions used by the lifecycle reconnect loop. */
object AdbReconnectPolicy {
    const val MAX_BACKOFF_MS = 10_000L

    /** Prefer the last known connect port, then an advertised connect service. */
    fun preferredConnectPort(savedPort: Int?, endpoints: List<AdbEndpoint>): Int? {
        if (savedPort != null && AdbServiceDiscovery.isValidAdbPort(savedPort)) return savedPort
        return endpoints.firstOrNull { !it.pairing && AdbServiceDiscovery.isValidAdbPort(it.port) }?.port
    }

    /** Pick a newly advertised connect endpoint after a stored port failed. */
    fun fallbackConnectPort(failedPort: Int?, endpoints: List<AdbEndpoint>): Int? =
        endpoints.firstOrNull {
            !it.pairing && it.port != failedPort && AdbServiceDiscovery.isValidAdbPort(it.port)
        }?.port

    fun retryDelayMs(attempt: Int): Long {
        val exponent = attempt.coerceIn(0, 5)
        return (500L shl exponent).coerceAtMost(MAX_BACKOFF_MS)
    }

    fun noServiceMessage(wirelessDebuggingEnabled: Boolean?): String = when (wirelessDebuggingEnabled) {
        false -> "Wireless Debugging is off"
        true -> "Wireless Debugging is on; waiting for the ADB service"
        null -> "Wireless Debugging status unavailable; waiting for the ADB service"
    }

    /**
     * How long to wait before trying a pairing adbd has refused again. It will
     * not start working by itself, so this is slow: the retry only covers a
     * refusal that was not what it looked like. A new pairing or the switch
     * being turned on wakes the loop sooner.
     */
    const val REJECTED_RETRY_MS = 5 * 60_000L

    /**
     * Shown when adbd refuses Mike's key. The hint names the Developer options
     * switch (Android 11+) that stops the 7-day revocation, so the user can
     * keep the next pairing for good.
     */
    const val PAIRING_REJECTED_MESSAGE =
        "Android no longer trusts this pairing. It drops pairings after 7 days without a connection. " +
            "Pair again. To keep the pairing, turn on Developer options > Disable adb authorization timeout."

    /** An operation whose connection closed under it. It may have ended on the phone, so check before a retry. */
    const val DROPPED_MESSAGE =
        "The Wireless ADB connection closed before the work ended. Mike connects again by itself. " +
            "Check whether the work was done before trying again."

    private val REJECTION_WORDS = listOf(
        "certificate_unknown", "certificate_required", "unknown_ca", "access_denied",
        "bad_certificate", "certificate_verify_failed", "certificate verify failed",
    )

    /**
     * True when adbd refused Mike's key during the TLS handshake, as opposed to
     * the port being closed or slow. Kadb maps the alerts it recognises to
     * [AdbPairAuthException]; the rest are read off the message chain.
     */
    fun isPairingRejected(error: Throwable): Boolean =
        generateSequence(error) { it.cause }.take(8).any { cause ->
            cause is com.flyfishxu.kadb.exception.AdbPairAuthException ||
                cause is com.flyfishxu.kadb.exception.AdbAuthException ||
                cause.message.orEmpty().lowercase().let { text -> REJECTION_WORDS.any { text.contains(it) } }
        }
}
