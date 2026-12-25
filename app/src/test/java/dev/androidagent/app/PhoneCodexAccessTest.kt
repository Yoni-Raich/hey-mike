/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.app

import dev.androidagent.core.*
import dev.androidagent.core.NodeWireMessage.*
import dev.androidagent.enginecodex.ExternalChatgptTokens
import dev.androidagent.remote.NodeMuxSession
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class PhoneCodexAccessTest {
    @Test fun consentAndRevocation() = runBlocking {
        val allowed = java.util.concurrent.atomic.AtomicBoolean(false)
        val user = java.util.concurrent.atomic.AtomicReference("one")
        val problems = java.util.concurrent.CopyOnWriteArrayList<Throwable>()
        val access = PhoneCodexAccess({ allowed.get() }, onProblem = { problems += it }, read = {
            check(user.get() != "broken") { "no sign-in" }
            SavedAccount(user.get(), "Test", 0) to ExternalChatgptTokens("dummy-secret", user.get())
        })
        val phone = PeerIdentity("phone", "Phone", PeerDeviceKind.PHONE, "test")
        val pc = PeerIdentity("pc", "PC", PeerDeviceKind.DESKTOP, "test")
        fun link(s: Socket, local: PeerIdentity, peer: PeerIdentity) = NodeMuxSession(
            local, peer, PeerRouteKind.DIRECT, true, true, emptySet(), emptySet(),
            DataInputStream(s.getInputStream()), DataOutputStream(s.getOutputStream()), s,
            onMessage = access::handle,
        ).start()
        ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { server ->
            link(Socket(server.inetAddress, server.localPort), pc, phone).use { client ->
                link(server.accept(), phone, pc).use {
                    val key = UUID.randomUUID().toString()
                    suspend fun request(check: Boolean = false) =
                        client.request(CodexRequest("phone", key, check), timeoutMs = 5000) as CodexReply
                    suspend fun answer(yes: Boolean, before: () -> Unit = {}): CodexReply = coroutineScope {
                        val pending = async { request() }
                        val prompt = withTimeout(3000) { access.prompt.filterNotNull().first() }
                        before()
                        prompt.answer.complete(yes)
                        pending.await()
                    }
                    assertTrue(request().reason.contains("unlocked phone"))
                    allowed.set(true)
                    assertFalse(request(true).allowed)
                    assertEquals("The request was declined on the phone.", answer(false).reason)
                    user.set("broken")
                    assertTrue(request().reason.contains("sign in to Codex"))
                    assertEquals("no sign-in", problems.single().message)
                    user.set("one")
                    assertFalse(answer(true) { access.stop() }.allowed)
                    assertFalse(answer(true) { allowed.set(false) }.allowed)
                    allowed.set(true)
                    assertFalse(answer(true) { user.set("two") }.allowed)
                    val tokens = answer(true)
                    assertEquals("dummy-secret", tokens.access)
                    assertFalse(tokens.toString().contains("dummy-secret"))
                    assertEquals(CodexReply(true), request(true))
                    access.stop()
                    assertFalse(request(true).allowed)
                    assertTrue(answer(true).allowed)
                    user.set("three")
                    assertFalse(request(true).allowed)
                    user.set("two")
                    assertFalse(request(true).allowed)
                }
            }
        }
    }
}
