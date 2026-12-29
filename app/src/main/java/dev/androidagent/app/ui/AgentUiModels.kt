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

package dev.androidagent.app.ui

import dev.androidagent.app.update.AppUpdateInfo
import dev.androidagent.app.update.UpdateStatus
import dev.androidagent.core.AccountStatus
import dev.androidagent.core.AgentModel
import dev.androidagent.core.AgentCommand
import dev.androidagent.core.AgentSkill
import dev.androidagent.core.AdbEndpoint
import dev.androidagent.a11y.A11yStatus
import dev.androidagent.core.AdbStatus
import dev.androidagent.core.AutomationOverview
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.ChatSession
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.RunState
import dev.androidagent.runtime.ClaudeBinaryPin
import dev.androidagent.runtime.ClaudeInstallPhase
import dev.androidagent.runtime.ClaudeInstallState
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.core.SetupChecklist
import dev.androidagent.core.SetupRow
import dev.androidagent.core.SetupSignals
import dev.androidagent.core.VoiceState
import dev.androidagent.uilogic.OutgoingMessage

/**
 * A file that is waiting to be sent with the next user message.
 * The root app owns the picker and decides how the path is resolved.
 */
data class PendingAttachment(
    val id: String,
    val name: String,
    val path: String? = null,
    val mimeType: String? = null,
    val sizeBytes: Long? = null,
    /** Where the agent already has the file, from the message it first went with. Then there is no [path]. */
    val sentPath: String? = null,
)

/**
 * An earlier message of the user's, back in the composer. Sending replaces it and everything after it.
 * [draft] and [attachments] are what stood there before and return afterwards.
 */
data class EditedMessage(
    val messageId: String,
    val draft: String,
    val attachments: List<PendingAttachment> = emptyList(),
    /** Its own files, kept here while another chat is open. */
    val files: List<PendingAttachment> = emptyList(),
)

data class WorkspaceFileItem(
    val path: String,
    val sizeBytes: Long? = null,
    val modifiedAt: Long? = null,
    val isDirectory: Boolean = false,
)

enum class AgentCardState { ACTIVE, COMPLETE, ERROR, BLOCKED }

data class ToolStatusCard(
    val id: String,
    val title: String,
    val detail: String = "",
    val state: AgentCardState = AgentCardState.ACTIVE,
)

data class AgentStatusCard(
    val id: String,
    val title: String,
    val detail: String = "",
    val state: AgentCardState = AgentCardState.COMPLETE,
)

/**
 * Android grants the app asks for outside the permission dialog flow. They are
 * changed in system Settings, so they are re-read when the app resumes rather
 * than observed.
 */
data class DevicePermissions(
    val overlay: Boolean = false,
    val notifications: Boolean = false,
    val installUnknownApps: Boolean = false,
    val microphone: Boolean = false,
)

/**
 * All data needed by the screen. It is intentionally free of ViewModel or
 * engine references so the root app can map its own flows into this state.
 */
