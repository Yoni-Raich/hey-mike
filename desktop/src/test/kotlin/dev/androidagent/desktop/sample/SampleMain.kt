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


package dev.androidagent.desktop.sample

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.AwtPlatform
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.MikeApp
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.attention.windowTitle
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.env.Notification
import dev.androidagent.desktop.env.Notifier
import dev.androidagent.desktop.env.ThemeChoice
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.env.language
import dev.androidagent.desktop.env.strings
import dev.androidagent.desktop.env.themeMode
import dev.androidagent.desktop.testing.FakeSystemLook
import dev.androidagent.desktop.testing.MemoryPrefsStore
import dev.androidagent.desktop.text.Language
import dev.androidagent.node.testkit.SampleFiles
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.SampleSearch
import dev.androidagent.node.testkit.ScriptedNode
import java.awt.Dimension
import java.nio.file.Files
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope

/**
 * The sample window (task A7, `gradlew :desktop:runSample`): [MikeApp] in a real window on a
 * sample node, for people to try the app and its stubs. Arguments: the sample (`live`, `busy`,
 * `empty`, `firstRun`, `starting`, `failed`, `edge`, `signedOut`), the language (`en`, `he`) and
 * the theme (`dark`, `light`). Preferences live in memory; notifications are printed; the clock
 * is the samples' fixed time plus the time since start. Never run by a test.
 */
fun main(args: Array<String>) {
    val sample = args.getOrElse(0) { "live" }
    val language = if (args.getOrElse(1) { "en" } == "he") Language.HEBREW else Language.ENGLISH
    val dark = args.getOrElse(2) { "dark" } != "light"
    val started = System.currentTimeMillis()
    val temp = Files.createTempDirectory("mike-sample").toFile().apply { deleteOnExit() }
    println("Mike sample: sample=$sample language=$language theme=${if (dark) "dark" else "light"}")

    application {
        val scope = rememberCoroutineScope()
        val env = remember {
            AppEnvironment(
                clock = { SampleNodes.NOW + (System.currentTimeMillis() - started) },
                zone = ZoneId.of("Asia/Jerusalem"),
                platform = AwtPlatform(),
                look = FakeSystemLook(dark = dark, language = language),
                notifier = PrintingNotifier,
                prefs = MemoryPrefsStore(UiPrefs(language = language, theme = if (dark) ThemeChoice.DARK else ThemeChoice.LIGHT)),
                tempDir = temp,
            )
        }
        val node = remember { sampleNode(sample, scope, temp) }
        val ui = remember { AppState(env.prefs.load()) }
        val client = remember { NodeClient(node, scope, env) }
        val state by client.state.collectAsState()
        val windowState = rememberWindowState(size = DpSize(1280.dp, 800.dp), position = WindowPosition(Alignment.Center))
        val quit = {
            env.prefs.save(ui.toPrefs())
            println("Mike sample: closed")
            exitApplication()
        }
        Window(onCloseRequest = quit, state = windowState, title = windowTitle(state, env.strings(ui.prefs))) {
            LaunchedEffect(Unit) {
                window.minimumSize = Dimension(480, 480)
                println("Mike sample: window open, ${window.width}x${window.height}")
            }
            LaunchedEffect(ui.offered) { if (ui.take(Command.QUIT) != null) quit() }
            LaunchedEffect(ui.list.width, ui.side.width) { println("Mike sample: list ${ui.list.width}, side area ${ui.side.width}") }
            MikeApp(client, ui, env, env.themeMode(ui.prefs), env.language(ui.prefs))
        }
    }
}

private fun sampleNode(name: String, scope: CoroutineScope, temp: java.io.File): ScriptedNode = when (name) {
    "busy" -> SampleNodes.busy()
    "empty" -> SampleNodes.empty()
    "firstRun" -> SampleNodes.firstRun()
    "starting" -> SampleNodes.starting()
    "failed" -> SampleNodes.failed()
    "signedOut" -> SampleNodes.signedOut()
    "edge" -> SampleNodes.edgeCases().also {
        SampleFiles.install(it, temp)
        SampleSearch.install(it)
    }
    else -> SampleNodes.live(scope)
}

/** Notifications go to the console: showing real ones is plan 2E. */
private object PrintingNotifier : Notifier {
    override fun show(note: Notification) = println("Mike sample: notification $note")
    override fun clear(chatId: String) = println("Mike sample: notifications of $chatId cleared")
}
