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

import android.app.Application
import android.widget.*
import dev.androidagent.app.R
import dev.androidagent.core.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UsageBannerTest {
    @Test fun actualRemoteViewsShowRemainingAndDistinguishUnknownFromEmpty() {
        val context = RuntimeEnvironment.getApplication()
        val rows = listOf(25.0, null, 100.0).mapIndexed { i, used ->
            val window = UsageSummary.windows(listOf(UsageLimit("Weekly", used)), 0L).firstOrNull()
            AccountUsageRow("id$i", "User $i", i == 0, window, null)
        }
        val view = UsageWidget.build(context, rows, 2).apply(context, FrameLayout(context))
        val accounts = view.findViewById<LinearLayout>(R.id.widget_usage_accounts)
        assertEquals(LinearLayout.VERTICAL, accounts.orientation)
        assertEquals(3, accounts.childCount)
        fun percent(index: Int) = accounts.getChildAt(index).findViewById<TextView>(R.id.widget_account_percent).text.toString()
        assertEquals("75%", percent(0))
        assertEquals(75, accounts.getChildAt(0).findViewById<ProgressBar>(R.id.widget_account_bar).progress)
        assertEquals("—", percent(1))
        assertEquals("0%", percent(2))
        assertTrue(view.findViewById<TextView>(R.id.widget_usage_title).text.contains("+2 more"))
        assertEquals(rows.take(1), UsageWidget.fit(rows, 1))
    }
}
