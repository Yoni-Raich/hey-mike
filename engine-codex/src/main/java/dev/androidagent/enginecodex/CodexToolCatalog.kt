/* Copyright (C) 2025-2026 Yoni Raich. SPDX-License-Identifier: AGPL-3.0-only */
package dev.androidagent.enginecodex

import dev.androidagent.core.ToolDefinition
import kotlinx.serialization.json.*
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** App-owned evidence of the tools used at thread/start, not at thread/resume. */
internal class CodexToolCatalog(workspace: File) {
    private val file = File(workspace, ".mike-codex-tools-v1.json")

    fun matches(threadId: String, tools: List<ToolDefinition>): Boolean {
        return saved()[threadId] == fingerprint(tools)
    }

    /** Every thread of this chat with what it was started with, oldest first. */
    private fun saved(): Map<String, String> {
        val saved = runCatching { Json.parseToJsonElement(file.readText()).jsonObject }.getOrNull() ?: return emptyMap()
        fun JsonElement?.text() = (this as? JsonPrimitive)?.contentOrNull
        val earlier = (saved["earlier"] as? JsonObject).orEmpty().mapNotNull { (id, print) -> print.text()?.let { id to it } }
        val latest = saved["threadId"].text()?.let { id -> saved["fingerprint"].text()?.let { id to it } }
        return (earlier + listOfNotNull(latest)).toMap()
    }

    fun record(threadId: String, tools: List<ToolDefinition>) {
        // A chat can go on from a point in a thread it has left, so those stay known.
        val earlier = saved().filterKeys { it != threadId }.entries.toList().takeLast(MAX_EARLIER)
        val text = buildJsonObject {
            put("threadId", threadId)
            put("fingerprint", fingerprint(tools))
            if (earlier.isNotEmpty()) putJsonObject("earlier") { earlier.forEach { (id, print) -> put(id, print) } }
        }.toString()
        val temporary = File.createTempFile(".mike-codex-tools-", ".tmp", file.parentFile)
        try {
            temporary.writeText(text)
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }

    private fun fingerprint(tools: List<ToolDefinition>): String {
        val payload = JsonArray(tools.sortedBy { it.name }.map { tool -> buildJsonObject {
            put("name", tool.name); put("description", tool.description); put("schema", tool.inputSchema)
        } }).toString()
        return MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val MAX_EARLIER = 50
    }
}
