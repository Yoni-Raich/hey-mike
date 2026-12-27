/* Copyright (C) 2025-2026 Yoni Raich. SPDX-License-Identifier: AGPL-3.0-only */
package dev.androidagent.app

import dev.androidagent.core.AccountStatus
import dev.androidagent.core.CodexAccountVault
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SavedAccountSwitchTest {
    @get:Rule val temp = TemporaryFolder()
    private val home by lazy { temp.newFolder("fake") }
    private val live get() = File(home, CodexAccountVault.AUTH_FILE)
    private val vault by lazy { CodexAccountVault(home, temp.newFolder("saved")) }
    private lateinit var a: String
    private lateinit var b: String

    @Before fun twoAccounts() {
        live.writeText("second")
        b = vault.captureActive("b@example.com")!!.id
        vault.detach()
        live.writeText("first")
        a = vault.captureActive("a@example.com")!!.id
        live.writeText("first-refreshed")
    }

    @Test fun matchingAccountIsKept() = runBlocking {
        val actual = switchAndVerify(vault, b, {
            assertEquals("second", live.readText())
            AccountStatus(true, "B@example.com")
        }, { fail("No rollback expected") })
        assertTrue(actual.signedIn)
        assertEquals(b, vault.state().activeId)
        vault.activate(a)
        assertEquals("first-refreshed", live.readText())
    }

    @Test fun signedOutRestoresPrevious() = reject { AccountStatus(false, "Sign in") }
    @Test fun wrongEmailRestoresPrevious() = reject { AccountStatus(true, "a@example.com") }
    @Test fun failedReadRestoresPrevious() = reject { error("Read failed") }
    @Test fun cancellationRestoresPrevious() = reject { throw CancellationException("Cancelled") }

    private fun reject(read: () -> AccountStatus) = runBlocking {
        var stopped = false
        val result = runCatching {
            switchAndVerify(vault, b, {
                live.writeText("second-refreshed")
                read()
            }, {
                assertEquals("second-refreshed", live.readText())
                stopped = true
            })
        }
        assertTrue(result.isFailure)
        assertTrue(stopped)
        assertEquals(a, vault.state().activeId)
        assertEquals("first-refreshed", live.readText())
        vault.activate(b)
        assertEquals("second-refreshed", live.readText())
    }

    @Test fun signedOutBeforeAttemptStaysSignedOutOnFailure() = runBlocking {
        vault.detach()
        val result = runCatching { switchAndVerify(vault, b, { AccountStatus(false, "Sign in") }, {}) }
        assertTrue(result.isFailure)
        assertNull(vault.state().activeId)
        assertFalse(live.exists())
        vault.activate(b)
        assertEquals("second", live.readText())
    }
}
