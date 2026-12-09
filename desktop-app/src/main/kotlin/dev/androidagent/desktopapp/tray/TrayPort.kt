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

import java.awt.GraphicsEnvironment
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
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
 * The AWT tray: SystemTray and TrayIcon, a native PopupMenu. Every AWT call runs on the event thread. The callbacks
 * [onClick] (on the clicks scheduler's thread) and [onMessageClick] / menu actions (on the event thread) may be set
 * at any time.
 */
class AwtTray(private val clicks: TrayClicks = TrayClicks()) : TrayPort {
    override val supported: Boolean by lazy { !GraphicsEnvironment.isHeadless() && SystemTray.isSupported() }

    @Volatile override var onClick: () -> Unit = {}
    @Volatile override var onMessageClick: () -> Unit = {}

    // Touched on the event thread only.
    private var icon: TrayIcon? = null
    private var popup: PopupMenu? = null

    override fun show(image: BufferedImage, tooltip: String, entries: List<TrayEntry>) {
        if (!supported) return
        onEdt {
            val existing = icon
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
                return@onEdt
            }
            val created = TrayIcon(image, text, menu)
            created.isImageAutoSize = true
            created.addActionListener { onMessageClick() }
            created.addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(event: MouseEvent) {
                    if (event.button == MouseEvent.BUTTON1) clicks.click { onClick() }
                }
            })
            SystemTray.getSystemTray().add(created)
            icon = created
        }
    }

    override fun message(title: String, body: String) {
        if (!supported) return
        onEdt { icon?.displayMessage(title, body, TrayIcon.MessageType.NONE) }
    }

    override fun remove() {
        if (!supported) return
        onEdt {
            icon?.let { SystemTray.getSystemTray().remove(it) }
            icon = null
            popup = null
        }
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
        const val MAX_TOOLTIP = 127 // Windows cuts a tray tooltip at 127 characters
        const val FALLBACK_SIZE = 16
    }
}
