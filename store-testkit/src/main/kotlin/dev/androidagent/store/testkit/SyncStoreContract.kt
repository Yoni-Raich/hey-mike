/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.store.testkit

import dev.androidagent.core.JoinIdentity
import dev.androidagent.core.SyncDatabase
import org.junit.After
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.UUID

/** The real databases of several devices, for the shared rules of full sync. Closing one keeps its file. */
abstract class SyncStoreContract {
    protected abstract fun openDatabase(name: String): SyncDatabase
    protected abstract fun closeDatabase(name: String)
    /** Outside the store, as damage or another version would do it. */
    protected abstract fun execute(name: String, sql: String)

    private val open = mutableSetOf<String>()

    protected fun open(name: String): SyncDatabase { open += name; return openDatabase(name) }
    protected fun close(name: String) { if (open.remove(name)) closeDatabase(name) }

    @After fun release() = open.toList().forEach(::close)

    protected fun id() = UUID.randomUUID().toString()
    private val generator = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
    protected fun keys() = generator.generateKeyPair()

    /** A device of the library with its private key. */
    protected inner class Device(val device: String = id(), private val pair: java.security.KeyPair = keys()) {
        val member = JoinIdentity.Member(device, id(), id(), JoinIdentity.publicKey(pair.public))
        val key: java.security.PrivateKey get() = pair.private
        /** The same installation, admitted again. */
        fun again() = Device(device, pair)
    }

    /** Stands for a crash: everything in the block is undone. */
    protected class Crash : RuntimeException()

    protected fun crashing(db: SyncDatabase) = object : SyncDatabase {
        override suspend fun <T> atomic(block: SyncDatabase.Sql.() -> T): T = db.atomic { block(); throw Crash() }
    }
}
