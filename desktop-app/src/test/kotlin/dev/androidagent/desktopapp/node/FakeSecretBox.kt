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

package dev.androidagent.desktopapp.node

import dev.androidagent.remote.SecretBox
import java.io.IOException

/** Seals by a fixed byte mask behind a marker; [failing] makes [open] throw, as DPAPI does when it cannot open. */
class FakeSecretBox(@Volatile var failing: Boolean = false) : SecretBox {
    override fun seal(plain: ByteArray): ByteArray = MARK + plain.map { (it.toInt() xor MASK).toByte() }

    override fun open(sealed: ByteArray): ByteArray {
        if (failing) throw IOException("The box cannot open this now.")
        require(sealed.size >= MARK.size && sealed.copyOfRange(0, MARK.size).contentEquals(MARK)) { "Not sealed by this box" }
        return sealed.copyOfRange(MARK.size, sealed.size).map { (it.toInt() xor MASK).toByte() }.toByteArray()
    }

    private companion object {
        val MARK = "fake-box:".toByteArray()
        const val MASK = 0x5A
    }
}
