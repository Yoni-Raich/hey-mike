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

import dev.androidagent.app.ui.theme.MikeColors
import dev.androidagent.app.ui.theme.MikeShapes
import dev.androidagent.app.ui.theme.MikeType
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.androidagent.a11y.A11yStatus
import dev.androidagent.core.AccountUsageOverview
import dev.androidagent.core.AdbStatus
import dev.androidagent.core.ConnectionPhase
import dev.androidagent.core.EngineKind
import dev.androidagent.core.RunPhase
import dev.androidagent.core.SetupChecklist
import dev.androidagent.core.UsageSummary
import dev.androidagent.uilogic.folderName

// The chat's top bar. The title opens the chats; the agent's sphere is the
// status, with the quota as a ring around it: teal when it can reach the
// phone, blue and busy while it works, amber when nothing lets it control the
// phone. The sphere opens one sheet with each backend and its fix, the quota
// windows, the chat's files and settings.

internal enum class ControlState { READY, WORKING, BLOCKED }

internal data class PhoneControl(val state: ControlState, val via: String?)

/** Which backend can act on the phone right now, from both, not from ADB alone. */
internal fun phoneControl(a11yConnected: Boolean, adbPhase: ConnectionPhase, running: Boolean): PhoneControl {
    val adb = adbPhase == ConnectionPhase.CONNECTED
    val via = when {
        a11yConnected && adb -> "Accessibility and ADB"
        a11yConnected -> "Accessibility"
        adb -> "ADB"
        else -> null
    }
    val state = when {
        running -> ControlState.WORKING
        via != null -> ControlState.READY
        else -> ControlState.BLOCKED
    }
    return PhoneControl(state, via)
}

internal fun PhoneControl.sentence(): String = when (state) {
    ControlState.WORKING -> via?.let { "Working on your phone through $it" } ?: "Working on your request"
    ControlState.READY -> "Ready to control your phone through $via"
    ControlState.BLOCKED -> "The agent cannot control your phone yet"
}

internal fun a11yNote(status: A11yStatus): String = when {
    status.connected -> "On · reads and taps apps directly"
    status.blockedByRestrictedSetting -> "Allow restricted settings to finish turning it on"
    else -> "Off"
}

internal fun adbNote(status: AdbStatus): String = SetupChecklist.adbSummary(status)

/** What the Wireless ADB row's button does, when it has one. */
internal enum class AdbFix { TURN_ON, PAIR, SET_UP }

/**
 * The one step that moves Wireless ADB forward. Switched off but paired:
 * turn it on, from here when Mike can write the switch. Pairing dropped or
 * never made: pair. Null while a connection is on its way.
 */
internal fun adbFix(status: AdbStatus): AdbFix? = when {
    status.phase == ConnectionPhase.CONNECTED -> null
    status.phase in setOf(ConnectionPhase.DISCOVERING, ConnectionPhase.PAIRING, ConnectionPhase.CONNECTING) -> null
    status.pairingRejected -> AdbFix.PAIR
    status.wirelessDebugging == false && status.paired -> AdbFix.TURN_ON
    !status.paired -> AdbFix.PAIR
    status.wirelessDebugging == true && status.phase == ConnectionPhase.DISCONNECTED -> null
    else -> AdbFix.SET_UP
}

private val ReadyTeal = MikeColors.done
private val WorkingBlue = MikeColors.working
private val BlockedAmber = MikeColors.needs
private val RingTrack = MikeColors.raised
private val StatusSheetFill = MikeColors.surface
private val StatusMuted = MikeColors.text3
private val BackendTile = MikeColors.raised
private val BackendTileInk = MikeColors.text

