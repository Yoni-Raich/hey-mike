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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.LocalWindowExceptionHandlerFactory
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowExceptionHandler
import androidx.compose.ui.window.WindowExceptionHandlerFactory
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.rememberWindowState
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.MikeApp
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.ShellLayout
import dev.androidagent.desktop.attention.visibleChats
import dev.androidagent.desktop.attention.windowTitle
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.env.language
import dev.androidagent.desktop.env.strings
import dev.androidagent.desktop.env.themeMode
import dev.androidagent.desktop.theme.ThemeMode
import dev.androidagent.desktopapp.windows.TitleBar
import dev.androidagent.node.MikeNode
import dev.androidagent.node.NodeState
import java.awt.Dimension
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.util.logging.Level
import javax.swing.SwingUtilities
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image

/**
 * The main window (ruling 16): `Window(visible = !background || shown, title = windowTitle(state, strings), icon,
 * the place [WindowPlace.restore] gives)`. Once shown: the minimum size, the title bar tinted for the theme now and on
 * each change, the place saved 500 ms after the last move or resize and at stop. The node starts from here, on the IO
 * threads ([ProductSession.startNode]), and the session watches its states on the UI thread, both in the
 * application's composition so they run while the window is hidden. `Command.QUIT` ends in `control.quit()`. An
 * exception in the window's composition goes to [Lifecycle.fatal].
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ApplicationScope.MainWindow(session: ProductSession) {
    val shell = session.shell
    val env = session.env
    val ui = session.ui
    shell.exit = ::exitApplication
    val node by session.holder.current.collectAsState()
    val state by remember(node) { node.state }.collectAsState()
    val windowState = remember {
        val start = WindowPlace.restore(session.places.load(), Screens.areas(), Screens.primary())
        session.placement = start
        session.lifecycle.onStop("window") { session.savePlacement() }
        WindowState(
            placement = if (start.maximized) WindowPlacement.Maximized else WindowPlacement.Floating,
            position = WindowPosition(start.x.dp, start.y.dp),
            size = DpSize(start.width.dp, start.height.dp),
        )
    }
    val icon = remember { mikeIcon() }
    // In the application's composition, not the window's: they run while the window is hidden (--background) too.
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { session.startNode() } }
    LaunchedEffect(Unit) { session.watch(this) }
    // The quit dialog offers QUIT once the node took StopAll; Ctrl+Q offers it when nothing works.
    LaunchedEffect(ui.offered) {
        if (ui.take(Command.QUIT) != null) env.control.quit()
    }
    val handler = remember {
        WindowExceptionHandlerFactory { WindowExceptionHandler { error -> session.lifecycle.fatal(error) } }
    }
    CompositionLocalProvider(LocalWindowExceptionHandlerFactory provides handler) {
        Window(
            onCloseRequest = { session.closeRequested(state) },
            state = windowState,
            visible = shell.shown,
            title = mainWindowTitle(state, env, ui.prefs),
            icon = icon,
        ) {
            LaunchedEffect(Unit) {
                shell.window = window
                window.minimumSize = Dimension(WindowPlace.MIN_WIDTH, WindowPlace.MIN_HEIGHT)
            }
            val systemDark by env.look.dark.collectAsState()
            val dark = env.themeMode(ui.prefs) == ThemeMode.DARK
            LaunchedEffect(dark, systemDark, shell.shown) {
                if (window.isDisplayable) TitleBar.apply(window, dark)
            }
            LaunchedEffect(windowState) {
                snapshotFlow { Triple(windowState.placement, windowState.position, windowState.size) }.collectLatest {
                    session.placement = placementOf(windowState, session.placement)
                    delay(PLACE_SAVE_DELAY_MILLIS)
                    withContext(Dispatchers.IO) { session.savePlacement() }
                }
            }
            MainWindowContent(node, ui, env)
        }
    }
}

/** What the window holds: the app on [node], made again when the node changes (the stand-in, then the real one). */
@Composable
fun MainWindowContent(node: MikeNode, ui: AppState, env: AppEnvironment) {
    val uiScope = rememberCoroutineScope()
    key(node) {
        val client = remember { NodeClient(node, uiScope, env) }
        MikeApp(client, ui, env, env.themeMode(ui.prefs), env.language(ui.prefs))
    }
}

/** The window's title for [state]: `Mike`, or `Mike — 2 need you`, in the interface language. */
fun mainWindowTitle(state: NodeState, env: AppEnvironment, prefs: UiPrefs): String = windowTitle(state, env.strings(prefs))

/**
 * The window seen from outside its composition. [shown], [bringToFront], [hide] and [toggle] run on the UI thread;
 * [close], [showFromOutside] and [openChat] may be called from any thread and hop to it. [window], [exit] and [ui] are
 * set once by the window and the start, and read from any thread.
 */
