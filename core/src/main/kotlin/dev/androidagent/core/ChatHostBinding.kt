/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File

/** Explicit home-host binding for one live chat. Never guessed by title or computer name. */
@Serializable
data class ChatHostBinding(
    val chatId: String,
    val homeNodeId: String,
    val homeDisplayName: String,
    val projectPath: String? = null,
    val route: PeerRouteKind = PeerRouteKind.DIRECT,
    val boundAtMs: Long = 0L,
)

@Serializable
private data class ChatHostBindingsFile(
    val bindings: List<ChatHostBinding> = emptyList(),
)

/** Result of resolving which node owns a chat before sending a turn. */
sealed interface ChatHostResolution {
    data class Local(val localDeviceId: String) : ChatHostResolution
    data class Remote(val binding: ChatHostBinding) : ChatHostResolution
    /**
     * Copied history exists without an explicit reachable home binding.
     * Show history and offer an explicit new local continuation; never guess a host.
     */
    data class UnknownHome(val chatId: String, val reason: String) : ChatHostResolution
}

/**
 * Durable store of explicit per-chat host bindings. Preserved across local live-channel
 * rollback so disabling live links never loses which host owns a chat.
 */
class ChatHostBindingStore(
    private val file: File,
    val localDeviceId: String,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    private val mutableBindings = MutableStateFlow<Map<String, ChatHostBinding>>(emptyMap())
    val bindings: StateFlow<Map<String, ChatHostBinding>> = mutableBindings.asStateFlow()

    init {
        loadFromDisk()
    }

    fun bindingOf(chatId: String): ChatHostBinding? = mutableBindings.value[chatId]

    fun bind(
        chatId: String,
        homeNodeId: String,
        homeDisplayName: String,
        projectPath: String? = null,
        route: PeerRouteKind = PeerRouteKind.DIRECT,
    ): ChatHostBinding = synchronized(lock) {
        val next = ChatHostBinding(
            chatId = chatId,
            homeNodeId = homeNodeId,
            homeDisplayName = homeDisplayName,
            projectPath = projectPath,
            route = route,
            boundAtMs = clock(),
        )
        val updated = mutableBindings.value + (chatId to next)
        persistToDisk(updated)
        mutableBindings.value = updated
        next
    }

    fun resolve(
        chatId: String,
        knownRemoteDeviceIds: Set<String>,
        isSyncedHistoryOnly: Boolean = false,
    ): ChatHostResolution {
        val bound = mutableBindings.value[chatId]
        if (bound != null) {
            if (bound.homeNodeId == localDeviceId) return ChatHostResolution.Local(localDeviceId)
            return if (bound.homeNodeId in knownRemoteDeviceIds) {
                ChatHostResolution.Remote(bound)
            } else {
                ChatHostResolution.UnknownHome(
                    chatId = chatId,
                    reason = "Home device ${bound.homeDisplayName} is not paired. View history or start a new local continuation.",
                )
            }
        }
        if (isSyncedHistoryOnly) {
            return ChatHostResolution.UnknownHome(
                chatId = chatId,
                reason = "Synced history only; original host is unknown. Start a new local continuation to continue here.",
            )
        }
        return ChatHostResolution.Local(localDeviceId)
    }

    private fun loadFromDisk() {
        if (!file.isFile) return
        val loaded = runCatching {
            ConnectedNodesJson.json.decodeFromString(
                ChatHostBindingsFile.serializer(),
                file.readText(Charsets.UTF_8),
            )
        }.getOrNull() ?: return
        mutableBindings.value = loaded.bindings.associateBy { it.chatId }
    }

    private fun persistToDisk(map: Map<String, ChatHostBinding>) {
        val parent = file.absoluteFile.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val temp = File.createTempFile("host-bindings-", ".tmp", parent)
        try {
            val payload = ConnectedNodesJson.json.encodeToString(ChatHostBindingsFile(map.values.toList()))
            temp.writeText(payload, Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                file.writeText(payload, Charsets.UTF_8)
                temp.delete()
            }
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
    }
}
