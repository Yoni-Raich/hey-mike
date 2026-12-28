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

import dev.androidagent.desktopapp.shell.MikeLog
import java.awt.AWTException
import java.awt.GraphicsEnvironment
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import java.util.logging.Level
import javax.swing.SwingUtilities

/** One entry of the tray's right-click menu. */
data class TrayEntry(
    val text: String,
    val enabled: Boolean = true,
    val separatorBefore: Boolean = false,
    val action: () -> Unit = {},
)

/** The system tray behind an interface, so tests never touch the real one. */
interface TrayPort {
    val supported: Boolean

    /** The icon is in the tray now. False until Windows accepted it (Explorer may not be ready at log-in), and after [remove]. */
    val iconShown: Boolean

    /** The first call adds the icon; later calls replace image, tooltip and menu. */
    fun show(image: BufferedImage, tooltip: String, entries: List<TrayEntry>)
    fun message(title: String, body: String)
    fun remove()

    /** One left click, after TrayClicks. */
    var onClick: () -> Unit

    /** AWT's action event (a balloon click, or a double click on the icon). */
    var onMessageClick: () -> Unit

    /** The icon size Windows wants now, in device pixels. */
    fun iconSizePx(): Int
}

/**
 * The one icon of a tray, and the add that may fail: Windows can refuse it while Explorer's notification area is not
 * up (at log-in) or is restarting. [attach] never throws for that; it logs one line through [log] and leaves the slot
 * empty, so the next call tries again. Guarded by `this`.
 */
class TrayIconSlot<T : Any>(private val log: (String) -> Unit) {
    private var held: T? = null

    val icon: T? @Synchronized get() = held
    val shown: Boolean @Synchronized get() = held != null

    /** True when the icon is in the tray: it was, or [add] took the icon [make] made. */
    @Synchronized
    fun attach(make: () -> T, add: (T) -> Unit): Boolean {
        if (held != null) return true
        val created = make()
        try {
            add(created)
        } catch (e: AWTException) {
            log("The tray icon could not be added yet: the system tray is not ready")
            return false
        } catch (e: IllegalArgumentException) {
            log("The tray icon could not be added yet: the system tray refused it")
            return false
        }
        held = created
        return true
    }

    /** Empties the slot and gives the icon that was in it. */
    @Synchronized
    fun take(): T? = held.also { held = null }
}

/**
 * The AWT tray: SystemTray and TrayIcon, a native PopupMenu. [show] and [message] run on the event thread (they wait
 * for it when called elsewhere). [remove] never waits on the event thread: it is a step of the shutdown, which runs
 * while the event thread may be blocked in `Lifecycle.stop`; it takes the icon away on the calling thread
 * (`SystemTray.remove` is synchronized in AWT) and no later [show] adds it again. The callbacks [onClick] (on the
 * clicks scheduler's thread) and [onMessageClick] / menu actions (on the event thread) may be set at any time.
 *
 * State: [slot] guards itself; [popup] and [removed] are guarded by [lock]; no lock is held while a callback runs.
 */
class AwtTray(private val clicks: TrayClicks = TrayClicks()) : TrayPort {
    override val supported: Boolean by lazy { !GraphicsEnvironment.isHeadless() && SystemTray.isSupported() }

    @Volatile override var onClick: () -> Unit = {}
    @Volatile override var onMessageClick: () -> Unit = {}

    private val lock = Any()
    private val slot = TrayIconSlot<TrayIcon> { line -> log.log(Level.WARNING, line) }
    private var popup: PopupMenu? = null
    private var removed = false

    override val iconShown: Boolean get() = slot.shown

    override fun show(image: BufferedImage, tooltip: String, entries: List<TrayEntry>) {
        if (!supported) return
        onEdt { synchronized(lock) { showLocked(image, tooltip, entries) } }
    }

    private fun showLocked(image: BufferedImage, tooltip: String, entries: List<TrayEntry>) {
        if (removed) return
        val existing = slot.icon
        val menu = popup ?: PopupMenu().also { popup = it }
        menu.removeAll()
        for (entry in entries) {
            if (entry.separatorBefore) menu.addSeparator()
            val item = MenuItem(entry.text)
            item.isEnabled = entry.enabled
            item.addActionListener { entry.action() }
            menu.add(item)
        }
        val text = tooltip.take(MAX_TOOLTIP)
        if (existing != null) {
            existing.image = image
            existing.toolTip = text
            return
        }
        // A tray Windows is not ready for leaves the slot empty; the next show tries again.
        slot.attach({
            TrayIcon(image, text, menu).also { created ->
                created.isImageAutoSize = true
                created.addActionListener { onMessageClick() }
                created.addMouseListener(object : MouseAdapter() {
                    override fun mouseClicked(event: MouseEvent) {
                        if (event.button == MouseEvent.BUTTON1) clicks.click { onClick() }
                    }
                })
            }
        }, { SystemTray.getSystemTray().add(it) })
    }

    override fun message(title: String, body: String) {
        if (!supported) return
        onEdt { slot.icon?.displayMessage(title, body, TrayIcon.MessageType.NONE) }
    }

    override fun remove() {
        if (!supported) return
        val gone = synchronized(lock) {
            removed = true
            popup = null
            slot.take()
        } ?: return
        runCatching { SystemTray.getSystemTray().remove(gone) }
    }

    override fun iconSizePx(): Int {
        if (!supported) return FALLBACK_SIZE
        return runCatching {
            val base = SystemTray.getSystemTray().trayIconSize.width
            val scale = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice
                .defaultConfiguration.defaultTransform.scaleX
            Math.round(base * scale).toInt().coerceAtLeast(FALLBACK_SIZE)
        }.getOrDefault(FALLBACK_SIZE)
    }

    private fun onEdt(block: () -> Unit) {
        if (SwingUtilities.isEventDispatchThread()) block() else SwingUtilities.invokeAndWait(block)
    }

    private companion object {
        val log = MikeLog.logger("mike.tray")
        const val MAX_TOOLTIP = 127 // Windows cuts a tray tooltip at 127 characters
        const val FALLBACK_SIZE = 16
    }
}
