/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

/**
 * What a session store lends to every full-sync table: its own connection, one transaction
 * at a time, under the store's lock. The rules live in the classes built on this, so both
 * stores run the same code and two of them can write in one transaction.
 */
interface SyncDatabase {
    interface Sql {
        /** Cells are Long, String, ByteArray or null. */
        fun rows(sql: String, vararg args: String): List<List<Any?>>

        /** How many rows changed. Arguments are Long, String, ByteArray or null. */
        fun change(sql: String, vararg args: Any?): Int

        fun column(sql: String, vararg args: String): List<String> = rows(sql, *args).map { it[0] as String }

        /** For a write that is wrong unless it changes exactly one row. */
        fun execute(sql: String, vararg args: Any?) {
            check(change(sql, *args) == 1) { "Sync write failed" }
        }
    }

    /** Returns only after the commit. A thrown error leaves nothing behind. */
    suspend fun <T> atomic(block: Sql.() -> T): T
}
