/* Copyright (C) 2025-2026 Yoni Raich. SPDX-License-Identifier: AGPL-3.0-only */
package dev.androidagent.app

import dev.androidagent.core.AccountStatus
import dev.androidagent.core.CodexAccountVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Called with the account files locked and the old engine stopped, for both manual and automatic switches. */
internal suspend fun switchAndVerify(
    vault: CodexAccountVault,
    id: String,
    readAccount: suspend () -> AccountStatus,
    stopEngine: suspend () -> Unit,
): AccountStatus {
    val previous = withContext(Dispatchers.IO) { vault.state().activeId }
    var installed = false
    try {
        val target = withContext(Dispatchers.IO) { vault.activate(id).also { installed = true } }
        val status = readAccount()
        check(status.signedIn) { "Codex could not sign in to ${target.label}. Sign in again." }
        // The vault recovers unnamed slots as "Saved sign-in N" after a damaged index.
        if ('@' in target.label) {
            check(target.label.equals(status.label.trim(), ignoreCase = true)) {
                "Codex reported a different account. Could not switch to ${target.label}."
            }
        }
        return status
    } catch (failure: Exception) {
        if (installed && previous != id) {
            // Never leave queued turns on the unverified account, even if the screen closed.
            withContext(NonCancellable) {
                stopEngine()
                withContext(Dispatchers.IO) {
                    if (previous == null) vault.detach() else vault.activate(previous)
                }
            }
        }
        throw failure
    }
}
