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

import com.flyfishxu.kadb.cert.KadbCert
import org.junit.Assert.assertTrue
import org.junit.Test

class AdbIdentityTest {
    /** Runs on the BouncyCastle version the APK ships, which refuses Kadb's default subject. */
    @Test fun aFirstPairingCanCreateAnIdentityThatLoadsBack() {
        val (certificate, privateKey) = AdbIdentity.generate()

        assertTrue(certificate.decodeToString().contains("BEGIN CERTIFICATE"))
        assertTrue(privateKey.decodeToString().contains("BEGIN PRIVATE KEY"))
        // What the next app start does with the stored files.
        KadbCert.set(certificate, privateKey)
    }
}
