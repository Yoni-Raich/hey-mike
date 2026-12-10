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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.DialogKind
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.SettingsSection
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.DialogAction
import dev.androidagent.desktop.components.DialogFrame
import dev.androidagent.desktop.components.DialogText
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.components.washColor
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.AppUpdate
import dev.androidagent.node.InstallUpdate
import dev.androidagent.node.NodeState
import dev.androidagent.node.UpdatePhase

/** Restart to update? (DESIGN §8, mockup 14): opened by the READY pill while a chat works. */
data object RestartForUpdateDialog : DialogKind

/** What the pill does when clicked. */
internal enum class PillAction { NONE, ABOUT, RESTART }

/** The pill of [update], or null for a phase that shows none (`IDLE`, `CHECKING`, `UNKNOWN`). */
internal class PillLook(val text: String, val action: PillAction, val failed: Boolean)

/** The pill of [update] (DESIGN §4.1, §8; facts L34). The version is the node's: one short line, left to right. */
internal fun pillLook(update: AppUpdate, s: StatusStrings, rtl: Boolean = false): PillLook? {
    val version = update.version?.let { nodeLine(it, VERSION_MAX) }?.takeIf { it.isNotEmpty() }?.let { Bidi.ltr(it, rtl) }
    return when (update.phase) {
        UpdatePhase.AVAILABLE -> PillLook(version?.let(s::updateAvailable) ?: s.updateAvailableNoVersion, PillAction.ABOUT, failed = false)
        UpdatePhase.DOWNLOADING -> PillLook(percentOf(update.progress)?.let(s::updateDownloading) ?: s.updateDownloadingNoProgress, PillAction.NONE, failed = false)
        UpdatePhase.READY -> PillLook(version?.let(s::updateReady) ?: s.updateReadyNoVersion, PillAction.RESTART, failed = false)
        UpdatePhase.FAILED -> PillLook(s.updateFailed, PillAction.ABOUT, failed = true)
        UpdatePhase.IDLE, UpdatePhase.CHECKING, UpdatePhase.UNKNOWN -> null
    }
}

/** How many chats work now (`ChatSummary.inProgress`, decided by the node). */
internal fun workingChats(node: NodeState): Int = node.chats.count { it.inProgress }

/**
 * The update pill above the footer (mockup 04-A `.upd`): 32 high, radius 10, `accent` on
 * `done-bg` (`failed` on `failed-bg` when the update failed). It only shows what the node says:
 * AVAILABLE and FAILED open About and updates; READY installs (`InstallUpdate`), after asking
 * when a chat is working; DOWNLOADING is not a button. Nothing here downloads anything.
 */
@Composable
internal fun UpdatePill(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.status
    val look = pillLook(node.update, s, LocalStrings.current.language.rtl) ?: return
    val shape = RoundedCornerShape(PILL_RADIUS)
    val source = remember { MutableInteractionSource() }
    val wash by washColor(source, base = Color.Transparent)
    val ink = if (look.failed) colors.failed else colors.accent
    val icon: ImageVector = when {
        look.failed -> MikeIcons.warning
        look.action == PillAction.RESTART -> MikeIcons.refresh
        else -> MikeIcons.download
    }
    val onClick: (() -> Unit)? = when (look.action) {
        PillAction.NONE -> null
        PillAction.ABOUT -> { { ui.screen = Screen.Settings(SettingsSection.ABOUT) } }
        PillAction.RESTART -> { { restart(node, client, ui, env) } }
    }
    Row(
        Modifier
            .padding(start = MikeDimens.space12, end = MikeDimens.space12, bottom = MikeDimens.space8)
            .fillMaxWidth()
            .height(MikeDimens.button)
            .testTag(StatusTags.updatePill)
            .then(
                if (onClick != null) {
                    Modifier.focusRing(shape).clickable(source, indication = null, role = Role.Button, onClick = onClick)
                } else {
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                },
            )
            .clip(shape)
            .background(if (look.failed) colors.failedBg else colors.doneBg)
            .background(wash)
            .padding(horizontal = MikeDimens.space8 + MikeDimens.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(MikeDimens.iconRow))
        StatusText(look.text, MikeType.labelSm, ink, Modifier.weight(1f))
        if (node.update.phase == UpdatePhase.DOWNLOADING) {
            val percent = percentOf(node.update.progress)
            if (percent != null) ProgressLine(percent, ink, Modifier.size(PROGRESS_WIDTH, MikeDimens.space4))
        }
    }
}

/** READY: install now, or ask first while a chat works (DESIGN §8: never restarts over running chats without saying so). */
private fun restart(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment) {
    if (workingChats(node) > 0) {
        ui.open(Surface.Dialog(RestartForUpdateDialog))
    } else {
        client.perform(InstallUpdate(env.newId()))
    }
}

/**
 * `Restart to update to 2.5.0?` (mockup 14): `1 chat is working. Restarting now stops it; steps
 * that already ran stay done.` `Later` (the safe default) and `Restart now` (`InstallUpdate`).
 * The design's `Restart when chats finish` has no intent in the contract and is not drawn
 * (ruling 11). It closes by itself when the update is no longer READY.
 */
@Composable
internal fun RestartDialog(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val s = LocalStrings.current.status
    val core = LocalStrings.current.core
    val ready = node.update.phase == UpdatePhase.READY
    LaunchedEffect(ready) { if (!ready) ui.closeSurface() }
    if (!ready) return
    val version = node.update.version?.let { nodeLine(it, VERSION_MAX) }?.takeIf { it.isNotEmpty() }?.let { Bidi.ltr(it, LocalStrings.current.language) }
    val working = workingChats(node)
    DialogFrame(
        title = version?.let(s::restartTitle) ?: s.restartTitleNoVersion,
        onDismiss = ui::closeSurface,
        primary = DialogAction(s.restartNow, {
            ui.closeSurface()
            client.perform(InstallUpdate(env.newId()))
        }),
        secondary = DialogAction(core.later, ui::closeSurface),
        destructive = working > 0,
        tag = StatusTags.restartDialog,
    ) {
        if (working > 0) DialogText(s.restartBody(working))
    }
}

/** A 4 high bar of [percent] in [tint] over a faint track. */
@Composable
internal fun ProgressLine(percent: Int, tint: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(MikeDimens.space2)
    Box(modifier.clip(shape).background(tint.copy(alpha = TRACK_ALPHA))) {
        Box(Modifier.fillMaxWidth(percent / 100f).height(MikeDimens.space4).clip(shape).background(tint))
    }
}

private val PILL_RADIUS = MikeDimens.searchButtonRadius
private val PROGRESS_WIDTH = MikeDimens.space40 + MikeDimens.space16
private const val VERSION_MAX = 32
private const val TRACK_ALPHA = 0.25f
