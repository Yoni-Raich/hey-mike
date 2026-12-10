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

package dev.androidagent.node.testkit

/**
 * The id of every chat of [SampleNodes.edgeCases]: the chats of [SampleNodes.busy] first, then
 * the edge chats, each of which holds one unusual thing (its KDoc says which).
 */
object SampleIds {
    // ---- The chats of busy() ----

    /** WORKING on a tool, Hebrew, pinned, a project folder, a steered message, a code block, one queued item, a pending pick. */
    const val WORKING = "chat-working"
    const val STARTING = "chat-starting"
    const val STOPPING = "chat-stopping"
    /** NEEDS_ANSWER, Claude, a Hebrew question with three options. */
    const val QUESTION = "chat-question"
    const val PANEL = "chat-panel"
    /** A COMMAND approval with a working folder and ALLOW_FOR_CHAT, and a file attachment. */
    const val APPROVAL = "chat-approval"
    const val APPROVAL_FILES = "chat-approval-files"
    const val APPROVAL_NETWORK = "chat-approval-network"
    const val APPROVAL_TOOL = "chat-approval-tool"
    const val APPROVAL_OTHER = "chat-approval-other"
    const val LIMIT = "chat-limit"
    const val STOP_UNCONFIRMED = "chat-stop-unconfirmed"
    const val QUEUE_HELD = "chat-queue-held"
    const val FAILED = "chat-failed"
    const val WAITING_FOR_RESET = "chat-waiting-reset"
    /** STOPPED, plan mode, full permission. */
    const val STOPPED = "chat-stopped"
    const val DONE = "chat-done"
    /** IDLE, skills and commands. */
    const val IDLE = "chat-idle"
    const val FOLDER_MISSING = "chat-folder-missing"
    const val NO_ENGINE = "chat-no-engine"
    const val LOADING = "chat-loading"
    const val HELPERS = "chat-helpers"
    const val HELPER_A = "chat-helper-a"
    const val HELPER_B = "chat-helper-b"

    // ---- The edge chats ----

    /** A title of exactly 140 characters. */
    const val EDGE_LONG_TITLE = "edge-long-title"
    /** A title of Hebrew and English mixed. */
    const val EDGE_MIXED_TITLE = "edge-mixed-title"
    /** `titlePending`. */
    const val EDGE_TITLE_PENDING = "edge-title-pending"
    /** A blank chat with a folder: nothing sent yet. */
    const val EDGE_BLANK = "edge-blank"
    /** One message of each role SYSTEM, REMOTE_ACTIVITY and SUBAGENT, and one of a role no build knows. */
    const val EDGE_ROLES = "edge-roles"
    /** One message in each state ERROR, FAILED and EXPIRED_AFTER_TAPS, and one in a state no build knows. */
    const val EDGE_MESSAGE_STATES = "edge-message-states"
    /** A command approval of 30 lines. */
    const val EDGE_LONG_APPROVAL = "edge-long-approval"
    /** An approval that typed text in the composer answers: `answersRequest = true`. */
    const val EDGE_APPROVAL_ANSWERS = "edge-approval-answers"
    /** A running chat whose engine cannot steer: `forced = ENGINE_CANNOT_STEER`. */
    const val EDGE_CANNOT_STEER = "edge-cannot-steer"
    /** A composer blocked by HOME_NOT_REACHABLE. */
    const val EDGE_HOME_UNREACHABLE = "edge-home-unreachable"
    /** A limit stop at stage SWITCHING. */
    const val EDGE_LIMIT_SWITCHING = "edge-limit-switching"
    /** A limit stop at stage CONTINUING. */
    const val EDGE_LIMIT_CONTINUING = "edge-limit-continuing"
    /** A queue held because the node restarted. */
    const val EDGE_QUEUE_RESTARTED = "edge-queue-restarted"
    /** A running chat with three queued items: one with its own model and effort, one with an attachment. */
    const val EDGE_QUEUE_THREE = "edge-queue-three"
    /** A run that ended UNCERTAIN. */
    const val EDGE_UNCERTAIN = "edge-uncertain"
    /** A chat of 60 messages. */
    const val EDGE_SIXTY_MESSAGES = "edge-sixty-messages"
    /** Last active one day before [SampleNodes.NOW]. */
    const val EDGE_YESTERDAY = "edge-yesterday"
    /** Last active four days before [SampleNodes.NOW]. */
    const val EDGE_FOUR_DAYS = "edge-four-days"
    /** Last active forty days before [SampleNodes.NOW]. */
    const val EDGE_FORTY_DAYS = "edge-forty-days"
    /** A user message with a PNG attachment; [SampleFiles.install] writes the file. */
    const val EDGE_IMAGE = "edge-image"
}
