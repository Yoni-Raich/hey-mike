/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 *
 * This file is part of Hey Mike, which is dual-licensed. You may use it under
 * the terms of the GNU Affero General Public License, version 3, as published
 * by the Free Software Foundation, or under a commercial license from the
 * copyright holder. See LICENSE, LICENSE-COMMERCIAL.md and NOTICE.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License
 * for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package dev.androidagent.uilogic

import dev.androidagent.core.EngineEvent
import dev.androidagent.core.SecretRedactor
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.net.URI
import java.net.URLDecoder

/**
 * What an approval card says, in words a person can check at a glance.
 *
 * The card used to print the raw request — `"uri":"https://wa.me/97258…?text=%D7%94…"` —
 * so the one thing the user had to verify, who gets which message, was
 * percent-encoded JSON.
 */
data class ApprovalSummary(
    val headline: String,
    /** Label and value pairs, in display order. */
    val lines: List<Pair<String, String>>,
    /** Set for a send in another app: the "always allow" choices name it. */
    val sendApp: String? = null,
    val sendRecipient: String? = null,
)

/** An approval that waits on a paired computer: its card there already says what it is about. */
const val PAIRED_COMPUTER_APPROVAL = "mike/pairedComputerApproval"

fun EngineEvent.Approval.summary(): ApprovalSummary {
    fun detail(key: String) = (details[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    if (method == PAIRED_COMPUTER_APPROVAL) return ApprovalSummary(
        headline = detail("title") ?: "Allow this on the computer?",
        lines = listOfNotNull(detail("detail")?.let { "Details" to it }),
    )
    if (method == "antigravity/request_permission") return ApprovalSummary(
        headline = "Allow Antigravity to use this computer tool?",
        lines = buildList {
            add("Tool" to SecretRedactor.redact(detail("title") ?: "Computer tool").take(200))
            detail("command")?.let { add("Command" to SecretRedactor.redact(it).take(400)) }
            detail("path")?.let { add("File" to SecretRedactor.redact(it).take(300)) }
            details["input"]?.let { raw ->
                val text = (raw as? JsonPrimitive)?.contentOrNull ?: raw.toString()
                val shown = SecretRedactor.redact(text).take(500)
                if (shown.isNotBlank()) add("Input" to shown)
            }
        },
    )
    if (detail("kind") == "send") {
        val app = detail("app") ?: detail("package") ?: "this app"
        val recipient = detail("recipient")
        return ApprovalSummary(
            headline = "Send this $app message?",
            lines = buildList {
                add("To" to (recipient ?: "the open chat"))
                detail("message")?.let { add("Message" to it) }
            },
            sendApp = app,
            sendRecipient = recipient,
        )
    }
    if (detail("kind") == "workflow_step") {
        // A workflow step is approved for the run in front of the user, so the
        // card names the step rather than offering an "always allow".
        return ApprovalSummary(
            headline = "Allow this step?",
            lines = buildList {
                detail("what")?.let { add("Step" to it) }
                detail("package")?.let { add("In" to (detail("app") ?: it)) }
                detail("workflow")?.let { add("Workflow" to it) }
            },
        )
    }
    // Claude Code on a computer asks before a tool that needs permission.
    if (method == "claude/can_use_tool") {
        return ApprovalSummary(
            headline = when (detail("kind")) {
                "command" -> "Run this on the computer?"
                "file" -> "Change this file on the computer?"
                else -> "Let Mike use ${detail("tool") ?: "this tool"} on the computer?"
            },
            lines = buildList {
                detail("command")?.let { add("Command" to it) }
                detail("path")?.let { add("File" to it) }
                detail("input")?.let { add("With" to it) }
                detail("cwd")?.let { add("In" to it) }
                detail("reason")?.let { add("Why" to it) }
            },
        )
    }
    // Codex on a computer asks through its own protocol; say what it wants
    // to do there in words, with the command itself when there is one.
    when (method) {
        "mcpServer/elicitation/request" -> return ApprovalSummary(
            headline = "Allow this plugin request?",
            lines = buildList {
                detail("serverName")?.let { add("Plugin" to it) }
                detail("message")?.let { add("Request" to it) }
                add("For" to "This request only")
            },
        )
        "item/commandExecution/requestApproval", "execCommandApproval" -> return ApprovalSummary(
            headline = "Run this on the computer?",
            lines = buildList {
                commandText()?.let { add("Command" to it) }
                detail("cwd")?.let { add("In" to it) }
                detail("reason")?.let { add("Why" to it) }
            },
        )
        "item/fileChange/requestApproval", "applyPatchApproval" -> return ApprovalSummary(
            headline = "Change files on the computer?",
            lines = buildList {
                detail("reason")?.let { add("Why" to it) }
                detail("grantRoot")?.let { add("Folder" to it) }
            },
        )
        "item/permissions/requestApproval" -> return ApprovalSummary(
            headline = "Give Mike more access on the computer?",
            lines = buildList {
                detail("reason")?.let { add("Why" to it) }
                detail("cwd")?.let { add("In" to it) }
                val permissions = details["permissions"] as? JsonObject
                val network = permissions?.get("network") as? JsonObject
                if ((network?.get("enabled") as? JsonPrimitive)?.booleanOrNull == true) add("Network" to "Allow access")
                val files = permissions?.get("fileSystem") as? JsonObject
                for ((key, label) in listOf("read" to "Read files", "write" to "Change files")) {
                    val paths = (files?.get(key) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    if (paths.isNotEmpty()) add(label to paths.joinToString("\n"))
                }
                (files?.get("entries") as? JsonArray).orEmpty().forEach { value ->
                    val entry = value as? JsonObject ?: return@forEach
                    val path = entry["path"] as? JsonObject
                    val target = (path?.get("path") as? JsonPrimitive)?.contentOrNull
                        ?: (path?.get("pattern") as? JsonPrimitive)?.contentOrNull
                        ?: path?.toString().orEmpty()
                    val access = (entry["access"] as? JsonPrimitive)?.contentOrNull
                    add((when (access) { "read" -> "Read files"; "write" -> "Change files"; "deny" -> "No access"; else -> "Files" }) to target)
                }
                add("For" to "This turn only")
            },
        )
    }
    val uri = detail("uri")
    val parsed = uri?.let { runCatching { URI(it) }.getOrNull() }
    // An opaque uri such as smsto:+972…?body=… has no rawQuery of its own.
    val rawQuery = parsed?.rawQuery ?: parsed?.rawSchemeSpecificPart?.substringAfter('?', "")
    val query = rawQuery.orEmpty().split('&').mapNotNull { part ->
        val key = part.substringBefore('=', "").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        key to decode(part.substringAfter('=', ""))
    }.toMap()
    val message = query["text"] ?: query["body"] ?: query["message"]
    val scheme = parsed?.scheme?.lowercase()
    val host = parsed?.host?.lowercase()

    val app = when {
        host == "wa.me" || host == "api.whatsapp.com" || detail("package") == "com.whatsapp" -> "WhatsApp"
        scheme in setOf("sms", "smsto", "mms", "mmsto") -> "SMS"
        scheme == "mailto" -> "Email"
        host == "t.me" || host == "telegram.me" -> "Telegram"
        else -> null
    }
    val recipient = when {
        host == "wa.me" -> parsed?.path?.trim('/')?.takeIf { it.isNotEmpty() }?.let { "+$it" }
        scheme in setOf("sms", "smsto", "mms", "mmsto", "mailto", "tel") ->
            parsed?.rawSchemeSpecificPart?.substringBefore('?')?.let(::decode)?.takeIf { it.isNotBlank() }
        else -> null
    }

    val headline = when {
        message != null && app == "Email" -> "Send an email?"
        message != null && app == "SMS" -> "Send an SMS?"
        message != null && app != null -> "Send a $app message?"
        message != null -> "Send a message?"
        method == "open_intent" -> "Open this?"
        else -> "Allow $method?"
    }
    val lines = buildList {
        recipient?.let { add("To" to it) }
        message?.let { add("Message" to it) }
        if (recipient == null && message == null) {
            detail("reason")?.let { add("What" to it) }
            uri?.let { add("Link" to decode(it)) }
            // An intent with no uri — a payment app's own action carrying an
            // amount in extras — would otherwise name nothing but its reason.
            if (uri == null) detail("action")?.let { add("Action" to it.substringAfterLast('.')) }
        }
        if (app == null) detail("package")?.let { add("App" to it) }
    }
    return ApprovalSummary(headline, lines)
}

/** The command as one line, whether it came as a string or as argv. */
private fun EngineEvent.Approval.commandText(): String? = when (val command = details["command"]) {
    is JsonPrimitive -> command.contentOrNull
    is kotlinx.serialization.json.JsonArray -> command.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString(" ")
    else -> null
}?.takeIf { it.isNotBlank() }

private fun decode(value: String): String =
    runCatching { URLDecoder.decode(value.replace("+", "%2B"), "UTF-8") }.getOrDefault(value)
