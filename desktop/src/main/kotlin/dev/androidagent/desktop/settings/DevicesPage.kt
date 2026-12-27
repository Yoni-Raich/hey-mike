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


package dev.androidagent.desktop.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.desktop.app.AppActions
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.MikeTextField
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.IntentResult
import dev.androidagent.node.NodeKind
import dev.androidagent.node.PairedNode
import dev.androidagent.node.RenameNode
import dev.androidagent.problems.SyncHealth
import kotlinx.coroutines.delay

/**
 * Devices (DESIGN §4.6, mockup 12-C): this computer's name, which other devices will see
 * (`RenameNode`), its stable node id with Copy, and paired nodes with route, honest reachability
 * ("Open Mike on your phone" when offline), directional grants ("What this device shares" vs
 * "What I can use on <peer>"), local live switch, active remote work with local Stop, Reconnect,
 * and Unpair.
 */
@Composable
internal fun DevicesPage(ctx: SettingsContext) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val s = strings.settings
    val model = ctx.model
    val name = ctx.node.settings.nodeName
    SettingCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space12)) {
            MikeIcon(MikeIcons.computer, contentDescription = null, tint = colors.text2, modifier = Modifier.size(MikeDimens.iconButton))
            Column(Modifier.weight(1f)) {
                Text(s.thisComputer, style = MikeType.listTitle, color = colors.text)
                Text(s.nodeNameLabel, style = MikeType.note, color = colors.text3)
            }
        }
        val draft = model.nodeNameDraft ?: TextFieldValue(name, TextRange(name.length))
        val wanted = draft.text.trim()
        val changed = wanted.isNotEmpty() && wanted != name
        fun save() {
            if (!changed) return
            ctx.send(SettingsTags.renameNode, RenameNode(ctx.id(), wanted)) { if (it is IntentResult.Accepted) model.nodeNameDraft = null }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            MikeTextField(
                value = draft,
                onValueChange = { model.nodeNameDraft = it },
                placeholder = s.nodeNameLabel,
                label = s.nodeNameLabel,
                modifier = Modifier.weight(1f).testTag(SettingsTags.nodeName),
                onSubmit = ::save,
            )
            PrimaryButton(s.save, ::save, Modifier.testTag(SettingsTags.renameNode), enabled = changed)
        }
        RefusalLine(ctx, SettingsTags.renameNode)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            Text(s.nodeId, style = MikeType.caption, color = colors.text3)
            Label(ctx.info.id, MikeType.codeSm, colors.text2, Modifier.weight(1f, fill = false).testTag(SettingsTags.nodeId))
            QuietButton(strings.core.copy, { AppActions(ctx.client, ctx.ui, ctx.env).copy(ctx.info.id) }, Modifier.testTag(SettingsTags.copyNodeId), icon = MikeIcons.copy, small = true)
        }
    }

    PageSection(s.otherDevices)
    ctx.env.manageChatSync?.let { manage -> PrimaryButton("Phone chat sync", manage, Modifier) }
    val pairedPhone = ctx.env.pairedPhone?.collectAsState()?.value == true
    if (pairedPhone && ctx.node.nodes.isEmpty()) Text("Paired phone", style = MikeType.body, color = colors.text)
    if (pairedPhone) ctx.env.syncHealth?.collectAsState()?.value?.let { SyncHealthLines(it, ctx.env.clock) }
    if (ctx.node.nodes.isEmpty() && !pairedPhone) {
        Text(s.noDevices, style = MikeType.body, color = colors.text, modifier = Modifier.testTag(SettingsTags.noDevices))
        Text(s.pairedNote, style = MikeType.note, color = colors.text3, modifier = Modifier.padding(top = MikeDimens.space4))
    }
    for (paired in ctx.node.nodes) PairedDeviceCard(paired, ctx)
}

