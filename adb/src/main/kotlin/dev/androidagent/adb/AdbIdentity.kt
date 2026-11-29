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

/** Creates the key and certificate Mike pairs with. */
internal object AdbIdentity {
    /**
     * Kadb 1.3.0 defaults the certificate's country to "Kadb". BouncyCastle
     * 1.86, which the APK ships, accepts only two letters there and throws, so
     * no new phone could pair. adbd checks the key, never this name.
     */
    fun generate(): Pair<ByteArray, ByteArray> = KadbCert.get(c = COUNTRY)

    private const val COUNTRY = "US"
}
