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


package dev.androidagent.desktop.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalWindowInfo
import dev.androidagent.desktop.attention.Announcer
import dev.androidagent.desktop.components.OverlayHost
import dev.androidagent.desktop.components.ToastStack
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.env.language
import dev.androidagent.desktop.env.themeMode
import dev.androidagent.desktop.firstrun.FirstRun
import dev.androidagent.desktop.settings.SettingsScreen
import dev.androidagent.desktop.side.SideEffects
import dev.androidagent.desktop.status.NodePhaseScreen
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeTheme
import dev.androidagent.desktop.theme.ThemeMode
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeState
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop

/**
 * The whole app in one composable. Plan 2E puts it in a real window on a real node.
 *
 * [mode] and [language] fix the colours and the interface language; null (the default) takes
 * them from the state: the theme and language of `ui.prefs`, or else the system's
 * (`env.themeMode`, `env.language`). So choosing a language or a theme in first run or in Settings
 * changes the whole window at once, its direction, menus and dialogs included (task W, A8, B10).
 */
@Composable
fun MikeApp(client: NodeClient, ui: AppState, env: AppEnvironment, mode: ThemeMode? = null, language: Language? = null) {
    val node by client.state.collectAsState()
    val shownLanguage = language ?: env.language(ui.prefs)
    // Read so a change of the system's light or dark draws again; the preference decides first.
    val systemDark by env.look.dark.collectAsState()
    val shownMode = mode ?: run {
        systemDark
        env.themeMode(ui.prefs)
    }
    val reducedMotion by env.look.reducedMotion.collectAsState()
    // The system's text size (Windows' "Text size") scales the text only, on top of the app's zoom.
    val textScale by env.look.textScale.collectAsState()
    // Measured outside the zoomed theme, in pixels; the shell turns it into its own dp.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val windowWidthPx = constraints.maxWidth
        MikeTheme(shownMode, shownLanguage, scale = ui.prefs.zoom, reducedMotion = reducedMotion, textScale = textScale) {
            OverlayHost {
                val router = remember(client, ui, env) { KeyRouter(client, ui, env) }
                val regions = remember(router) { RegionFocus().also { router.regions = it } }
                AppEffects(node, client, ui, env)
                CompositionLocalProvider(LocalKeyRouter provides router) {
                    // The side group's keys and effects that work with none of its slots on the screen (B9).
                    if (node.phase == NodePhase.READY) SideEffects(client, ui, env)
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(LocalMikeColors.current.canvas)
                            .onPreviewKeyEvent(router::handle)
                            .onKeyEvent(router::handleUnhandled),
                    ) {
                        val screen = ui.screen
                        when {
                            // Ruling 12: a node that is not ready is one state, with nothing of the shell.
                            node.phase != NodePhase.READY -> NodePhaseScreen(node, client, ui, env)
                            !node.consent.accepted || screen is Screen.FirstRun -> FirstRun(node, client, ui, env)
                            screen is Screen.Settings -> SettingsScreen(node, screen.page, client, ui, env)
                            else -> Shell(node, client, ui, env, router, regions, windowWidthPx)
                        }
                        if (node.phase == NodePhase.READY) {
                            Announcer(node, client, ui, env)
                            ShellSurfaces(node, client, ui, env)
                        }
                        // In the shell the toasts sit over the chat area; in every other screen and node phase over the window (A12).
                        val inShell = node.phase == NodePhase.READY && node.consent.accepted && screen == Screen.Main
                        if (!inShell) {
                            ToastStack(ui.toasts, onAction = { it.onAction?.invoke(); ui.toasts.remove(it) }, Modifier.matchParentSize(), onExpire = { ui.toasts.remove(it) })
                        }
                    }
                }
            }
        }
    }
}

/**
 * What the app does beside drawing: the node's requests and refusals ([Requests]); closing what
 * shows a chat that is gone (also a restored pane of a chat deleted meanwhile); the recent chats
 * of Ctrl+Tab; and saving the window's layout and keys to the preferences half a second after
 * they last changed.
 */
@Composable
private fun AppEffects(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val requests = remember(client, ui, env) { Requests(client, ui, env) }
    LaunchedEffect(requests) { client.requests.collect { requests.handle(it) } }
    LaunchedEffect(requests) { client.refusals.collect { requests.refused(it) } }

    val shown = ui.panes.map { it.chatId }
    val surface = ui.surface
    LaunchedEffect(node, shown, surface, ui.list.renaming) {
        if (node.phase != NodePhase.READY) return@LaunchedEffect
        val ids = node.chats.mapTo(HashSet()) { it.id }
        val named = shown + listOfNotNull(
            (surface as? Surface.RowMenu)?.chatId,
            (surface as? Surface.Dialog)?.kind?.chatId,
            ui.list.renaming,
        )
        for (id in named.distinct()) if (id !in ids) ui.chatGone(id)
        ui.recent.removeAll { it !in ids }
    }

    // B7: a node whose terms are not accepted shows first run from its first step.
    val firstRun = ui.screen is Screen.FirstRun
    LaunchedEffect(node.phase, node.consent.accepted, firstRun) {
        if (node.phase == NodePhase.READY && !node.consent.accepted && !firstRun) ui.screen = Screen.FirstRun()
    }

    val focusedChat = ui.focused?.chatId
    LaunchedEffect(focusedChat) {
        val id = focusedChat ?: return@LaunchedEffect
        ui.recent.remove(id)
        ui.recent.add(0, id)
    }

    // A chat on the screen is seen (task E10): an unread outcome in a pane of the main screen, with the window in
    // front, sends one `MarkSeen`. Once per outcome while the chat stays in a pane, so `Mark unread` on an open chat
    // holds until the chat leaves its pane or a new outcome comes.
    val inFront = LocalWindowInfo.current.isWindowFocused
    val marked = remember(client) { HashMap<String, Long>() }
    val onScreen = node.phase == NodePhase.READY && node.consent.accepted && ui.screen == Screen.Main && inFront
    LaunchedEffect(node.chats, shown, onScreen) {
        marked.keys.retainAll(shown.toSet())
        if (!onScreen) return@LaunchedEffect
        for (chat in node.chats) {
            if (chat.id !in shown || !chat.unread) continue
            val outcome = chat.statusSince ?: chat.lastActivityAt
            if (marked[chat.id] == outcome) continue
            marked[chat.id] = outcome
            client.perform(MarkSeen(client.newId(), chat.id))
        }
    }

    LaunchedEffect(ui, env) {
        snapshotFlow { ui.toPrefs() }.distinctUntilChanged().drop(1).collectLatest { prefs ->
            delay(SAVE_DELAY_MILLIS)
            try {
                env.prefs.save(prefs)
            } catch (_: IOException) {
                // The old file is still whole; the next change tries again.
            }
        }
    }
}

private const val SAVE_DELAY_MILLIS = 500L
