/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.app

import dev.androidagent.core.NodeWireEnvelope
import dev.androidagent.core.NodeWireMessage.*
import dev.androidagent.core.SavedAccount
import dev.androidagent.enginecodex.ExternalChatgptTokens
import dev.androidagent.remote.NodeMuxSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeoutOrNull

internal class PhoneCodexAccess(
    private val allowed: (NodeMuxSession) -> Boolean,
    private val read: suspend () -> Pair<SavedAccount, ExternalChatgptTokens>,
    private val name: (NodeMuxSession) -> String = { it.peerIdentity.displayName },
) {
    class Prompt(val name: String, val account: String) {
        val answer = CompletableDeferred<Boolean>()
    }
    val prompt = MutableStateFlow<Prompt?>(null)
    private class Lease(val link: NodeMuxSession, val key: String, val user: String, val account: String, val started: Long)
    private val lease = MutableStateFlow<Lease?>(null)
    val sharing = MutableStateFlow<String?>(null)

    fun stop() {
        prompt.value?.let { if (prompt.compareAndSet(it, null)) it.answer.complete(false) }
        lease.value = null
        sharing.value = null
    }

    fun disconnected(id: String) {
        if (lease.value?.link?.peerIdentity?.deviceId == id) stop()
    }

    suspend fun handle(link: NodeMuxSession, envelope: NodeWireEnvelope) {
        val req = envelope.message as? CodexRequest ?: return
        val result = try { decide(link, req) } catch (_: Exception) { null }
        link.reply(envelope, result ?: CodexReply(false))
    }

    private suspend fun decide(link: NodeMuxSession, req: CodexRequest): CodexReply? {
        if (req.target != link.localIdentity.deviceId || req.lease.length != 36) return null
        if (req.checkOnly) {
            val grant = lease.value ?: return null
            if (grant.link !== link || grant.key != req.lease) return null
            if (req.end || !allowed(link)) {
                stop()
                return CodexReply(false)
            }
            val (user, token) = try { read() } catch (e: Exception) {
                stop()
                throw e
            }
            if (!allowed(link) || user.id != grant.user || token.accountId != grant.account ||
                System.nanoTime() - grant.started >= 900_000_000_000L) {
                stop()
                return null
            }
            return CodexReply(lease.value === grant)
        }
        if (!allowed(link) || lease.value != null) return null
        val (user, before) = read()
        val question = Prompt(name(link).filterNot { it.isISOControl() }.take(60), user.label)
        if (!prompt.compareAndSet(null, question)) return null
        try {
            if (withTimeoutOrNull(60_000) { question.answer.await() } != true) return null
            val (current, token) = read()
            if (current.id != user.id || token.accountId != before.accountId || !allowed(link)) return null
            if (!lease.compareAndSet(null, Lease(link, req.lease, user.id, token.accountId, System.nanoTime()))) return null
            sharing.value = question.name
            if (prompt.value !== question || !allowed(link)) {
                stop()
                return null
            }
            return CodexReply(true, token.accessToken, token.accountId, token.planType)
        } finally {
            prompt.compareAndSet(question, null)
        }
    }
}
