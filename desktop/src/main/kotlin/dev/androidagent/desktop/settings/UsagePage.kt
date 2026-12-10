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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.EngineState
import dev.androidagent.node.RefreshUsage
import dev.androidagent.node.UsageLimitView
import kotlin.math.roundToInt

/** Left at or under this share, a window's bar turns `full`. Not in the design; the list footer's warning colour. */
private const val LOW_LEFT = 10

/**
 * Usage (DESIGN §4.6; ruling 11: per engine, not per account): each window with a bar, what is
 * left and when it resets, when it was read, and Refresh (`RefreshUsage`).
 */
@Composable
internal fun UsagePage(ctx: SettingsContext) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.settings
    Text(s.usageNote, style = MikeType.note, color = colors.text3)
    Box(Modifier.height(MikeDimens.space12))
    for (engine in offered(ctx)) UsageCard(ctx, engine)
}

@Composable
private fun UsageCard(ctx: SettingsContext, engine: EngineState) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.settings
    val formats = formats(ctx)
    val kind = engine.kind
    SettingCard(Modifier.testTag(SettingsTags.usage(kind))) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space12)) {
            Column(Modifier.weight(1f)) {
                Text(engineName(s, kind), style = MikeType.listTitle, color = colors.text)
                Label(engine.usageReadAt?.let { s.readAt(formats.clock(it)) } ?: s.notReadYet, MikeType.caption, colors.text3)
            }
            SecondaryButton(
                s.refresh, { ctx.send(SettingsTags.usage(kind), RefreshUsage(ctx.id(), kind)) },
                Modifier.testTag(SettingsTags.refreshUsage(kind)), icon = MikeIcons.refresh, small = true, enabled = !engine.busy,
            )
        }
        if (engine.usage.isEmpty()) Text(s.noUsage, style = MikeType.body, color = colors.text2)
        engine.usage.forEachIndexed { i, window -> UsageWindow(ctx, window, Modifier.testTag(SettingsTags.usageWindow(kind, i))) }
        RefusalLine(ctx, SettingsTags.usage(kind))
    }
}

/** A window's name: `5 hours`, `Day`, `Week` from its length; else the node's name as it is. */
internal fun windowName(s: SettingsStrings, window: UsageLimitView): String {
    val minutes = window.windowMinutes ?: return window.name
    return when {
        minutes == WEEK -> s.week
        minutes == DAY -> s.day
        minutes in 1 until DAY && minutes % 60 == 0L -> s.hours((minutes / 60).toInt())
        else -> window.name
    }
}

private const val DAY = 24 * 60L
private const val WEEK = 7 * DAY

@Composable
private fun UsageWindow(ctx: SettingsContext, window: UsageLimitView, modifier: Modifier) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.settings
    val formats = formats(ctx)
    val left = window.usedPercent?.let { (100 - it).roundToInt().coerceIn(0, 100) }
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(MikeDimens.space4)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(windowName(s, window), MikeType.menuItem, colors.text, Modifier.weight(1f))
            Label(left?.let { s.left(it) } ?: s.unknownUse, MikeType.labelSm, if (left != null && left <= LOW_LEFT) colors.full else colors.text2)
        }
        Meter((left ?: 0) / 100f, if (left != null && left <= LOW_LEFT) colors.full else colors.accent)
        window.resetsAt?.let { Label(s.resets(formats.resetTime(it, ctx.now())), MikeType.caption, colors.text3) }
    }
}

/** A thin bar (4, round), filled to [fraction] from the start edge in [color] on `line`. */
@Composable
internal fun Meter(fraction: Float, color: Color) {
    val colors = LocalMikeColors.current
    Box(Modifier.fillMaxWidth().height(MikeDimens.space4).background(colors.line, MikeDimens.radiusFull)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(color, MikeDimens.radiusFull))
    }
}