class WindowShell(background: Boolean) {
    var shown: Boolean by mutableStateOf(!background)

    @Volatile var window: ComposeWindow? = null

    @Volatile var exit: () -> Unit = {}

    @Volatile var ui: AppState? = null

    /** Visible, not minimised, in front, focused. */
    fun bringToFront() {
        shown = true
        val w = window ?: return
        if (w.extendedState and Frame.ICONIFIED != 0) w.extendedState = w.extendedState and Frame.ICONIFIED.inv()
        // Once the composition has made it visible.
        SwingUtilities.invokeLater {
            w.toFront()
            w.requestFocus()
        }
    }

    fun hide() {
        shown = false
    }

    fun toggle() {
        val w = window
        if (shown && w != null && w.isFocused) hide() else bringToFront()
    }

    /** Ends the window (the composition's `exitApplication`); never waits for it. */
    fun close() {
        SwingUtilities.invokeLater { exit() }
    }

    /** A second start asked for the window. Harmless once [stopping] reads true, even if the request came late. */
    fun showFromOutside(stopping: () -> Boolean) {
        if (stopping()) return
        SwingUtilities.invokeLater { if (!stopping()) bringToFront() }
    }

    /** Brings the window up with [chatId] open in the focused pane, or just the window for null. */
    fun openChat(chatId: String?) {
        SwingUtilities.invokeLater {
            bringToFront()
            val state = ui ?: return@invokeLater
            if (chatId != null) {
                state.screen = Screen.Main
                state.openChat(chatId)
            }
        }
    }

    /** The window is visible, focused and not minimised. UI thread. */
    fun inFront(): Boolean {
        val w = window ?: return false
        return shown && w.isFocused && (w.extendedState and Frame.ICONIFIED) == 0
    }

    /** The chats the panes show side by side while the window is visible. UI thread. */
    fun visibleChats(): Set<String> {
        val w = window ?: return emptySet()
        val state = ui ?: return emptySet()
        if (!shown || (w.extendedState and Frame.ICONIFIED) != 0) return emptySet()
        val layout = ShellLayout.of(
            w.width.dp, state.panes.size, state.focusedPane, state.listVisible, state.list.width, state.side.open, state.side.width,
        )
        return visibleChats(state, layout)
    }
}

/** The normal (not maximised) bounds of [state] with whether it is maximised; [last] keeps the bounds while maximised. */
internal fun placementOf(state: WindowState, last: Placement?): Placement? {
    val position = state.position
    val size = state.size
    val maximized = state.placement == WindowPlacement.Maximized
    val floating = if (state.placement == WindowPlacement.Floating && position is WindowPosition.Absolute && size.isSpecified) {
        Placement(position.x.value.roundToInt(), position.y.value.roundToInt(), size.width.value.roundToInt(), size.height.value.roundToInt(), false)
    } else {
        last
    }
    return floating?.copy(maximized = maximized)
}

/** The screens' usable bounds (bounds minus the taskbar's insets), in logical pixels. */
internal object Screens {
    private val fallback = ScreenArea(0, 0, WindowPlace.DEFAULT_WIDTH, WindowPlace.DEFAULT_HEIGHT)

    fun areas(): List<ScreenArea> = read { env -> env.screenDevices.map(::areaOf) } ?: listOf(fallback)

    fun primary(): ScreenArea = read { env -> areaOf(env.defaultScreenDevice) } ?: fallback

    private fun areaOf(device: java.awt.GraphicsDevice): ScreenArea {
        val config = device.defaultConfiguration
        val bounds = config.bounds
        val insets = Toolkit.getDefaultToolkit().getScreenInsets(config)
        return ScreenArea(
            bounds.x + insets.left, bounds.y + insets.top,
            bounds.width - insets.left - insets.right, bounds.height - insets.top - insets.bottom,
        )
    }

    private fun <T> read(block: (GraphicsEnvironment) -> T): T? {
        if (GraphicsEnvironment.isHeadless()) return null
        return try {
            block(GraphicsEnvironment.getLocalGraphicsEnvironment())
        } catch (e: Exception) {
            MikeLog.logger("mike.window").log(Level.WARNING, "The screens could not be read", e)
            null
        }
    }
}

private fun mikeIcon(): Painter? = MainWindowRes::class.java.classLoader.getResourceAsStream("icons/mike-256.png")
    ?.use { BitmapPainter(Image.makeFromEncoded(it.readAllBytes()).toComposeImageBitmap()) }

private object MainWindowRes

private const val PLACE_SAVE_DELAY_MILLIS = 500L
