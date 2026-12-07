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

@file:OptIn(ExperimentalSerializationApi::class)

package dev.androidagent.node.testkit

import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.ContractJson
import dev.androidagent.node.Delivery
import dev.androidagent.node.NodeState
import dev.androidagent.node.RunStage
import dev.androidagent.node.inProgress
import dev.androidagent.node.needsYou
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The statuses of a live run. */
private val RUN_STATUSES = setOf(ChatStatus.STARTING, ChatStatus.WORKING, ChatStatus.STOPPING)

/**
 * What is wrong with these states, one English sentence each; empty when nothing is.
 *
 * [chats] are the node's chats, as [dev.androidagent.node.MikeNode.chat] gives them at the
 * same moment as [node]. Every rule is one the contract's KDoc states, so it holds for a real
 * node as much as for [ScriptedNode]. A chat with `fromHelper` is not checked against its own
 * run, since its status comes from a helper; a chat that is `loading` and has no summary yet is
 * checked only for what it has.
 */
fun nodeViolations(node: NodeState, chats: Collection<ChatState>): List<String> {
    val out = mutableListOf<String>()
    out += unknownValues(NodeState.serializer(), node).map { "The node state holds an unknown value at $it." }
    val present = chats.filterNot { it.gone }
    val chatIds = present.map { it.chatId }.toSet()
    val listed = node.chats.map { it.id }
    if (listed.size != listed.toSet().size) out += "NodeState.chats lists a chat more than once."
    (listed.toSet() - chatIds).forEach { out += "NodeState.chats lists $it, which is not a chat." }
    (chatIds - listed.toSet()).forEach { out += "NodeState.chats does not list the chat $it." }
    for (chat in present) {
        val summary = chat.summary ?: continue
        val entry = node.chats.firstOrNull { it.id == chat.chatId }
        if (entry != null && entry != summary) out += "NodeState.chats holds a summary of ${chat.chatId} that differs from the chat's own."
    }
    val queued = present.flatMap { it.queued }
    if (node.queue.size != queued.size || node.queue.toSet() != queued.toSet()) out += "NodeState.queue is not exactly the queued items of the chats."
    node.chats.filter { it.pinned }.groupBy { it.pinOrder }.filterValues { it.size > 1 }.forEach { (order, same) ->
        out += "The pinned chats ${same.joinToString { it.id }} share the pin position $order."
    }
    node.chats.filter { it.parentChatId != null && it.parentChatId !in listed }.forEach {
        out += "The chat ${it.id} names the parent ${it.parentChatId}, which is not a chat."
    }
    for (chat in present) out += chatViolations(chat)
    return out
}

/** [nodeViolations] of this fake's current state. */
fun ScriptedNode.violations(): List<String> = synchronized(lock) { nodeViolations(state.value, chatFlows.values.map { it.value }) }

private fun chatViolations(chat: ChatState): List<String> {
    val id = chat.chatId
    val out = mutableListOf<String>()
    out += unknownValues(ChatState.serializer(), chat).map { "The chat $id holds an unknown value at $it." }
    chat.messages.groupBy { it.id }.filterValues { it.size > 1 }.keys.forEach { out += "The chat $id holds two messages with the id $it." }
    chat.queued.filter { it.chatId != id }.forEach { out += "The chat $id queues the item ${it.id} of the chat ${it.chatId}." }
    if (chat.queueHeld != (chat.queueHoldReason != null)) out += "The chat $id has queueHeld ${chat.queueHeld} but queueHoldReason ${chat.queueHoldReason}."
    if (chat.run.live && chat.run.result != null) out += "The chat $id has a live run with a result."
    out += composerViolations(chat)
    val summary = chat.summary ?: return out
    val status = summary.status
    if (summary.id != id) out += "The chat $id has a summary with the id ${summary.id}."
    if (summary.queuedCount != chat.queued.size) out += "The chat $id counts ${summary.queuedCount} queued items but holds ${chat.queued.size}."
    if (summary.needsYou != status.needsYou(summary.unread)) out += "The chat $id has needsYou ${summary.needsYou}, which its status $status does not give."
    if (summary.inProgress != status.inProgress) out += "The chat $id has inProgress ${summary.inProgress}, which its status $status does not give."
    if ((status == ChatStatus.LIMIT_REACHED || status == ChatStatus.WAITING_FOR_RESET) && chat.limit?.stop == null) {
        out += "The chat $id is $status without a limit stop."
    }
    if (status == ChatStatus.QUEUE_HELD && (!chat.queueHeld || chat.queued.isEmpty())) out += "The chat $id is QUEUE_HELD without a held queue that holds items."
    if (summary.folder?.missing == true && chat.composer.blocked != ComposerBlock.FOLDER_MISSING) {
        out += "The chat $id has a missing folder but its composer is not blocked by FOLDER_MISSING."
    }
    if (!summary.fromHelper) out += runViolations(chat, status)
    return out
}