data class AgentUiState(
    val usageRequested: Boolean = false,
    val usageOverview: List<dev.androidagent.core.AccountUsageRow> = emptyList(),
    val incomingShares: List<IncomingShare> = emptyList(),
    val parkedFiles: Map<String, List<PendingAttachment>> = emptyMap(),
    val importing: Map<String, Int> = emptyMap(),
    val sessions: List<ChatSession> = emptyList(),
    val activeSessionId: String? = null,
    val activeSessionTitle: String? = null,
    val messages: List<ChatMessage> = emptyList(),
    /** Messages sent from here, shown from the tap until, and as, the stored ones. Of any chat. */
    val outgoing: List<OutgoingMessage> = emptyList(),
    /** Voice messages that are not in their chat yet. Of any chat. */
    val voiceNotes: List<dev.androidagent.core.VoiceNote> = emptyList(),
    /** The voice message being recorded, for whichever chat. */
    val recording: dev.androidagent.uilogic.Recording? = null,
    val toolCards: List<ToolStatusCard> = emptyList(),
    val statusCards: List<AgentStatusCard> = emptyList(),
    val attachments: List<PendingAttachment> = emptyList(),
    val workspaceFiles: List<WorkspaceFileItem> = emptyList(),
    val discoveredEndpoints: List<AdbEndpoint> = emptyList(),
    /** The open chat's run. Other chats may be running beside it: see [runs]. */
    val runState: RunState = RunState(),
    /** The open chat as a paired computer has it now, over the live link; null when there is none. */
    val pcLive: dev.androidagent.remote.RemoteChatView? = null,
    /** Every chat running now, by chat. */
    val runs: Map<String, RunState> = emptyMap(),
    val childAgents: List<ChildAgentItem> = emptyList(),
    val queuedTurns: List<dev.androidagent.core.QueuedTurn> = emptyList(),
    /** The chats whose queued messages wait for the user, with why. */
    val queueHolds: Map<String, dev.androidagent.core.QueueHold> = emptyMap(),
    val tokenUsage: dev.androidagent.core.TokenUsage? = null,
    val usageLimits: List<dev.androidagent.core.UsageLimit> = emptyList(),
    /** When the shown quota was last read, for engines whose quota comes from a cached reading (Claude, Antigravity). */
    val usageReadAtMillis: Long? = null,
    val adbStatus: AdbStatus = AdbStatus(),
    val a11yStatus: A11yStatus = A11yStatus(declaredEnabled = false, connected = false),
    val permissions: DevicePermissions = DevicePermissions(),
    /** Holding the power button opens Mike. Changed in system Settings, so re-read on resume. */
    val isDefaultAssistant: Boolean = false,
    /** Calls use Gemini's voice, which needs no ChatGPT sign-in. */
    val geminiVoice: Boolean = false,
    /** Standing rules and the two permissions they need. Re-read on resume, like the rest. */
    val automations: AutomationsStatus = AutomationsStatus(),
    val runtimeStatus: RuntimeStatus = RuntimeStatus(),
    val codexUpdate: dev.androidagent.runtime.CodexUpdateInfo = dev.androidagent.runtime.CodexUpdateInfo(),
    /**
     * Why the tunnel to OpenAI last failed, in one sentence, or null when it
     * has not. Without this the user sees only a retry counter and a 502.
     */
    val networkDiagnostic: String? = null,
    val accountStatus: AccountStatus? = null,
    /** Every Codex sign-in saved on this phone and which one is live. */
    val savedAccounts: dev.androidagent.core.AccountVaultState = dev.androidagent.core.AccountVaultState(),
    /** Banked Codex resets by saved account id, as each account last reported them. */
    val resetCredits: Map<String, dev.androidagent.core.ResetCredits> = emptyMap(),
    /** Resets banked on the open chat's Antigravity sign-in, from its last `/usage` reading. */
    val antigravityResetCredits: dev.androidagent.core.ResetCredits? = null,
    /** An account switch is stopping and restarting Codex. */
    val isSwitchingAccount: Boolean = false,
    /** Starting each account's 5-hour window by itself when the last one ends. */
    val usageWindows: UsageWindowsUi = UsageWindowsUi(),
    val availableModels: List<String> = emptyList(),
    val modelCatalog: List<AgentModel> = emptyList(),
    val antigravityCatalogStatus: String? = null,
    val availableSkills: List<AgentSkill> = emptyList(),
    /** What the open chat's engine itself answers behind `/`; empty for Codex. */
    val availableCommands: List<AgentCommand> = emptyList(),
    val selectedModel: String? = null,
    val selectedReasoningEffort: String? = null,
    /** Chats may use a model's long context window (Claude's 1M); off keeps the standard window. */
    val longContext: Boolean = true,
    /** Turns sent from the composer run in Codex plan mode. */
    val planMode: Boolean = false,
    /** The open chat has full access: what Mike would ask about in it is allowed without asking. */
    val fullAccess: Boolean = false,
    val voiceState: VoiceState = VoiceState(),
    val voiceSessionId: String? = null,
    /** The call's work runs as ordinary turns of its chat, with a Stop of its own. */
    val voiceBridged: Boolean = false,
    /** Browse and type in child chats while the source voice conversation keeps talking. */
    val voiceBrowsing: Boolean = false,
    val voiceTranscript: String = "",
    val voiceTranscriptRole: String? = null,
    val voiceMuted: Boolean = false,
    val voiceChildUpdates: dev.androidagent.core.VoiceChildUpdateState = dev.androidagent.core.VoiceChildUpdateState(),
    /** Status line while a power-button press is setting up voice, before the call exists. */
    val voiceSummon: String? = null,
    /** Sends the user chose to always allow, for review in Settings. */
    val sendGrants: List<dev.androidagent.core.SendGrant> = emptyList(),
    val isDrawerOpen: Boolean = false,
    val isSettingsOpen: Boolean = false,
    /** The standing-rules sheet, opened from the panel's strip. */
    val isAutomationsOpen: Boolean = false,
    /** The overview of subagents, while it is open. */
    val subagents: SubagentsView? = null,
    /** The chat folder's file sheet is showing. */
    val isWorkspaceOpen: Boolean = false,
    /**
     * A chat's browser page, and the chat it belongs to. Written apart from
     * [activeSessionId], so it may briefly be another chat's: read it through
     * [activeBrowserPage].
     */
    val browserPage: dev.androidagent.web.BrowserPageState? = null,
    val browserPageChat: String? = null,
    /** The chat whose page fills the screen; any other chat shows its own conversation. */
    val browserOpenFor: String? = null,
    val isLoadingSessions: Boolean = false,
    val isLoadingMessages: Boolean = false,
    val isPreparingRuntime: Boolean = false,
    val isDiscoveringAdb: Boolean = false,
    val isPairing: Boolean = false,
    /** Why the last pairing failed, for the page it was started from; the chat's banner is hidden behind it. */
    val pairingError: String? = null,
    /** The last pairing was accepted and only the connection after it failed, as [pairingError] says. */
    val pairedNotConnected: Boolean = false,
    val isConnecting: Boolean = false,
    val isRefreshingAccount: Boolean = false,
    val isLoadingModels: Boolean = false,
    val isLoadingSkills: Boolean = false,
    /** The open chat's skills or commands could not be read, so a short list is not the whole list. */
    val skillsFailed: Boolean = false,
    val isLoadingWorkspace: Boolean = false,
    val workspaceError: String? = null,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val updateStatus: UpdateStatus = UpdateStatus.Idle,
    val updateInfo: AppUpdateInfo? = null,
    val isUpdateBannerVisible: Boolean = true,
    /** First-launch progress and the consent the user gave. Stored on the phone only. */
    val onboarding: dev.androidagent.core.OnboardingProgress = dev.androidagent.core.OnboardingProgress(),
    /** Computers Mike can work on over SSH. */
    val computers: List<dev.androidagent.remote.RemoteComputer> = emptyList(),
    /** The saved computers could not be opened: changed outside the app, so none is trusted. */
    val computersUnreadable: Boolean = false,
    /** The computer used when the user does not pick one. */
    val defaultComputerId: String? = null,
    /** The latest connect step per computer. */
    val computerSetup: Map<String, dev.androidagent.remote.RemoteSetup> = emptyMap(),
    val computerCodexVersions: Map<String, dev.androidagent.remote.CodexComputerVersion> = emptyMap(),
    val isComputersOpen: Boolean = false,
    /** Picking the folder a computer chat opens in. */
    val folderBrowser: FolderBrowserState? = null,
    /** Which computer and folder each computer chat runs in. */
    val remoteBindings: Map<String, dev.androidagent.remote.RemoteBinding> = emptyMap(),
    /** Per computer, its own Claude Code as last checked: whether a chat there can run on Claude, and with which models. */
    val computerClaude: Map<String, dev.androidagent.remote.ComputerClaude> = emptyMap(),
    /** Temporary login progress for each computer; no pasted codes or saved credentials. */
    val computerClaudeSignIn: Map<String, dev.androidagent.remote.ComputerClaudeSignInState> = emptyMap(),
    /** Folders the user picked on each computer. */
    val computerProjects: List<dev.androidagent.remote.RemoteProject> = emptyList(),
    /** Per computer, the conversations Codex keeps there, as last listed. */
    val pcThreads: Map<String, List<dev.androidagent.remote.ComputerConversation>> = emptyMap(),
    /** Per computer, why part of its conversation list is missing. */
    val pcThreadErrors: Map<String, String> = emptyMap(),
    /** Per computer, a quiet remark about its list that is not a failure. */
    val pcThreadNotices: Map<String, String> = emptyMap(),
    /** Computer chats whose history is being read again. */
    val pcSyncing: Set<String> = emptySet(),
    /** Per computer chat, what went wrong the last time its session was checked. */
    val pcSyncProblems: Map<String, String> = emptyMap(),
    /** Computer chats being handed to Claude Desktop. */
    val pcDesktopOpening: Set<String> = emptySet(),
    /** Computer chats whose conversation another Codex on the computer holds open. */
    val pcBusyChats: Set<String> = emptySet(),
    /** Computer chats being copied so Mike can continue them. */
    val pcForking: Set<String> = emptySet(),
    /** A file moving between a computer and this phone, for the progress banner. */
    val fileTransfer: dev.androidagent.core.FileTransfer? = null,
    /** Computers whose conversations are being listed right now. */
    val pcRefreshing: Set<String> = emptySet(),
    /** Keys of pinned chats ([LibraryChat.key]) and pinned projects ([PcProject.key]). */
    val pins: Set<String> = emptySet(),
    /** A chat whose earlier messages are coming from its computer: chat id to computer name. */
    val pcChatLoading: Map<String, String> = emptyMap(),
    /** Chats being compacted right now: chat id to the start time in epoch milliseconds. */
    val compacting: Map<String, Long> = emptyMap(),
    /** A computer Mike filled in for the user to check and finish. */
    val computerProposal: ComputerDraft? = null,
    /** Latest unsent text per chat, retained across navigation. */
    val composerSeeds: Map<String, String> = emptyMap(),
    /** Only an explicit incoming draft advances this; local draft echoes do not. */
    val composerDraftVersions: Map<String, Long> = emptyMap(),
    /** The earlier message being changed in a chat, by chat id. */
    val editing: Map<String, EditedMessage> = emptyMap(),
    /**
     * The engine the open chat runs on now. [selectedModel] and [usageLimits]
     * are this engine's. [modelCatalog] holds every engine's models the chat
     * can pick, and picking one of another engine moves the chat to it.
     */
    val activeEngine: EngineKind = EngineKind.CODEX,
    /**
     * A model of the other engine picked while the chat ran: [selectedModel]
     * is that engine's, the chat still runs on [activeEngine], and it moves
     * when it is free. Null otherwise.
     */
    val nextEngine: EngineKind? = null,
    /** The open chat's model or level was changed while it ran; the change is for its next message. */
    val nextModelPicked: Boolean = false,
    /** The engine a new chat starts on, chosen in onboarding or Settings. */
    val defaultEngine: EngineKind = EngineKind.CODEX,
    /** Claude subscription setup. [accountStatus] stays the Codex sign-in. */
    val claude: ClaudeUiState = ClaudeUiState(),
    /** The open chat's usage-limit plan, and its stop when it hit a limit. */
    val limits: ChatLimits = ChatLimits(),
    /** The sheet that sets what the open chat does at a usage limit. */
    val isLimitPlanOpen: Boolean = false,
) {
    /** The engine of [selectedModel], which the next message runs on. */
    val selectedEngine: EngineKind get() = nextEngine ?: activeEngine
}

