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


package dev.androidagent.desktop.status

import dev.androidagent.uilogic.RLM
import dev.androidagent.desktop.text.Bidi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.Divider
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.components.overlayAnchor
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.EngineState
import dev.androidagent.node.NodeState
import dev.androidagent.node.RefreshUsage
import dev.androidagent.node.SignIn

/** What the footer's account button says for the default engine: two lines and the ring. */
internal class FooterAccount(
    /** `Codex · personal`, the engine alone, or `Engine not known`. */
    val title: String,
    /** The usage line, `Signed out`, `Usage not read yet`, or nothing. */
    val line: String?,
    /** The line is `Signed out` (drawn in `needs`). */
    val signedOut: Boolean,
    /** The whole percent left of the tightest window, for the ring. */
    val left: Int?,
    /** No usage is read: offer the refresh button. */
    val canRefresh: Boolean,
)

/** The footer's account and usage of the node's default engine (DESIGN §4.1, §8; facts L32). */
/** [rtl]: the line reads right to left (Hebrew): a right-to-left mark leads it, so the engine stands first, at the right, and the account, a value from the node, keeps its own direction after it. */
internal fun footerAccount(node: NodeState, s: StatusStrings, rtl: Boolean = false): FooterAccount {
    val kind = node.settings.defaultEngine
    val name = engineName(kind) ?: return FooterAccount(s.engineNotKnown, null, signedOut = false, left = null, canRefresh = false)
    val engine: EngineState? = node.engines.firstOrNull { it.kind == kind }
    if (engine == null || kind !in OFFERED_ENGINES) return FooterAccount(name, null, signedOut = false, left = null, canRefresh = false)
    val signIn = engine.signIn
    val title = if (signIn is SignIn.SignedIn && signIn.label.isNotBlank()) "${if (rtl) RLM.toString() else ""}$name · ${Bidi.auto(nodeLine(signIn.label, ACCOUNT_MAX), rtl)}" else name
    if (signIn is SignIn.SignedOut) return FooterAccount(title, s.signedOut, signedOut = true, left = null, canRefresh = false)
    val windows = usageWindows(engine.usage)
    val line = usageLine(windows, s)
    return FooterAccount(title, line ?: s.usageNotRead, signedOut = false, left = windows.minOfOrNull { it.left }, canRefresh = line == null)
}

/**
 * The foot of the list (DESIGN §4.1, mockup 04): the update pill when the node has one, a line,
 * then the account button (ring, `Codex · personal`, `5 h · 62% left · week 81%`; it opens the
 * usage popover), a refresh button while no usage is read, and the Settings gear (Ctrl+,).
 * [anchor] false leaves out the popover's anchor, for pictures that stack several footers.
 */
@Composable
internal fun Footer(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier, anchor: Boolean = true) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val s = strings.status
    val account = footerAccount(node, s, LocalStrings.current.language.rtl)
    Column(modifier.fillMaxWidth().testTag(StatusTags.listFooter)) {
        UpdatePill(node, client, ui, env)
        Divider()
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = MikeDimens.listFooter)
                .padding(horizontal = MikeDimens.space8, vertical = MikeDimens.space4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4),
        ) {
            AccountButton(account, open = ui.surface == Surface.UsagePopover, onClick = { ui.open(Surface.UsagePopover) }, Modifier.weight(1f), anchor)
            if (account.canRefresh) {
                IconButton(
                    MikeIcons.refresh,
                    label = s.refreshUsage,
                    onClick = { client.perform(RefreshUsage(env.newId(), node.settings.defaultEngine)) },
                    modifier = Modifier.testTag(StatusTags.footerRefresh),
                    size = MikeDimens.buttonSmall,
                )
            }
            IconButton(
                MikeIcons.settings,
                label = strings.core.settings,
                onClick = { ui.screen = Screen.Settings() },
                modifier = Modifier.testTag(StatusTags.footerSettings),
                key = ui.keyMap.chord(Command.SETTINGS).text.replace('+', ' '),
            )
        }
    }
}

/** The account button (mockup `.acct`): radius 10, the ring and two lines; the usage popover's anchor. */
@Composable
private fun AccountButton(account: FooterAccount, open: Boolean, onClick: () -> Unit, modifier: Modifier, anchor: Boolean) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.status
    val shape = RoundedCornerShape(ACCOUNT_RADIUS)
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Row(
        modifier
            .then(if (anchor) Modifier.overlayAnchor(StatusTags.footerAccount) else Modifier)
            .focusRing(shape)
            .clickable(source, indication = null, role = Role.Button, onClick = onClick)
            .semantics { stateDescription = s.accountAndUsage }
            .background(if (hovered || open) colors.tint else Color.Transparent, shape)
            .padding(horizontal = MikeDimens.space8, vertical = MikeDimens.space4),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8 + MikeDimens.space2),
    ) {
        UsageRing(
            left = account.left,
            tint = colors.accent,
            track = if (account.signedOut) colors.needs else colors.lineStrong,
            size = MikeDimens.glyph,
        )
        Column(Modifier.weight(1f)) {
            StatusText(account.title, MikeType.label, colors.text)
            if (account.line != null) {
                StatusText(
                    account.line,
                    MikeType.caption,
                    if (account.signedOut) colors.needs else colors.text3,
                    Modifier.testTag(StatusTags.footerUsage),
                )
            }
        }
    }
}

private val ACCOUNT_RADIUS = MikeDimens.searchButtonRadius
private const val ACCOUNT_MAX = 60
