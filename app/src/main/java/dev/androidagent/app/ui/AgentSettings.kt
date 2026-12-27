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

import dev.androidagent.app.ui.theme.MikeShapes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assistant
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.MicNone
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.androidagent.app.ui.theme.MikeColors
import dev.androidagent.app.ui.theme.MikeType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.androidagent.app.update.UpdateStatus
import dev.androidagent.core.AccountUsageOverview
import dev.androidagent.core.ConnectionPhase
import dev.androidagent.core.EngineKind
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.SetupChecklist
import dev.androidagent.core.SetupImportance
import dev.androidagent.core.SetupItem
import dev.androidagent.core.SetupRow
import dev.androidagent.core.SetupState
import dev.androidagent.core.UsageSummary
import kotlin.math.roundToInt
import dev.androidagent.uilogic.contextFill
import androidx.compose.foundation.layout.statusBarsPadding

// Settings are two levels: a hub that answers "what still needs doing", and one
// page per thing. The old single scroll mixed one-time setup with everyday
// configuration, so nothing said whether the phone was ready.

/** A full page over the chat: its own window, so nothing of the chat shows or answers behind it. */
@Composable
internal fun AgentSettingsSheet(state: AgentUiState, actions: AgentUiActions) = EnglishPage { SettingsPages(state, actions) }

@Composable
private fun SettingsPages(state: AgentUiState, actions: AgentUiActions) {
    // The hub keeps its place while a page is open; each page starts at its top.
    val hubScroll = rememberScrollState()
    // Stored as a name rather than the enum so rememberSaveable needs no Saver.
    var routeName by rememberSaveable { mutableStateOf<String?>(null) }
    val route = routeName?.let { name -> SettingsRoute.entries.firstOrNull { it.name == name } }
    fun open(next: SettingsRoute?) { routeName = next?.name }
    fun back() = if (route == null) actions.onCloseSettings() else open(route.parent)

    // Read outside the transition spec: that lambda is not composable.
    val animate = animationsEnabled()

    Dialog(
        onDismissRequest = ::back,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MikeColors.canvas, contentColor = MikeColors.text) {
            Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
                PageHeader(
                    title = route?.title ?: "Settings",
                    back = if (route == null) "Close settings" else "Back",
                    onBack = ::back,
                )
                AnimatedContent(
                    targetState = route,
                    transitionSpec = {
                        if (!animate) {
                            fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        } else if (depth(targetState) < depth(initialState)) {
                            (slideInHorizontally { -it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { it / 4 } + fadeOut())
                        } else {
                            (slideInHorizontally { it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 } + fadeOut())
                        }.using(SizeTransform(clip = false))
                    },
                    label = "settings-route",
                    modifier = Modifier.fillMaxWidth().weight(1f),
                ) { target ->
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(if (target == null) hubScroll else rememberScrollState())
                            .navigationBarsPadding()
                            .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        when (target) {
                            null -> SettingsHub(state, ::open)
                            SettingsRoute.PERMISSIONS -> PermissionList(state, ::open)
                            SettingsRoute.CONNECTIONS -> ConnectionList(::open)
                            else -> SettingsDetail(target, state, actions, onOpenAccounts = { open(SettingsRoute.ACCOUNT) })
                        }
                    }
                }
            }
        }
    }
}

private fun depth(route: SettingsRoute?): Int = when {
    route == null -> 0
    route.parent == null -> 1
    else -> 2
}

@Composable
private fun SettingsHub(state: AgentUiState, onOpen: (SettingsRoute) -> Unit) {
    val rows = state.setupRows()
    fun row(item: SetupItem) = rows.first { it.item == item }

    ReadyLine(rows, onOpen)

    // By what a person wants to do. A dot marks only a row that something is
    // wrong with: on a choice it would teach the eye to skip it.
    HubGroup("Mike") {
        val account = row(SetupItem.ACCOUNT)
        val quota = activeUsagePrimary(
            state,
            UsageSummary.windows(state.usageLimits, System.currentTimeMillis() / 1000L),
        )?.let { window ->
            // Name the window: "0% of the quota left" read as all of it
            // gone, while a weekly window could still have most left.
            window.fraction?.let { used -> "\n${window.label} · ${((1f - used) * 100).roundToInt()}% left" }
        }.orEmpty()
        HubRow(SettingsRoute.ACCOUNT, accountsSummary(state) + quota, onOpen, account.state.takeIf { it != SetupState.DONE })
        HubRow(SettingsRoute.MEMORY, memoryHubSummary(), onOpen)
        HubRow(SettingsRoute.AUTOMATIONS, state.automations.summary, onOpen)
        val context = androidx.compose.ui.platform.LocalContext.current
        SettingsHubRow(
            icon = Icons.Outlined.PictureInPictureAlt,
            title = "Saved panels",
            summary = "Cards and widgets Mike made",
            onClick = { context.startActivity(dev.androidagent.app.panels.SavedPanelsActivity.intent(context, null)) },
        )
    }

    HubGroup("What Mike may do") {
        val (mark, summary) = permissionsSummary(rows)
        HubRow(SettingsRoute.PERMISSIONS, summary, onOpen, mark)
        HubRow(
            SettingsRoute.PRIVACY,
            if (state.sendGrants.isEmpty()) "Every message asks first" else "${state.sendGrants.size} always allowed to send",
            onOpen,
        )
        HubRow(SettingsRoute.CONNECTIONS, "Accounts, apps on this phone, Jev", onOpen)
    }

    HubGroup("The app") {
        val runtime = row(SetupItem.RUNTIME)
        HubRow(
            SettingsRoute.ABOUT,
            "Version ${dev.androidagent.app.BuildConfig.VERSION_NAME}" + when {
                runtime.state != SetupState.DONE -> " · engine: ${runtime.summary.lowercase()}"
                state.updateInfo?.isUpdateAvailable == true -> " · update available"
                else -> ""
            },
            onOpen,
            runtime.state.takeIf { it != SetupState.DONE },
        )
        HubRow(SettingsRoute.PROBLEMS, "What went wrong lately, and a report to share", onOpen)
    }
}

/**
 * The orb says at a glance whether Mike can act, the same way the chat's top
 * bar does. One line, not a card: when all is well it has little to say, and
 * when something is off it names that thing and opens it.
 */
