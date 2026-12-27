/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.store

import dev.androidagent.core.SyncJoinStore
import dev.androidagent.store.testkit.SyncJoinStoreContract
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.sql.DriverManager

class JvmSyncJoinStoreTest : SyncJoinStoreContract() {
    @get:Rule val root = TemporaryFolder()
    private val stores = mutableMapOf<String, JvmSessionStore>()

    override fun open(name: String): SyncJoinStore {
        check(name !in stores)
        return JvmSessionStore(File(root.root, name)).also { stores[name] = it }.joins
    }

    override fun close(name: String) { stores.remove(name)?.close() }

    override fun execute(name: String, sql: String) {
        DriverManager.getConnection("jdbc:sqlite:" + File(root.root, "$name/mike.db").path).use { db ->
            db.createStatement().use { it.execute(sql) }
        }
    }
}
