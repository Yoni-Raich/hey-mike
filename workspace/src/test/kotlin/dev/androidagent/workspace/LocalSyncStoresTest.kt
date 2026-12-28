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
import dev.androidagent.store.testkit.SyncLedgerContract
import dev.androidagent.store.testkit.SyncLegacyLinksContract
import dev.androidagent.store.testkit.SyncRosterStoreContract
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** The databases of the phone app, one file per device. */
class LocalSyncDatabases {
    private val stores = mutableMapOf<String, LocalSessionStore>()
    private val context: Context get() = RuntimeEnvironment.getApplication()

    fun open(name: String) = store(name).sync
    fun store(name: String) = stores.getOrPut(name) {
        LocalSessionStore(object : ContextWrapper(context) {
            override fun getDatabasePath(file: String) = context.getDatabasePath("$name-$file")
            override fun openOrCreateDatabase(file: String, mode: Int, factory: SQLiteDatabase.CursorFactory?,
                                              handler: DatabaseErrorHandler?) =
                context.openOrCreateDatabase("$name-$file", mode, factory, handler)
        })
    }
    fun close(name: String) { stores.remove(name)?.close() }
    fun execute(name: String, sql: String) {
        val path = context.getDatabasePath("$name-sessions.db").path
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL(sql) }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LocalSyncRosterStoreTest : SyncRosterStoreContract() {
    private val databases = LocalSyncDatabases()
    override fun openDatabase(name: String) = databases.open(name)
    override fun closeDatabase(name: String) = databases.close(name)
    override fun execute(name: String, sql: String) = databases.execute(name, sql)
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LocalSyncLegacyLinksTest : SyncLegacyLinksContract() {
    private val databases = LocalSyncDatabases()
    override fun link(name: String) = databases.store(name)
    override fun openDatabase(name: String) = databases.open(name)
    override fun closeDatabase(name: String) = databases.close(name)
    override fun execute(name: String, sql: String) = databases.execute(name, sql)
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LocalSyncLedgerTest : SyncLedgerContract() {
    private val databases = LocalSyncDatabases()
    override fun openDatabase(name: String) = databases.open(name)
    override fun closeDatabase(name: String) = databases.close(name)
    override fun execute(name: String, sql: String) = databases.execute(name, sql)
}