/** The status against the chat's own run, its cards and its queue. When more than one status applies, the one declared first wins. */
private fun runViolations(chat: ChatState, status: ChatStatus): List<String> {
    val id = chat.chatId
    val run = chat.run
    val out = mutableListOf<String>()
    fun shows(wanted: ChatStatus) = status == wanted || status.ordinal < wanted.ordinal
    if (status in RUN_STATUSES && !run.live) out += "The chat $id is $status without a live run."
    if (run.live && status !in RUN_STATUSES && status.ordinal > ChatStatus.STARTING.ordinal) out += "The chat $id has a live run but is $status."
    if (status == ChatStatus.STARTING && run.stage != RunStage.STARTING) out += "The chat $id is STARTING but its run is ${run.stage}."
    if (status == ChatStatus.STOPPING && run.stage != RunStage.STOPPING) out += "The chat $id is STOPPING but its run is ${run.stage}."
    if (run.stage == RunStage.STARTING && status != ChatStatus.STARTING && !shows(ChatStatus.STARTING)) out += "The chat $id has a starting run but is $status."
    if (run.stage == RunStage.STOPPING && status != ChatStatus.STOPPING && !shows(ChatStatus.STARTING)) out += "The chat $id has a stopping run but is $status."
    if (status in RUN_STATUSES && chat.summary?.statusSince != run.startedAt) out += "The chat $id is $status but statusSince is not when its run started."
    if (status == ChatStatus.NEEDS_APPROVAL && run.approval == null) out += "The chat $id is NEEDS_APPROVAL without an approval."
    if (status == ChatStatus.NEEDS_ANSWER && run.question == null) out += "The chat $id is NEEDS_ANSWER without a question."
    if (status == ChatStatus.NEEDS_PANEL && run.panel == null) out += "The chat $id is NEEDS_PANEL without a panel."
    if (run.approval != null && !shows(ChatStatus.NEEDS_APPROVAL)) out += "The chat $id has an approval waiting but is $status."
    if (run.question != null && !shows(ChatStatus.NEEDS_ANSWER)) out += "The chat $id has a question waiting but is $status."
    if (run.panel != null && !shows(ChatStatus.NEEDS_PANEL)) out += "The chat $id has a panel waiting but is $status."
    if (chat.queueHeld && chat.queued.isNotEmpty() && !shows(ChatStatus.QUEUE_HELD)) out += "The chat $id holds a held queue but is $status."
    return out
}

private fun composerViolations(chat: ChatState): List<String> {
    val id = chat.chatId
    val composer = chat.composer
    val run = chat.run
    val out = mutableListOf<String>()
    if (composer.delivery == Delivery.AUTO || Delivery.AUTO in composer.choices) out += "The composer of $id offers AUTO."
    if (composer.delivery !in composer.choices) out += "The composer of $id delivers ${composer.delivery}, which is not among its choices."
    if (run.stage == RunStage.STARTING && composer.choices != setOf(Delivery.QUEUE)) out += "The composer of $id offers ${composer.choices} for a starting run."
    if (run.stage == RunStage.STOPPING && (composer.canStop || Delivery.STEER in composer.choices)) out += "The composer of $id can stop or steer a stopping run."
    if (composer.canStop && !run.live) out += "The composer of $id can stop with no live run."
    if (composer.blocked != null && composer.canSubmit) out += "The composer of $id is blocked by ${composer.blocked} but can submit."
    if (composer.forced != null && !(run.live && composer.choices.size == 1)) out += "The composer of $id gives a forced delivery without a live run offering one choice."
    if (composer.forced == null && run.live && composer.choices.size == 1) out += "The composer of $id offers one choice for a live run without saying why."
    if (composer.answersRequest && run.question == null && run.approval == null) out += "The composer of $id answers a request when none waits."
    return out
}

/** The paths in the JSON of [value] where a contract enum is `UNKNOWN` or a sealed type is `Unrecognized`. */
private fun <T> unknownValues(serializer: KSerializer<T>, value: T): List<String> {
    val found = mutableListOf<String>()
    walk(serializer.descriptor, ContractJson.encodeToJsonElement(serializer, value), "", found)
    return found
}

private fun walk(descriptor: SerialDescriptor, json: JsonElement, path: String, found: MutableList<String>) {
    when (descriptor.kind) {
        PrimitiveKind.STRING -> if (descriptor.isContractEnum() && (json as? JsonPrimitive)?.content == "UNKNOWN") found += path
        StructureKind.LIST -> (json as? JsonArray)?.forEachIndexed { i, element -> walk(descriptor.getElementDescriptor(0), element, "$path[$i]", found) }
        StructureKind.MAP -> (json as? JsonObject)?.forEach { (key, element) ->
            if (descriptor.getElementDescriptor(0).isContractEnum() && key == "UNKNOWN") found += "$path (a key)"
            walk(descriptor.getElementDescriptor(1), element, "$path[$key]", found)
        }
        StructureKind.CLASS, StructureKind.OBJECT -> (json as? JsonObject)?.forEach { (key, element) ->
            val index = descriptor.getElementIndex(key)
            if (index != CompositeDecoder.UNKNOWN_NAME) walk(descriptor.getElementDescriptor(index), element, "$path.$key", found)
        }
        PolymorphicKind.SEALED -> {
            val json = json as? JsonObject ?: return
            val type = (json["type"] as? JsonPrimitive)?.content ?: return
            if (type == "unrecognized") {
                found += path
                return
            }
            val kinds = descriptor.getElementDescriptor(1)
            val index = kinds.getElementIndex(type)
            if (index != CompositeDecoder.UNKNOWN_NAME) walk(kinds.getElementDescriptor(index), json, path, found)
        }
        else -> Unit
    }
}

/** A contract enum is written as a string by a serializer the contract names. */
private fun SerialDescriptor.isContractEnum(): Boolean = kind == PrimitiveKind.STRING && serialName.removeSuffix("?").startsWith("dev.androidagent.node.")
