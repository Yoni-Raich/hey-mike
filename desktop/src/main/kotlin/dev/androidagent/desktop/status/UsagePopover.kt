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

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.components.Anchored
import dev.androidagent.desktop.components.Divider
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.ScrollArea
import dev.androidagent.desktop.components.SectionHeader
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.components.raisedSurface
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.env.language
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.AccountView
import dev.androidagent.node.CodexAccounts
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.NodeState
import dev.androidagent.node.RefreshUsage
import dev.androidagent.node.SignIn
import dev.androidagent.node.SwitchCodexAccount

/**
 * The usage popover (DESIGN §4.1, mockup 07-A's engine column; facts L33), above the footer's
 * account button: one block per engine this build offers (ruling 12: Codex and Claude, never
 * another), each with its sign-in, its usage windows (what is left, a bar, when it resets), when
 * it was read and Refresh (`RefreshUsage`); under Codex its saved accounts, the active one
 * checked, where a click on another sends `SwitchCodexAccount` and closes. Usage is per engine,
 * not per account (ruling 11).
 */
@Composable
internal fun UsagePopover(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val s = LocalStrings.current.status
    val formats = remember(env, ui.prefs) { Formats(env.language(ui.prefs), env.zone) }
    val engines = OFFERED_ENGINES.mapNotNull { kind -> node.engines.firstOrNull { it.kind == kind } }
    Anchored(StatusTags.footerAccount, onDismiss = ui::closeSurface) {
        ScrollArea(
            Modifier
                .testTag(StatusTags.usagePopover)
                .width(POPOVER_WIDTH)
                .raisedSurface(RoundedCornerShape(MikeDimens.menuRadius)),
        ) {
            Column(Modifier.fillMaxWidth().padding(MikeDimens.menuPadding)) {
                SectionHeader(s.usageTitle, Modifier.padding(horizontal = MikeDimens.menuItemPaddingHorizontal))
                engines.forEachIndexed { i, engine ->
                    if (i > 0) Divider(Modifier.padding(vertical = MikeDimens.menuPadding, horizontal = MikeDimens.space4), onRaised = true)
                    EngineBlock(engine, node.codexAccounts, formats, env.clock(), client, ui, env)
                }
            }
        }
    }
}

@Composable
private fun EngineBlock(engine: EngineState, accounts: CodexAccounts, formats: Formats, now: Long, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.status
    val name = engineName(engine.kind) ?: return
    val windows = usageWindows(engine.usage)
    val signIn = engine.signIn
    val (state, stateInk) = when (signIn) {
        is SignIn.SignedIn -> nodeLine(signIn.label, ACCOUNT_MAX) to colors.text3
        SignIn.SignedOut -> s.signedOut to colors.needs
        is SignIn.InProgress -> s.signingInShort to colors.text3
        is SignIn.Failed -> s.signInFailedShort to colors.failed
        SignIn.Unknown, SignIn.Unrecognized -> s.signInUnknownShort to colors.text3
    }
    Column(Modifier.fillMaxWidth().testTag(StatusTags.usageEngine(engine.kind.name))) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = MikeDimens.menuItem).padding(start = MikeDimens.menuItemPaddingHorizontal),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8 + MikeDimens.space2),
        ) {
            UsageRing(windows.minOfOrNull { it.left }, colors.accent, if (signIn == SignIn.SignedOut) colors.needs else colors.lineStrong, MikeDimens.glyph)
            Column(Modifier.weight(1f)) {
                StatusText(name, MikeType.label, colors.text)
                StatusText(state, MikeType.caption, stateInk)
            }
            IconButton(
                MikeIcons.refresh,
                label = s.refresh,
                onClick = { client.perform(RefreshUsage(env.newId(), engine.kind)) },
                modifier = Modifier.testTag(StatusTags.usageRefresh(engine.kind.name)),
                size = MikeDimens.buttonSmall,
            )
        }
        Column(
            Modifier.fillMaxWidth().padding(start = INDENT, end = MikeDimens.menuItemPaddingHorizontal, bottom = MikeDimens.space4),
            verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        ) {
            if (windows.isEmpty()) {
                StatusText(s.usageNotRead, MikeType.note, colors.text3)
            }
            for (window in windows) {
                val label = windowLabel(window.minutes, s).replaceFirstChar(Char::uppercaseChar)
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(MikeDimens.space4)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        StatusText(s.windowLeft(label, window.left), MikeType.note, colors.text, Modifier.weight(1f))
                        if (window.resetsAt != null) {
                            Spacer(Modifier.width(MikeDimens.space8))
                            StatusText(s.resetsAt(Bidi.ltr(formats.resetTime(window.resetsAt, now), formats.language)), MikeType.caption, colors.text3)
                        }
                    }
                    ProgressLine(window.left, if (window.left <= LOW) colors.needs else colors.accent, Modifier.fillMaxWidth().height(MikeDimens.space4))
                }
            }
            val readAt = engine.usageReadAt
            if (readAt != null && windows.isNotEmpty()) {
                StatusText(s.readAt(Bidi.ltr(formats.clock(readAt), formats.language)), MikeType.caption, colors.text3)
            }
        }
        if (engine.kind == Engine.CODEX && accounts.accounts.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = MikeDimens.menuItemPaddingHorizontal), verticalAlignment = Alignment.CenterVertically) {
                SectionHeader(s.accounts, Modifier.weight(1f))
                if (accounts.switching) StatusText(s.switchingAccount, MikeType.caption, colors.text3)
            }
            val locked = accounts.switching || engine.busy
            for (account in accounts.accounts) {
                AccountRow(account, active = account.id == accounts.activeId, enabled = !locked) {
                    client.perform(SwitchCodexAccount(env.newId(), account.id))
                    ui.closeSurface()
                }
            }
        }
    }
}

/** A saved Codex account (mockup 07-A rows): a check on the active one, which cannot be chosen again. */
@Composable
private fun AccountRow(account: AccountView, active: Boolean, enabled: Boolean, onChoose: () -> Unit) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.status
    val shape = RoundedCornerShape(MikeDimens.menuItemRadius)
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val choosable = enabled && !active
    Row(
        Modifier
            .testTag(StatusTags.usageAccount(account.id))
            .fillMaxWidth()
            .heightIn(min = MikeDimens.menuItem)
            .alpha(if (enabled || active) 1f else MikeColors.disabledAlpha)
            .focusRing(shape)
            .clickable(source, indication = null, enabled = choosable, role = Role.Button, onClick = onChoose)
            .semantics { if (active) selected = true }
            .background(if (hovered && choosable) colors.tint else Color.Transparent, shape)
            .padding(horizontal = MikeDimens.menuItemPaddingHorizontal, vertical = MikeDimens.menuItemPaddingVertical),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.menuItemPaddingHorizontal),
    ) {
        Box(Modifier.size(MikeDimens.iconRow), contentAlignment = Alignment.Center) {
            if (active) Icon(MikeIcons.check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(MikeDimens.menuCheck))
            else Icon(MikeIcons.account, contentDescription = null, tint = colors.text3, modifier = Modifier.size(MikeDimens.iconRow))
        }
        StatusText(nodeLine(account.label, ACCOUNT_MAX), MikeType.menuItem, colors.text, Modifier.weight(1f))
        if (active) StatusText(s.accountInUse, MikeType.caption, colors.text3)
    }
}

private val POPOVER_WIDTH = MikeDimens.space40 * 8
private val INDENT = MikeDimens.menuItemPaddingHorizontal + MikeDimens.glyph + MikeDimens.space8 + MikeDimens.space2
private const val ACCOUNT_MAX = 60
private const val LOW = 10
