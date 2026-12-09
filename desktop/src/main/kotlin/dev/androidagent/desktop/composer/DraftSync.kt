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


package dev.androidagent.desktop.composer

import dev.androidagent.node.Draft
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.Submit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The draft of one chat between the composer and the node (DESIGN §5.1, facts §2.1 rules 4 to 7).
 * Pure: it knows no Compose, only [scope] for its wait, and sends through [perform].
 *
 * - [changed]: one `SaveDraft` [waitMillis] after the last change, with the last text; a change
 *   inside the wait starts it again.
 * - [submit]: a pending save is dropped, then the `Submit` goes. A save already sent stays sent;
 *   nothing is saved after the `Submit` until the user types again.
 * - [flush]: the pending save goes now (the pane closes or shows another chat).
 * - [arrived]: the node's `Draft`. Its version is compared for inequality only (it starts again
 *   when the node restarts): a version that differs from the last one seen replaces the field's
 *   text; the same version never does, so text typed after a seed is kept.
 *
 * Call it on one thread (the UI thread, whose scope it is given); it holds no lock.
 */
class DraftSync(
    private val scope: CoroutineScope,
    private val chatId: String,
    private val newId: () -> String,
    private val perform: (Intent, (IntentResult) -> Unit) -> Unit,
    private val waitMillis: Long = WAIT_MILLIS,
) {
    private var wait: Job? = null
    private var pending: String? = null
    private var seen: Long? = null

    /** A save is waiting. */
    val hasPending: Boolean get() = pending != null

    /** The user changed the field's text to [text]. */
    fun changed(text: String) {
        wait?.cancel()
        pending = text
        wait = scope.launch {
            delay(waitMillis)
            wait = null
            flush()
        }
    }

    /** Send [submit] after dropping the pending save; [onResult] gets the node's answer. */
    fun submit(submit: Submit, onResult: (IntentResult) -> Unit = {}) {
        drop()
        perform(submit, onResult)
    }

    /** Send the pending save now, if there is one. */
    fun flush() {
        val text = pending ?: return
        drop()
        perform(SaveDraft(newId(), chatId, text)) {}
    }

    /** Forget the pending save. */
    fun drop() {
        wait?.cancel()
        wait = null
        pending = null
    }

    /**
     * The node's [draft] arrived. Returns the text the field must take, or null when it keeps its
     * own. The first draft seen fills the field only when it is empty ([fieldEmpty]: the pane just
     * opened) and the draft is not; after that only a version that differs does, and it drops a
     * pending save, which would write the old text over the node's.
     */
    fun arrived(draft: Draft, fieldEmpty: Boolean): String? {
        val last = seen
        seen = draft.version
        return when {
            last == null -> draft.text.takeIf { fieldEmpty && it.isNotEmpty() }
            draft.version != last -> {
                drop()
                draft.text
            }
            else -> null
        }
    }

    companion object {
        /** The wait after the last change (DESIGN §5.1). */
        const val WAIT_MILLIS = 150L
    }
}
