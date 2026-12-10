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
package dev.androidagent.desktopapp.windows

import java.util.Locale

/**
 * A [UserRegistry] in memory. Key and value names ignore letter case, as Windows' do. [failing] makes every call
 * throw, as a registry that cannot be read would. [writes] records every write and delete, in order.
 */
class MemoryRegistry : UserRegistry {
    private val values = LinkedHashMap<String, Pair<String, Any>>()
    val writes = mutableListOf<String>()

    @Volatile
    var failing = false

    private fun id(key: String, name: String) = key.lowercase(Locale.ROOT) + "\u0000" + name.lowercase(Locale.ROOT)

    private fun check() {
        if (failing) throw IllegalStateException("registry not readable")
    }

    fun putInt(key: String, name: String, value: Int) {
        values[id(key, name)] = name to value
    }

    fun putString(key: String, name: String, value: String) {
        values[id(key, name)] = name to value
    }

    fun remove(key: String, name: String) {
        values.remove(id(key, name))
    }

    /** The value names under [key], as they were written. */
    fun names(key: String): List<String> {
        val prefix = key.lowercase(Locale.ROOT) + "\u0000"
        return values.filterKeys { it.startsWith(prefix) }.values.map { it.first }
    }

    fun raw(key: String, name: String): Any? = values[id(key, name)]?.second

    override fun readInt(key: String, name: String): Int? {
        check()
        return values[id(key, name)]?.second as? Int
    }

    override fun readString(key: String, name: String): String? {
        check()
        return values[id(key, name)]?.second as? String
    }

    override fun writeString(key: String, name: String, value: String) {
        check()
        writes += "write $key $name"
        values[id(key, name)] = name to value
    }

    override fun delete(key: String, name: String) {
        check()
        writes += "delete $key $name"
        values.remove(id(key, name))
    }
}
