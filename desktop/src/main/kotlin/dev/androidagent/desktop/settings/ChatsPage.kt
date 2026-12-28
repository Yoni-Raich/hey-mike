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

import androidx.compose.runtime.Composable
import dev.androidagent.desktop.env.ShowWork
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.SetDefaultPermission

/**
 * Chats (DESIGN §4.6): what Enter does while a run is live, the send key and Show work are
 * preferences; the default permission is the node's (`SetDefaultPermission`). That control shows
 * the node's value, never the one clicked, until the node's state says so; an unknown level
 * selects nothing.
 */
@Composable
internal fun ChatsPage(ctx: SettingsContext) {
    val strings = LocalStrings.current
    val s = strings.settings
    val prefs = ctx.ui.prefs

    PageSection(s.whileWorking)
    ChoiceLine(s.enterDoes, s.enterDoesNote, SettingsTags.enterDoes, listOf(s.steersRunningTurn, s.queuesNextTurn), if (prefs.enterSteers) 0 else 1) { i ->
        ctx.prefs { it.copy(enterSteers = i == 0) }
    }
    // The keys are data: they read the same in both languages.
    ChoiceLine(s.sendWith, s.sendWithNote, SettingsTags.sendWith, listOf("Enter", "Ctrl+Enter"), if (prefs.sendWithCtrlEnter) 1 else 0) { i ->
        ctx.prefs { it.copy(sendWithCtrlEnter = i == 1) }
    }
    ChoiceLine(s.showWork, s.showWorkNote, SettingsTags.showWork, listOf(s.allSteps, s.summary, s.answersOnly), prefs.showWork.ordinal) { i ->
        ctx.prefs { it.copy(showWork = ShowWork.entries[i]) }
    }

    val levels = listOf(PermissionLevel.ASK, PermissionLevel.FULL)
    ChoiceLine(
        s.defaultPermission, s.defaultPermissionNote, SettingsTags.defaultPermission,
        listOf(strings.core.askFirst, strings.core.fullAccess),
        levels.indexOf(ctx.node.settings.defaultPermission),
    ) { i ->
        if (levels[i] != ctx.node.settings.defaultPermission) {
            ctx.send(SettingsTags.defaultPermission, SetDefaultPermission(ctx.id(), levels[i]))
        }
    }
    RefusalLine(ctx, SettingsTags.defaultPermission)
}
