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


package dev.androidagent.desktopapp.shell

import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.attention.TrayAction
import dev.androidagent.desktop.attention.TrayItem
import dev.androidagent.desktop.attention.TrayModel
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktopapp.ProductStrings
import dev.androidagent.desktopapp.tray.TrayBadge
import dev.androidagent.desktopapp.tray.TrayEntry
import dev.androidagent.desktopapp.tray.TrayIcons
import dev.androidagent.desktopapp.tray.TrayPort
import dev.androidagent.node.NodeState
import java.awt.image.BufferedImage
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities
import kotlinx.coroutines.flow.StateFlow

/** What the tray's entries do in the window (task E12's interface; the shell implements it). Called on the UI thread. */
interface TrayActions {
    fun toggleWindow()
    fun showWindow()
    fun openChat(chatId: String)
    fun stopAll()
    fun pauseNotifications()
    fun resumeNotifications()
    fun openSettings()
    fun quit()
}

/**
 * The tray icon, its tooltip and its menu (DESIGN §7), drawn from `TrayModel(state, strings)` on every state.
 *
 * The menu, in this order: Open; a separator; `Needs you` (disabled) and the chats that need the user, oldest first
 * (each opens its chat); `Working · n` (disabled) when chats work; a separator; `Stop all…` when something works (a
 * helper too); Pause or Resume notifications; Settings; Quit; then [extraEntries]. The tooltip is the model's. The
 * badge: amber with the count when chats need the user, else blue when chats work, else none; the icon is drawn again
 * when the badge, the taskbar's theme ([lightTaskbar]) or the icon size changes ([refresh] after a taskbar or
 * language change). A left click toggles the window.
 *
 * Threads: [update] and [refresh] run on the UI thread, which holds [last] and [image]. Menu actions come on AWT's
 * event thread (the UI thread) and a left click on the clicks thread: each is moved to the UI thread before it acts.
 * [close] may run on any thread and never waits on the UI thread: it is a stop step, and the UI thread may be blocked
 * in `Lifecycle.stop` while it runs. [closed] is atomic; after [close] nothing is drawn and no entry acts.
 *
 * @param port the system tray.
 * @param lightTaskbar the taskbar is light, so the icon is drawn dark (`WindowsSystemLook.lightTaskbar`).
 * @param strings the UI's strings for the preferences in force (`env.strings(prefs)`); the menu's own words are
 *   [ProductStrings] of the same language.
 * @param actions what an entry does.
 * @param extraEntries `ProductOverrides.extraTrayEntries`, after the menu's own.
 * @param clock `AppEnvironment.clock`: the model shows Pause or Resume from it and the preferences' pause
 *   (`NotificationPrefs.pausedUntil`).
 */
class TrayBinding(
    private val port: TrayPort,
    private val lightTaskbar: StateFlow<Boolean>,
    private val strings: (UiPrefs) -> MikeStrings,
    private val actions: TrayActions,
    private val extraEntries: List<TrayEntry> = emptyList(),
    private val clock: () -> Long = { 0L },
) {
    private class Drawn(val key: Triple<Int, Boolean, TrayBadge>, val image: BufferedImage)

    private val closed = AtomicBoolean(false)

    // UI thread only.
    private var last: Pair<NodeState, AppState>? = null
    private var image: Drawn? = null

    /** The badge drawn last; for tests. UI thread. */
    internal var badge: TrayBadge? = null
        private set

    init {
        port.onClick = { onUi { actions.toggleWindow() } }
    }

    /** Called on the UI thread for each node state. */
    fun update(state: NodeState, ui: AppState) {
        if (closed.get()) return
        last = state to ui
        draw(state, ui)
    }

    /** Draws the last state again: the taskbar's theme, the language or the pause changed. UI thread. */
    fun refresh() {
        if (closed.get()) return
        val (state, ui) = last ?: return
        draw(state, ui)
    }

    /** Removes the icon; a step of the shutdown, so it never waits on the UI thread. Any thread, once. */
    fun close() {
        if (!closed.compareAndSet(false, true)) return
        port.onClick = {}
        port.remove()
    }

    private fun draw(state: NodeState, ui: AppState) {
        val mike = strings(ui.prefs)
        val model = TrayModel(state, mike, clock(), ui.prefs.notifications)
        val nextBadge = when {
            model.needYou > 0 -> TrayBadge.NeedsYou(model.needYou)
            model.working > 0 -> TrayBadge.Working
            else -> TrayBadge.None
        }
        val key = Triple(port.iconSizePx(), lightTaskbar.value, nextBadge)
        val drawn = image?.takeIf { it.key == key } ?: Drawn(key, TrayIcons.render(key.first, key.second, key.third))
        image = drawn
        badge = nextBadge
        port.show(drawn.image, model.tooltip, entries(model, ProductStrings.of(mike.language)))
    }

    private fun entries(model: TrayModel, words: ProductStrings): List<TrayEntry> = buildList {
        add(TrayEntry(words.trayOpen, action = act { actions.showWindow() }))
        val middle = ArrayList<TrayEntry>()
        val needy = model.items.filterIsInstance<TrayItem.Chat>()
        if (needy.isNotEmpty()) {
            middle += TrayEntry(words.trayNeedsYou, enabled = false)
            for (chat in needy) middle += TrayEntry(chat.label, action = act { actions.openChat(chat.chatId) })
        }
        if (model.working > 0) middle += TrayEntry(words.trayWorking(model.working), enabled = false)
        middle.forEachIndexed { i, entry -> add(if (i == 0) entry.copy(separatorBefore = true) else entry) }

        val commands = ArrayList<TrayEntry>()
        if (model.items.any { it is TrayItem.Action && it.action == TrayAction.STOP_ALL }) {
            commands += TrayEntry(words.trayStopAll, action = act { actions.stopAll() })
        }
        commands += if (model.items.any { it is TrayItem.Action && it.action == TrayAction.RESUME_NOTIFICATIONS }) {
            TrayEntry(words.trayResume, action = act { actions.resumeNotifications(); refresh() })
        } else {
            TrayEntry(words.trayPause, action = act { actions.pauseNotifications(); refresh() })
        }
        commands += TrayEntry(words.traySettings, action = act { actions.openSettings() })
        commands += TrayEntry(words.trayQuit, action = act { actions.quit() })
        commands.forEachIndexed { i, entry -> add(if (i == 0) entry.copy(separatorBefore = true) else entry) }
        addAll(extraEntries)
    }

    /** An entry's action: on the UI thread, and nothing once the tray is closed. */
    private fun act(block: () -> Unit): () -> Unit = { onUi(block) }

    private fun onUi(block: () -> Unit) {
        val guarded = { if (!closed.get()) block() }
        if (SwingUtilities.isEventDispatchThread()) guarded() else SwingUtilities.invokeLater(guarded)
    }
}
