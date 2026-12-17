/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.workspace

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import dev.androidagent.core.SyncJoinStore
import dev.androidagent.store.testkit.SyncJoinStoreContract
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LocalSyncJoinStoreTest : SyncJoinStoreContract() {
    private val stores = mutableMapOf<String, LocalSessionStore>()
    private val context: Context get() = RuntimeEnvironment.getApplication()

    override fun open(name: String): SyncJoinStore {
        check(name !in stores)
        val isolated = object : ContextWrapper(context) {
            override fun getDatabasePath(file: String) = context.getDatabasePath("$name-$file")
            override fun openOrCreateDatabase(file: String, mode: Int, factory: SQLiteDatabase.CursorFactory?,
                                              handler: DatabaseErrorHandler?) =
                context.openOrCreateDatabase("$name-$file", mode, factory, handler)
        }
        return LocalSessionStore(isolated).also { stores[name] = it }.joins
    }

    override fun close(name: String) { stores.remove(name)?.close() }

    override fun execute(name: String, sql: String) {
        val path = context.getDatabasePath("$name-sessions.db").path
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL(sql) }
    }
}
