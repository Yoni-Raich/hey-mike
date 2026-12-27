/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.remote

import dev.androidagent.core.NodeGrant

/** One English wording for each access a paired device can give, shared by the Android and Windows settings. */
object NodeGrantText {
    fun label(grant: NodeGrant): String = when (grant) {
        NodeGrant.VIEW_CHATS -> "Live chats"
        NodeGrant.START_RUNS -> "Start runs"
        NodeGrant.ANSWER_APPROVALS -> "Approvals"
        NodeGrant.READ_DEVICE_STATUS -> "Device status"
        NodeGrant.SCREEN_CONTROL -> "Screen control"
        NodeGrant.FILE_TRANSFER -> "File transfer"
        NodeGrant.RUN_COMMANDS -> "Run commands"
        NodeGrant.PORT_FORWARDING -> "Preview tunnel"
    }

    /** A longer line for a checkbox, saying what the other device could do. */
    fun describe(grant: NodeGrant): String = when (grant) {
        NodeGrant.VIEW_CHATS -> "Live chats: follow chats on this device as they run"
        NodeGrant.START_RUNS -> "Start runs: send messages that run here, in allowed projects"
        NodeGrant.ANSWER_APPROVALS -> "Approvals: answer approval requests of runs here"
        NodeGrant.READ_DEVICE_STATUS -> "Device status: battery, foreground and engines"
        NodeGrant.SCREEN_CONTROL -> "Screen control: read and act on this screen, each action approved"
        NodeGrant.FILE_TRANSFER -> "File transfer: send files into allowed folders"
        NodeGrant.RUN_COMMANDS -> "Run commands: run project tasks in allowed projects"
        NodeGrant.PORT_FORWARDING -> "Preview tunnel: open a test server of an approved run"
    }

    /** Grants in a fixed order, joined for a single line. */
    fun join(grants: Collection<NodeGrant>): String = grants.sortedBy { it.ordinal }.joinToString(", ") { label(it) }

    /** Grants that only make sense with at least one allowed project folder. */
    val projectScoped: Set<NodeGrant> = setOf(NodeGrant.START_RUNS, NodeGrant.RUN_COMMANDS, NodeGrant.FILE_TRANSFER)
}
