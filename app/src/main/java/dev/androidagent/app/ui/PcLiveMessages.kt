/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.app.ui

import dev.androidagent.core.ChatMessage
import dev.androidagent.remote.RemoteChatView

/**
 * What the computer already has of the open chat and chat sync has not brought yet, with the reply it is
 * writing now. Drawn under [stored], never saved: chat sync brings the same messages under the same ids,
 * and each one leaves this list as it arrives.
 */
internal fun pcLiveMessages(stored: List<ChatMessage>, view: RemoteChatView?, chatId: String?): List<ChatMessage> {
    if (view == null || chatId == null || view.chatId != chatId) return emptyList()
    val here = stored.mapTo(HashSet()) { it.id }
    val said = view.messages.filter { (it.role == "user" || it.role == "assistant") && it.text.isNotBlank() }
    // Only what follows the last message both have: an older one missing here was left out on purpose.
    val fresh = said.drop(said.indexOfLast { it.id in here } + 1).map { ChatMessage(it.id, chatId, it.role, it.text, it.createdAt) }
    val writing = view.streamingText?.takeIf { view.active && it.isNotBlank() }
        ?.let { ChatMessage("pc-live-$chatId", chatId, "assistant", it, System.currentTimeMillis(), "streaming") }
    return fresh + listOfNotNull(writing)
}
