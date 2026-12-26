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

package dev.androidagent.node

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Who may perform an intent: any UI, or only a UI in the node's own process. It is never sent.
 *
 * It bounds what a UI may ask for directly. It does not bound what a paired device can cause:
 * a UI that may `Submit` and answer approvals directs the agent. What a paired device is
 * trusted with is decided where pairing is defined.
 */
enum class IntentScope { ANY_UI, LOCAL_ONLY }

/**
 * Something a UI asks the node to do. The node acts on an id once; see [MikeNode.perform].
 *
 * The node remembers an intent's result for at least ten minutes and at least its latest
 * 1,000 intents. A caller repeats an id only to learn the fate of an intent it sent within that
 * time. Cancelling the caller does not cancel an intent the node took on. The intents of one
 * UI take effect in the order it performs them, so a UI performs them one after another.
 */
@Serializable
sealed interface Intent {
    /** A random UUID made by the caller. */
    val id: String
    /**
     * Who may perform this intent. Every intent states it, as a getter, so it is
     * never serialized and a new intent does not compile until someone chooses.
     */
    val scope: IntentScope
}

/** An intent about one chat. */
sealed interface ChatIntent : Intent { val chatId: String }

/** Whether a UI may perform this intent; [remote] is true for a UI on another machine. */
fun Intent.allowedFrom(remote: Boolean): Boolean = !remote || scope == IntentScope.ANY_UI

/** Whether the node may take [folder] from this caller; see [CreateChat.folder]. A null folder is always allowed. */
fun folderAllowedFrom(folder: String?, remote: Boolean, recentFolders: List<RecentFolder>): Boolean =
    folder == null || !remote || recentFolders.any { it.path == folder }

/**
 * Make a new chat, on [engine] or the default engine, working in the project [folder] or none.
 * Accepted value: the new chat's id. A chat made by a UI on another machine starts with
 * [PermissionLevel.ASK], whatever the node's default is.
 */
@Serializable @SerialName("CreateChat")
data class CreateChat(
    override val id: String,
    val engine: Engine? = null,
    /**
     * An absolute path of a folder on the node. A UI in the node's own process may name any
     * folder. From a UI on another machine the node accepts only a folder that is in
     * `NodeState.recentFolders`, and refuses any other with `NOT_ALLOWED`.
     */
    val folder: String? = null,
) : Intent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Leave a chat with nothing sent in it; the node deletes it. Only the home node's own UI does this. */
@Serializable @SerialName("CloseBlankChat")
data class CloseBlankChat(override val id: String, override val chatId: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.LOCAL_ONLY
}

/**
 * Change the project folder of a chat that has not sent its first message, or, at any time,
 * of a chat whose folder is missing. Null makes it a general chat.
 */
