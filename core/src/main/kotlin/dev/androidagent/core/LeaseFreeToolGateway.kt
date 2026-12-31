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

import java.io.File
import kotlinx.serialization.json.JsonObject

/**
 * One chat's own [own] gateway, usable while another chat holds the phone.
 *
 * [own] must belong to this chat alone. A gateway keeps its run's workspace and
 * its "stopped" flag in itself, so one shared by two chats would let the end of
 * one chat's call stop the other's, and would mix their folders.
 *
 * Put it before the shared gateway of the same tools: a chat's call reaches
 * this one, and a workflow step, routed through the shared surface, reaches
 * the shared one as before.
 */
class LeaseFreeToolGateway(private val own: DeviceToolGateway) : DeviceToolGateway by own {
    override fun requiresDeviceLease(name: String): Boolean = false

    override fun requiresDeviceLease(name: String, arguments: JsonObject): Boolean = false

    override fun beginIndependentTool(name: String, runId: String, workspace: File) = own.beginRun(runId, workspace)

    override fun beginIndependentTool(name: String, arguments: JsonObject, runId: String, workspace: File) =
        own.beginRun(runId, workspace)

    override fun revokeIndependentTools() = own.revoke()

    /** The shared gateway of the same tools already says it. */
    override fun statusLine(): String? = null
}

/**
 * Like [LeaseFreeToolGateway], for tools where only the calls [leaseFree]
 * accepts leave the phone alone. The others take the lease as before. Never
 * accept a call that can raise an approval: those go to the run holding the phone.
 */
class PartlyLeaseFreeToolGateway(
    private val own: DeviceToolGateway,
    private val leaseFree: (name: String, arguments: JsonObject) -> Boolean,
) : DeviceToolGateway by own {
    override fun requiresDeviceLease(name: String, arguments: JsonObject): Boolean = !leaseFree(name, arguments)

    override fun beginIndependentTool(name: String, arguments: JsonObject, runId: String, workspace: File) =
        own.beginRun(runId, workspace)

    override fun revokeIndependentTools() = own.revoke()

    override fun statusLine(): String? = null
}
