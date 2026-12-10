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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.desktop.app.AppActions
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.MikeTextField
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.IntentResult
import dev.androidagent.node.NodeKind
import dev.androidagent.node.PairedNode
import dev.androidagent.node.RenameNode

/**
 * Devices (DESIGN §4.6, mockup 12-C): this computer's name, which other devices will see
 * (`RenameNode`), and its node id, left to right, with Copy; the paired nodes, each reachable or
 * not, or `No other devices yet`.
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
            Icon(MikeIcons.computer, contentDescription = null, tint = colors.text2, modifier = Modifier.size(MikeDimens.iconButton))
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
    if (pairedPhone) Text("Paired phone", style = MikeType.body, color = colors.text)
    if (ctx.node.nodes.isEmpty() && !pairedPhone) {
        Text(s.noDevices, style = MikeType.body, color = colors.text, modifier = Modifier.testTag(SettingsTags.noDevices))
        Text(s.pairedNote, style = MikeType.note, color = colors.text3, modifier = Modifier.padding(top = MikeDimens.space4))
    }
    for (paired in ctx.node.nodes) PairedRow(paired)
}

@Composable
private fun PairedRow(paired: PairedNode) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.settings
    val kind = when (paired.kind) {
        NodeKind.PHONE -> s.kindPhone
        NodeKind.DESKTOP -> s.kindComputer
        NodeKind.SERVER -> s.kindServer
        NodeKind.UNKNOWN -> s.kindUnknown
    }
    val icon = if (paired.kind == NodeKind.PHONE) MikeIcons.phone else MikeIcons.computer
    Row(
        Modifier
            .fillMaxWidth()
            .testTag(SettingsTags.pairedNode(paired.id))
            .semantics(mergeDescendants = true) {}
            .padding(vertical = MikeDimens.settingRowPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space12),
    ) {
        Icon(icon, contentDescription = null, tint = colors.text2, modifier = Modifier.size(MikeDimens.iconButton))
        Column(Modifier.weight(1f)) {
            Label(paired.name, MikeType.body, colors.text)
            Label(kind, MikeType.caption, colors.text3)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4)) {
            val tint = if (paired.reachable) colors.done else colors.textFaint
            Box(Modifier.size(MikeDimens.space8).background(tint, MikeDimens.radiusFull))
            Label(if (paired.reachable) s.reachable else s.notReachable, MikeType.caption, if (paired.reachable) colors.text2 else colors.text3)
        }
    }
}