@Serializable @SerialName("SetChatFolder")
data class SetChatFolder(
    override val id: String,
    override val chatId: String,
    /**
     * An absolute path of a folder on the node. A UI in the node's own process may name any
     * folder. From a UI on another machine the node accepts only a folder that is in
     * `NodeState.recentFolders`, and refuses any other with `NOT_ALLOWED`.
     */
    val folder: String?,
) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Give the chat a new title. */
@Serializable @SerialName("RenameChat")
data class RenameChat(override val id: String, override val chatId: String, val title: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/**
 * Delete the chat and the files in its own folder (`FileRoot.CHAT`). A project folder is never
 * touched. Refused with `BUSY` while the chat has a live run.
 */
@Serializable @SerialName("DeleteChat")
data class DeleteChat(override val id: String, override val chatId: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Pin or unpin the chat. */
@Serializable @SerialName("PinChat")
data class PinChat(override val id: String, override val chatId: String, val pinned: Boolean) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Move a pinned chat to just before [beforeChatId]; null moves it to the end. */
@Serializable @SerialName("MovePin")
data class MovePin(override val id: String, override val chatId: String, val beforeChatId: String?) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** The user has seen the chat's latest outcome. */
@Serializable @SerialName("MarkSeen")
data class MarkSeen(override val id: String, override val chatId: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Show the chat as unread again. */
@Serializable @SerialName("MarkUnread")
data class MarkUnread(override val id: String, override val chatId: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Keep the composer's unsent text. */
@Serializable @SerialName("SaveDraft")
data class SaveDraft(override val id: String, override val chatId: String, val text: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/**
 * Send [text] with the staged files. With [Delivery.AUTO] the node chooses send, steer or queue.
 *
 * `Accepted` carries no value: the message or the queued turn shows in the chat's state. A text
 * that begins with `/` is a command only when its name is in `ChatState.commands`. When
 * `composer.answersRequest` is true the text answers the waiting approval or question and no
 * message is added.
 */
@Serializable @SerialName("Submit")
data class Submit(
    override val id: String,
    override val chatId: String,
    val text: String,
    val delivery: Delivery = Delivery.AUTO,
    /** A `SkillView.name`; the node puts it in the engine's own form. */
    val skill: String? = null,
) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/**
 * Put [text] in the place of the user's earlier message [messageId] and run it: that message and
 * everything after it are deleted, and the engine goes on from just before it.
 *
 * The chat must be free: this never steers, queues, answers a card or runs a command (a text that
 * begins with `/` is plain text). [files] are files the chat already has that go with it, as those of
 * the old message; the staged files go too. `Accepted`: the run started. A refusal changes nothing.
 * The saved draft is left alone either way. What the agent already did is not undone.
 */
@Serializable @SerialName("EditAndRun")
data class EditAndRun(
    override val id: String,
    override val chatId: String,
    /** A `ChatMessageView.id` whose role is `MessageRole.USER`. */
    val messageId: String,
    val text: String,
    val files: List<FileRef> = emptyList(),
    /** A `SkillView.name`; the node puts it in the engine's own form. */
    val skill: String? = null,
) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/**
 * Go on from message [messageId] in a new chat; the first chat stays as it is, also while it runs.
 *
 * `Accepted` carries the new chat's id. The new chat holds everything up to and with that message.
 * From a message of the user's own it holds what came before it, and the message waits there as the
 * draft, with its files staged. It keeps the engine, the model, the folder and plan mode. Its
 * permission level is the first chat's when a UI on the node's own machine asked, and ASK otherwise.
 */
@Serializable @SerialName("ContinueInNewChat")
data class ContinueInNewChat(override val id: String, override val chatId: String, val messageId: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Attach files of this machine, by absolute path, to the next message. */
@Serializable @SerialName("StageFiles")
data class StageFiles(override val id: String, override val chatId: String, val paths: List<String>) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.LOCAL_ONLY
}

/** Attach a file the chat already holds to the next message. */
@Serializable @SerialName("StageChatFile")
data class StageChatFile(override val id: String, override val chatId: String, val file: FileRef) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Take a staged file off the next message. */
@Serializable @SerialName("UnstageFile")
data class UnstageFile(override val id: String, override val chatId: String, val file: FileRef) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Turn the chat's plan mode on or off. */
@Serializable @SerialName("SetPlanMode")
data class SetPlanMode(override val id: String, override val chatId: String, val on: Boolean) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Compact the chat's history. */
@Serializable @SerialName("Compact")
data class Compact(override val id: String, override val chatId: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Write a note into the chat with its engine, model, usage and limits, as `/status` does. */
@Serializable @SerialName("PostStatusNote")
data class PostStatusNote(override val id: String, override val chatId: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Stop the chat's run and hold its queued turns. */
@Serializable @SerialName("StopChat")
data class StopChat(override val id: String, override val chatId: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Ask again whether the run that a Stop could not confirm has ended. */
@Serializable @SerialName("CheckStop")
data class CheckStop(override val id: String, override val chatId: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** End the engine process of the chat's run. The result of its last step is then `UNCERTAIN`. */
@Serializable @SerialName("ForceStop")
data class ForceStop(override val id: String, override val chatId: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Stop every live run, and hold the queue of every chat that has queued items, idle chats included. */
@Serializable @SerialName("StopAll")
data class StopAll(override val id: String) : Intent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/**
 * Ask for the same work as an ended helper's again, as a new helper of the same chat. [chatId]
 * is the chat that started it and [helperId] a [HelperView.id] with `repeatable`. The old helper
 * and its chat stay as they are. `CONFLICT` while it may still work.
 */
@Serializable @SerialName("RepeatHelper")
data class RepeatHelper(override val id: String, override val chatId: String, val helperId: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Remove a queued turn. [itemId] is a `QueuedItem.id`. */
@Serializable @SerialName("CancelQueued")
data class CancelQueued(override val id: String, override val chatId: String, val itemId: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Change the text of a queued turn. [itemId] is a `QueuedItem.id`. */
@Serializable @SerialName("EditQueued")
data class EditQueued(override val id: String, override val chatId: String, val itemId: String, val text: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/**
 * Send a queued turn now, ahead of its place. [itemId] is a `QueuedItem.id`. When the chat runs
 * and can steer, it is steered into the running turn; when the chat is idle, it starts at once.
 */
@Serializable @SerialName("SendQueuedNow")
data class SendQueuedNow(override val id: String, override val chatId: String, val itemId: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Release the chat's held queue. */
@Serializable @SerialName("ResumeQueue")
data class ResumeQueue(override val id: String, override val chatId: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Answer the approval [approvalId], an `ApprovalCard.id`. */
@Serializable @SerialName("AnswerApproval")
data class AnswerApproval(
    override val id: String,
    override val chatId: String,
    val approvalId: String,
    val choice: ApprovalChoice,
) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Answer the agent's question; null declines it. */
@Serializable @SerialName("AnswerQuestion")
data class AnswerQuestion(
    override val id: String,
    override val chatId: String,
    val questionId: String,
    val answer: String?,
) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Answer a panel with a button, or dismiss it with a null [buttonId]. [values] holds the panel's fields. */
@Serializable @SerialName("AnswerPanel")
data class AnswerPanel(
    override val id: String,
    override val chatId: String,
    val panelId: String,
    val buttonId: String?,
    val values: Map<String, String> = emptyMap(),
) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Pick the model, and with it the engine, for the chat's next message. Null is the engine's default. */
@Serializable @SerialName("PickModel")
data class PickModel(
    override val id: String,
    override val chatId: String,
    val engine: Engine,
    val model: String?,
) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Pick the reasoning effort for the chat's next message. Null is the model's default. */
@Serializable @SerialName("PickEffort")
data class PickEffort(override val id: String, override val chatId: String, val effort: String?) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Set the chat's permission level. */
@Serializable @SerialName("SetPermission")
data class SetPermission(override val id: String, override val chatId: String, val level: PermissionLevel) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.LOCAL_ONLY
}

/**
 * Save what the chat does when it reaches a usage limit. The node accepts only targets that are
 * in the chat's `limit.options`. Moving a chat to another saved account this way is open to any
 * UI; adding, removing and signing in to accounts stay local.
 */
@Serializable @SerialName("SaveLimitPlan")
data class SaveLimitPlan(override val id: String, override val chatId: String, val plan: LimitPlanView) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Wait for the usage limit to reset, then continue the chat. */
@Serializable @SerialName("ContinueAtReset")
data class ContinueAtReset(override val id: String, override val chatId: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Stop waiting for the usage limit to reset. */
@Serializable @SerialName("CancelLimitWait")
data class CancelLimitWait(override val id: String, override val chatId: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Continue the chat now, after a usage limit stopped it. */
@Serializable @SerialName("ContinueAfterLimit")
data class ContinueAfterLimit(override val id: String, override val chatId: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/**
 * Continue the chat on another account or engine; [target] is a `LimitOptionView.target`. The
 * node accepts only targets that are in the chat's `limit.options`. Moving a chat to another
 * saved account this way is open to any UI; adding, removing and signing in to accounts stay
 * local.
 */
@Serializable @SerialName("SwitchAfterLimit")
data class SwitchAfterLimit(override val id: String, override val chatId: String, val target: SwitchTarget) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Close the usage-limit card. */
@Serializable @SerialName("DismissLimit")
data class DismissLimit(override val id: String, override val chatId: String) : ChatIntent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Set the engine new chats use. */
@Serializable @SerialName("SetDefaultEngine")
data class SetDefaultEngine(override val id: String, val engine: Engine) : Intent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Set the model and effort new chats on [engine] use. Null is the engine's default. */
@Serializable @SerialName("SetEngineDefault")
data class SetEngineDefault(override val id: String, val engine: Engine, val model: String?, val effort: String?) : Intent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Turn long context on or off for models that have it. */
@Serializable @SerialName("SetLongContext")
data class SetLongContext(override val id: String, val on: Boolean) : Intent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Set the permission level new chats start with. */
@Serializable @SerialName("SetDefaultPermission")
data class SetDefaultPermission(override val id: String, val level: PermissionLevel) : Intent {
    override val scope: IntentScope get() = IntentScope.LOCAL_ONLY
}

/** Give this node a new name. */
@Serializable @SerialName("RenameNode")
data class RenameNode(override val id: String, val name: String) : Intent {
    override val scope: IntentScope get() = IntentScope.LOCAL_ONLY
}

/** Install or repair the engine's runtime. */
@Serializable @SerialName("PrepareEngine")
data class PrepareEngine(override val id: String, val engine: Engine) : Intent {
    override val scope: IntentScope get() = IntentScope.LOCAL_ONLY
}

/** Start the engine's own sign-in. */
@Serializable @SerialName("StartSignIn")
data class StartSignIn(override val id: String, val engine: Engine) : Intent {
    override val scope: IntentScope get() = IntentScope.LOCAL_ONLY
}

/** Finish a sign-in with the code the user pasted. [code] is a secret and is never printed. */
@Serializable @SerialName("CompleteSignIn")
data class CompleteSignIn(override val id: String, val engine: Engine, val code: String) : Intent {
    override val scope: IntentScope get() = IntentScope.LOCAL_ONLY
    override fun toString(): String = "CompleteSignIn(id=$id, engine=$engine)"
}

/** Give up a sign-in under way. */
@Serializable @SerialName("CancelSignIn")
data class CancelSignIn(override val id: String, val engine: Engine) : Intent {
    override val scope: IntentScope get() = IntentScope.LOCAL_ONLY
}

/** Sign out of the engine. */
@Serializable @SerialName("SignOut")
data class SignOut(override val id: String, val engine: Engine) : Intent {
    override val scope: IntentScope get() = IntentScope.LOCAL_ONLY
}

/** Sign in one more Codex account. */
@Serializable @SerialName("AddCodexAccount")
data class AddCodexAccount(override val id: String) : Intent {
    override val scope: IntentScope get() = IntentScope.LOCAL_ONLY
}

/** Make a saved Codex account the active one. */
@Serializable @SerialName("SwitchCodexAccount")
data class SwitchCodexAccount(override val id: String, val accountId: String) : Intent {
    override val scope: IntentScope get() = IntentScope.LOCAL_ONLY
}

/** Forget a saved Codex account. */
@Serializable @SerialName("RemoveCodexAccount")
data class RemoveCodexAccount(override val id: String, val accountId: String) : Intent {
    override val scope: IntentScope get() = IntentScope.LOCAL_ONLY
}

/** Read the engine's sign-in status again. */
@Serializable @SerialName("RefreshAccount")
data class RefreshAccount(override val id: String, val engine: Engine) : Intent {
    override val scope: IntentScope get() = IntentScope.LOCAL_ONLY
}

/** Read the engine's usage again. */
@Serializable @SerialName("RefreshUsage")
data class RefreshUsage(override val id: String, val engine: Engine) : Intent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Read every engine's model catalog again. */
@Serializable @SerialName("RefreshModels")
data class RefreshModels(override val id: String) : Intent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Turn memory on or off. */
@Serializable @SerialName("SetMemoryEnabled")
data class SetMemoryEnabled(override val id: String, val on: Boolean) : Intent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Let memory learn from chats on its own, or not. */
@Serializable @SerialName("SetMemoryAutoLearn")
data class SetMemoryAutoLearn(override val id: String, val on: Boolean) : Intent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Set the hour of the nightly memory review; null turns it off. */
@Serializable @SerialName("SetMemoryNightlyHour")
data class SetMemoryNightlyHour(override val id: String, val hour: Int?) : Intent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Replace the memory profile with [text]. */
@Serializable @SerialName("WriteMemoryProfile")
data class WriteMemoryProfile(override val id: String, val text: String) : Intent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Clear the memory profile. */
@Serializable @SerialName("ClearMemory")
data class ClearMemory(override val id: String) : Intent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Put a saved backup of the memory profile back. */
@Serializable @SerialName("RestoreMemoryBackup")
data class RestoreMemoryBackup(override val id: String, val backupId: String) : Intent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Run the memory review now. */
@Serializable @SerialName("RunMemoryReviewNow")
data class RunMemoryReviewNow(override val id: String) : Intent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** The user accepted the consent text of [textVersion]. */
@Serializable @SerialName("AcceptConsent")
data class AcceptConsent(override val id: String, val textVersion: Int) : Intent {
    override val scope: IntentScope get() = IntentScope.LOCAL_ONLY
}

/** The user withdrew consent. */
@Serializable @SerialName("WithdrawConsent")
data class WithdrawConsent(override val id: String) : Intent {
    override val scope: IntentScope get() = IntentScope.LOCAL_ONLY
}

/** Look for a new version of the app. */
@Serializable @SerialName("CheckForUpdate")
data class CheckForUpdate(override val id: String) : Intent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Download the new version. */
@Serializable @SerialName("DownloadUpdate")
data class DownloadUpdate(override val id: String) : Intent {
    override val scope: IntentScope get() = IntentScope.LOCAL_ONLY
}

/** Install the downloaded version. */
@Serializable @SerialName("InstallUpdate")
data class InstallUpdate(override val id: String) : Intent {
    override val scope: IntentScope get() = IntentScope.LOCAL_ONLY
}

/** This UI has handled the [UiRequest] with [requestId]. */
@Serializable @SerialName("AcknowledgeRequest")
data class AcknowledgeRequest(override val id: String, val requestId: String) : Intent {
    override val scope: IntentScope get() = IntentScope.ANY_UI
}

/** Why the node refused an intent or a query. */
@Serializable(with = RefusalCodeSerializer::class)
enum class RefusalCode {
    NOT_FOUND,
    BUSY,
    NOT_ALLOWED,
    LOCAL_ONLY,
    UNSUPPORTED,
    INVALID,
    CONFLICT,
    NOT_READY,
    FAILED,

    /** A value this reader does not know. A UI never sends it; the node refuses an intent that holds it with `INVALID`. A UI draws it as the neutral case of its `when`. */
    UNKNOWN,
}

internal object RefusalCodeSerializer : LenientEnumSerializer<RefusalCode>("dev.androidagent.node.RefusalCode", RefusalCode.entries, RefusalCode.UNKNOWN)

/** The node's answer to [MikeNode.perform]. */
@Serializable
sealed interface IntentResult {
    val intentId: String
    /** The node took the intent on. [value] is set where the intent's comment says so. */
    @Serializable @SerialName("accepted") data class Accepted(override val intentId: String, val value: String? = null) : IntentResult
    /** [message] is a sentence for the user, in English. */
    @Serializable @SerialName("refused") data class Refused(override val intentId: String, val code: RefusalCode, val message: String) : IntentResult
    /**
     * A kind this reader does not know: the node did something this version cannot name, and
     * a UI reads the state to learn what. [intentId] is "" when the node did not send one.
     */
    @Serializable @SerialName("unrecognized") data class Unrecognized(override val intentId: String = "") : IntentResult
}