/** An account or provider a chat can run as, offered when it hits a usage limit. */
data class LimitOption(
    val target: dev.androidagent.core.LimitTarget,
    /** "Codex" or "Claude". */
    val provider: String,
    /** The account's email, or the computer whose Claude it is. */
    val account: String?,
    /** Epoch millis at which it has usage again; null when it has usage now. */
    val freeAt: Long?,
    /** What the chat runs as now. */
    val current: Boolean,
)

/** What the open chat does at a usage limit, whether it stopped at one, and where it can go. */
data class ChatLimits(
    val plan: dev.androidagent.core.LimitPlan = dev.androidagent.core.LimitPlan(),
    val stop: dev.androidagent.core.LimitStop? = null,
    val options: List<LimitOption> = emptyList(),
) {
    fun option(target: dev.androidagent.core.LimitTarget): LimitOption? = options.firstOrNull { it.target.key == target.key }
}

/** Claude subscription setup: the one-time download and the sign-in. */
data class ClaudeUiState(
    val install: ClaudeInstallState = ClaudeInstallState(ClaudeInstallPhase.NOT_INSTALLED, totalBytes = ClaudeBinaryPin.CURRENT.size),
    val account: AccountStatus? = null,
    /** A sign-in step is running. */
    val busy: Boolean = false,
    /** When Claude last reported its limits, shown as their age; null when never. */
    val usageReadAtMillis: Long? = null,
    val version: String? = null,
) {
    /** Downloaded and signed in: Claude models can be picked in a chat on this phone. */
    val ready: Boolean get() = install.phase == ClaudeInstallPhase.INSTALLED && account?.signedIn == true
}