@Composable
private fun ReadyLine(rows: List<SetupRow>, onOpen: (SettingsRoute) -> Unit) {
    val ready = SetupChecklist.readyForRuns(rows)
    val first = rows.firstOrNull { it.importance == SetupImportance.REQUIRED && it.state != SetupState.DONE }
    val more = SetupChecklist.outstanding(rows) - 1
    val lead = if (ready) MikeColors.done else MikeColors.failed
    val line = buildAnnotatedString {
        withStyle(SpanStyle(color = lead, fontWeight = FontWeight.Medium)) {
            append(if (ready) "Mike is ready. " else "Mike needs your help. ")
        }
        withStyle(SpanStyle(color = MikeColors.text2)) {
            append(
                when {
                    ready || first == null -> "Everything needed is on."
                    more > 0 -> "${first.item.missing()}, and $more more."
                    else -> "${first.item.missing()}."
                },
            )
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (first != null) Modifier.clickable { onOpen(first.item.route()) } else Modifier)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AgentOrb(modifier = Modifier.size(40.dp), phase = RunPhase.IDLE, idleColor = lead)
        Text(line, style = MikeType.body, modifier = Modifier.weight(1f).padding(start = 14.dp))
        if (first != null) Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = MikeColors.text2)
    }
}

/**
 * Abilities rather than permissions: the person decides what Mike may do, and
 * the Android grant behind each one is a detail of its page. Screen control and
 * the floating control are one row because neither works without the other.
 */
@Composable
private fun PermissionList(state: AgentUiState, onOpen: (SettingsRoute) -> Unit) {
    val rows = state.setupRows()
    fun row(item: SetupItem) = rows.first { it.item == item }
    Explanation("What Mike may do on this phone. Android asks you for each one, and you can take it back at any time.")
    HubGroup("Needed to act") {
        val screen = combined(row(SetupItem.SCREEN_CONTROL), row(SetupItem.FLOATING_CONTROL))
        AbilityRow(SettingsRoute.SCREEN_CONTROL, screen.first, screen.second, onOpen)
    }
    HubGroup("Optional") {
        AbilityRow(SettingsRoute.NOTIFICATIONS, row(SetupItem.NOTIFICATIONS).state, row(SetupItem.NOTIFICATIONS).summary, onOpen)
        val adb = row(SetupItem.WIRELESS_ADB)
        AbilityRow(
            SettingsRoute.WIRELESS_ADB,
            adb.state,
            if (adb.state == SetupState.PENDING) "Mike can set it up for you" else adb.summary,
            onOpen,
        )
        val access = state.automations.notificationAccess
        AbilityRow(
            SettingsRoute.RULE_ACCESS,
            if (access) SetupState.DONE else SetupState.PENDING,
            if (access) "Rules can react to messages" else "Asked when a rule needs it",
            onOpen,
        )
        AbilityRow(SettingsRoute.MICROPHONE, row(SetupItem.MICROPHONE).state, row(SetupItem.MICROPHONE).summary, onOpen)
        AbilityRow(SettingsRoute.INSTALL_UPDATES, row(SetupItem.INSTALL_UPDATES).state, row(SetupItem.INSTALL_UPDATES).summary, onOpen)
        // A choice, not a step: it says how it stands and carries no mark.
        HubRow(
            SettingsRoute.ASSISTANT,
            if (state.isDefaultAssistant) "Hold the power button to talk to Mike" else "Gemini still answers the power button",
            onOpen,
        )
    }
}

@Composable
private fun ConnectionList(onOpen: (SettingsRoute) -> Unit) {
    Explanation("What Mike can reach besides the screen. Everything is off until you turn it on.")
    Column {
        HubRow(SettingsRoute.ACCOUNT_CONNECTIONS, accountConnectionsHubSummary(), onOpen)
        HubRow(SettingsRoute.CONNECTED_APPS, connectedAppsHubSummary(), onOpen)
        HubRow(SettingsRoute.JEV, jevSummary(), onOpen)
    }
}

@Composable
private fun HubRow(route: SettingsRoute, summary: String, onOpen: (SettingsRoute) -> Unit, state: SetupState? = null) {
    SettingsHubRow(icon = route.icon, title = route.title, summary = summary, state = state, onClick = { onOpen(route) })
}

/** Screen control and the floating control as one ability: the worse of the two wins. */
private fun combined(screen: SetupRow, floating: SetupRow): Pair<SetupState, String> = when {
    screen.state != SetupState.DONE -> screen.state to screen.summary
    floating.state != SetupState.DONE -> floating.state to "Stop button not allowed · Mike can't act yet"
    else -> SetupState.DONE to "With the floating Stop button"
}

@Composable
private fun AbilityRow(
    route: SettingsRoute,
    state: SetupState,
    summary: String,
    onOpen: (SettingsRoute) -> Unit,
) {
    SettingsHubRow(
        icon = route.icon,
        title = route.title,
        summary = summary,
        state = state,
        // A done row ends in its chevron only. The summary already says how
        // it stands, and the spoken label still says "Done".
        action = when (state) {
            SetupState.DONE -> null
            SetupState.BLOCKED -> "Fix"
            SetupState.WORKING -> "…"
            SetupState.PENDING -> "Set up"
        },
        onClick = { onOpen(route) },
    )
}

