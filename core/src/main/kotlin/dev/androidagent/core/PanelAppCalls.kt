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

package dev.androidagent.core

import dev.heymike.connect.Access
import dev.heymike.connect.Ui
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID

/** What a saved panel may do with connected apps. [PanelHost] knows only this. */
interface PanelApps {
    /** A live value: refused unless the capability only reads and shows no screen of its own. */
    suspend fun read(call: PanelCall): ToolResult
    /** A tap: refused when the capability shows a screen or needs an approval, since nobody is there to ask. */
    suspend fun act(call: PanelCall): ToolResult
}

/**
 * Connected-app calls made by saved panels, with no model turn.
 *
 * It has its own gateway, armed once and never part of a run, so Stop does not
 * break a card and a card never borrows a run's approvals: anything that needs
 * a confirmation, an answer or the screen is refused. The access and the UI are
 * checked against the app's catalog on every call; the gateway then checks the
 * grant, whose hash covers both, so a capability that changed is refused too.
 * Nothing goes to the call history, which a poll would flood.
 */
class PanelAppCalls(private val transport: ConnectTransport, private val grants: ConnectionGrantStore) : PanelApps {
    private val gateway = ConnectedAppsGateway(transport, grants).also { it.beginRun("saved-panels", File("saved-panels")) }

    override suspend fun read(call: PanelCall): ToolResult = run(call, tap = false)
    override suspend fun act(call: PanelCall): ToolResult = run(call, tap = true)

    private suspend fun run(call: PanelCall, tap: Boolean): ToolResult {
        (if (tap) PanelAllowlist.checkAction(call) else PanelAllowlist.checkRead(call))?.let { return refuse("invalid_arguments", it) }
        fun text(key: String) = (call.arguments[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val provider = transport.discover().singleOrNull { it.packageName == text("app") }
            ?: return refuse("app_not_found", "The app is not installed or no longer connects to Mike.")
        // Ask nothing of an app the user did not enable, not even its catalog.
        if (grants.grants.value.none { it.enabled && it.packageName == provider.packageName && it.signer == provider.signer }) {
            return refuse("app_not_enabled", "Turn on ${provider.packageName} in Settings, Connections, Connected apps.")
        }
        val capability = try {
            transport.capabilities(provider).find { it.name == text("capability") }
        } catch (error: ConnectTransportException) {
            return refuse(error.code, "The app did not answer.")
        } ?: return refuse("not_found", "The app no longer offers ${text("capability")}.")
        if (capability.ui != Ui.NONE) return refuse("needs_screen", "${capability.name} opens the app's own screen, so a panel cannot use it.")
        if (!tap && capability.access != Access.READ) return refuse("not_a_read", "${capability.name} changes something, so it cannot fill a live value.")
        val result = gateway.invoke(PanelAllowlist.APPS, buildJsonObject {
            put("operation", "call"); put("app", provider.packageName); put("capability", capability.name)
            put("arguments", call.arguments["arguments"] as? JsonObject ?: JsonObject(emptyMap()))
            put("requestId", "panel-${UUID.randomUUID()}")
        })
        return if (tap && code(result.text) == "not_approved") refuse("not_approved", "${capability.name} asks before each use. Ask Mike in the chat.") else result
    }

    private fun refuse(code: String, message: String) =
        ToolResult(buildJsonObject { put("ok", false); put("code", code); put("message", message.take(300)) }.toString(), success = false)

    companion object {
        /** The app's structured result inside a connected-app call's text: where a bind's path starts. */
        fun content(resultText: String): JsonElement? = runCatching {
            Json.parseToJsonElement(resultText).jsonObject["untrustedAppData"]!!.jsonObject["structuredContent"]
        }.getOrNull()

        fun code(resultText: String): String? = runCatching {
            (Json.parseToJsonElement(resultText).jsonObject["code"] as? JsonPrimitive)?.contentOrNull
        }.getOrNull()

        /** Why a read failed, in the phone's own words: an app's text never explains itself on a card. */
        fun reason(code: String?): String = when (code) {
            "app_not_enabled", "capability_not_enabled" -> "Turn this on in Settings, Connections, Connected apps"
            "app_not_found" -> "The app is not installed"
            "not_found", "needs_screen", "not_a_read", "invalid_arguments" -> "This panel cannot read that from the app"
            else -> "The app did not answer"
        }
    }
}