/** A computer as the add or edit form holds it, before it is saved. */
data class ComputerDraft(
    val id: String? = null,
    val label: String = "",
    val host: String = "",
    /** Optional second address, such as Tailscale, tried when [host] does not answer. */
    val vpnHost: String = "",
    val port: String = "22",
    val user: String = "",
    /** Blank on an edit keeps the saved password. */
    val password: String = "",
    val access: dev.androidagent.remote.RemoteAccess = dev.androidagent.remote.RemoteAccess.ASK,
    val isDefault: Boolean = false,
    /** Mike filled this in: the address must be checked before a password is typed. */
    val proposedByMike: Boolean = false,
)

data class FolderBrowserState(
    val computerId: String,
    val listing: dev.androidagent.remote.FolderListing? = null,
    val loading: Boolean = true,
    val error: String? = null,
)

/**
 * UI events are callbacks so the root app can keep all device and engine
 * operations behind its core gateways.
 */
/** Settings > Accounts: Mike starts each account's 5-hour window when the last one ends. */
data class UsageWindowsUi(
    val enabled: Boolean = false,
    /** A start is running now. */
    val busy: Boolean = false,
    /** Off, Android may land the start late under Doze. */
    val exactAlarms: Boolean = true,
    val rows: List<UsageWindowRow> = emptyList(),
)

