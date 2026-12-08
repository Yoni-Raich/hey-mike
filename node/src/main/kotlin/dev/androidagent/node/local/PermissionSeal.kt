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

package dev.androidagent.node.local

import dev.androidagent.node.PermissionLevel
import dev.androidagent.remote.SecretBox
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * A chat's permission level as a value only this node can make:
 * `v1.<LEVEL>.<base64url(HMAC-SHA256(key, "<chatId>|<LEVEL>"))>`, with no padding.
 *
 * The key is 32 random bytes, kept in [keyFile] sealed by the platform's [secrets], so a file
 * written by hand, or copied from another chat, does not verify. A value that does not verify,
 * for any reason, reads [PermissionLevel.ASK]: the safe level is what a mistake gives. The
 * node's default level is signed the same way with `"default"` as the chat id.
 *
 * What it does not stop: a value this node signed for a chat, saved again later over a newer
 * one of the same chat (a backup put back). It holds no counter; the store keeps one value per
 * chat and the node writes the new one on every change.
 */
class PermissionSeal(private val keyFile: File, private val secrets: SecretBox) {
    /** The key file was there and could not be opened. A new key was made; every saved level reads ASK. */
    val keyWasLost: Boolean
    private val key: ByteArray

    init {
        var lost = false
        val opened = if (keyFile.exists()) {
            runCatching { secrets.open(keyFile.readBytes()) }.getOrNull()?.takeIf { it.size == KEY_BYTES }.also { lost = it == null }
        } else {
            null
        }
        key = opened ?: ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it); save(it) }
        keyWasLost = lost
    }

    fun sign(chatId: String, level: PermissionLevel): String {
        // UNKNOWN is never a level a chat holds: what it means here is the safe one.
        val name = if (level == PermissionLevel.FULL) PermissionLevel.FULL.name else PermissionLevel.ASK.name
        return "$VERSION.$name.${mac(chatId, name)}"
    }

    fun read(chatId: String, signed: String?): PermissionLevel {
        val parts = signed?.split('.') ?: return PermissionLevel.ASK
        if (parts.size != 3 || parts[0] != VERSION) return PermissionLevel.ASK
        val level = when (parts[1]) {
            PermissionLevel.FULL.name -> PermissionLevel.FULL
            PermissionLevel.ASK.name -> PermissionLevel.ASK
            else -> return PermissionLevel.ASK
        }
        // In the same time wherever the two differ, so the time to refuse says nothing of the key.
        val valid = MessageDigest.isEqual(mac(chatId, level.name).toByteArray(Charsets.US_ASCII), parts[2].toByteArray(Charsets.UTF_8))
        return if (valid) level else PermissionLevel.ASK
    }

    private fun mac(chatId: String, level: String): String {
        val hmac = Mac.getInstance(ALGORITHM)
        hmac.init(SecretKeySpec(key, ALGORITHM))
        val digest = hmac.doFinal("$chatId|$level".toByteArray(Charsets.UTF_8))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    /** Written whole through a file beside it and a move, so a crash leaves the old key or the new one. */
    private fun save(key: ByteArray) {
        val folder = keyFile.absoluteFile.parentFile
        folder.mkdirs()
        val temporary = File.createTempFile("permission", ".tmp", folder)
        try {
            temporary.writeBytes(secrets.seal(key))
            try {
                Files.move(temporary.toPath(), keyFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), keyFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temporary.delete()
        }
    }

    private companion object {
        const val VERSION = "v1"
        const val ALGORITHM = "HmacSHA256"
        const val KEY_BYTES = 32
    }
}
