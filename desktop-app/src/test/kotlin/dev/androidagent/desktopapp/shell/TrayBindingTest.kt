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
import dev.androidagent.desktop.attention.TrayItem
import dev.androidagent.desktop.attention.TrayModel
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktopapp.ProductStrings
import dev.androidagent.desktopapp.tray.FakeTrayPort
import dev.androidagent.desktopapp.tray.TrayBadge
import dev.androidagent.desktopapp.tray.TrayEntry
import dev.androidagent.desktopapp.tray.TrayIcons
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.NodeState
import dev.androidagent.node.testkit.SampleNodes
import java.awt.image.BufferedImage
import java.util.Collections
import javax.swing.SwingUtilities
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrayBindingTest {
    private val port = FakeTrayPort()
    private val light = MutableStateFlow(false)
    private val now = 1_000_000L
    // The pause's one home is the preferences (`NotificationPrefs.pausedUntil`), as the shell's actions set it.
    private val pauseUi = AppState(UiPrefs())
    private val actions = RecordingTrayActions(onPause = { pauseUntil(now + 3_600_000L) }, onResume = { pauseUntil(null) })
    private val en = ProductStrings.En
    private val busy: NodeState = SampleNodes.busy().state.value
    private val idle: NodeState = SampleNodes.empty().state.value

    private fun binding(extra: List<TrayEntry> = emptyList()) =
        TrayBinding(port, light, { prefs -> MikeStrings.of(prefs.language ?: Language.ENGLISH) }, actions, extra, clock = { now })

    private fun pauseUntil(until: Long?) {
        pauseUi.prefs = pauseUi.prefs.copy(notifications = pauseUi.prefs.notifications.copy(pausedUntil = until))
    }

    private fun texts(): List<String> = port.lastEntries.map { it.text }

    /** Runs [block] on the UI thread (the event thread), as AWT's menu actions do, and waits for it. */
    private fun onUi(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    private fun needy(state: NodeState): List<ChatSummary> = state.chats
        .filter { it.parentChatId == null && it.needsYou }
        .sortedWith(compareBy<ChatSummary> { it.statusSince ?: it.lastActivityAt }.thenBy { it.id })

    @Test fun `the menu has the design's order for a busy node`() {
        val ui = AppState(UiPrefs())
        val extra = TrayEntry("Extra")
        binding(listOf(extra)).update(busy, ui)
        val model = TrayModel(busy, MikeStrings.of(Language.ENGLISH))
        val chats = model.items.filterIsInstance<TrayItem.Chat>().map { it.label }
        assertTrue("the busy sample has chats that need the user", chats.isNotEmpty())
        assertTrue("the busy sample has chats that work", model.working > 0)
        val expected = listOf(en.trayOpen, en.trayNeedsYou) + chats +
            listOf(en.trayWorking(model.working), en.trayStopAll, en.trayPause, en.traySettings, en.trayQuit, "Extra")
        assertEquals(expected, texts())
        val entries = port.lastEntries
        // One separator after Open, one before the commands.
        assertEquals(listOf(en.trayNeedsYou, en.trayStopAll), entries.filter { it.separatorBefore }.map { it.text })
        assertFalse(entries.single { it.text == en.trayNeedsYou }.enabled)
        assertFalse(entries.single { it.text == en.trayWorking(model.working) }.enabled)
        assertTrue(entries.filter { it.text != en.trayNeedsYou && it.text != en.trayWorking(model.working) }.all { it.enabled })
    }

    @Test fun `the needy entries open their chats, oldest first`() {
        val ui = AppState(UiPrefs())
        binding().update(busy, ui)
        val expected = needy(busy).map { it.id }
        val first = texts().indexOf(en.trayNeedsYou) + 1
        val entries = port.lastEntries.subList(first, first + expected.size)
        for (entry in entries) onUi { entry.action() }
        assertEquals(expected.map { "open $it" }, actions.calls)
    }

    @Test fun `Stop all is absent when nothing works`() {
        val ui = AppState(UiPrefs())
        val calm = busy.copy(chats = busy.chats.map { it.copy(inProgress = false, status = if (it.inProgress) ChatStatus.IDLE else it.status) })
        binding().update(calm, ui)
        assertFalse(texts().contains(en.trayStopAll))
        assertFalse(texts().any { it.startsWith("Working") })
        binding().update(busy, ui)
        val stop = port.lastEntries.single { it.text == en.trayStopAll }
        onUi { stop.action() }
        assertEquals(listOf("stop all"), actions.calls)
    }

    @Test fun `the badge is amber with the count, blue when only working, none when idle`() {
        val ui = AppState(UiPrefs())
        val tray = binding()
        val model = TrayModel(busy, MikeStrings.of(Language.ENGLISH))
        tray.update(busy, ui)
        assertEquals(TrayBadge.NeedsYou(model.needYou), tray.badge)
        assertSameImage(TrayIcons.render(16, false, TrayBadge.NeedsYou(model.needYou)), port.lastImage!!)

        val working = busy.copy(chats = busy.chats.map { it.copy(needsYou = false) })
        tray.update(working, ui)
        assertEquals(TrayBadge.Working, tray.badge)
        assertSameImage(TrayIcons.render(16, false, TrayBadge.Working), port.lastImage!!)

        tray.update(idle, ui)
        assertEquals(TrayBadge.None, tray.badge)
        assertSameImage(TrayIcons.render(16, false, TrayBadge.None), port.lastImage!!)
    }

    @Test fun `the tooltip is the tray model's`() {
        val ui = AppState(UiPrefs())
        binding().update(busy, ui)
        assertEquals(TrayModel(busy, MikeStrings.of(Language.ENGLISH)).tooltip, port.lastTooltip)
        binding().update(idle, ui)
        assertEquals(TrayModel(idle, MikeStrings.of(Language.ENGLISH)).tooltip, port.lastTooltip)
    }

    @Test fun `the menu is in Hebrew when the app is`() {
        val ui = AppState(UiPrefs(language = Language.HEBREW))
        val tray = binding()
        tray.update(busy, ui)
        val he = ProductStrings.He
        assertEquals(he.trayOpen, texts().first())
        assertTrue(texts().containsAll(listOf(he.trayNeedsYou, he.trayStopAll, he.trayPause, he.traySettings, he.trayQuit)))
        assertEquals(TrayModel(busy, MikeStrings.of(Language.HEBREW)).tooltip, port.lastTooltip)
        // A change of language redraws the menu without a new state.
        ui.prefs = ui.prefs.copy(language = Language.ENGLISH)
        tray.refresh()
        assertEquals(en.trayOpen, texts().first())
    }

    @Test fun `a light taskbar redraws the icon dark`() {
        val ui = AppState(UiPrefs())
        val tray = binding()
        tray.update(idle, ui)
        val onDark = port.lastImage!!
        light.value = true
        tray.refresh()
        val onLight = port.lastImage!!
        assertSameImage(TrayIcons.render(16, true, TrayBadge.None), onLight)
        assertNotEquals(pixels(onDark).toList(), pixels(onLight).toList())
    }

    @Test fun `pause swaps to resume and back`() {
        val ui = pauseUi
        val tray = binding()
        tray.update(idle, ui)
        val pause = port.lastEntries.single { it.text == en.trayPause }
        // The entry pauses and redraws the menu by itself.
        onUi { pause.action() }
        assertTrue(texts().contains(en.trayResume))
        assertFalse(texts().contains(en.trayPause))
        val resume = port.lastEntries.single { it.text == en.trayResume }
        onUi { resume.action() }
        assertTrue(texts().contains(en.trayPause))
        assertEquals(listOf("pause", "resume"), actions.calls)
    }

    @Test fun `a left click toggles the window on the UI thread`() {
        val ui = AppState(UiPrefs())
        binding().update(idle, ui)
        // TrayClicks calls onClick on its own thread.
        val clicker = Thread { port.onClick() }
        clicker.start()
        clicker.join(10_000)
        onUi {}
        assertEquals(listOf("toggle"), actions.calls)
        assertTrue(actions.threads.all { it.startsWith("AWT-EventQueue") })
    }

    @Test fun `Open, Settings and Quit act`() {
        val ui = AppState(UiPrefs())
        binding().update(idle, ui)
        for (text in listOf(en.trayOpen, en.traySettings, en.trayQuit)) {
            val entry = port.lastEntries.single { it.text == text }
            onUi { entry.action() }
        }
        assertEquals(listOf("show", "settings", "quit"), actions.calls)
    }

    @Test fun `the tray is removed at stop without waiting on the UI thread`() {
        val ui = AppState(UiPrefs())
        val tray = binding()
        tray.update(idle, ui)
        val ends = Collections.synchronizedList(mutableListOf<String>())
        val lifecycle = Lifecycle(capMillis = 5_000, exit = { ends += "exit $it" }, halt = { ends += "halt $it" })
        lifecycle.onStop("tray") { tray.close() }
        // The stop path from the window: the UI thread blocks in stop while the steps run.
        onUi { lifecycle.stop(0) }
        assertEquals(listOf("exit 0"), ends)
        assertTrue(port.removed)
        assertEquals("mike-shutdown", port.removedOn?.name)
        // After close nothing is drawn again and a click does nothing.
        val shows = port.shown
        tray.update(busy, ui)
        port.onClick()
        onUi {}
        assertEquals(shows, port.shown)
        assertEquals(emptyList<String>(), actions.calls)
    }

    @Test fun `close on the UI thread removes the icon there`() {
        val ui = AppState(UiPrefs())
        val tray = binding()
        tray.update(idle, ui)
        onUi { tray.close() }
        assertTrue(port.removedOn!!.name.startsWith("AWT-EventQueue"))
    }

    private fun pixels(image: BufferedImage): IntArray = image.getRGB(0, 0, image.width, image.height, null, 0, image.width)

    private fun assertSameImage(expected: BufferedImage, actual: BufferedImage) {
        assertEquals(expected.width, actual.width)
        assertEquals(pixels(expected).toList(), pixels(actual).toList())
    }
}

/** Records what the tray asked of the window, and on which thread. */
class RecordingTrayActions(private val onPause: () -> Unit = {}, private val onResume: () -> Unit = {}) : TrayActions {
    val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val threads: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private fun record(call: String) {
        calls += call
        threads += Thread.currentThread().name
    }

    override fun toggleWindow() = record("toggle")
    override fun showWindow() = record("show")
    override fun openChat(chatId: String) = record("open $chatId")
    override fun stopAll() = record("stop all")
    override fun pauseNotifications() {
        record("pause")
        onPause()
    }
    override fun resumeNotifications() {
        record("resume")
        onResume()
    }
    override fun openSettings() = record("settings")
    override fun quit() = record("quit")
}