/** One account: its name and what happens next ("Started 06:41 · next start 11:42"). */
data class UsageWindowRow(val name: String, val engine: dev.androidagent.core.EngineKind, val line: String, val failing: Boolean)

data class AgentUiActions(
    val onReadOverview: () -> Unit = {},
    val onDismissUsage: () -> Unit = {},
    val onShareTarget: (String?) -> Unit = {},
    val onDismissShare: () -> Unit = {},
    val onDrawerChanged: (Boolean) -> Unit = {},
    val onNewChat: () -> Unit = {},
    val onSelectSession: (String) -> Unit = {},
    /** The "+" menu: any file, pictures from the gallery, or one picture from the camera. */
    val onAttach: () -> Unit = {},
    val onAttachPhoto: () -> Unit = {},
    val onTakePhoto: () -> Unit = {},
    val onRemoveAttachment: (String) -> Unit = {},
    val onSend: (String, List<PendingAttachment>) -> Unit = { _, _ -> },
    /** Put a message whose run failed back into the composer of its chat. */
    val onUseAgain: (chat: String, text: String) -> Unit = { _, _ -> },
    /** Change an earlier message in the composer; the next send replaces it and what came after. */
    val onEditMessage: (chat: String, message: String) -> Unit = { _, _ -> },
    val onCancelEdit: (chat: String) -> Unit = {},
    /** Go on in a new chat that holds this one up to a message. */
    val onContinueFrom: (chat: String, message: String) -> Unit = { _, _ -> },
    val onSteer: (String) -> Unit = {},
    /** A message for after the running turn, as a turn of its own, with its attachments. */
    val onQueue: (String, List<PendingAttachment>) -> Unit = { _, _ -> },
    val onStop: () -> Unit = {},
    val onStopSession: (String) -> Unit = {},
    /** Give the phone's screen to this chat, whose call waits for it. */
    val onUseScreen: (String) -> Unit = {},
    val onBrowseVoiceChats: () -> Unit = {},
    val onReturnToVoice: () -> Unit = {},
    val onCancelQueued: (String) -> Unit = {},
    val onResumeQueue: () -> Unit = {},
    val onVoiceToggle: () -> Unit = {},
    /** Voice messages: the hold on the voice button, and what became of each. */
    val recording: RecordingControls = RecordingControls.None,
    /** Stop what the chat of a bridged call works on; the call goes on. */
    val onVoiceWorkStop: () -> Unit = {},
    val onVoiceMuteToggle: () -> Unit = {},
    val onVoiceChildUpdatesToggle: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onCloseSettings: () -> Unit = {},
    val onPrepareRuntime: () -> Unit = {},
    val onLogin: () -> Unit = {},
    val onLogout: () -> Unit = {},
    /** Sign in to one more account; the live one stays saved. */
    val onAddAccount: () -> Unit = {},
    /** Make a saved account the live one. Chats are untouched. */
    val onSwitchAccount: (String) -> Unit = {},
    /** Forget a saved account that is not live. */
    val onRemoveAccount: (String) -> Unit = {},
    val onRefreshAccount: () -> Unit = {},
    /** Turn the automatic start of 5-hour windows on or off. */
    val onUsageWindows: (Boolean) -> Unit = {},
    /** Start every window that is not running, now. */
    val onStartUsageWindows: () -> Unit = {},
    val onPair: (code: String, port: String) -> Unit = { _, _ -> },
    val onConnect: (port: String) -> Unit = {},
    val onDiscover: () -> Unit = {},
    val onOpenWirelessSettings: () -> Unit = {},
    /** Switch Wireless debugging on from inside Mike; opens its Settings screen when Mike cannot. */
    val onTurnOnWireless: () -> Unit = {},
    val onOpenAccessibilitySettings: () -> Unit = {},
    val onOpenAssistantSettings: () -> Unit = {},
    /** Notification access: the one permission no app can grant itself, and rules need it. */
    val onOpenNotificationAccess: () -> Unit = {},
    /** Alarms & reminders, so a rule that says 19:00 lands at 19:00 rather than whenever. */
    val onOpenExactAlarmSettings: () -> Unit = {},
    /** Open the rules list from the panel's strip. */
    val onOpenAutomations: () -> Unit = {},
    val onCloseAutomations: () -> Unit = {},
    /** The overview of the subagents of a chat, or of every chat for null. */
    val onOpenSubagents: (String?) -> Unit = {},
    val onCloseSubagents: () -> Unit = {},
    /** End a subagent that an earlier start of Mike lost sight of, on its computer. */
    val onEndSubagent: (String) -> Unit = {},
    /** Ask for the same work again, as a new subagent. */
    val onRepeatSubagent: (String) -> Unit = {},
    /** Turn one rule on or off. */
    val onToggleRule: (id: String, enabled: Boolean) -> Unit = { _, _ -> },
    /** Fire one rule now: naming it supplies its trigger, nothing else is waived. */
    val onRunRule: (String) -> Unit = {},
    /** Delete one rule for good. The screen asks first. */
    val onDeleteRule: (String) -> Unit = {},
    /** A rule's editable values: times, days, numbers and text. Empty when it cannot be read. */
    val ruleEditFields: (String) -> List<dev.androidagent.core.AutomationEditField> = { emptyList() },
    /** Save the edit form. Null on success, else the reason it was refused. */
    val onSaveRule: (id: String, values: Map<String, String>) -> String? = { _, _ -> null },
    val onOpenAppInfo: () -> Unit = {},
    val onOpenOverlayPermission: () -> Unit = {},
    val onDisconnect: () -> Unit = {},
    val onForgetPairing: () -> Unit = {},
    val onModelSelected: (String) -> Unit = {},
    val onRefreshModels: () -> Unit = {},
    val onReasoningEffortSelected: (String?) -> Unit = {},
    val onLongContextChanged: (Boolean) -> Unit = {},
    val onFullAccessChanged: (Boolean) -> Unit = {},
    val onRenameSession: (sessionId: String, title: String) -> Unit = { _, _ -> },
    val onCompact: () -> Unit = {},
    /** Open or close the sheet that sets what this chat does at a usage limit. */
    val onOpenLimitPlan: () -> Unit = {},
    val onCloseLimitPlan: () -> Unit = {},
    val onSaveLimitPlan: (dev.androidagent.core.LimitPlan) -> Unit = {},
    /** The stopped chat goes on by itself once its usage resets. */
    val onContinueAtReset: () -> Unit = {},
    val onCancelLimitWait: () -> Unit = {},
    /** Try the stopped chat again now, on what it runs as. */
    val onContinueNow: () -> Unit = {},
    /** Move the stopped chat to another account or provider and go on there. */
    val onSwitchAfterLimit: (dev.androidagent.core.LimitTarget) -> Unit = {},
    val onDismissLimit: () -> Unit = {},
    val onTogglePlanMode: () -> Unit = {},
    val onShowStatus: () -> Unit = {},
    val onDeleteSession: (String) -> Unit = {},
    val onTogglePin: (key: String) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onDismissError: () -> Unit = {},
    val onOpenWorkspaceFiles: () -> Unit = {},
    val onOpenWorkspaceFile: (WorkspaceFileItem) -> Unit = {},
    val onShareWorkspaceFile: (WorkspaceFileItem) -> Unit = {},
    val onCloseWorkspaceFiles: () -> Unit = {},
    val onOpenBrowser: () -> Unit = {},
    val onCloseBrowser: () -> Unit = {},
    // Each takes the key of the page the user acted on, never "the open chat's",
    // which may have changed by the time a click or a disposal arrives.
    val onBrowserTakeControl: (pageKey: String) -> Unit = {},
    val onBrowserGiveBack: (pageKey: String) -> Unit = {},
    val onBrowserClosePage: (pageKey: String) -> Unit = {},
    /** Switch that page between the desktop and the mobile site. */
    val onBrowserToggleLayout: (pageKey: String) -> Unit = {},
    /** Put that page in this frame; false when it no longer exists. */
    val onAttachBrowser: (pageKey: String, frame: dev.androidagent.web.BrowserFrame) -> Boolean = { _, _ -> false },
    val onDetachBrowser: (pageKey: String, frame: dev.androidagent.web.BrowserFrame) -> Unit = { _, _ -> },
    val onApproval: (requestId: String, allow: Boolean) -> Unit = { _, _ -> },
    /** The user's answer to an `ask_user` question; null when they skip it. */
    val onAnswerQuestion: (questionId: String, answer: String?) -> Unit = { _, _ -> },
    /** A `show_ui` panel's answer: the button tapped (null when closed) and what was filled in. */
    val onAnswerPanel: (panelId: String, button: String?, values: Map<String, String>) -> Unit = { _, _, _ -> },
    /** A tap on a panel's action tile: the app runs its tool call at once. */
    val onPanelAction: (panelId: String, actionId: String, turnOn: Boolean) -> Unit = { _, _, _ -> },
    /** The user let go of a live slider: the app runs its tool call with this value. */
    val onPanelSlider: (panelId: String, sliderId: String, value: Double) -> Unit = { _, _, _ -> },
    /** Allow a send and remember it for this contact or this whole app. */
    val onReloadSkills: () -> Unit = {},
    val onApproveAlways: (requestId: String, scope: dev.androidagent.core.ApprovalScope) -> Unit = { _, _ -> },
    val onRemoveSendGrant: (dev.androidagent.core.SendGrant) -> Unit = {},
    val onCheckForUpdates: () -> Unit = {},
    val onDownloadUpdate: () -> Unit = {},
    val onInstallUpdate: () -> Unit = {},
    val onDismissUpdateBanner: () -> Unit = {},
    val onOpenInstallPermission: () -> Unit = {},
    val onOpenNotificationSettings: () -> Unit = {},
    /** Open the pairing dialog and read the code from it instead of asking for it. */
    val onCapturePairing: () -> Unit = {},
    val onDismissInfo: () -> Unit = {},
    /** Leave the welcome screen for the consent screen. */
    val onOnboardingWelcomed: () -> Unit = {},
    /** The user checked every consent statement. */
    val onAcceptConsent: () -> Unit = {},
    /** Leave the handover screen for the chat. */
    val onFinishOnboarding: () -> Unit = {},
    /** Stop, sign out and forget the consent. Screen access has to be turned off by hand. */
    val onWithdrawConsent: () -> Unit = {},
    /** Start a chat in which Mike turns on wireless debugging and pairs, asking first. */
    val onLetMikeSetUpWireless: () -> Unit = {},
    val onOpenComputers: () -> Unit = {},
    val onCloseComputers: () -> Unit = {},
    /** Save a new or edited computer, then connect to it. */
    val onSaveComputer: (ComputerDraft) -> Unit = {},
    val onRemoveComputer: (String) -> Unit = {},
    val onSetDefaultComputer: (String) -> Unit = {},
    /** Connect to a computer and pick a folder: it becomes a project with a new chat. */
    val onNewProject: (computerId: String) -> Unit = {},
    /** A new chat in a project folder on a computer. */
    val onNewChatInProject: (computerId: String, path: String) -> Unit = { _, _ -> },
    /** Open a conversation Codex keeps on the computer as a chat here. */
    val onOpenPcThread: (computerId: String, threadId: String, engine: EngineKind) -> Unit = { _, _, _ -> },
    val onSyncPcChat: (sessionId: String) -> Unit = {},
    val onOpenClaudeDesktop: (sessionId: String) -> Unit = {},
    /** List the computers' conversations again. */
    val onRefreshPcThreads: () -> Unit = {},
    /** Try the computer's connection again from the side panel. */
    val onReconnectComputer: (computerId: String) -> Unit = {},
    /** Open a computer's Tailscale approval page; coming back to the app connects again. */
    val onOpenTailscaleApproval: (computerId: String, url: String) -> Unit = { _, _ -> },
    /** Before the first message: run this chat on the phone (null) or in a computer folder. */
    val onMoveNewChat: (computerId: String?, path: String?) -> Unit = { _, _ -> },
    val onComputerProposalShown: () -> Unit = {},
    /** Continue a computer conversation that is held open elsewhere in a copy with its history. */
    val onForkPcChat: (sessionId: String) -> Unit = {},
    /** Look again whether the computer still holds this chat's conversation open. */
    val onCheckPcChatBusy: (sessionId: String) -> Unit = {},
    val onComposerDraftChanged: (sessionId: String, text: String) -> Unit = { _, _ -> },
    /** Hand text to another app, such as the PC setup steps to email to oneself. */
    val onShareText: (String) -> Unit = {},
    /** Connect, install Codex if needed, and use Mike's active account. */
    val onConnectComputer: (String) -> Unit = {},
    val onComputerClaudeLogin: (computerId: String) -> Unit = {},
    val onComputerClaudeCode: (computerId: String, code: String) -> Unit = { _, _ -> },
    val onCancelComputerClaudeLogin: (computerId: String) -> Unit = {},
    val onCheckComputerClaude: (computerId: String) -> Unit = {},
    val onOpenUrl: (String) -> Unit = {},
    /** Show the folders in one folder of a computer; blank is its home folder. */
    val onBrowseFolder: (computerId: String, path: String) -> Unit = { _, _ -> },
    val onCloseFolderBrowser: () -> Unit = {},
    /** Start a chat that runs on the computer, in this folder. */
    val onOpenFolderChat: (computerId: String, path: String) -> Unit = { _, _ -> },
    /** The engine new chats start on. */
    val onDefaultEngine: (EngineKind) -> Unit = {},
    /** Download Claude Code, after the user saw its size. */
    val onDownloadClaude: () -> Unit = {},
    val onCancelClaudeDownload: () -> Unit = {},
    /** Start `claude auth login` and open its page. */
    val onClaudeLogin: () -> Unit = {},
    /** Hand the pasted code to the waiting sign-in. The code is not kept anywhere. */
    val onClaudeCode: (String) -> Unit = {},
    val onClaudeLogout: () -> Unit = {},
    /** Read the open chat's engine quota again. */
    val onRefreshUsage: () -> Unit = {},
)

