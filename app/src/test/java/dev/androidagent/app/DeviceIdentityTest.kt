/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID

class DeviceIdentityTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun persistsValidUuidIndependentlyAcrossReads() {
        val dir = tmp.newFolder("phone-id")
        val first = DeviceIdentity.of(dir)
        assertEquals(36, first.length)
        assertEquals(first, UUID.fromString(first).toString())
        assertEquals(first, DeviceIdentity.of(dir))

        // Corrupt file is replaced cleanly with a fresh valid UUID.
        File(dir, "node-id").writeText("not-a-uuid")
        val repaired = DeviceIdentity.of(dir)
        assertNotEquals(first, repaired)
        assertTrue(repaired.length == 36)
        assertEquals(repaired, DeviceIdentity.of(dir))
    }
}
