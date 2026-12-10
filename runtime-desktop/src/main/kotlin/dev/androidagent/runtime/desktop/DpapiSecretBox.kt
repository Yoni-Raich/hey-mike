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
package dev.androidagent.runtime.desktop

import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.platform.win32.Win32Exception
import com.sun.jna.platform.win32.WinCrypt
import dev.androidagent.remote.SecretBox
import java.security.GeneralSecurityException

/**
 * Windows DPAPI, current user. What it seals opens only for the same Windows user on the same computer.
 *
 * The sealed form is one version byte, [VERSION], then the DPAPI blob. [purpose] goes to DPAPI as its optional
 * entropy, so a blob sealed for one purpose does not open for another. Windows is never allowed to show a prompt.
 *
 * Failures never carry bytes of the input: only a Windows error (whose text is the system's own message for an
 * error code) is kept as the cause.
 */
class DpapiSecretBox(private val purpose: String = "HeyMike.SecretBox.v1") : SecretBox {
    init {
        if (!EngineProcesses.isWindows) throw UnsupportedOperationException(NO_BOX)
    }

    private val entropy: ByteArray get() = purpose.toByteArray(Charsets.UTF_8)

    override fun seal(plain: ByteArray): ByteArray {
        val blob = try {
            Crypt32Util.cryptProtectData(plain, entropy, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, "", null)
        } catch (error: Win32Exception) {
            throw GeneralSecurityException("The secret could not be sealed", error)
        } catch (error: Exception) {
            throw GeneralSecurityException("The secret could not be sealed")
        } catch (error: LinkageError) {
            throw GeneralSecurityException("The secret could not be sealed")
        }
        return byteArrayOf(VERSION) + blob
    }

    override fun open(sealed: ByteArray): ByteArray {
        if (sealed.isEmpty() || sealed[0] != VERSION) throw GeneralSecurityException(CANNOT_OPEN)
        val blob = sealed.copyOfRange(1, sealed.size)
        return try {
            Crypt32Util.cryptUnprotectData(blob, entropy, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, null)
        } catch (error: Win32Exception) {
            throw GeneralSecurityException(CANNOT_OPEN, error)
        } catch (error: Exception) {
            throw GeneralSecurityException(CANNOT_OPEN)
        } catch (error: LinkageError) {
            throw GeneralSecurityException(CANNOT_OPEN)
        }
    }

    private companion object {
        const val VERSION: Byte = 0x01
        const val CANNOT_OPEN = "The saved secret could not be opened"
    }
}

object SecretBoxes {
    /** The secret box of this system. Throws UnsupportedOperationException("Mike has no secret box for this system yet") when there is none. */
    fun forThisComputer(): SecretBox =
        if (EngineProcesses.isWindows) DpapiSecretBox() else throw UnsupportedOperationException(NO_BOX)
}

private const val NO_BOX = "Mike has no secret box for this system yet"
