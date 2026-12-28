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
import dev.androidagent.node.DeliveryForce
import dev.androidagent.node.HelperStatus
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
 * [chats] are the node's chats, as [dev.androidagent.node.MikeNode.chat] gives them. Every
 * rule is one the contract's KDoc states, so it holds for a real node as much as for
 * [ScriptedNode]. The rules that compare [node] with [chats] hold only for values read at the
 * same instant: a caller that reads them apart checks once the node has gone quiet. A chat
 * with `fromHelper` is not asked to hold the card its status names, since that card is a
 * helper's. A chat that is `loading` has not filled its other fields yet: only the rules about
 * its summary alone apply to it, and its queue is not compared with `NodeState.queue`.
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
    // A loading chat has not filled its queue yet, so only the loaded chats are compared.
    val loaded = present.filterNot { it.loading }
    val queued = loaded.flatMap { it.queued }
    val listedQueue = node.queue.filter { item -> loaded.any { it.chatId == item.chatId } || present.none { it.chatId == item.chatId } }
    if (listedQueue.size != queued.size || listedQueue.toSet() != queued.toSet()) out += "NodeState.queue is not exactly the queued items of the chats."
    val helpers = loaded.flatMap { it.helpers }.associateBy { it.id }
    val listedHelpers = node.helpers.filter { helper -> loaded.any { it.chatId == helper.parentChatId } }.associateBy { it.id }
    if (helpers.keys != listedHelpers.keys || helpers.any { (id, helper) -> listedHelpers[id]?.status != helper.status }) {
        out += "NodeState.helpers is not exactly the helpers of the chats."
    }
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

/**
 * What is wrong with one chat on its own, one English sentence each; empty when nothing is. The
 * part of [nodeViolations] that needs no `NodeState`, so it holds for any value of a chat's flow,
 * read at any time.
 */
fun chatViolations(chat: ChatState): List<String> {
    val id = chat.chatId
    val out = mutableListOf<String>()
    out += unknownValues(ChatState.serializer(), chat).map { "The chat $id holds an unknown value at $it." }
    chat.messages.groupBy { it.id }.filterValues { it.size > 1 }.keys.forEach { out += "The chat $id holds two messages with the id $it." }
    chat.queued.filter { it.chatId != id }.forEach { out += "The chat $id queues the item ${it.id} of the chat ${it.chatId}." }
    if (chat.queueHeld != (chat.queueHoldReason != null)) out += "The chat $id has queueHeld ${chat.queueHeld} but queueHoldReason ${chat.queueHoldReason}."
    chat.queued.filter { it.held != chat.queueHeld }.forEach { out += "The chat $id has queueHeld ${chat.queueHeld} but its item ${it.id} has held ${it.held}." }
    if (chat.composer.blocked == ComposerBlock.COMPACTING && chat.compactingSince == null) out += "The composer of $id is blocked by COMPACTING with no compact under way."
    if (chat.compactingSince != null && chat.composer.blocked == null) out += "The chat $id is compacting but its composer is not blocked."
    if (chat.run.live && chat.run.result != null) out += "The chat $id has a live run with a result."
    val pick = chat.selection.pending
    if (pick != null && pick.engine != chat.selection.engine && !pick.waitsForIdle && (chat.run.live || chat.queued.isNotEmpty())) {
        out += "The chat $id has a pending pick for ${pick.engine} that does not wait, while it runs or has queued turns."
    }
    out += composerViolations(chat)
    val summary = chat.summary ?: return out
    val status = summary.status
    if (summary.id != id) out += "The chat $id has a summary with the id ${summary.id}."
    if (summary.needsYou != status.needsYou(summary.unread)) out += "The chat $id has needsYou ${summary.needsYou}, which its status $status does not give."
    if (summary.inProgress != status.inProgress) out += "The chat $id has inProgress ${summary.inProgress}, which its status $status does not give."
    // While the chat loads its other fields are not filled yet: the summary is not compared with them.
    if (chat.loading) return out
    if (summary.queuedCount != chat.queued.size) out += "The chat $id counts ${summary.queuedCount} queued items but holds ${chat.queued.size}."
    if ((status == ChatStatus.LIMIT_REACHED || status == ChatStatus.WAITING_FOR_RESET) && chat.limit?.stop == null) {
        out += "The chat $id is $status without a limit stop."
    }
    if (status == ChatStatus.QUEUE_HELD && (!chat.queueHeld || chat.queued.isEmpty())) out += "The chat $id is QUEUE_HELD without a held queue that holds items."
    if (summary.folder?.missing == true && chat.composer.blocked == null) out += "The chat $id has a missing folder but its composer is not blocked."
    if (chat.composer.blocked == ComposerBlock.FOLDER_MISSING && summary.folder?.missing != true) {
        out += "The composer of $id is blocked by FOLDER_MISSING but the chat's folder is not missing."
    }
    if (summary.helperCount != chat.helpers.size) out += "The chat $id counts ${summary.helperCount} helpers but has ${chat.helpers.size}."
    if (summary.fromHelper && chat.helpers.none { it.status == HelperStatus.WAITING_FOR_USER }) {
        out += "The chat $id shows a helper's need but no helper waits for the user."
    }
    chat.helpers.filter { it.repeatable && (it.active || it.checking) }.forEach { out += "The helper ${it.id} of $id may still work but reads repeatable." }
    out += runViolations(chat, status, summary.fromHelper)
    return out
}

/**
 * The status against the chat's own run, its cards and its queue. When more than one status
 * applies, the one declared first wins. With [fromHelper] the card the status names is a
 * helper's, so only the rule that the chat holds that card is left out.
 */
private fun runViolations(chat: ChatState, status: ChatStatus, fromHelper: Boolean): List<String> {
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
    if (!fromHelper) {
        if (status == ChatStatus.NEEDS_APPROVAL && run.approval == null) out += "The chat $id is NEEDS_APPROVAL without an approval."
        if (status == ChatStatus.NEEDS_ANSWER && run.question == null) out += "The chat $id is NEEDS_ANSWER without a question."
        if (status == ChatStatus.NEEDS_PANEL && run.panel == null) out += "The chat $id is NEEDS_PANEL without a panel."
    }
    val unconfirmed = run.stage == RunStage.STOPPING && run.stopConfirmed == false
    if (status == ChatStatus.STOP_UNCONFIRMED && !unconfirmed) out += "The chat $id is STOP_UNCONFIRMED but its run is ${run.stage} with stopConfirmed ${run.stopConfirmed}."
    if (unconfirmed && !shows(ChatStatus.STOP_UNCONFIRMED)) out += "The chat $id has a stop that is not confirmed but is $status."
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
    if (composer.forced != null && composer.choices.size != 1) out += "The composer of $id gives a forced delivery with ${composer.choices.size} choices."
    if (composer.forced == DeliveryForce.RUN_STARTING && run.stage != RunStage.STARTING) out += "The composer of $id says the run is starting but its run is ${run.stage}."
    if (composer.forced == DeliveryForce.STOPPING && run.stage != RunStage.STOPPING) out += "The composer of $id says the run is stopping but its run is ${run.stage}."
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
