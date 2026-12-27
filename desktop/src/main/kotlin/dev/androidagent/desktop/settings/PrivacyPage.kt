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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.androidagent.desktop.components.DangerButton
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType

/**
 * Privacy (DESIGN §4.6): what was agreed to (the three statements of first run) and when,
 * `Withdraw consent` behind a confirmation (`WithdrawConsent`; first run shows again), and what
 * is stored where.
 */
@Composable
internal fun PrivacyPage(ctx: SettingsContext) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.settings
    val consent = ctx.node.consent
    SettingCard(Modifier.testTag(SettingsTags.consent)) {
        Text(s.agreement, style = MikeType.listTitle, color = colors.text)
        for (statement in s.consentStatements) {
            Row(horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8), verticalAlignment = Alignment.Top) {
                MikeIcon(MikeIcons.check, contentDescription = null, tint = colors.accent, modifier = Modifier.padding(top = MikeDimens.space2).size(MikeDimens.iconRow))
                Text(statement, style = MikeType.body, color = colors.text2)
            }
        }
        val accepted = consent.acceptedAt
        val status = when {
            !consent.accepted -> s.notAccepted
            accepted != null -> s.acceptedOn(formats(ctx).ago(accepted, ctx.now())) + " · " + s.textVersion(consent.textVersion)
            else -> s.textVersion(consent.textVersion)
        }
        Text(status, style = MikeType.caption, color = colors.text3)
        DangerButton(
            s.withdrawConsent, { ctx.confirm(SettingsConfirm.WithdrawConsent) },
            Modifier.testTag(SettingsTags.withdrawConsent).padding(top = MikeDimens.space4), enabled = consent.accepted, small = true,
        )
        RefusalLine(ctx, SettingsTags.withdrawConsent)
    }

    PageSection(s.storedWhere)
    for (note in s.storedNotes) {
        Text(note, style = MikeType.body, color = colors.text2, modifier = Modifier.padding(vertical = MikeDimens.space4))
    }
}