@Composable
private fun ColumnScope.PrivacySettings(state: AgentUiState, actions: AgentUiActions) {
    val uriHandler = LocalUriHandler.current
    var confirmWithdraw by rememberSaveable { mutableStateOf(false) }
    SectionTitle("Where your data goes")
    Explanation(
        "Hey Mike has no servers of its own. Chats, files and your sign-ins stay on this phone. What Mike sees " +
            "and what you type goes to the AI that answers in that chat, and is covered only by that provider's policies. " +
            "When you change the model inside a chat, or talk by voice in a Claude chat, the other AI is given that " +
            "chat's earlier messages too. " +
            "Update checks ask GitHub for the latest version and send nothing about you.",
    )
    Explanation("ChatGPT (Codex) chats go to OpenAI.")
    TextButton(onClick = { uriHandler.openUri(POLICIES_URL) }) { Text("Read the Codex and OpenAI policies") }
    Explanation("Calls go to OpenAI, or to Google when Gemini Live is your voice for calls. The voice also gets what Mike remembers about you.")
    Explanation("Claude chats go to Anthropic, through Anthropic's Claude Code running on this phone, or on your computer for a chat that runs there.")
    TextButton(onClick = { uriHandler.openUri(ANTHROPIC_PRIVACY_URL) }) { Text("Read Anthropic's privacy policy") }

    val agreedAt = state.onboarding.consentAt
    SectionTitle(
        agreedAt?.let {
            "You agreed on " + java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(it))
        } ?: "You have not agreed yet",
    )
    ConsentStatements.forEach { (title, body) ->
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                Icons.Outlined.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.padding(end = 10.dp, top = 2.dp).size(18.dp),
            )
            Column {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    SectionTitle("Withdraw consent")
    Explanation(
        "Mike stops, signs out and opens Accessibility settings so you can turn off screen access, which only " +
            "you can do. Your chats stay on this phone until you delete them.",
    )
    OutlinedButton(
        onClick = { confirmWithdraw = true },
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Withdraw and stop Mike", color = MaterialTheme.colorScheme.error) }

    if (confirmWithdraw) {
        AlertDialog(
            onDismissRequest = { confirmWithdraw = false },
            title = { Text("Withdraw consent?") },
            text = { Text("Mike stops any task, signs out, and asks for consent again before it can run.") },
            confirmButton = {
                TextButton(onClick = { confirmWithdraw = false; actions.onWithdrawConsent() }) {
                    Text("Withdraw", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmWithdraw = false }) { Text("Cancel") } },
        )
    }
}

/** A page's content, straight on the canvas: its title is the page's, and a card inside is the only card. */
@Composable
private fun ColumnScope.SettingsDetail(route: SettingsRoute, state: AgentUiState, actions: AgentUiActions, onOpenAccounts: () -> Unit) {
    when (route) {
        SettingsRoute.ACCOUNT -> {
            AccountSettings(state, actions)
            SectionTitle("Usage")
            UsageSettings(state, actions)
            Spacer(Modifier.height(8.dp))
            UsageWindowSettings(state.usageWindows, actions)
        }
        SettingsRoute.MEMORY -> MemorySettings(actions.onOpenExactAlarmSettings)
        SettingsRoute.AUTOMATIONS -> AutomationSettings(state, actions)
        SettingsRoute.SCREEN_CONTROL -> ScreenControlSettings(state, actions)
        SettingsRoute.FLOATING_CONTROL -> FloatingControlSettings(state, actions)
        SettingsRoute.NOTIFICATIONS -> NotificationSettings(state, actions)
        SettingsRoute.WIRELESS_ADB -> WirelessAdbSettings(state, actions)
        SettingsRoute.RULE_ACCESS -> RuleAccess(state, actions)
        SettingsRoute.MICROPHONE -> MicrophoneSettings(state, actions)
        SettingsRoute.INSTALL_UPDATES -> InstallUpdatesSettings(state, actions)
        SettingsRoute.ASSISTANT -> AssistantSettings(state, actions)
        SettingsRoute.PRIVACY -> {
            SectionTitle(SettingsRoute.SEND_APPROVALS.title)
            SendApprovalSettings(state, actions)
            PrivacySettings(state, actions)
        }
        SettingsRoute.ACCOUNT_CONNECTIONS -> AccountConnectionsSettings(onOpenAccounts)
        SettingsRoute.CONNECTED_APPS -> ConnectedAppsSettings()
        SettingsRoute.JEV -> JevSettings()
        SettingsRoute.ABOUT -> {
            UpdateSettings(state, actions)
            RuntimeSettings(state, actions)
        }
        SettingsRoute.PROBLEMS -> ProblemsSettings(actions.onShareText)
        SettingsRoute.PERMISSIONS, SettingsRoute.CONNECTIONS, SettingsRoute.MODEL, SettingsRoute.SEND_APPROVALS -> Unit
    }
}

/** The name of a part of a page. */
@Composable
internal fun SectionTitle(text: String) {
    Text(text, style = MikeType.title, modifier = Modifier.padding(top = 12.dp).semantics { heading() })
}

/**
 * A settings page's own controls, for a `show_ui` panel: the same live
 * switches and buttons as Settings, bound to the same state. Null when the
 * control is not a settings page (the panel draws those itself).
 */
internal fun panelSettingsTitle(control: dev.androidagent.core.PanelControl): Pair<String, ImageVector>? =
    panelRoute(control)?.let { it.title to it.icon }

private fun panelRoute(control: dev.androidagent.core.PanelControl): SettingsRoute? = when (control) {
    dev.androidagent.core.PanelControl.WIRELESS_ADB -> SettingsRoute.WIRELESS_ADB
    dev.androidagent.core.PanelControl.SCREEN_CONTROL -> SettingsRoute.SCREEN_CONTROL
    dev.androidagent.core.PanelControl.FLOATING_STOP -> SettingsRoute.FLOATING_CONTROL
    dev.androidagent.core.PanelControl.NOTIFICATIONS -> SettingsRoute.NOTIFICATIONS
    dev.androidagent.core.PanelControl.INSTALL_UPDATES -> SettingsRoute.INSTALL_UPDATES
    dev.androidagent.core.PanelControl.MICROPHONE -> SettingsRoute.MICROPHONE
    dev.androidagent.core.PanelControl.MODEL -> SettingsRoute.MODEL
    dev.androidagent.core.PanelControl.SEND_APPROVALS -> SettingsRoute.SEND_APPROVALS
    dev.androidagent.core.PanelControl.ASSISTANT -> SettingsRoute.ASSISTANT
    dev.androidagent.core.PanelControl.AUTOMATIONS -> SettingsRoute.AUTOMATIONS
    dev.androidagent.core.PanelControl.ACCOUNT -> SettingsRoute.ACCOUNT
    dev.androidagent.core.PanelControl.ADD_COMPUTER -> null
}

@Composable
internal fun ColumnScope.PanelSettingsControl(control: dev.androidagent.core.PanelControl, state: AgentUiState, actions: AgentUiActions) {
    when (panelRoute(control)) {
        SettingsRoute.WIRELESS_ADB -> WirelessAdbSettings(state, actions)
        SettingsRoute.SCREEN_CONTROL -> ScreenControlSettings(state, actions)
        SettingsRoute.FLOATING_CONTROL -> FloatingControlSettings(state, actions)
        SettingsRoute.NOTIFICATIONS -> NotificationSettings(state, actions)
        SettingsRoute.INSTALL_UPDATES -> InstallUpdatesSettings(state, actions)
        SettingsRoute.MICROPHONE -> MicrophoneSettings(state, actions)
        SettingsRoute.MODEL -> ModelSettings(state, actions)
        SettingsRoute.SEND_APPROVALS -> SendApprovalSettings(state, actions)
        SettingsRoute.ASSISTANT -> AssistantSettings(state, actions)
        SettingsRoute.AUTOMATIONS -> AutomationSettings(state, actions)
        SettingsRoute.ACCOUNT -> AccountSettings(state, actions)
        else -> Unit
    }
}

@Composable
private fun HubGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    // Spacing and a quiet heading group the rows, the same way the chat
    // groups messages. A gray card per group stacked four slabs on the canvas.
    Column(modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.padding(start = 4.dp, bottom = 2.dp).semantics { heading() },
        )
        content()
    }
}

/** The one-line readiness summary a detail page opens with. */
@Composable
private fun ReadinessLine(state: AgentUiState, item: SetupItem) {
    val row = state.setupRows().firstOrNull { it.item == item } ?: return
    StatusLine(readinessWord(row.state), row.summary, readinessColor(row.state))
}