/** The setup checklist for this state, so no screen assembles the signals itself. */
internal fun AgentUiState.setupRows(): List<SetupRow> = SetupChecklist.rows(setupSignals())

/** Which first-launch screen to show, or [dev.androidagent.core.OnboardingStep.DONE]. */
internal fun AgentUiState.onboardingStep(): dev.androidagent.core.OnboardingStep =
    dev.androidagent.core.Onboarding.step(onboarding, setupSignals())

internal fun AgentUiState.setupSignals(): SetupSignals = SetupSignals(
        runtimePhase = runtimeStatus.phase,
        // Either engine is enough to chat: a Claude-only user is signed in.
        signedIn = if (claude.account?.signedIn == true) true else accountStatus?.signedIn,
        loginPending = (accountStatus?.signedIn == false && accountStatus?.loginUrl != null) ||
            (claude.account?.signedIn == false && claude.account?.loginUrl != null),
        a11yConnected = a11yStatus.connected,
        a11yDeclared = a11yStatus.declaredEnabled,
        overlayGranted = permissions.overlay,
        notificationsGranted = permissions.notifications,
        installUpdatesGranted = permissions.installUnknownApps,
        microphoneGranted = permissions.microphone,
        adbPhase = adbStatus.phase,
        adbPort = adbStatus.port,
        adbWirelessDebugging = adbStatus.wirelessDebugging,
        adbPaired = adbStatus.paired,
        adbPairingRejected = adbStatus.pairingRejected,
    )