/** When chats last synced with the phone, what waits, and for a failure what it is and what to do. */
@Composable
internal fun SyncHealthLines(health: SyncHealth, clock: () -> Long) {
    val colors = LocalMikeColors.current
    var now by remember { mutableStateOf(clock()) }
    LaunchedEffect(health) { while (true) { now = clock(); delay(60_000) } }
    Column(Modifier.fillMaxWidth().padding(bottom = MikeDimens.space12).testTag("settings-sync-health"), verticalArrangement = Arrangement.spacedBy(MikeDimens.space4)) {
        Text("Chat sync · ${health.summary(now)}", style = MikeType.note, color = colors.text2)
        health.problem?.let {
            Text(it.what("your phone").replaceFirstChar(Char::uppercase), style = MikeType.body, color = colors.failed)
            Text(it.next("your phone"), style = MikeType.note, color = colors.text2)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PairedDeviceCard(paired: PairedNode, ctx: SettingsContext) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.settings
    val kind = when (paired.kind) {
        NodeKind.PHONE -> s.kindPhone
        NodeKind.DESKTOP -> s.kindComputer
        NodeKind.SERVER -> s.kindServer
        NodeKind.UNKNOWN -> s.kindUnknown
    }
    val icon = if (paired.kind == NodeKind.PHONE) MikeIcons.phone else MikeIcons.computer
    val statusText = when {
        paired.statusNote.isNotBlank() -> paired.statusNote
        paired.reachable -> s.reachable
        paired.kind == NodeKind.PHONE -> s.openMikeOnPhone
        else -> s.notReachable
    }

    SettingCard(Modifier.testTag(SettingsTags.pairedNode(paired.id))) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space12),
        ) {
            MikeIcon(icon, contentDescription = null, tint = colors.text2, modifier = Modifier.size(MikeDimens.iconButton))
            Column(Modifier.weight(1f)) {
                Label(paired.name, MikeType.listTitle, colors.text)
                Label(kind, MikeType.caption, colors.text3)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4)) {
                val tint = if (paired.reachable) colors.done else colors.textFaint
                Box(Modifier.size(MikeDimens.space8).background(tint, MikeDimens.radiusFull))
                Label(
                    statusText,
                    MikeType.caption,
                    if (paired.reachable) colors.text2 else colors.text3,
                    Modifier.testTag(SettingsTags.pairedStatusNote(paired.id)),
                )
            }
        }

        if (paired.route.isNotBlank()) {
            Label(
                s.routeLabel(paired.route),
                MikeType.caption,
                colors.text3,
                Modifier.testTag(SettingsTags.pairedRoute(paired.id)),
            )
        }

        val toggleLive = ctx.env.toggleLiveLink
        if (toggleLive != null) {
            ToggleLine(
                title = s.liveControl,
                note = s.liveControlNote,
                tag = SettingsTags.pairedLiveSwitch(paired.id),
                checked = paired.liveEnabled,
                onChange = { enabled -> toggleLive(paired.id, enabled) },
            )
        }

        val sharesText = if (paired.sharedByThisDevice.isEmpty()) {
            s.historySyncOnly
        } else {
            paired.sharedByThisDevice.joinToString(", ")
        }
        Column(
            Modifier.fillMaxWidth().testTag(SettingsTags.pairedShares(paired.id)),
            verticalArrangement = Arrangement.spacedBy(MikeDimens.space4),
        ) {
            Text(s.whatThisDeviceShares, style = MikeType.caption, color = colors.text3)
            Label(sharesText, MikeType.body, colors.text2)
        }

        val usableText = if (paired.usableOnPeer.isEmpty()) {
            s.noneGranted
        } else {
            paired.usableOnPeer.joinToString(", ")
        }
        Column(
            Modifier.fillMaxWidth().testTag(SettingsTags.pairedUsable(paired.id)),
            verticalArrangement = Arrangement.spacedBy(MikeDimens.space4),
        ) {
            Text(s.whatICanUseOn(paired.name), style = MikeType.caption, color = colors.text3)
            Label(usableText, MikeType.body, colors.text2)
        }

        if (paired.allowedProjects.isNotEmpty()) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(MikeDimens.space4)) {
                Text(s.allowedProjectsLabel, style = MikeType.caption, color = colors.text3)
                for (project in paired.allowedProjects) {
                    Label(project, MikeType.codeSm, colors.text2)
                }
            }
        }

        if (paired.activeRemoteWork.isNotEmpty()) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(MikeDimens.space4)) {
                Text(s.activeRemoteWorkLabel, style = MikeType.caption, color = colors.needs)
                for (work in paired.activeRemoteWork) {
                    Label(work, MikeType.body, colors.text)
                }
            }
        }

        val reconnect = ctx.env.reconnectPeer
        val changeAccess = ctx.env.changeAccess
        val unpair = ctx.env.unpairPeer
        val stopWork = ctx.env.stopRemoteWork
        if (reconnect != null || changeAccess != null || unpair != null || (paired.activeRemoteWork.isNotEmpty() && stopWork != null)) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
                verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
            ) {
                if (paired.activeRemoteWork.isNotEmpty() && stopWork != null) {
                    SecondaryButton(
                        s.stopRemoteWork,
                        { stopWork(paired.id) },
                        Modifier.testTag(SettingsTags.pairedStopWork(paired.id)),
                    )
                }
                if (changeAccess != null) {
                    SecondaryButton(
                        s.changeAccess,
                        { changeAccess(paired.id) },
                        Modifier.testTag(SettingsTags.pairedChangeAccess(paired.id)),
                    )
                }
                if (reconnect != null) {
                    SecondaryButton(
                        s.reconnect,
                        { reconnect(paired.id) },
                        Modifier.testTag(SettingsTags.pairedReconnect(paired.id)),
                    )
                }
                if (unpair != null) {
                    QuietButton(
                        s.unpair,
                        { unpair(paired.id) },
                        Modifier.testTag(SettingsTags.pairedUnpair(paired.id)),
                        small = true,
                    )
                }
            }
        }
    }
}
