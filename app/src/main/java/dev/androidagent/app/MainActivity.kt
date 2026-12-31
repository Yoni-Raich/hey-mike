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

package dev.androidagent.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.webkit.MimeTypeMap
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.androidagent.app.assist.AssistLaunch
import dev.androidagent.app.ui.*
import dev.androidagent.core.KeepAwakePolicy
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import dev.androidagent.uilogic.mimeTypeFor

private const val STATE_PENDING_SHOT = "pending_shot"
/** With [QuestionNotifier.EXTRA_OPEN_CHAT]: open that chat with its browser page in front. */
internal const val EXTRA_OPEN_BROWSER = "dev.androidagent.app.OPEN_BROWSER"

class MainActivity : ComponentActivity() {
    private val model: AgentViewModel by viewModels()
    private var askedForNotifications = false
    private var pickerChat: String? = null
    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), ::picked)
    private val mediaPicker = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(), ::picked)

    private fun picked(uris: List<android.net.Uri>) {
        val chat = pickerChat
        pickerChat = null
        if (uris.isEmpty()) return
        if (chat == null) return model.error("Please open the chat and select the files again.")
        model.addAttachments(chat, uris)
    }

    private fun pickFiles(media: Boolean) {
        pickerChat = model.ui.value.activeSessionId ?: return model.error("Wait for the chat to open, then try again.")
        try {
            if (media) mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            else filePicker.launch(arrayOf("*/*"))
        } catch (_: android.content.ActivityNotFoundException) {
            pickerChat = null
            model.error("No picker available. Try sharing from another app.")
        }
    }

    // Where the camera is told to write. Kept across recreation: the camera
    // app can push this activity out of memory while it is open.
    private var pendingShot: File? = null
    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val shot = pendingShot.also { pendingShot = null } ?: return@registerForActivityResult
        if (taken && shot.length() > 0) {
            val at = java.text.SimpleDateFormat("yyyy-MM-dd HH.mm.ss", java.util.Locale.US).format(java.util.Date())
            model.addAttachment(FileProvider.getUriForFile(this, "$packageName.files", shot), deleteAfter = shot, name = "Photo $at.jpg")
        } else {
            shot.delete()
        }
    }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { model.refreshPermissions() }
    private val capabilityPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        model.graph.runtimePermissions.complete(result)
        model.refreshPermissions()
    }
    // Set while the permission dialog is up for an assistant press, so the
    // grant starts voice the assistant way rather than toggling it.
    private var voiceForAssistant = false
    private var pendingAutomationVoice: dev.androidagent.core.AutomationVoiceRequest? = null
    private val microphonePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        model.refreshPermissions()
        val forAssistant = voiceForAssistant.also { voiceForAssistant = false }
        val automation = pendingAutomationVoice.also { pendingAutomationVoice = null }
        if (granted) { ensureService(); if (forAssistant) model.startAssistantVoice(automation) else model.toggleVoice() }
        else model.error("Microphone permission is required for voice.")
    }
    // The hold that asked is over by the time the user answers: the next one records.
    private val recordingPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        model.refreshPermissions()
        if (!granted) model.error("Microphone permission is required for voice messages.")
    }
    private val recording by lazy {
        object : dev.androidagent.app.ui.RecordingControls by model.voiceNotes {
            override fun start(): Boolean {
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    recordingPermission.launch(Manifest.permission.RECORD_AUDIO)
                    return false
                }
                return model.voiceNotes.start()
            }
            override fun release(): Boolean { ensureService(); return model.voiceNotes.release() }
            override fun send() { ensureService(); model.voiceNotes.send() }
            override fun retry(id: String) { ensureService(); model.voiceNotes.retry(id) }
            override fun sendAgain(chat: String, path: String) { ensureService(); model.voiceNotes.sendAgain(chat, path) }
        }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(AssistLaunch.EXTRA_START_VOICE, voiceForAssistant)
        pendingAutomationVoice?.let { outState.putString(AssistLaunch.EXTRA_AUTOMATION_VOICE, it.toJson()) }
        super.onSaveInstanceState(outState)
        outState.putString("picker_chat", pickerChat)
        pendingShot?.let { outState.putString(STATE_PENDING_SHOT, it.absolutePath) }
    }

    /** Open the camera for one picture, written to a file only this app can hand out. */
    private fun takePhoto() {
        val shot = File(File(cacheDir, "captures").apply { mkdirs() }, "${UUID.randomUUID()}.jpg")
        pendingShot = shot
        try {
            camera.launch(FileProvider.getUriForFile(this, "$packageName.files", shot))
        } catch (_: ActivityNotFoundException) {
            pendingShot = null
            model.error("This phone has no camera app to take a picture with.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (BuildConfig.DEBUG) latencyProbe = UiLatencyProbe(window.decorView).apply {
            enabled = intent.getBooleanExtra(UiLatencyProbe.EXTRA, false)
        }
        voiceForAssistant = savedInstanceState?.getBoolean(AssistLaunch.EXTRA_START_VOICE) == true
        pendingAutomationVoice = savedInstanceState?.getString(AssistLaunch.EXTRA_AUTOMATION_VOICE)?.let {
            runCatching { dev.androidagent.core.AutomationVoiceRequest.fromJson(it) }.getOrNull()
        }
        pickerChat = savedInstanceState?.getString("picker_chat")
        pendingShot = savedInstanceState?.getString(STATE_PENDING_SHOT)?.let(::File)
        model.graph.runtimePermissions.attach(this, capabilityPermissions)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK))
        setContent {
            val state by model.ui.collectAsStateWithLifecycle()
            val access by model.graph.phoneAccess.prompt.collectAsStateWithLifecycle()
            val catalogPrompt = model.graph.desktopChatSync.openRequest
            val asked by catalogPrompt.collectAsStateWithLifecycle()
            if (access == null) asked?.let { request ->
                val thread = request.conversation
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { catalogPrompt.compareAndSet(request, null) },
                    title = { androidx.compose.material3.Text("Open this conversation in Mike?") },
                    text = { androidx.compose.material3.Text("${request.peer} asked to open “${thread.title}”. This imports its messages into Mike and syncs them with paired desktops.") },
                    confirmButton = { androidx.compose.material3.TextButton(onClick = {
                        if (catalogPrompt.compareAndSet(request, null)) {
                            ensureService()
                            model.openPcThread(request.computer, thread.id, thread.engine)
                        }
                    }) { androidx.compose.material3.Text("Open and sync") } },
                    dismissButton = { androidx.compose.material3.TextButton(onClick = {
                        catalogPrompt.compareAndSet(request, null)
                    }) { androidx.compose.material3.Text("Cancel") } },
                )
            }
            access?.let { request ->
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { request.answer.complete(false) },
                    title = { androidx.compose.material3.Text("Allow Codex on this computer?") },
                    text = { androidx.compose.material3.Text(
                        "${request.name} wants to use ${request.account} for up to 15 minutes. " +
                        "Only allow a trusted computer. It will receive an access token and can use your quota. " +
                        "Leaving Mike stops sharing. A copied token may still work until it expires."
                    ) },
                    confirmButton = { androidx.compose.material3.TextButton(
                        onClick = { request.answer.complete(true) }
                    ) { androidx.compose.material3.Text("Allow once") } },
                    dismissButton = { androidx.compose.material3.TextButton(
                        onClick = { request.answer.complete(false) }
                    ) { androidx.compose.material3.Text("Deny") } },
                )
            }
            // The visible activity uses a window flag only. The background
            // foreground service owns the screen wake lock while active, so
            // the user's display timeout and system settings are never written.
            val keepAwake = KeepAwakePolicy.shouldKeepAwake(state.runState, state.voiceState) || state.recording?.running == true
            LaunchedEffect(keepAwake) {
                if (keepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            DisposableEffect(Unit) {
                onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            }
            // Handed down as a reader so the sphere redraws on every level
            // change without recomposing the screen.
            val voiceLevel = model.graph.voice.level.collectAsStateWithLifecycle()
            val readVoiceLevel = remember(voiceLevel) { { voiceLevel.value } }
            androidx.compose.runtime.CompositionLocalProvider(
                dev.androidagent.app.ui.LocalRemoteMedia provides model.graph.remoteMedia,
                dev.androidagent.app.ui.LocalVoicePlayer provides model.graph.voicePlayer,
            ) {
                AndroidAgentScreen(state, actions(), voiceLevel = readVoiceLevel)
            }
        }
        ensureService()
        model.prepare()
        // Not on recreation: a rotation must not reopen a conversation the
        // user already ended.
        val fromAssistant = savedInstanceState == null && handleAssistantPress(intent)
        if (savedInstanceState == null) { openAskedChat(intent); handleEntry(intent) }
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) { dev.androidagent.app.entry.LauncherShortcuts.publish(applicationContext) }
        val fromCapabilityRequest = intent.getBooleanExtra(RuntimePermissionBroker.EXTRA_CAPABILITY_PERMISSION_REQUEST, false)
        intent.removeExtra(RuntimePermissionBroker.EXTRA_CAPABILITY_PERMISSION_REQUEST)
        // First launch asks for this on its own screen, with a reason; asking
        // at launch put a system dialog in front of the welcome.
        val onboarded = model.ui.value.onboarding.finished
        if (onboarded && !fromAssistant && !fromCapabilityRequest && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askedForNotifications = true
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasExtra(UiLatencyProbe.EXTRA)) latencyProbe?.enabled = BuildConfig.DEBUG && intent.getBooleanExtra(UiLatencyProbe.EXTRA, false)
        handleAssistantPress(intent)
        openAskedChat(intent)
        handleEntry(intent)
    }

    /** A share from another app, or the New chat launcher shortcut. */
    private fun handleEntry(intent: Intent?) {
        intent ?: return
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        when (intent.action) {
            dev.androidagent.app.widget.UsageWidget.OPEN_USAGE -> model.editUi {
                it.copy(usageRequested = true, isSettingsOpen = false, isDrawerOpen = false, isWorkspaceOpen = false,
                    isComputersOpen = false, isAutomationsOpen = false, subagents = null, browserOpenFor = null)
            }
            dev.androidagent.app.entry.EntryActions.ACTION_NEW_CHAT -> {
                model.editUi { it.copy(isSettingsOpen = false, isDrawerOpen = false, isWorkspaceOpen = false, isComputersOpen = false, isAutomationsOpen = false, subagents = null) }
                model.newChat()
            }
            dev.androidagent.app.entry.EntryActions.ACTION_SHARE -> {
                val text = intent.getStringExtra(dev.androidagent.app.entry.EntryActions.EXTRA_SHARE_TEXT)
                val uris = androidx.core.content.IntentCompat.getParcelableArrayListExtra(intent, dev.androidagent.app.entry.EntryActions.EXTRA_SHARE_URIS, android.net.Uri::class.java).orEmpty()
                model.receiveShare(text, uris)
            }
            else -> return
        }
        // Handled once: a rotation or a return from Recents must not repeat it.
        intent.action = null
    }

    /**
     * A tap on a question's notification opens the chat that asked. Mike
     * handing the user a page opens that chat with its page in front.
     */
    private fun openAskedChat(intent: Intent?) {
        val chat = intent?.getStringExtra(QuestionNotifier.EXTRA_OPEN_CHAT) ?: return
        val browser = intent.getBooleanExtra(EXTRA_OPEN_BROWSER, false)
        intent.removeExtra(QuestionNotifier.EXTRA_OPEN_CHAT)
        intent.removeExtra(EXTRA_OPEN_BROWSER)
        model.editUi { it.copy(isSettingsOpen = false, isDrawerOpen = false, isWorkspaceOpen = false, isComputersOpen = false, isAutomationsOpen = false, subagents = null) }
        model.select(chat)
        if (browser) model.editUi { it.copy(browserOpenFor = chat) }
    }

    /**
     * The power button was held with Mike as the digital assistant: close
     * whatever sheet is open and go straight into a live voice conversation.
     * Returns whether the intent was an assistant press.
     */
    private fun handleAssistantPress(intent: Intent?): Boolean {
        if (intent?.getBooleanExtra(AssistLaunch.EXTRA_START_VOICE, false) != true) return false
        val automationJson = intent.getStringExtra(AssistLaunch.EXTRA_AUTOMATION_VOICE)
        intent.removeExtra(AssistLaunch.EXTRA_START_VOICE)
        intent.removeExtra(AssistLaunch.EXTRA_AUTOMATION_VOICE)
        // Reopening from Recents replays the press that created the task.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return false
        val automation = if (automationJson == null) null else try {
            dev.androidagent.core.AutomationVoiceRequest.fromJson(automationJson).also { it.requireCurrent() }
        } catch (failure: Exception) {
            model.error(failure.message ?: "The voice automation could not start.")
            return true
        }
        model.editUi { it.copy(isSettingsOpen = false, isDrawerOpen = false, isWorkspaceOpen = false) }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            ensureService()
            model.startAssistantVoice(automation)
        } else {
            voiceForAssistant = true
            pendingAutomationVoice = automation
            microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
        }
        return true
    }
    override fun onStart() {
        super.onStart()
        model.graph.frontWindows.started(this)
        // The app owns the foreground surface. Keep the run state in the
        // overlay, but remove its window until another app is visible.
        model.graph.overlay.setAppForeground(true)
        model.graph.appInFront.value = true
        model.graph.desktopChatSync.foreground(true)
        model.graph.nodeLink.foreground(true)
    }
    override fun onStop() {
        // Another window of Mike may have opened over this one: then Mike is still in front.
        if (model.graph.frontWindows.stopped(this)) leftScreen()
        super.onStop()
    }
    private fun leftScreen() {
        model.graph.recorder.interrupt()
        model.graph.voicePlayer.pause()
        model.graph.overlay.setAppForeground(false)
        model.graph.appInFront.value = false
        model.graph.phoneAccess.stop()
        model.graph.desktopChatSync.foreground(false)
        model.graph.nodeLink.foreground(false)
    }
    // Every grant the checklist tracks is flipped in a system Settings screen,
    // so the app is always stopped and resumed around the change.
    override fun onResume() {
        super.onResume()
        model.graph.runtimePermissions.resumed(this)
        model.graph.foregroundActivity = java.lang.ref.WeakReference(this)
        model.appResumed()
        model.refreshAccount(); model.refreshPermissions(); model.refreshAssistantRole(); model.refreshAutomations()
    }
    override fun onPause() {
        model.graph.runtimePermissions.paused(this)
        if (model.graph.foregroundActivity?.get() === this) model.graph.foregroundActivity = null
        super.onPause()
    }
    override fun onDestroy() {
        latencyProbe?.close()
        model.graph.runtimePermissions.detach(this)
        super.onDestroy()
    }
    private var latencyProbe: UiLatencyProbe? = null
    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_UP) latencyProbe?.input()
        return super.dispatchTouchEvent(event)
    }
    private fun ensureService() { runCatching { ContextCompat.startForegroundService(this, Intent(this, AgentService::class.java)) }.onFailure { model.error("Could not start the agent service: ${it.message}") } }
    private fun actions() = AgentUiActions(
        recording = recording,
        onDrawerChanged = { open -> model.editUi { it.copy(isDrawerOpen = open) } },
        onOpenComputers = { ensureService(); model.openComputers() },
        onCloseComputers = { model.editUi { it.copy(isComputersOpen = false, folderBrowser = null) } },
        onSaveComputer = { draft -> ensureService(); model.saveComputer(draft) },
        onRemoveComputer = { id -> model.removeComputer(id) },
        onSetDefaultComputer = { id -> model.setDefaultComputer(id) },
        onNewProject = { id -> ensureService(); model.newProject(id) },
        onNewChatInProject = { id, path -> model.openFolderChat(id, path) },
        onOpenPcThread = { id, thread, engine -> ensureService(); model.openPcThread(id, thread, engine) },
        onSyncPcChat = { id -> model.syncPcChat(id) },
        onOpenClaudeDesktop = { id -> model.openClaudeDesktop(id) },
        onRefreshPcThreads = { ensureService(); model.refreshPcThreads() },
        onReconnectComputer = { id -> ensureService(); model.reconnectComputer(id) },
        onMoveNewChat = { id, path -> model.moveNewChat(id, path) },
        onComputerProposalShown = { model.editUi { it.copy(computerProposal = null) } },
        onForkPcChat = { id -> model.forkPcChat(id) },
        onCheckPcChatBusy = { id -> model.checkPcChatBusy(id) },
        onComposerDraftChanged = model::composerDraftChanged,
        onShareText = { text ->
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            runCatching { startActivity(Intent.createChooser(send, "Share")) }
                .onFailure { model.error("No app on this phone can share text.") }
        },
        onConnectComputer = { id -> ensureService(); model.connectComputer(id) },
        onComputerClaudeLogin = { id -> ensureService(); model.computerClaudeLogin(id) },
        onComputerClaudeCode = { id, code -> model.computerClaudeCode(id, code) },
        onCancelComputerClaudeLogin = { id -> model.cancelComputerClaudeLogin(id) },
        onCheckComputerClaude = { id -> ensureService(); model.checkComputerClaude(id) },
        onOpenTailscaleApproval = { id, url ->
            model.openedTailscaleApproval(id)
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                .onFailure { model.error("No app on this phone can open $url") }
        },
        onOpenUrl = { url ->
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                .onFailure { model.error("No app on this phone can open $url") }
        },
        onBrowseFolder = { id, path -> model.browseFolder(id, path) },
        onCloseFolderBrowser = { model.editUi { it.copy(folderBrowser = null) } },
        onOpenFolderChat = { id, path -> model.openFolderChat(id, path) },
        onNewChat = { model.newChat() },
        onSelectSession = model::select,
        onReadOverview = model::readOverview,
        onDismissUsage = { model.editUi { it.copy(usageRequested = false) } },
        onShareTarget = model::chooseShareTarget,
        onDismissShare = model::dismissShare,
        onAttach = { pickFiles(false) },
        onAttachPhoto = { pickFiles(true) },
        onTakePhoto = ::takePhoto,
        onRemoveAttachment = model::removeAttachment,
        onUseAgain = model::useAgain,
        onEditMessage = model::editMessage,
        onCancelEdit = model::cancelEdit,
        onContinueFrom = { chat, message -> ensureService(); model.continueFrom(chat, message) },
        onSend = { text, attachments -> ensureService(); model.send(text, attachments) },
        onSteer = { model.steer(it) },
        onQueue = model::enqueue,
        onStop = model::stop,
        onStopSession = model::stopSession,
        onUseScreen = model::useScreen,
        onBrowseVoiceChats = model::browseVoiceChats,
        onReturnToVoice = model::returnToVoice,
        onCancelQueued = model::cancelQueued,
        onResumeQueue = { model.resumeQueue() },
        onVoiceToggle = ::toggleVoice,
        onVoiceWorkStop = model::stopVoiceWork,
        onVoiceMuteToggle = model::toggleVoiceMute,
        onVoiceChildUpdatesToggle = model::toggleVoiceChildUpdates,
        onOpenSettings = { model.editUi { it.copy(isSettingsOpen = true) } },
        onCloseSettings = { model.editUi { it.copy(isSettingsOpen = false) } },
        onOpenAutomations = {
            // The strip is a snapshot from the last resume; re-read before
            // showing the list, so a rule turned on elsewhere is already there.
            model.refreshAutomations()
            model.editUi { it.copy(isAutomationsOpen = true) }
        },
        onCloseAutomations = { model.editUi { it.copy(isAutomationsOpen = false) } },
        onOpenSubagents = { chat -> model.editUi { it.copy(subagents = SubagentsView(chat)) } },
        onCloseSubagents = { model.editUi { it.copy(subagents = null) } },
        onEndSubagent = model::endSubagent,
        onRepeatSubagent = model::repeatSubagent,
        onToggleRule = { id, enabled -> model.setRuleEnabled(id, enabled) },
        onRunRule = { id -> ensureService(); model.runRule(id) },
        onDeleteRule = { id -> model.deleteRule(id) },
        ruleEditFields = { id -> model.ruleEditFields(id) },
        onSaveRule = { id, values -> model.saveRuleEdits(id, values) },
        onPrepareRuntime = { ensureService(); model.prepare() },
        onLogin = { ensureService(); model.login() },
        onLogout = { model.logout() },
        onAddAccount = { ensureService(); model.addAccount() },
        onSwitchAccount = { id -> ensureService(); model.switchAccount(id) },
        onRemoveAccount = { id -> model.removeAccount(id) },
        onRefreshAccount = { model.refreshAccount() },
        onUsageWindows = { enabled -> model.setUsageWindows(enabled) },
        onStartUsageWindows = { model.startUsageWindows() },
        onOpenWirelessSettings = ::openWirelessDebugging,
        onTurnOnWireless = { if (!model.turnOnWireless()) openWirelessDebugging() },
        onOpenAccessibilitySettings = { openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
        onOpenAssistantSettings = {
            if (AssistLaunch.settingsIntents().none { openSettings(it, report = false) }) {
                model.error("This phone has no assistant settings screen to open. Look under Default apps.")
            }
        },
        onOpenAppInfo = { openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) },
        // Notification access has no per-app screen on most builds: the list is
        // the only way in, and no app can grant it to itself.
        onOpenNotificationAccess = {
            openSettings(dev.androidagent.automations.AutomationNotificationListener.settingsIntent())
        },
        onOpenExactAlarmSettings = {
            val exact = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            }
            if (!openSettings(exact, report = false)) {
                openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
        },
        onOpenOverlayPermission = { openSettings(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) },
        onDisconnect = { model.disconnect() },
        onForgetPairing = { model.forgetPairing() },
        onPair = { code, port -> model.pair(code, port) },
        onConnect = { model.connect(it) },
        onDiscover = { model.discover() },
        onModelSelected = model::model,
        onRefreshModels = model::refreshModels,
        onReasoningEffortSelected = model::reasoningEffort,
        onLongContextChanged = model::longContext,
        onFullAccessChanged = model::fullAccess,
        onRenameSession = { id, title -> model.rename(id, title) },
        onCompact = { ensureService(); model.compact() },
        onOpenLimitPlan = { model.editUi { it.copy(isLimitPlanOpen = true) } },
        onCloseLimitPlan = { model.editUi { it.copy(isLimitPlanOpen = false) } },
        onSaveLimitPlan = { ensureService(); model.saveLimitPlan(it) },
        onContinueAtReset = { ensureService(); model.continueAtReset() },
        onCancelLimitWait = model::cancelLimitWait,
        onContinueNow = { ensureService(); model.continueAfterLimit() },
        onSwitchAfterLimit = { ensureService(); model.switchAfterLimit(it) },
        onDismissLimit = model::dismissLimit,
        onTogglePlanMode = model::togglePlanMode,
        onShowStatus = model::showStatus,
        onDeleteSession = { model.delete(it) },
        onTogglePin = model::togglePin,
        onRetry = { model.prepare() },
        onDismissError = { model.editUi { it.copy(errorMessage = null) } },
        onOpenWorkspaceFiles = { model.editUi { it.copy(isWorkspaceOpen = true) }; model.listFiles() },
        onOpenWorkspaceFile = { item -> openFile(item) },
        onShareWorkspaceFile = { item -> shareFile(item) },
        onCloseWorkspaceFiles = { model.editUi { it.copy(isWorkspaceOpen = false) } },
        onOpenBrowser = model::openBrowser,
        onCloseBrowser = { model.editUi { it.copy(browserOpenFor = null) } },
        onBrowserTakeControl = model.graph.browserHost::takeControl,
        onBrowserGiveBack = model.graph.browserHost::giveBack,
        onBrowserClosePage = model.graph.browserHost::closeByUser,
        onBrowserToggleLayout = model.graph.browserHost::toggleLayout,
        onAttachBrowser = model.graph.browserHost::attach,
        onDetachBrowser = model.graph.browserHost::detach,
        onApproval = model::approve,
        onAnswerQuestion = model::answerQuestion,
        onAnswerPanel = { panelId, button, values -> model.graph.coordinator.answerPanel(panelId, button, values) },
        onPanelAction = { panelId, actionId, turnOn -> model.graph.coordinator.runPanelAction(panelId, actionId, turnOn) },
        onPanelSlider = { panelId, sliderId, value -> model.graph.coordinator.runPanelSlider(panelId, sliderId, value) },
        onReloadSkills = model::reloadSkills,
        onApproveAlways = { requestId, scope ->
            val before = model.graph.sendGrants.grants.value.size
            model.graph.coordinator.approve(requestId, true, scope)
            // Say so either way: a standing permission that silently did not
            // take is how the demo run kept asking.
            val saved = model.graph.sendGrants.grants.value.size > before
            model.editUi { it.copy(infoMessage = when {
                !saved -> "Sent once. Nothing was saved to always allow."
                !model.graph.sendGrants.kept -> "Mike won't ask again until it restarts. This phone could not save the answer for later."
                else -> "Saved. Mike won't ask again for these sends."
            }) }
        },
        onRemoveSendGrant = { grant -> model.graph.sendGrants.remove(grant) },
        onCheckForUpdates = { model.checkForUpdates(manual = true) },
        onDownloadUpdate = { model.downloadUpdate() },
        onInstallUpdate = { model.installUpdate() },
        onDismissUpdateBanner = { model.dismissUpdateBanner() },
        onOpenInstallPermission = { model.openInstallPermission() },
        onOpenNotificationSettings = ::requestNotifications,
        // Arm the reader before the dialog can appear, then hand the user over.
        onCapturePairing = {
            model.capturePairing()
            openWirelessDebugging()
        },
        onDismissInfo = { model.editUi { it.copy(infoMessage = null) } },
        onOnboardingWelcomed = model::markWelcomed,
        onAcceptConsent = model::acceptConsent,
        onFinishOnboarding = model::finishOnboarding,
        onWithdrawConsent = {
            model.editUi { it.copy(isSettingsOpen = false) }
            model.withdrawConsent()
            // The switch is the user's to turn off; the app cannot.
            openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        },
        onLetMikeSetUpWireless = {
            ensureService()
            model.editUi { it.copy(isSettingsOpen = false) }
            model.letMikeSetUpWireless()
        },
        onDefaultEngine = model::setDefaultEngine,
        onDownloadClaude = { ensureService(); model.downloadClaude() },
        onCancelClaudeDownload = { model.cancelClaudeDownload() },
        onClaudeLogin = { ensureService(); model.claudeLogin() },
        onClaudeCode = { code -> model.claudeCompleteLogin(code) },
        onClaudeLogout = { model.claudeLogout() },
        onRefreshUsage = model::refreshUsage,
    )

    /**
     * Wireless debugging is not reachable by its own action on every build -
     * HyperOS does not resolve it at all - so this walks down to developer
     * options and then to the settings root rather than throwing.
     */
    private fun openWirelessDebugging() {
        val candidates = listOf(
            Intent("android.settings.WIRELESS_DEBUGGING_SETTINGS"),
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        if (candidates.none { openSettings(it, report = false) }) {
            model.error("This phone has no Wireless debugging screen to open. Turn it on from Developer options.")
        }
    }

    /** Returns false when nothing on the phone can handle the intent. */
    private fun openSettings(intent: Intent, report: Boolean = true): Boolean {
        val started = runCatching { startActivity(intent); true }.getOrDefault(false)
        if (!started && report) model.error("This phone has no settings screen for that.")
        return started
    }

    /**
     * Ask for notifications, or send the user to the app's notification screen
     * once Android stops showing the dialog — a launch after a permanent denial
     * is a silent no-op.
     */
    private fun requestNotifications() {
        if (Build.VERSION.SDK_INT < 33) {
            openNotificationSettings()
            return
        }
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!granted && shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (!granted && !askedForNotifications) {
            askedForNotifications = true
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openNotificationSettings()
        }
    }

    private fun openNotificationSettings() {
        runCatching {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
            )
        }.onFailure { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
    }
    private fun toggleVoice() {
        if (model.graph.voice.state.value.active) {
            model.toggleVoice()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            ensureService()
            model.toggleVoice()
        } else {
            microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    private fun openFile(item: WorkspaceFileItem) {
        runCatching {
            val (uri, type) = workspaceUri(item)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Open with"))
        }.onFailure { model.error(it.message ?: "No app can open this file.") }
    }

    private fun shareFile(item: WorkspaceFileItem) {
        runCatching {
            val (uri, type) = workspaceUri(item)
            val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(send, "Share file"))
        }.onFailure { model.error(it.message ?: "Could not share this file.") }
    }

    // A content URI other apps may read, and a type they will claim: notes
    // and JSON go out as plain text, which almost every viewer accepts.
    private fun workspaceUri(item: WorkspaceFileItem): Pair<Uri, String> {
        check(!item.isDirectory) { "Choose a file inside this folder." }
        val file = model.resolveWorkspaceFile(item)
        check(file.isFile) { "This file is no longer in the chat's folder." }
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        return uri to mimeTypeFor(file.name) { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) }
    }
}
