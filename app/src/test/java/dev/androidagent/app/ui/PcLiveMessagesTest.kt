/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.app.ui

import dev.androidagent.core.ChatMessage
import dev.androidagent.core.EngineKind
import dev.androidagent.core.NodeChatMessageWire
import dev.androidagent.remote.RemoteChatView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the phone draws of a chat that runs on the computer, before chat sync has brought it. */
class PcLiveMessagesTest {
    private fun message(id: String, role: String, text: String) = ChatMessage(id, "chat", role, text, 1L)
    private fun view(messages: List<ChatMessage>, writing: String? = null, status: String = "WORKING", chat: String = "chat") = RemoteChatView(
        hostDeviceId = "pc", hostDisplayName = "Studio", chatId = chat, title = "Chat", engine = EngineKind.CODEX, runId = "run", runStatus = status,
        messages = messages.map { NodeChatMessageWire(id = it.id, role = it.role, text = it.text, createdAt = it.createdAt) }, streamingText = writing,
    )
    private val old = message("u0", "user", "Earlier")
    private val asked = message("u1", "user", "Fix it")
    private val said = message("a1", "assistant", "Looking")

    @Test fun whatTheComputerHasBeyondThePhoneFollowsWithTheReplyBeingWritten() {
        val live = pcLiveMessages(listOf(old), view(listOf(old, asked, said), "Now the"), "chat")
        assertEquals(listOf("u1", "a1", "pc-live-chat"), live.map { it.id })
        assertEquals("streaming", live.last().state)
    }

    @Test fun aMessageLeavesAsChatSyncBringsIt() {
        assertTrue(pcLiveMessages(listOf(old, asked, said), view(listOf(old, asked, said)), "chat").isEmpty())
    }

    @Test fun aMessageMissingHereBeforeTheLastSharedOneStaysOut() {
        assertTrue(pcLiveMessages(listOf(asked), view(listOf(old, asked)), "chat").isEmpty())
    }

    @Test fun toolsAndAnotherChatAreNotDrawn() {
        assertTrue(pcLiveMessages(emptyList(), view(listOf(message("t", "tool", "ls"))), "chat").isEmpty())
        assertTrue(pcLiveMessages(emptyList(), view(listOf(asked), "x", chat = "other"), "chat").isEmpty())
    }

    @Test fun textLeftOverAfterTheRunIsNotDrawnAsWriting() {
        assertTrue(pcLiveMessages(listOf(asked), view(listOf(asked), "half a", status = "DONE"), "chat").isEmpty())
    }
}
