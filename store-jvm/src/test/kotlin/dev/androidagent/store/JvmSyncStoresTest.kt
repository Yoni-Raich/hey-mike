/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.store

import dev.androidagent.store.testkit.SyncLedgerContract
import dev.androidagent.store.testkit.SyncLegacyLinksContract
import dev.androidagent.store.testkit.SyncRosterStoreContract
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.sql.DriverManager

/** The databases of the desktop, one folder per device. */
class JvmSyncDatabases(private val root: () -> File) {
    private val stores = mutableMapOf<String, JvmSessionStore>()

    fun store(name: String) = stores.getOrPut(name) { JvmSessionStore(File(root(), name)) }
    fun open(name: String) = store(name).sync
    fun close(name: String) { stores.remove(name)?.close() }
    fun execute(name: String, sql: String) {
        DriverManager.getConnection("jdbc:sqlite:" + File(root(), "$name/mike.db").path).use { db ->
            db.createStatement().use { it.execute(sql) }
        }
    }
}

class JvmSyncRosterStoreTest : SyncRosterStoreContract() {
    @get:Rule val root = TemporaryFolder()
    private val databases = JvmSyncDatabases { root.root }
    override fun openDatabase(name: String) = databases.open(name)
    override fun closeDatabase(name: String) = databases.close(name)
    override fun execute(name: String, sql: String) = databases.execute(name, sql)
}

class JvmSyncLegacyLinksTest : SyncLegacyLinksContract() {
    @get:Rule val root = TemporaryFolder()
    private val databases = JvmSyncDatabases { root.root }
    override fun link(name: String) = databases.store(name)
    override fun openDatabase(name: String) = databases.open(name)
    override fun closeDatabase(name: String) = databases.close(name)
    override fun execute(name: String, sql: String) = databases.execute(name, sql)
}

class JvmSyncLedgerTest : SyncLedgerContract() {
    @get:Rule val root = TemporaryFolder()
    private val databases = JvmSyncDatabases { root.root }
    override fun openDatabase(name: String) = databases.open(name)
    override fun closeDatabase(name: String) = databases.close(name)
    override fun execute(name: String, sql: String) = databases.execute(name, sql)
}