/** Shared with the rules sheet, which explains itself the same way. */
@Composable
internal fun Explanation(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun ColumnScope.RuntimeSettings(state: AgentUiState, actions: AgentUiActions) {
    val ready = state.runtimeStatus.phase == RuntimePhase.READY || state.runtimeStatus.phase == RuntimePhase.RUNNING
    SectionTitle("Engines on this phone")
    Text("Codex ${state.runtimeStatus.version ?: state.codexUpdate.installed ?: "unknown"}")
    Text("Claude Code ${state.claude.version ?: "not installed"}")
    Explanation(state.codexUpdate.message)
    Explanation("Claude updates automatically on Wi-Fi. Codex on computers updates automatically before a new engine starts. Running tasks keep their current version.")
    StatusLine(
        title = readableRuntimePhase(state.runtimeStatus.phase),
        // The message of a ready engine names a library file, which says nothing to a person.
        detail = if (ready) "Codex runs on this phone, from the installed Mike app." else state.runtimeStatus.message,
        color = readinessColor(setupState(state, SetupItem.RUNTIME)),
    )
    state.runtimeStatus.progress?.let { progress ->
        LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
    }
    // Proxy metadata only: category, host and port. The buffer this is derived
    // from never holds tunnel bytes, headers or credentials, and that has to
    // stay true of anything shown here.
    state.networkDiagnostic?.let { diagnostic ->
        StatusLine(title = "Network", detail = diagnostic, color = MaterialTheme.colorScheme.error)
    }
    // The bright button only while there is something to do.
    if (ready) {
        OutlinedButton(onClick = actions.onPrepareRuntime, enabled = !state.isPreparingRuntime, modifier = Modifier.fillMaxWidth()) {
            Text(if (state.isPreparingRuntime) "Checking…" else "Check the engine again")
        }
    } else {
        Button(onClick = actions.onPrepareRuntime, enabled = !state.isPreparingRuntime, modifier = Modifier.fillMaxWidth()) {
            LoadingButtonContent(
                loading = state.isPreparingRuntime,
                icon = Icons.Outlined.PlayArrow,
                label = "Prepare the engine",
                loadingLabel = "Preparing…",
                spinnerColor = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}

/** "Codex signed in · Claude not set up": both accounts on one line of the hub. */
internal fun accountsSummary(state: AgentUiState): String {
    val codex = if (state.accountStatus?.signedIn == true) "signed in" else "not signed in"
    return "Codex $codex · Claude ${claudeSummary(state.claude).lowercase()}"
}

/** Which account new chats use, then each account: ChatGPT (Codex) and the Claude subscription. */
@Composable
private fun ColumnScope.AccountSettings(state: AgentUiState, actions: AgentUiActions) {
    SectionTitle("New chats use")
    ProviderChoice(state.defaultEngine, actions.onDefaultEngine)
    Explanation("A chat stays on its account until you pick a model of the other one in its model menu. You can do that at any point in a chat.")
    SectionTitle(providerName(EngineKind.CODEX))
    CodexAccountSettings(state, actions)
    SectionTitle(providerName(EngineKind.CLAUDE))
    ClaudeCard(state.claude, actions)
}

/**
 * A plan's 5-hour window starts at the first message after it resets, so an
 * account nobody writes to has no window running. This starts it for them.
 */
@Composable
private fun ColumnScope.UsageWindowSettings(windows: UsageWindowsUi, actions: AgentUiActions) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("Start 5-hour windows by themselves", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Switch(checked = windows.enabled, onCheckedChange = actions.onUsageWindows)
    }
    Explanation(
        "The 5-hour limit only starts counting at your first message after it resets. With this on, Mike sends " +
            "each account one short message (\"hi\") the minute its window ends, so the next five hours start " +
            "right away. Every saved Codex account and the Claude account, without switching account or touching " +
            "your chats. Each start uses a very small part of the quota.",
    )
    if (!windows.enabled) return
    windows.rows.forEach { row ->
        StatusLine(
            title = "${row.name} · ${providerName(row.engine)}",
            detail = row.line,
            color = if (row.failing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
        )
    }
    if (windows.rows.isEmpty()) Explanation("No account is signed in yet.")
    if (!windows.exactAlarms) {
        Explanation(
            "Alarms are approximate: Android may start a window up to an hour late while the phone sleeps. " +
                "Turn on \"Alarms & reminders\" for Hey Mike to start it on the minute.",
        )
        OutlinedButton(onClick = actions.onOpenExactAlarmSettings, modifier = Modifier.fillMaxWidth()) {
            LoadingButtonContent(loading = false, icon = Icons.Outlined.Schedule, label = "Allow exact alarms")
        }
    }
    OutlinedButton(
        onClick = actions.onStartUsageWindows,
        enabled = !windows.busy,
        modifier = Modifier.fillMaxWidth(),
    ) {
        LoadingButtonContent(
            loading = windows.busy,
            icon = Icons.Outlined.PlayArrow,
            label = "Start idle windows now",
            loadingLabel = "Starting…",
        )
    }
}

@Composable
private fun ColumnScope.CodexAccountSettings(state: AgentUiState, actions: AgentUiActions) {
    val uriHandler = LocalUriHandler.current
    val account = state.accountStatus
    StatusLine(
        title = account?.label ?: "Account status unavailable",
        detail = when {
            account == null -> "Connect the engine to read account status."
            account.signedIn -> "Signed in"
            else -> "Sign in to use Codex."
        },
        color = readinessColor(setupState(state, SetupItem.ACCOUNT)),
    )
    Explanation("The agent talks to Codex with your own account. Nothing runs until this is signed in.")
    account?.loginUrl?.let {
        Explanation("Browser login is waiting for completion.")
        OutlinedButton(onClick = { uriHandler.openUri(it) }, modifier = Modifier.fillMaxWidth()) {
            LoadingButtonContent(loading = false, icon = Icons.Outlined.Key, label = "Open official login")
        }
    }
    account?.userCode?.takeIf { it.isNotBlank() }?.let { code ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("One-time code", style = MaterialTheme.typography.labelLarge)
            Surface(
                shape = MikeShapes.medium,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                SelectionContainer {
                    Text(
                        code,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.2.sp,
                    )
                }
            }
            Explanation("Select and copy this code in the browser if asked.")
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        if (account?.signedIn == true) {
            OutlinedButton(onClick = actions.onLogout, modifier = Modifier.weight(1f)) {
                LoadingButtonContent(loading = false, icon = Icons.AutoMirrored.Outlined.Logout, label = "Log out")
            }
        } else {
            Button(onClick = actions.onLogin, modifier = Modifier.weight(1f)) {
                LoadingButtonContent(
                    loading = false,
                    icon = Icons.AutoMirrored.Outlined.Login,
                    label = "Log in",
                    spinnerColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        OutlinedButton(
            onClick = actions.onRefreshAccount,
            enabled = !state.isRefreshingAccount,
            modifier = Modifier.weight(1f),
        ) {
            LoadingButtonContent(
                loading = state.isRefreshingAccount,
                icon = Icons.Outlined.Refresh,
                label = "Refresh",
                loadingLabel = "Refreshing…",
            )
        }
    }
    if (state.savedAccounts.accounts.isNotEmpty() || account?.signedIn == true) {
        Text("Accounts", style = MaterialTheme.typography.labelLarge)
        Explanation(
            "Keep several accounts signed in and switch in one tap. Chats and their history stay exactly as they are; " +
                "only the usage quota follows the account.",
        )
        AccountSwitcher(state, actions, allowRemove = true)
    }
}

@Composable
private fun ColumnScope.ScreenControlSettings(state: AgentUiState, actions: AgentUiActions) {
    ReadinessLine(state, SetupItem.SCREEN_CONTROL)
    Explanation(
        "Lets the agent read the screen and tap without Wireless Debugging. " +
            "While a task runs it reads on-screen text and sends it to the model.",
    )
    if (state.a11yStatus.blockedByRestrictedSetting) {
        // Switched on but never connected. On Android 13+ that is what a
        // sideloaded build looks like before the user allows restricted
        // settings, and no API reports it directly.
        Text(
            "Android is blocking this because the app was installed outside the Play Store. " +
                "Open App info, tap the three-dot menu, choose \"Allow restricted settings\", " +
                "then turn it on again in Accessibility.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        TextButton(onClick = actions.onOpenAppInfo, modifier = Modifier.fillMaxWidth()) {
            LoadingButtonContent(loading = false, icon = Icons.Outlined.Settings, label = "Open App info")
        }
    }
    Button(onClick = actions.onOpenAccessibilitySettings, modifier = Modifier.fillMaxWidth()) {
        LoadingButtonContent(
            loading = false,
            icon = Icons.Outlined.Visibility,
            label = "Open accessibility settings",
            spinnerColor = MaterialTheme.colorScheme.onPrimary,
        )
    }
    Spacer(Modifier.height(8.dp))
    SectionTitle(SettingsRoute.FLOATING_CONTROL.title)
    FloatingControlSettings(state, actions)
}

@Composable
private fun ColumnScope.AutomationSettings(state: AgentUiState, actions: AgentUiActions) {
    val automations = state.automations
    val overview = automations.overview
    StatusLine(
        title = if (automations.total == 0) "None yet" else automations.summary,
        // The same live sentence the panel's strip shows, so the two surfaces
        // never disagree about what is wrong.
        detail = overview.line,
        color = when {
            overview.blocked > 0 || (overview.enabled > 0 && automations.troubles.isNotEmpty()) -> MaterialTheme.colorScheme.error
            overview.enabled > 0 -> MaterialTheme.colorScheme.secondary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
    if (overview.enabled > 0) automations.troubles.forEach { line ->
        Text(line, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    }
    Explanation(
        "A standing rule does something when something happens: every day at 19:00, when you get " +
            "a message from someone, when the phone starts charging. Ask Mike to make one, and " +
            "ask it to list or turn off the ones you have.",
    )

    RuleAccess(state, actions)
}

/** What rules need from Android. On the rules page, and on its own among the permissions. */
@Composable
private fun ColumnScope.RuleAccess(state: AgentUiState, actions: AgentUiActions) {
    val automations = state.automations
    val overview = automations.overview

    // The two permissions are the whole reason this screen exists. A rule that
    // looks on and cannot run is the failure the user would otherwise only
    // notice by the thing not happening.
    if (overview.blocked > 0) {
        Explanation(
            "${overview.blocked} rule(s) are turned on but cannot run on this phone, because a " +
                "permission below is missing. They will start working the moment it is granted.",
        )
    }

    StatusLine(
        title = if (automations.notificationAccess) "Notification access: on" else "Notification access: off",
        detail = if (automations.notificationAccess) {
            "Rules can watch the apps they name"
        } else {
            "Rules that react to messages cannot run"
        },
        color = if (automations.notificationAccess) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Explanation(
        "Mike only ever looks at notifications from the apps your rules name, matches them on the " +
            "phone, and sends on only the parts a rule actually uses. Nothing is stored. Android " +
            "only lets you grant this yourself, from the list of apps on the next screen.",
    )
    Button(onClick = actions.onOpenNotificationAccess, modifier = Modifier.fillMaxWidth()) {
        LoadingButtonContent(
            loading = false,
            icon = Icons.Outlined.NotificationsNone,
            label = if (automations.notificationAccess) "Review notification access" else "Allow notification access",
            spinnerColor = MaterialTheme.colorScheme.onPrimary,
        )
    }

    StatusLine(
        title = if (automations.exactAlarms) "Alarms: exact" else "Alarms: approximate",
        detail = if (automations.exactAlarms) {
            "A rule set for 19:00 runs at 19:00"
        } else {
            "A rule set for 19:00 may run up to an hour late"
        },
        color = if (automations.exactAlarms) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (!automations.exactAlarms) {
        Explanation(
            "Without this Android batches the wake-up to save battery, so a rule fires whenever the " +
                "phone next wakes rather than at the time you asked for. Turn on \"Alarms & " +
                "reminders\" for Hey Mike.",
        )
        Button(onClick = actions.onOpenExactAlarmSettings, modifier = Modifier.fillMaxWidth()) {
            LoadingButtonContent(
                loading = false,
                icon = Icons.Outlined.Schedule,
                label = "Allow exact alarms",
                spinnerColor = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}

@Composable
private fun ColumnScope.AssistantSettings(state: AgentUiState, actions: AgentUiActions) {
    StatusLine(
        title = if (state.isDefaultAssistant) "On" else "Off",
        detail = if (state.isDefaultAssistant) "Mike is this phone's digital assistant" else "Another app is the digital assistant",
        color = if (state.isDefaultAssistant) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Explanation(
        "Make Mike the digital assistant and holding the power button opens a live voice " +
            "conversation with Mike instead of Gemini. It never opens over the lock screen.",
    )
    if (!state.isDefaultAssistant) {
        // No API lets an app take this role for itself, so say where to tap.
        Explanation(
            "Android only lets you choose this yourself: pick Hey Mike under Default apps > " +
                "Digital assistant app. If holding the power button shows the power menu, turn on " +
                "\"Press and hold for assistant\" in the power button settings. \"Hey Google\" stays with Google.",
        )
    }
    Button(onClick = actions.onOpenAssistantSettings, modifier = Modifier.fillMaxWidth()) {
        LoadingButtonContent(
            loading = false,
            icon = Icons.Outlined.Assistant,
            label = "Open assistant settings",
            spinnerColor = MaterialTheme.colorScheme.onPrimary,
        )
    }
}

@Composable
private fun ColumnScope.FloatingControlSettings(state: AgentUiState, actions: AgentUiActions) {
    ReadinessLine(state, SetupItem.FLOATING_CONTROL)
    Explanation(
        "Device taps and screenshots run behind a small floating control, so a task can never " +
            "touch the screen invisibly. Without this permission device control refuses to start.",
    )
    Button(onClick = actions.onOpenOverlayPermission, modifier = Modifier.fillMaxWidth()) {
        LoadingButtonContent(
            loading = false,
            icon = Icons.Outlined.PictureInPictureAlt,
            label = if (state.permissions.overlay) "Review overlay permission" else "Allow display over other apps",
            spinnerColor = MaterialTheme.colorScheme.onPrimary,
        )
    }
}

@Composable
private fun ColumnScope.WirelessAdbSettings(state: AgentUiState, actions: AgentUiActions) {
    var pairCode by rememberSaveable { mutableStateOf("") }
    var pairPort by rememberSaveable { mutableStateOf("") }
    var connectPort by rememberSaveable { mutableStateOf("") }
    var advanced by rememberSaveable { mutableStateOf(false) }
    val busy = state.isPairing || state.isConnecting

    // Look once when the page opens: the pairing port is advertised over mDNS,
    // so in the normal case the user only has to type the code.
    LaunchedEffect(Unit) {
        if (!busy && !state.isDiscoveringAdb) actions.onDiscover()
    }
    LaunchedEffect(state.discoveredEndpoints) {
        if (pairPort.isBlank()) {
            state.discoveredEndpoints.singleOrNull { it.pairing }?.let { pairPort = it.port.toString() }
        }
    }
    LaunchedEffect(state.adbStatus.phase) {
        // Pairing codes are short lived. Keep them only while the form is in use.
        if (state.adbStatus.phase == ConnectionPhase.CONNECTING || state.adbStatus.phase == ConnectionPhase.CONNECTED) {
            pairCode = ""
        }
        // A failure is the moment the manual port is worth offering.
        if (state.adbStatus.phase == ConnectionPhase.ERROR) advanced = true
    }

    var confirmMike by rememberSaveable { mutableStateOf(false) }
    val canHandOff = state.adbStatus.phase != ConnectionPhase.CONNECTED && !busy &&
        state.a11yStatus.connected && state.permissions.overlay && state.runs.isEmpty()
    if (adbFix(state.adbStatus) == AdbFix.TURN_ON) {
        // Paired and only switched off: one tap, no pairing, no hand-off.
        Button(onClick = actions.onTurnOnWireless, modifier = Modifier.fillMaxWidth()) {
            LoadingButtonContent(
                loading = false,
                icon = Icons.Outlined.Wifi,
                label = "Turn on Wireless debugging",
                spinnerColor = MaterialTheme.colorScheme.onPrimary,
            )
        }
        Explanation(
            if (state.adbStatus.canSwitchOn) "Mike flips the switch itself and reconnects. You stay here."
            else "Opens the Wireless debugging screen: turn the switch on there. After Mike connects once, this works from here.",
        )
    } else if (state.adbStatus.phase != ConnectionPhase.CONNECTED) {
        Explanation("With this, Mike can also run system commands for exact changes, move and organize files, and install or remove apps.")
        Button(onClick = { confirmMike = true }, enabled = canHandOff, modifier = Modifier.fillMaxWidth()) {
            LoadingButtonContent(
                loading = false,
                icon = Icons.Outlined.Wifi,
                label = "Let Mike set it up",
                spinnerColor = MaterialTheme.colorScheme.onPrimary,
            )
        }
        Explanation(
            if (canHandOff) "Mike turns on Wireless debugging and pairs while you watch. Or do it yourself below."
            else "Mike needs screen access and the floating Stop button to do this. Or do it yourself below.",
        )
        if (confirmMike) {
            WirelessSetupDialog(
                onAllow = { confirmMike = false; actions.onLetMikeSetUpWireless() },
                onDismiss = { confirmMike = false },
            )
        }
    }
    StatusLine(
        title = if (state.adbStatus.pairingRejected) "Pairing expired" else readableConnectionPhase(state.adbStatus.phase),
        detail = buildString {
            append(state.adbStatus.message)
            state.adbStatus.port?.let { append(" · port ").append(it) }
        },
        color = readinessColor(setupState(state, SetupItem.WIRELESS_ADB)),
    )
    // The status line goes back to "Pair this phone once" within seconds.
    state.pairingError?.takeIf { state.adbStatus.phase != ConnectionPhase.CONNECTED }?.let {
        StatusLine(title = "Last pairing failed", detail = it, color = MaterialTheme.colorScheme.error)
    }
    Explanation(
        "A second way to control this phone, and the one that can type any character and install files. " +
            "Turn on Wireless debugging, tap \"Pair device with pairing code\", and enter the six digits it shows.",
    )
    // The code the system shows is wiped the moment its dialog closes, so the
    // app reads it off that dialog rather than asking the user to carry it back.
    Button(onClick = actions.onCapturePairing, modifier = Modifier.fillMaxWidth()) {
        LoadingButtonContent(
            loading = state.isPairing,
            icon = Icons.Outlined.Wifi,
            label = "Open pairing dialog and connect",
            loadingLabel = "Pairing…",
            spinnerColor = MaterialTheme.colorScheme.onPrimary,
        )
    }
    Explanation(
        if (state.a11yStatus.connected) {
            "Tap it, then choose \"Pair device with pairing code\". The six digits and the port are read from that " +
                "dialog and used straight away — they never leave the phone or reach the model."
        } else {
            "Screen control is off, so the code cannot be read automatically. Turn it on, or type the code below."
        },
    )
    TextButton(onClick = actions.onOpenWirelessSettings, modifier = Modifier.fillMaxWidth()) {
        LoadingButtonContent(loading = false, icon = Icons.Outlined.Settings, label = "Open wireless debugging settings")
    }
    OutlinedTextField(
        value = pairCode,
        onValueChange = { pairCode = it.filter(Char::isDigit).take(6) },
        label = { Text("Pairing code") },
        supportingText = { Text("The six digits in the pairing dialog.") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = pairPort,
        onValueChange = { pairPort = it.filter(Char::isDigit).take(5) },
        label = { Text("Pairing port") },
        supportingText = { Text("Filled in automatically while the pairing dialog is open.") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedButton(
        onClick = { actions.onPair(pairCode.trim(), pairPort.trim()) },
        enabled = pairCode.length == 6 && pairPort.toIntOrNull() != null && !busy,
        modifier = Modifier.fillMaxWidth(),
    ) {
        LoadingButtonContent(
            loading = state.isPairing,
            icon = Icons.Outlined.Key,
            label = "Pair with the typed code",
            loadingLabel = "Pairing…",
        )
    }
    Explanation("Either way, the connect port is found automatically once pairing succeeds.")

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = actions.onDisconnect,
            enabled = state.adbStatus.phase == ConnectionPhase.CONNECTED,
            modifier = Modifier.weight(1f),
        ) {
            LoadingButtonContent(loading = false, icon = Icons.Outlined.Close, label = "Disconnect")
        }
        TextButton(
            onClick = actions.onForgetPairing,
            enabled = state.adbStatus.phase != ConnectionPhase.PAIRING && state.adbStatus.phase != ConnectionPhase.CONNECTING,
            modifier = Modifier.weight(1f),
        ) {
            LoadingButtonContent(loading = false, icon = Icons.Outlined.DeleteOutline, label = "Forget pairing")
        }
    }

    Explanation("Typing needs no keyboard setup: the agent switches to its own input method for the moment it types, then puts yours back.")

    TextButton(onClick = { advanced = !advanced }, modifier = Modifier.fillMaxWidth()) {
        Text(if (advanced) "Hide manual connection" else "Enter the port manually")
    }
    if (advanced) {
        // Kept because mDNS is blocked on some networks and by some VPN or
        // private-DNS setups; without this those phones could never connect.
        Explanation("Use this if discovery is blocked on your network. The connect port is the one on the main Wireless debugging screen.")
        OutlinedTextField(
            value = connectPort,
            onValueChange = { connectPort = it.filter(Char::isDigit).take(5) },
            label = { Text("Connect port") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = actions.onDiscover,
                enabled = !state.isDiscoveringAdb,
                modifier = Modifier.weight(1f),
            ) {
                LoadingButtonContent(
                    loading = state.isDiscoveringAdb,
                    icon = Icons.Outlined.Refresh,
                    label = "Discover",
                    loadingLabel = "Looking…",
                )
            }
            Button(
                onClick = { actions.onConnect(connectPort.trim()) },
                enabled = connectPort.toIntOrNull() != null && !busy,
                modifier = Modifier.weight(1f),
            ) {
                LoadingButtonContent(
                    loading = state.isConnecting,
                    icon = Icons.Outlined.Wifi,
                    label = "Connect",
                    loadingLabel = "Connecting…",
                    spinnerColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        if (state.discoveredEndpoints.isEmpty()) {
            Explanation("No endpoints found yet.")
        } else {
            Text("Discovered endpoints", style = MaterialTheme.typography.labelLarge)
            state.discoveredEndpoints.forEach { endpoint ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (endpoint.pairing) Icons.Outlined.Key else Icons.Outlined.Wifi,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${endpoint.host}:${endpoint.port} · ${if (endpoint.pairing) "pairing" else "connect"}",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = {
                        if (endpoint.pairing) pairPort = endpoint.port.toString() else connectPort = endpoint.port.toString()
                    }) { Text("Use") }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.NotificationSettings(state: AgentUiState, actions: AgentUiActions) {
    ReadinessLine(state, SetupItem.NOTIFICATIONS)
    Explanation(
        "The agent runs in a foreground service so a task survives leaving the app. " +
            "Without notifications you cannot see that it is running or stop it from outside the app.",
    )
    Button(onClick = actions.onOpenNotificationSettings, modifier = Modifier.fillMaxWidth()) {
        LoadingButtonContent(
            loading = false,
            icon = Icons.Outlined.NotificationsNone,
            label = if (state.permissions.notifications) "Review notification settings" else "Allow notifications",
            spinnerColor = MaterialTheme.colorScheme.onPrimary,
        )
    }
}

@Composable
private fun ColumnScope.InstallUpdatesSettings(state: AgentUiState, actions: AgentUiActions) {
    ReadinessLine(state, SetupItem.INSTALL_UPDATES)
    Explanation(
        "Updates are downloaded from GitHub and installed by Android's package installer, " +
            "which needs permission to install apps from this app.",
    )
    Button(onClick = actions.onOpenInstallPermission, modifier = Modifier.fillMaxWidth()) {
        LoadingButtonContent(
            loading = false,
            icon = Icons.Outlined.Download,
            label = if (state.permissions.installUnknownApps) "Review install permission" else "Allow installing updates",
            spinnerColor = MaterialTheme.colorScheme.onPrimary,
        )
    }
}

@Composable
private fun ColumnScope.MicrophoneSettings(state: AgentUiState, actions: AgentUiActions) {
    ReadinessLine(state, SetupItem.MICROPHONE)
    Explanation("Used only while a voice conversation is open and while you record a voice message.")
    Explanation(
        "A voice message is written down by OpenAI through your ChatGPT sign-in, in every chat, also one on " +
            "Claude or Antigravity. The recording itself stays in the chat's folder on this phone.",
    )
    Button(onClick = actions.onOpenAppInfo, modifier = Modifier.fillMaxWidth()) {
        LoadingButtonContent(
            loading = false,
            icon = Icons.Outlined.MicNone,
            label = if (state.permissions.microphone) "Review app permissions" else "Open app permissions",
            spinnerColor = MaterialTheme.colorScheme.onPrimary,
        )
    }
    CallVoiceSettings()
    VoiceExperimentSettings()
}

@Composable
private fun ColumnScope.ModelSettings(state: AgentUiState, actions: AgentUiActions) {
    var expanded by remember { mutableStateOf(false) }
    if (state.isLoadingModels) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LoadingButtonContent(loading = true, icon = Icons.Outlined.Tune, label = "Loading models…")
        }
    } else if (state.availableModels.isEmpty()) {
        Explanation("Models are unavailable until the engine connects.")
    } else {
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                Text(
                    state.selectedModel?.let { claudeModelName(state, it) ?: it } ?: "Choose a model",
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Start,
                )
                Icon(Icons.Outlined.ExpandMore, contentDescription = "Choose model")
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                state.availableModels.forEach { model ->
                    DropdownMenuItem(
                        text = { Text(claudeModelName(state, model) ?: model) },
                        trailingIcon = if (model == state.selectedModel) ({ Icon(Icons.Outlined.Check, contentDescription = null) }) else null,
                        onClick = {
                            expanded = false
                            actions.onModelSelected(model)
                        },
                    )
                }
            }
        }
        Explanation("Reasoning effort is chosen per message, next to the model name in the composer.")
    }
}

@Composable
private fun ColumnScope.UsageSettings(state: AgentUiState, actions: AgentUiActions) {
    val usage = state.tokenUsage
    // The same bars the top-bar meter draws, so the two places can never
    // disagree about what "26% used" looks like.
    val windows = remember(state.usageLimits) {
        UsageSummary.windows(state.usageLimits, System.currentTimeMillis() / 1000L)
    }
    if (windows.isEmpty()) {
        Explanation(
            when (state.activeEngine) {
                EngineKind.CLAUDE -> "Claude shares its 5-hour and weekly limits after your first message."
                EngineKind.ANTIGRAVITY -> "Antigravity quota is not available for this computer yet. Tap Refresh usage to check."
                EngineKind.CODEX -> "Account quota is not available for this account yet."
            },
        )
    }
    windows.forEach { window -> UsageWindowRow(window) }
    when (state.activeEngine) {
        EngineKind.CODEX -> ResetCreditsRows(state.savedAccounts.activeId?.let(state.resetCredits::get))
        EngineKind.ANTIGRAVITY -> ResetCreditsRows(state.antigravityResetCredits)
        else -> Unit
    }
    val readAt = state.usageReadAtMillis ?: state.claude.usageReadAtMillis.takeIf { state.activeEngine == EngineKind.CLAUDE }
    if (state.activeEngine in setOf(EngineKind.CLAUDE, EngineKind.ANTIGRAVITY) && windows.isNotEmpty() && readAt != null) {
        Explanation(AccountUsageOverview.readText(readAt, System.currentTimeMillis()))
    }
    Text(
        if (usage == null) "Token usage is not available yet." else
            "${usage.total} tokens · ${usage.input} input · ${usage.output} output · ${usage.cachedInput} cached" +
                (contextFill(usage)?.let { " · context ${it.label}" } ?: ""),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedButton(
        onClick = actions.onRefreshUsage,
        enabled = !state.isRefreshingAccount,
        modifier = Modifier.fillMaxWidth(),
    ) {
        LoadingButtonContent(
            loading = state.isRefreshingAccount,
            icon = Icons.Outlined.Refresh,
            label = "Refresh usage",
            loadingLabel = "Refreshing…",
        )
    }
}

@Composable
private fun ColumnScope.UpdateSettings(state: AgentUiState, actions: AgentUiActions) {
    StatusLine(
        title = "Version ${dev.androidagent.app.BuildConfig.VERSION_NAME}",
        detail = when (val status = state.updateStatus) {
            is UpdateStatus.Checking -> "Checking for updates…"
            is UpdateStatus.UpToDate -> "App is up to date (${status.currentVersion})"
            is UpdateStatus.Available -> "New version v${status.info.latestVersionName} available"
            is UpdateStatus.Downloading -> "Downloading update: ${(status.progress * 100).toInt()}%"
            is UpdateStatus.ReadyToInstall -> "Update downloaded and ready to install"
            is UpdateStatus.Error -> "Check failed: ${status.message}"
            UpdateStatus.Idle -> state.updateInfo?.let {
                if (it.isUpdateAvailable) "Update v${it.latestVersionName} available" else "Up to date"
            } ?: "Check GitHub for new releases"
        },
        color = when (state.updateStatus) {
            is UpdateStatus.Available, is UpdateStatus.ReadyToInstall -> MaterialTheme.colorScheme.secondary
            is UpdateStatus.Error -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
    (state.updateStatus as? UpdateStatus.Downloading)?.let { downloading ->
        LinearProgressIndicator(progress = { downloading.progress }, modifier = Modifier.fillMaxWidth())
    }
    if (state.updateStatus is UpdateStatus.ReadyToInstall) {
        Button(onClick = actions.onInstallUpdate, modifier = Modifier.fillMaxWidth()) { Text("Install update") }
    } else if (state.updateStatus is UpdateStatus.Available ||
        (state.updateInfo?.isUpdateAvailable == true && state.updateStatus !is UpdateStatus.Downloading)
    ) {
        Button(onClick = actions.onDownloadUpdate, modifier = Modifier.fillMaxWidth()) { Text("Download update") }
    }
    if (!state.permissions.installUnknownApps) {
        Explanation("Installing an update also needs permission to install apps from this app, under Permissions.")
    }
    OutlinedButton(
        onClick = actions.onCheckForUpdates,
        enabled = state.updateStatus !is UpdateStatus.Checking && state.updateStatus !is UpdateStatus.Downloading,
        modifier = Modifier.fillMaxWidth(),
    ) {
        LoadingButtonContent(
            loading = state.updateStatus is UpdateStatus.Checking,
            icon = Icons.Outlined.Refresh,
            label = "Check for updates",
            loadingLabel = "Checking…",
        )
    }
}

private fun setupState(state: AgentUiState, item: SetupItem): SetupState =
    state.setupRows().firstOrNull { it.item == item }?.state ?: SetupState.PENDING

@Composable
internal fun StatusLine(title: String, detail: String, color: Color) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatusDot(color = color, modifier = Modifier.padding(top = 7.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal fun readableRuntimePhase(phase: RuntimePhase): String = when (phase) {
    RuntimePhase.MISSING -> "Engine not ready"
    RuntimePhase.PREPARING -> "Preparing the engine"
    RuntimePhase.READY -> "Engine ready"
    RuntimePhase.RUNNING -> "Engine running"
    RuntimePhase.ERROR -> "Engine error"
}

internal fun readableConnectionPhase(phase: ConnectionPhase): String = when (phase) {
    ConnectionPhase.DISCONNECTED -> "ADB disconnected"
    ConnectionPhase.DISCOVERING -> "Discovering ADB"
    ConnectionPhase.PAIRING -> "Pairing ADB"
    ConnectionPhase.CONNECTING -> "Connecting ADB"
    ConnectionPhase.CONNECTED -> "ADB connected"
    ConnectionPhase.ERROR -> "ADB error"
}

@Composable
private fun SendApprovalSettings(state: AgentUiState, actions: AgentUiActions) {
    Text(
        "Mike asks before pressing Send in another app. Messages you chose to always allow go without asking. " +
            "Remove one to be asked again.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (state.sendGrants.isEmpty()) {
        Text("Nothing is always allowed.", style = MaterialTheme.typography.bodyMedium)
        return
    }
    state.sendGrants.forEach { grant ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(grant.recipient ?: "Anyone", style = MaterialTheme.typography.bodyLarge)
                Text("in ${grant.appLabel}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { actions.onRemoveSendGrant(grant) }) { Text("Remove") }
        }
    }
}
