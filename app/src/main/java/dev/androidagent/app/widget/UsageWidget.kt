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

package dev.androidagent.app.widget

import dev.androidagent.app.ui.theme.MikeColors
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import dev.androidagent.app.AgentApplication
import dev.androidagent.app.MainActivity
import dev.androidagent.app.R
import dev.androidagent.app.ui.quotaColor
import dev.androidagent.core.AccountUsageOverview
import dev.androidagent.core.AccountUsageRow
import dev.androidagent.core.AntigravityAccountUsage
import dev.androidagent.core.ClaudeAccountUsage
import dev.androidagent.core.EngineKind
import dev.androidagent.core.UsageReading
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// The home screen and the chat sheet share one snapshot of saved readings.
class UsageWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = renderAsync(context, manager, ids)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        renderAsync(context, manager, intArrayOf(id))

    private fun renderAsync(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        UsageWidget.scope.launch {
            try { UsageWidget.render(context.applicationContext, manager, ids) } finally { pending.finish() }
        }
    }
}

object UsageWidget {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    const val OPEN_USAGE = "dev.androidagent.app.OPEN_USAGE"
    private const val MAX_ACCOUNTS = 4

    private val Unknown = MikeColors.text3.toArgb()
    private val Live = MikeColors.done.toArgb()

    /** Redraw every placed widget. Cheap when none is placed. */
    fun refresh(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(context, UsageWidgetProvider::class.java))
        if (ids.isEmpty()) return
        scope.launch { runCatching { render(context.applicationContext, manager, ids) } }
    }

    internal fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val graph = (context as? AgentApplication)?.graph ?: return
        val rows = rows(graph)
        ids.forEach { id ->
            val height = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
            val capacity = if (height > 0) ((height - 34) / 25).coerceIn(1, 30) else MAX_ACCOUNTS
            val visible = fit(rows, capacity)
            manager.updateAppWidget(id, build(context, visible, rows.size - visible.size))
        }
    }

    internal fun rows(graph: dev.androidagent.app.AgentGraph): List<AccountUsageRow> {
        val claude = graph.claudeUsage.account()?.let { ClaudeAccountUsage(it, graph.claudeUsage.readSaved()) }
        val savedAntigravity = graph.antigravityUsage.all()
        val remote = graph.computers.state.value
        val known = remote.bindings.values.filter {
            it.engine == EngineKind.ANTIGRAVITY || it.parked?.engine == EngineKind.ANTIGRAVITY
        }.mapTo(mutableSetOf()) { it.computerId }
        val antigravity = remote.computers.mapNotNull { computer ->
            val usage = savedAntigravity[computer.id]
            if (usage == null && computer.id !in known) return@mapNotNull null
            AntigravityAccountUsage(computer.id, computer.label,
                usage?.let { UsageReading(it.limits, it.readAtMillis) }, usage?.resetCredits)
        }
        return AccountUsageOverview.rows(graph.accounts.state(), graph.usageBook.all(), System.currentTimeMillis(), claude, antigravity)
    }

    internal fun fit(rows: List<AccountUsageRow>, capacity: Int = MAX_ACCOUNTS): List<AccountUsageRow> {
        if (rows.size <= capacity) return rows
        val codex = rows.filter { it.engine == EngineKind.CODEX }
        val other = rows.filter { it.engine != EngineKind.CODEX }
        val reserveForCodex = if (codex.isNotEmpty()) 1 else 0
        val keptOther = other.take(capacity - reserveForCodex)
        return codex.take(capacity - keptOther.size) + keptOther
    }

    internal fun build(context: Context, rows: List<AccountUsageRow>, extra: Int = 0): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_usage)
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).setAction(OPEN_USAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        views.setOnClickPendingIntent(R.id.widget_usage_root, open)
        views.removeAllViews(R.id.widget_usage_accounts)
        views.setViewVisibility(R.id.widget_usage_empty, if (rows.isEmpty()) View.VISIBLE else View.GONE)
        val more = if (extra > 0) "   +$extra more" else ""
        views.setTextViewText(R.id.widget_usage_title, "Mike   /   Usage left$more   ›")
        rows.forEach { row -> views.addView(R.id.widget_usage_accounts, account(context, row)) }
        return views
    }

    private fun account(context: Context, row: AccountUsageRow): RemoteViews {
        val item = RemoteViews(context.packageName, R.layout.widget_usage_account)
        val fraction = row.window?.fraction
        val left = fraction?.let { ((1f - it) * 100).roundToInt().coerceIn(0, 100) }
        item.setTextViewText(R.id.widget_account_percent, left?.let { "$it%" } ?: "—")
        item.setTextColor(R.id.widget_account_percent, fraction?.let { quotaColor(it).toArgb() } ?: Unknown)
        item.setProgressBar(R.id.widget_account_bar, 100, left ?: 0, false)
        item.setTextViewText(R.id.widget_account_name, row.name)
        item.setTextColor(R.id.widget_account_name, if (row.live) Live else android.graphics.Color.WHITE)
        item.setTextViewText(R.id.widget_account_detail, compactDetail(row))
        item.setContentDescription(R.id.widget_account_root, spoken(row))
        return item
    }

    private fun provider(engine: EngineKind) = when (engine) {
        EngineKind.CODEX -> "Codex"
        EngineKind.CLAUDE -> "Claude"
        EngineKind.ANTIGRAVITY -> "Antigravity"
    }

    // The launcher column is about 116 dp wide. Keep the full limit name in
    // the spoken description and details sheet, and show the exact period here.
    private fun compactDetail(row: AccountUsageRow): String {
        val window = row.window ?: return provider(row.engine)
        val minutes = window.limit.windowMinutes
        val period = when {
            minutes != null && minutes > 0 -> when {
                minutes % 1440L == 0L -> (minutes / 1440).toString() + "d"
                minutes % 60L == 0L -> (minutes / 60).toString() + "h"
                else -> minutes.toString() + "m"
            }
            else -> when (window.label.lowercase()) {
                "weekly" -> "7d"
                "daily" -> "1d"
                "hourly" -> "1h"
                "5-hour" -> "5h"
                else -> null
            }
        }
        return listOfNotNull(provider(row.engine), period).joinToString(" · ")
    }

    internal fun statusText(row: AccountUsageRow): String = when {
        row.live -> "In use"
        // Claude and Antigravity cannot be switched to; their quota comes from their last reading.
        row.engine == EngineKind.CLAUDE -> listOfNotNull("Claude", row.readText).joinToString(" · ")
        row.engine == EngineKind.ANTIGRAVITY -> listOfNotNull("Antigravity", row.readText).joinToString(" · ")
        else -> row.readText ?: "Switch to read"
    }

    /** "3 resets": how many this account has banked; the widget has no room for dates. */
    internal fun resetsText(row: AccountUsageRow): String? {
        val count = row.resetCredits?.available?.takeIf { it > 0 } ?: return null
        return if (count == 1) "1 reset" else "$count resets"
    }

    private fun spoken(row: AccountUsageRow): String {
        val window = row.window
        val quota = window?.fraction?.let { "${((1f - it) * 100).roundToInt()}% of ${window.label.lowercase()} quota left" }
            ?: "quota not read yet"
        val provider = provider(row.engine)
        val resets = AccountUsageOverview.resetCreditsText(row.resetCredits, System.currentTimeMillis() / 1000L)
        return listOfNotNull(row.name, provider, quota, window?.resetText, resets, if (row.live) "in use" else row.readText).joinToString(", ")
    }

}
