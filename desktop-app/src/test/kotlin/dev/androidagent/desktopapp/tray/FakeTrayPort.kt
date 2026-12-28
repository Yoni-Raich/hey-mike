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

package dev.androidagent.desktopapp.tray

import java.awt.image.BufferedImage

/** A [TrayPort] that records what it is told; no AWT, no system tray. */
class FakeTrayPort(override var supported: Boolean = true) : TrayPort {
    data class Message(val title: String, val body: String)

    val messages = mutableListOf<Message>()
    var shown = 0
    @Volatile var removed = false
    /** The thread that called [remove] last. */
    @Volatile var removedOn: Thread? = null
    var lastImage: BufferedImage? = null
    var lastTooltip: String? = null
    var lastEntries: List<TrayEntry> = emptyList()
    override val iconShown: Boolean get() = supported && shown > 0
    override var onClick: () -> Unit = {}
    override var onMessageClick: () -> Unit = {}

    override fun show(image: BufferedImage, tooltip: String, entries: List<TrayEntry>) {
        shown++
        lastImage = image
        lastTooltip = tooltip
        lastEntries = entries
    }

    override fun message(title: String, body: String) {
        messages += Message(title, body)
    }

    override fun remove() {
        removed = true
        removedOn = Thread.currentThread()
    }

    override fun iconSizePx(): Int = 16
}
