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

package dev.androidagent.desktop.list

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.SettingsSection
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.components.overlayAnchor
import dev.androidagent.desktop.components.tooltip
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalReducedMotion
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.NodeKind
import dev.androidagent.node.NodeState
import dev.androidagent.pulse.PulseIcon

/**
 * The rail at the start edge of the chat list, the phone's side panel at the desktop's size: what
 * the list shows (`All`, `Pinned`, `Projects`), the devices, and Settings at its foot.
 *
 * The first three and this computer set the list's one filter ([ListFilter]). `Projects` and `This PC` draw it
 * project by project. A paired device shows whether it is connected and opens the Devices page; it does not
 * filter, because a chat does not carry the device it was started on (`ChatSummary.homeNodeId` is always this node's).
 */
@Composable
internal fun Rail(node: NodeState, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val s = strings.list
    val view = ui.listView
    val devices = { ui.screen = Screen.Settings(SettingsSection.DEVICES) }
    Column(
        modifier.width(MikeDimens.rail).fillMaxHeight().background(colors.chrome).testTag(ListTags.rail).padding(vertical = MikeDimens.space12),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(GAP),
        ) {
            RailButton(s.all, MikeIcons.everything, { view.filter = ListFilter.All }, Modifier.testTag(ListTags.filterAll), selected = view.filter == ListFilter.All)
            RailButton(
                strings.core.pinned, MikeIcons.pin,
                { view.filter = if (view.filter == ListFilter.Pinned) ListFilter.All else ListFilter.Pinned },
                Modifier.testTag(ListTags.filterPinned),
                selected = view.filter == ListFilter.Pinned,
            )
            RailButton(
                s.projects, MikeIcons.folder,
                // The second click picks one of them.
                { if (view.filter == ListFilter.Projects) ui.open(Surface.ProjectsMenu) else view.filter = ListFilter.Projects },
                Modifier.overlayAnchor(ListTags.filterProjects),
                selected = view.filter == ListFilter.Projects || view.filter is ListFilter.Project,
            )
            Box(Modifier.size(DIVIDER, MikeDimens.border).background(colors.line))
            RailButton(
                s.thisPc, MikeIcons.computer, { view.filter = ListFilter.ThisPc }, Modifier.testTag(ListTags.railThisPc),
                selected = view.filter == ListFilter.ThisPc,
                state = if (node.chats.any { it.inProgress }) strings.core.working else s.ready,
                dot = if (node.chats.any { it.inProgress }) colors.working else colors.done,
            )
            for (paired in node.nodes) {
                RailButton(
                    paired.name, if (paired.kind == NodeKind.PHONE) MikeIcons.phone else MikeIcons.computer, devices,
                    Modifier.testTag(ListTags.railDevice(paired.id)),
                    state = if (paired.reachable) s.connected else s.notConnected,
                    dot = if (paired.reachable) colors.done else colors.lineStrong,
                )
            }
            // Paired for chat history alone: the node does not list it, and nothing says whether it is reachable now.
            if (env.pairedPhone?.collectAsState()?.value == true && node.nodes.none { it.kind == NodeKind.PHONE }) {
                RailButton(s.phone, MikeIcons.phone, devices, Modifier.testTag(ListTags.railDevice("phone")), state = s.historyOnly)
            }
            RailButton(s.addDevice, MikeIcons.add, devices, Modifier.testTag(ListTags.railAdd), caption = s.add, outlined = true)
        }
        RailButton(
            strings.core.settings, MikeIcons.settings, { ui.screen = Screen.Settings() }, Modifier.testTag(ListTags.railSettings),
            caption = null, key = ui.keyMap.chord(Command.SETTINGS).label, quiet = true,
        )
    }
}

/**
 * One rail button: a 38 square with its [caption] under it. The one that is on is `primary` with
 * tighter corners, as on the phone. [dot] is a device's state in a colour, [state] in words.
 */
@Composable
private fun ColumnScope.RailButton(
    label: String,
    icon: PulseIcon,
    onClick: () -> Unit,
    modifier: Modifier,
    selected: Boolean = false,
    caption: String? = label,
    state: String? = null,
    dot: Color? = null,
    outlined: Boolean = false,
    quiet: Boolean = false,
    key: String? = null,
) {
    val colors = LocalMikeColors.current
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val motion = MikeMotion.duration(MikeMotion.hover, LocalReducedMotion.current)
    val radius by animateDpAsState(if (selected) MikeDimens.radius12 else FACE / 2, tween(motion, easing = MikeMotion.standard))
    val shape = RoundedCornerShape(radius)
    val fill = when {
        selected -> colors.primary
        hovered -> colors.selected
        outlined || quiet -> Color.Transparent
        else -> colors.hover
    }
    // No tooltip that only repeats the caption: it would cover the next button.
    val hint = when {
        state != null -> "${Bidi.auto(label)} · $state"
        caption != label -> label
        else -> null
    }
    Column(
        modifier
            .fillMaxWidth()
            .then(if (hint != null) Modifier.tooltip(hint, key) else Modifier)
            .focusRing(RoundedCornerShape(MikeDimens.radius12))
            .hoverable(source)
            .clickable(source, indication = null, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                if (selected) this.selected = true
                if (state != null) stateDescription = state
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MikeDimens.space2),
    ) {
        Box(Modifier.size(FACE), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(FACE)
                    .background(fill, shape)
                    .then(if (outlined) Modifier.border(MikeDimens.border, colors.lineStrong, shape) else Modifier),
            )
            MikeIcon(icon, contentDescription = null, tint = if (selected) colors.sidebar else if (quiet || outlined) colors.text3 else colors.text2, onFill = selected, modifier = Modifier.size(ICON))
            if (dot != null) {
                Box(
                    Modifier.align(Alignment.BottomEnd).offset(1.dp, 1.dp).size(DOT + RING * 2).background(colors.chrome, CircleShape).padding(RING).background(dot, CircleShape),
                )
            }
        }
        if (caption != null) {
            Text(
                Bidi.auto(caption),
                modifier = Modifier.padding(horizontal = MikeDimens.space2).height(CAPTION),
                style = MikeType.railLabel,
                color = if (selected) colors.text else colors.text3,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val GAP = 9.dp
private val FACE = 38.dp
private val ICON = 18.dp
private val DIVIDER = 26.dp
private val DOT = 8.dp
private val RING = 2.dp
private val CAPTION = 14.dp