internal fun EngineEvent.Approval.detailsText(): String = details.toString().removeSurrounding("{", "}")

/**
 * The standing rules, as the panel and the settings screen read them.
 *
 * The [overview] is decided in `:core` — which rules are chips, which sentence
 * the strip shows, whether the chat name wears its dot — so this carries it
 * rather than recomputing anything. The two permissions ride alongside because
 * they are the reason a rule is blocked, and only the Android side can read
 * them.
 */
data class AutomationsStatus(
    val overview: AutomationOverview = AutomationOverview.EMPTY,
    /** Granted by hand in Settings; no app can grant it itself. */
    val notificationAccess: Boolean = false,
    /** False means a rule that says 19:00 may land an hour later under Doze. */
    val exactAlarms: Boolean = true,
    /** What keeps rules from running on this phone now, in words. */
    val troubles: List<String> = emptyList(),
) {
    val total: Int get() = overview.summaries.size

    /** The settings hub row, where there is space for one line and no chips. */
    val summary: String
        get() = when {
            total == 0 -> "No rules yet"
            overview.enabled > 0 && troubles.isNotEmpty() -> "${overview.enabled} on · some may not run"
            overview.blocked > 0 -> "${overview.enabled} on · ${overview.blocked} cannot run on this phone"
            overview.off > 0 -> "${overview.enabled} on · ${overview.off} off"
            else -> "${overview.enabled} on"
        }
}