/** 64, or what the title and the line under it need when the text is large. */
@Composable
internal fun chatTopBarHeight(): Dp = with(LocalDensity.current) {
    maxOf(64.dp, MikeType.title.lineHeight.toDp() + MikeType.caption.lineHeight.toDp() + 8.dp)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatTopBar(state: AgentUiState, actions: AgentUiActions, onOpenDrawer: () -> Unit) {
    var showStatus by remember { mutableStateOf(false) }
    val title = state.activeSessionTitle?.takeIf { it.isNotBlank() } ?: "Hey Mike"
    TopAppBar(
        expandedHeight = chatTopBarHeight(),
        navigationIcon = { PanelButton(state, onOpenDrawer) },
        title = {
            Column {
                Text(
                    title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MikeType.title,
                )
                // Which machine this chat acts on, so a command is never sent
                // to the computer by someone who thought it was the phone.
                // It also says the phone is still in reach from there.
                val binding = state.activeSessionId?.let(state.remoteBindings::get)
                val computer = binding?.let { b -> state.computers.firstOrNull { it.id == b.computerId } }
                if (binding != null && computer != null) {
                    RemotePlace(computer.label, remoteFolderLabel(binding.cwd, state.activeSessionTitle))
                } else if (state.activeSessionId != null) {
                    // Which account answers here, since each chat keeps its own.
                    Text(
                        providerName(state.activeEngine),
                        maxLines = 1,
                        style = MikeType.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        actions = {
            AgentStatusButton(state) { showStatus = true }
            // A running chat keeps running beside the new one, so there is nothing to confirm.
            IconButton(onClick = actions.onNewChat) {
                Icon(Icons.Outlined.EditNote, contentDescription = "New chat")
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
    if (showStatus) StatusSheet(state, actions) { showStatus = false }
}

/**
 * Where a computer chat works, in words, each place with its icon: the
 * computer and its folder, then this phone. It used to read "Server · name +"
 * with a bare phone icon: the chat's own name said twice, and a plus sign that
 * looked like a button.
 */
@Composable
private fun RemotePlace(computer: String, folder: String?) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MikeType.caption
    val where = listOfNotNull(computer, folder).joinToString(" · ")
    Row(
        Modifier.semantics(mergeDescendants = true) { contentDescription = "Works on $where, and can also use this phone" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Computer, contentDescription = null, tint = muted, modifier = Modifier.size(14.dp))
        Text(" $where", maxLines = 1, overflow = TextOverflow.Ellipsis, style = style, color = muted, modifier = Modifier.weight(1f, fill = false))
        Text("  ·  ", style = style, color = muted)
        Icon(Icons.Outlined.PhoneAndroid, contentDescription = null, tint = muted, modifier = Modifier.size(14.dp))
        Text(" This phone", maxLines = 1, style = style, color = muted)
    }
}

/**
 * The folder a computer chat works in, or null when it is the chat's own name:
 * a subtitle that repeats its title says nothing. Compared by letters and
 * digits only, so "stremio-cli-downloader" and "Stremio CLI downloader" match.
 */
internal fun remoteFolderLabel(cwd: String, chatTitle: String?): String? {
    val folder = folderName(cwd).trim().takeIf { it.isNotEmpty() } ?: return null
    if (chatTitle != null && sameName(folder, chatTitle)) return null
    return folder
}

private fun sameName(a: String, b: String): Boolean =
    a.filter(Char::isLetterOrDigit).equals(b.filter(Char::isLetterOrDigit), ignoreCase = true)

// The way into the panel is a button of its own, so the chat name is only a
// name. It also carries the panel's one urgent fact: a rule that is switched
// on and cannot run is otherwise invisible until the day someone notices it
// never did anything. No dot when nothing is wrong — a badge that is always
// lit stops being read.
@Composable
private fun PanelButton(state: AgentUiState, onOpenDrawer: () -> Unit) {
    val ruleAlert = state.automations.overview.needsAttention
    val spoken = if (ruleAlert) {
        "Open chats and rules. A standing rule cannot run."
    } else {
        "Open chats and rules"
    }
    IconButton(onClick = onOpenDrawer, modifier = Modifier.semantics { contentDescription = spoken }) {
        Box {
            Icon(Icons.Outlined.Menu, contentDescription = null, modifier = Modifier.size(22.dp))
            if (ruleAlert) {
                // A ring in the bar's own background, so the dot never merges
                // into the glyph at this size.
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 4.dp, y = (-3).dp)
                        .size(9.dp)
                        .background(MaterialTheme.colorScheme.background, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(6.dp).background(BlockedAmber, CircleShape))
                }
            }
        }
    }
}

@Composable
private fun AgentStatusButton(state: AgentUiState, onClick: () -> Unit) {
    val control = phoneControl(state.a11yStatus.connected, state.adbStatus.phase, state.runs.isNotEmpty())
    val windows = remember(state.usageLimits) { UsageSummary.windows(state.usageLimits, System.currentTimeMillis() / 1000L) }
    val primary = remember(windows, state.activeEngine, state.selectedModel) { activeUsagePrimary(state, windows) }
    val spoken = "${control.sentence()}. ${UsageSummary.spoken(primary)}. Open status and usage"
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = spoken
                liveRegion = LiveRegionMode.Polite
            },
        contentAlignment = Alignment.Center,
    ) {
        val fraction = primary?.fraction
        Canvas(Modifier.size(40.dp)) {
            val stroke = 2.dp.toPx()
            val inset = stroke / 2f
            val arc = Size(size.width - stroke, size.height - stroke)
            drawArc(RingTrack, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
            if (fraction != null) {
                // From twelve o'clock, so a full ring reads as a full window.
                drawArc(quotaColor(fraction), -90f, 360f * fraction.coerceIn(0f, 1f), false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        AgentOrb(
            Modifier.size(32.dp),
            phase = if (state.runState.active) state.runState.phase else RunPhase.IDLE,
            controlling = state.runState.active && state.runState.controlling,
            idleColor = if (control.state == ControlState.BLOCKED) BlockedAmber else ReadyTeal,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatusSheet(state: AgentUiState, actions: AgentUiActions, onDismiss: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val control = phoneControl(state.a11yStatus.connected, state.adbStatus.phase, state.runs.isNotEmpty())
    val windows = remember(state.usageLimits) { UsageSummary.windows(state.usageLimits, System.currentTimeMillis() / 1000L) }
    val dot = when (control.state) {
        ControlState.WORKING -> WorkingBlue
        ControlState.READY -> ReadyTeal
        ControlState.BLOCKED -> BlockedAmber
    }
    val adbFix = adbFix(state.adbStatus)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = StatusSheetFill) {
        // Scrolls: with banked resets listed, the Settings row at the end was
        // cut in half and could not be reached.
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.padding(vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StatusDot(color = dot, size = 10.dp, pulsing = control.state == ControlState.WORKING)
                Text(control.sentence(), style = MikeType.bodyLg, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
            }
            StatusLabel("Phone control")
            Column {
                BackendRow(
                    icon = Icons.Outlined.AccessibilityNew,
                    title = "Accessibility",
                    note = a11yNote(state.a11yStatus),
                    on = state.a11yStatus.connected,
                    busy = false,
                    fixLabel = if (state.a11yStatus.blockedByRestrictedSetting) "Allow" else "Turn on",
                    onFix = if (state.a11yStatus.blockedByRestrictedSetting) actions.onOpenAppInfo else actions.onOpenAccessibilitySettings,
                )
                BackendRow(
                    icon = Icons.Outlined.Terminal,
                    title = "Wireless ADB",
                    note = adbNote(state.adbStatus),
                    on = state.adbStatus.phase == ConnectionPhase.CONNECTED,
                    busy = adbFix == null,
                    fixLabel = when (adbFix) {
                        AdbFix.TURN_ON -> "Turn on"
                        AdbFix.PAIR -> "Pair"
                        else -> "Set up"
                    },
                    onFix = when (adbFix) {
                        // Stays open: the row turns into a spinner, then a check.
                        AdbFix.TURN_ON -> actions.onTurnOnWireless
                        // Pairing lives in the app's settings; the switch alone is not enough.
                        else -> ({ onDismiss(); actions.onOpenSettings() })
                    },
                )
            }
            // The open chat's own account: Codex, Claude, or the computer's Antigravity.
            val computerLabel = state.activeSessionId?.let(state.remoteBindings::get)?.computerId
                ?.let { id -> state.computers.firstOrNull { it.id == id }?.label }
            val usageTitle = if (state.activeEngine == EngineKind.ANTIGRAVITY && !computerLabel.isNullOrBlank()) {
                "Usage · Antigravity · $computerLabel"
            } else {
                "Usage · ${providerName(state.activeEngine)}"
            }
            StatusLabel(usageTitle)
            if (windows.isEmpty()) {
                Text(
                    when (state.activeEngine) {
                        EngineKind.CLAUDE -> "Claude shares its 5-hour and weekly limits after your first message."
                        EngineKind.ANTIGRAVITY -> "Antigravity quota is not available for this computer yet. Tap Refresh usage to check."
                        EngineKind.CODEX -> "Account quota is not available for this account yet."
                    },
                    style = MikeType.body,
                    color = StatusMuted,
                )
            }
            windows.forEach { window -> UsageWindowRow(window) }
            when (state.activeEngine) {
                EngineKind.CODEX -> ResetCreditsRows(state.savedAccounts.activeId?.let(state.resetCredits::get))
                EngineKind.ANTIGRAVITY -> ResetCreditsRows(state.antigravityResetCredits)
                else -> Unit
            }
            // Claude and Antigravity limits can be a saved reading: say how old it is.
            val readAt = state.usageReadAtMillis ?: state.claude.usageReadAtMillis.takeIf { state.activeEngine == EngineKind.CLAUDE }
            if (state.activeEngine in setOf(EngineKind.CLAUDE, EngineKind.ANTIGRAVITY) && windows.isNotEmpty() && readAt != null) {
                Text(
                    AccountUsageOverview.readText(readAt, System.currentTimeMillis()),
                    style = MikeType.caption,
                    color = StatusMuted,
                )
            }
            TextButton(onClick = actions.onRefreshUsage, enabled = !state.isRefreshingAccount) {
                LoadingButtonContent(loading = state.isRefreshingAccount, icon = Icons.Outlined.Refresh, label = "Refresh usage", loadingLabel = "Refreshing…")
            }
            if (state.savedAccounts.accounts.isNotEmpty() && state.activeEngine == EngineKind.CODEX) {
                StatusLabel("Account")
                AccountSwitcher(state, actions)
            }
            HorizontalDivider(color = RingTrack)
            Column {
                // The composer shows the ones at work; those that ended are found from here.
                if (state.childAgents.isNotEmpty()) LinkRow(Icons.Outlined.AccountTree, "Subagents") { onDismiss(); actions.onOpenSubagents(null) }
                LinkRow(Icons.Outlined.Folder, "Workspace files") { onDismiss(); actions.onOpenWorkspaceFiles() }
                LinkRow(Icons.Outlined.Settings, "Settings") { onDismiss(); actions.onOpenSettings() }
            }
        }
    }
}

@Composable
private fun StatusLabel(text: String) {
    // Sentence case, like the settings headings. Tracked capitals here and
    // sentence case there read as two different apps.
    Text(text, style = MikeType.body, fontWeight = FontWeight.Medium, color = StatusMuted, modifier = Modifier.semantics { heading() })
}

@Composable
private fun BackendRow(
    icon: ImageVector,
    title: String,
    note: String,
    on: Boolean,
    busy: Boolean,
    fixLabel: String,
    onFix: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(36.dp).background(BackendTile, MikeShapes.medium), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = BackendTileInk)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MikeType.bodyLg, color = MaterialTheme.colorScheme.onSurface)
            Text(note, style = MikeType.caption, color = StatusMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        when {
            on -> Icon(Icons.Outlined.Check, contentDescription = "$title is on", tint = ReadyTeal)
            busy -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            else -> Surface(onClick = onFix, shape = MikeShapes.bubble, color = MikeColors.text) {
                Text(
                    fixLabel,
                    color = MikeColors.onPrimary,
                    style = MikeType.body,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.heightIn(min = 34.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun LinkRow(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MikeShapes.medium).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = MikeColors.text2)
        Text(text, Modifier.weight(1f), style = MikeType.bodyLg, color = BackendTileInk)
        Icon(Icons.Outlined.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp), tint = MikeColors.text3)
    }
}
