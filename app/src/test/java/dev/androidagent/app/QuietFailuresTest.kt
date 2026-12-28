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

package dev.androidagent.app

import android.app.Application
import android.content.Context
import android.text.Spanned
import android.text.style.ClickableSpan
import android.widget.TextView
import dev.androidagent.app.assist.AssistLaunch
import dev.androidagent.core.SendGrant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** Failures that used to leave the user with nothing on the screen. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class QuietFailuresTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private fun grant(name: String) = SendGrant("com.example.$name", name, null)

    @Test fun anAnswerThatCannotBeSignedHoldsNowAndKeepsTheOnesSavedBefore() {
        var works = true
        val signer: (String) -> String = { if (works) "c2lnbmVk" else error("keystore") }
        val store = KeystoreSendGrantStore(context, signer)
        store.add(grant("one"))
        assertTrue(store.kept)
        works = false
        store.add(grant("two"))
        assertFalse(store.kept)
        assertEquals(2, store.grants.value.size)
        works = true
        assertEquals(listOf(grant("one")), KeystoreSendGrantStore(context, signer).grants.value)
    }

    @Test fun aRemovedAnswerIsGoneEvenWhenTheListCannotBeSigned() {
        var works = true
        val signer: (String) -> String = { if (works) "c2lnbmVk" else error("keystore") }
        val store = KeystoreSendGrantStore(context, signer)
        store.add(grant("one"))
        works = false
        store.remove(grant("one"))
        works = true
        assertTrue(KeystoreSendGrantStore(context, signer).grants.value.isEmpty())
    }

    @Test fun aLinkNoAppOpensSaysSo() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).checkActivities(true)
        val view = TextView(app)
        dev.androidagent.app.ui.chatMarkdown(app, 0xff123456.toInt(), 1f).setMarkdown(view, "[link](https://example.org)")
        val text = view.text as Spanned
        text.getSpans(0, text.length, ClickableSpan::class.java).single().onClick(view)
        assertEquals("No app on this phone can open this link", ShadowToast.getTextOfLatestToast())
    }

    @Test fun anAssistantPressThatOpensNothingSaysSo() {
        AssistLaunch.failed(context, SecurityException("refused"))
        assertTrue(ShadowToast.getTextOfLatestToast().contains("Open Mike from its icon"))
    }
}
