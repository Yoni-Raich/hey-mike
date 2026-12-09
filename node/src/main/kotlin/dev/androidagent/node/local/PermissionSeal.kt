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
 * `v1.<LEVEL>.<base64url(HMAC-SHA256(key, input))>`, with no padding. The input names what the
 * level is for, so a value made for one thing never verifies for another:
 * - a chat: `chat:<chatId>|<LEVEL>` ([sign], [read]);
 * - the node's default level for new chats: `default|<LEVEL>` ([signDefault], [readDefault]).
 * The two never meet: a chat's input starts with `chat:`, the default's with `default|`. So a
 * default FULL copied into the meta of a chat whose id is `default` reads ASK. Within chats the
 * id cannot shift into the level, because the level is the last segment and has no `|`.
 *
 * The key is 32 random bytes, kept in [keyFile] sealed by the platform's [secrets], so a file
 * written by hand, or copied from another chat, does not verify. A value that does not verify,
 * for any reason, reads [PermissionLevel.ASK]: the safe level is what a mistake gives.
 *
 * A key file that is there but does not open (the box fails, the file is unreadable, or it opens
 * to the wrong size) is not replaced on its own: the box may only be failing for a moment, and a
 * new key would turn every saved level into ASK for good. In that run [keyWasLost] is true, every
 * value reads ASK and [sign] gives values that read ASK. When the box works again at a later
 * start, the old values verify again. A new key is made when no key file exists, and by
 * [replaceLostKey], which the node calls only when the user sets a chat's level in a run whose key
 * was lost: that explicit choice is worth more than the old values, which then read ASK for good.
 *
 * What it does not stop: a value this node signed for a chat, saved again later over a newer
 * one of the same chat (a backup put back). It holds no counter; the store keeps one value per
 * chat and the node writes the new one on every change.
 */
class PermissionSeal(private val keyFile: File, private val secrets: SecretBox) {
    /**
     * The key file is there and could not be opened in this run. Every level reads ASK and
     * nothing new can be signed FULL until a later start opens it or [replaceLostKey] makes a new
     * one. The node tells the user once.
     */
    val keyWasLost: Boolean get() = key == null

    /** Set once at start, and again only by [replaceLostKey]. */
    @Volatile
    private var key: ByteArray? = if (keyFile.exists()) {
        runCatching { secrets.open(keyFile.readBytes()) }.getOrNull()?.takeIf { it.size == KEY_BYTES }
    } else {
        newKey().also(::save)
    }

    /**
     * When the key was lost ([keyWasLost]): make a new one and save it sealed in place of the
     * file that did not open. Every value signed before, by either key, then reads ASK. Does
     * nothing and answers false when the key is readable. Throws when the new key cannot be
     * saved; the old file and the lost state are then kept.
     */
    @Synchronized
    fun replaceLostKey(): Boolean {
        if (key != null) return false
        val fresh = newKey()
        save(fresh)
        key = fresh
        return true
    }

    private fun newKey(): ByteArray = ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }

    /** The value of [level] for the chat [chatId]. UNKNOWN is signed as ASK; with no key, every value reads ASK. */
    fun sign(chatId: String, level: PermissionLevel): String = signed(CHAT_PREFIX + chatId, level)

    /** The level [signed] holds for the chat [chatId]; ASK unless it verifies. */
    fun read(chatId: String, signed: String?): PermissionLevel = verified(CHAT_PREFIX + chatId, signed)

    /** The value of the node's default [level] for new chats. */
    fun signDefault(level: PermissionLevel): String = signed(DEFAULT_SUBJECT, level)

    /** The default level [signed] holds; ASK unless it verifies. */
    fun readDefault(signed: String?): PermissionLevel = verified(DEFAULT_SUBJECT, signed)

    private fun signed(subject: String, level: PermissionLevel): String {
        // UNKNOWN is never a level a chat holds: what it means here is the safe one.
        val name = if (level == PermissionLevel.FULL) PermissionLevel.FULL.name else PermissionLevel.ASK.name
        val mac = mac(subject, name) ?: return "$VERSION.${PermissionLevel.ASK.name}.$NO_KEY"
        return "$VERSION.$name.$mac"
    }

    private fun verified(subject: String, signed: String?): PermissionLevel {
        val parts = signed?.split('.') ?: return PermissionLevel.ASK
        if (parts.size != 3 || parts[0] != VERSION) return PermissionLevel.ASK
        val level = when (parts[1]) {
            PermissionLevel.FULL.name -> PermissionLevel.FULL
            PermissionLevel.ASK.name -> PermissionLevel.ASK
            else -> return PermissionLevel.ASK
        }
        val expected = mac(subject, level.name) ?: return PermissionLevel.ASK
        // In the same time wherever the two differ, so the time to refuse says nothing of the key.
        val valid = MessageDigest.isEqual(expected.toByteArray(Charsets.US_ASCII), parts[2].toByteArray(Charsets.UTF_8))
        return if (valid) level else PermissionLevel.ASK
    }

    private fun mac(subject: String, level: String): String? {
        val key = key ?: return null
        val hmac = Mac.getInstance(ALGORITHM)
        hmac.init(SecretKeySpec(key, ALGORITHM))
        val digest = hmac.doFinal("$subject|$level".toByteArray(Charsets.UTF_8))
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
        const val CHAT_PREFIX = "chat:"
        const val DEFAULT_SUBJECT = "default"

        /** Not base64url of 32 bytes, so it never verifies. */
        const val NO_KEY = "no-key"
    }
}
