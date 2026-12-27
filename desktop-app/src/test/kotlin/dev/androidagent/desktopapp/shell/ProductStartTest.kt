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

import dev.androidagent.desktop.env.AppControl
import dev.androidagent.desktopapp.AppVersion
import dev.androidagent.desktopapp.LaunchArgs
import dev.androidagent.desktopapp.ProductStrings
import dev.androidagent.desktopapp.node.DesktopHosts
import dev.androidagent.desktopapp.node.DesktopNodeFactory
import dev.androidagent.desktopapp.node.FakeClaudeHost
import dev.androidagent.desktopapp.node.FakeRuntimeHost
import dev.androidagent.desktopapp.node.FakeSecretBox
import dev.androidagent.desktopapp.tray.FakeTrayPort
import dev.androidagent.node.Consent
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeState
import dev.androidagent.node.local.NodeUpdater
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.runtime.desktop.DesktopPaths
import dev.androidagent.store.JvmSessionStore
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.Collections
import java.util.logging.Handler
import java.util.logging.LogRecord

class ProductStartTest {
    private val root = TestRoots.make()
    private val version = AppVersion("0.17.0", 1700, "0.17.1700")
    private val awake = mutableListOf<Boolean>()
    private val events: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val boxes: MutableList<Pair<String, String>> = Collections.synchronizedList(mutableListOf())
    private val lifecycles = mutableListOf<Lifecycle>()
    @Volatile private var asked = 0

    @After fun tearDown() {
        lifecycles.forEach { it.uninstall() }
    }

    /** An instance guard that is first when [first], and that [answers] a second start. */
    private inner class FakeInstance(private val first: Boolean, private val answers: Boolean) : InstanceGuard {
        override fun claim(onShow: () -> Unit): Boolean = first
        override fun askToShow(): Boolean {
            asked++
            events += "asked to show"
            return answers
        }
        override fun close() {
            events += "instance closed"
        }
    }

    private fun fakeNode(): RunningNode = object : RunningNode {
        override val node = SampleNodes.empty()
        override fun close() {
            events += "node closed"
        }
    }

    private fun deps(
        folders: (LaunchArgs) -> AppFolders = { AppFolders(DesktopPaths(root)) },
        instance: (AppFolders) -> InstanceGuard = { FakeInstance(first = true, answers = true) },
        startNode: (AppFolders, NodeUpdater) -> RunningNode = { _, _ -> events += "node"; fakeNode() },
        onWindow: (ProductSession) -> Unit = {},
    ) = ProductDeps(
        version = version,
        folders = { args -> events += "folders"; folders(args) },
        errorBox = { title, body, _ -> boxes += title to body },
        prepareProcess = {},
        installLog = { events += "log" },
        lifecycle = { _ ->
            events += "lifecycle"
            Lifecycle(exit = { events += "exit $it" }, halt = { events += "halt $it" }).also { lifecycles += it }
        },
        instance = { events += "instance"; instance(it) },
        environment = { inputs ->
            events += "environment"
            val env = WindowsEnvironment.create(
                platform = ShellPlatform(), look = ShellLook(), notifier = ShellNotifier(),
                prefs = ShellPrefs { events += "prefs saved" }, tempDir = File(root, "pastes"),
                control = inputs.control(ShellPlatform()),
            )
            ShellParts(env, FakeTrayPort(), notifier = null, lightTaskbar = MutableStateFlow(false), keepAwake = { awake += it; true })
        },
        window = { session ->
            events += "window"
            session.startNode()
            onWindow(session)
            events += "window closed"
        },
        updater = { _, _, _ -> NodeUpdater.None },
        startNode = startNode,
    )

    @Test
    fun `the order is folders, log, lifecycle, instance, environment, window, node`() {
        assertEquals(0, ProductApp.start(LaunchArgs(root = root), deps()))
        assertEquals(listOf("folders", "log", "lifecycle", "instance", "environment", "window", "node"), events.take(7))
        assertEquals("exit 0", events.last())
    }

    @Test
    fun `a second instance asks the first to show and exits 0 without building a node`() {
        val code = ProductApp.start(LaunchArgs(root = root), deps(instance = { FakeInstance(first = false, answers = true) }))
        assertEquals(0, code)
        assertEquals(1, asked)
        assertEquals(listOf("folders", "log", "lifecycle", "instance", "asked to show"), events)
        assertEquals(emptyList<Pair<String, String>>(), boxes)
    }

    @Test
    fun `a second instance with --background sends nothing`() {
        val code = ProductApp.start(
            LaunchArgs(background = true, root = root),
            deps(instance = { FakeInstance(first = false, answers = true) }),
        )
        assertEquals(0, code)
        assertEquals(0, asked)
        assertFalse(events.contains("environment") || events.contains("node"))
    }

    @Test
    fun `a second instance that gets no answer shows the box and exits 0`() {
        val code = ProductApp.start(LaunchArgs(root = root), deps(instance = { FakeInstance(first = false, answers = false) }))
        assertEquals(0, code)
        assertEquals(listOf(ProductStrings.En.cannotStartTitle to ProductStrings.En.noAnswer), boxes)
    }

    @Test
    fun `a root error shows the box and exits 2 before any log or lock`() {
        val code = ProductApp.start(
            LaunchArgs(root = root),
            deps(folders = { throw IllegalStateException("Mike's folder cannot be inside the temp folder.") }),
        )
        assertEquals(2, code)
        assertEquals(listOf("folders"), events)
        assertEquals(
            listOf(ProductStrings.En.cannotStartTitle to ProductStrings.En.rootProblem("Mike's folder cannot be inside the temp folder.")),
            boxes,
        )
    }

    @Test
    fun `a node that throws while starting shows the failed node, and its folders and lock are released at stop`() {
        val paths = DesktopPaths(root)
        val overrides = ProductOverrides(
            hosts = { p ->
                DesktopHosts(p, FakeRuntimeHost(p.codexScratch), FakeRuntimeHost(p.codexScratch), FakeClaudeHost(p.claudeScratch), { _, _, _, _, _ -> error("no process") }, {})
            },
            factory = DesktopNodeFactory(
                codex = { _, _, _ -> throw IOException("Could not write ${File(paths.node, "x").path}") },
                claude = { _, _, _ -> error("not reached") },
            ),
        )
        var seen: NodeState? = null
        val code = ProductApp.start(
            LaunchArgs(root = root),
            deps(
                instance = ProductDeps.singleInstance(),
                startNode = ProductDeps.nodeStarter(overrides, version, secrets = { FakeSecretBox() }, computerName = { "DESK" }),
                onWindow = { session -> seen = session.holder.current.value.state.value },
            ),
        )
        assertEquals(0, code)
        assertEquals(NodePhase.FAILED, seen?.phase)
        assertEquals("Mike could not read or write its folder.", seen?.problem)
        assertTrue(seen?.problem.orEmpty().none { it == '\\' || it == '/' })
        // The store's lock and the instance lock are free again.
        JvmSessionStore(paths.node).close()
        val again = SingleInstance(AppFolders(paths).desktop)
        try {
            assertTrue(again.claim {})
        } finally {
            again.close()
        }
    }

    @Test
    fun `the node is closed before the store and after the window at stop`() {
        assertEquals(0, ProductApp.start(LaunchArgs(root = root), deps()))
        val window = events.indexOf("window closed")
        val node = events.indexOf("node closed")
        val prefs = events.indexOf("prefs saved")
        val instance = events.indexOf("instance closed")
        assertTrue(events.toString(), window in 0 until node)
        assertTrue(events.toString(), node < prefs)
        assertTrue(events.toString(), prefs < instance)
        assertEquals("exit 0", events.last())
    }

    @Test
    fun `the start-up step unpacks JNA, SQLite and Skiko under Mike's own folder`() {
        val names = listOf("jna.tmpdir", "org.sqlite.tmpdir", "skiko.data.path")
        val kept = listOf("jna.boot.library.path", "org.sqlite.lib.path")
        val before = (names + kept).associateWith { System.getProperty(it) }
        try {
            val folders = AppFolders(DesktopPaths(root))
            ProductDeps.real(ProductOverrides.None).prepareProcess(folders)
            val runtime = File(root, "runtime").canonicalFile
            assertEquals(File(runtime, "jna").path, File(System.getProperty("jna.tmpdir")).canonicalPath)
            assertEquals(File(runtime, "sqlite").path, File(System.getProperty("org.sqlite.tmpdir")).canonicalPath)
            assertEquals(File(runtime, "skiko").path, File(System.getProperty("skiko.data.path")).canonicalPath)
            for (name in names) assertTrue(name, File(System.getProperty(name)).isDirectory)
            if (KeptLibrary.windowsArch != null) {
                assertTrue(File(System.getProperty("jna.boot.library.path"), "jnidispatch.dll").isFile)
                assertTrue(File(System.getProperty("org.sqlite.lib.path"), "sqlitejdbc.dll").isFile)
            }
        } finally {
            before.forEach { (name, value) -> if (value == null) System.clearProperty(name) else System.setProperty(name, value) }
        }
    }

    @Test
    fun `the control the environment gets quits through the same stop`() {
        var control: AppControl? = null
        val deps = deps(onWindow = { session -> control = session.env.control })
        assertEquals(0, ProductApp.start(LaunchArgs(root = root), deps))
        assertTrue(control is ProductControl)
    }

    @Test
    fun `a background start whose node failed shows the window, once`() {
        var shownBefore: Boolean? = null
        var shownAfter: Boolean? = null
        var shownAgain: Boolean? = null
        val code = ProductApp.start(
            LaunchArgs(background = true, root = root),
            deps(onWindow = { session ->
                shownBefore = session.shell.shown
                val failed = NodeState(phase = NodePhase.FAILED, problem = "Mike could not read or write its folder.")
                session.onState(failed)
                shownAfter = session.shell.shown
                // The user hides it again: a repeated state does not bring it back.
                session.shell.hide()
                session.onState(failed)
                shownAgain = session.shell.shown
            }),
        )
        assertEquals(0, code)
        assertEquals(false, shownBefore)
        assertEquals(true, shownAfter)
        assertEquals(false, shownAgain)
    }

    @Test
    fun `a working chat keeps the computer awake, from the node's state`() {
        ProductApp.start(
            LaunchArgs(root = root),
            deps(onWindow = { session ->
                val ready = SampleNodes.busy().state.value.copy(phase = NodePhase.READY)
                session.onState(ready)
                session.onState(ready.copy(chats = emptyList()))
            }),
        )
        assertEquals(listOf(true, false), awake)
    }

    @Test
    fun `one log line says the node is ready with its phase and the number of chats, and nothing private`() {
        val lines = Collections.synchronizedList(mutableListOf<String>())
        val handler = object : Handler() {
            override fun publish(record: LogRecord) {
                lines += record.message.orEmpty()
            }
            override fun flush() {}
            override fun close() {}
        }
        val logger = MikeLog.logger("mike.session")
        logger.addHandler(handler)
        try {
            ProductApp.start(
                LaunchArgs(root = root),
                deps(onWindow = { session ->
                    val ready = NodeState(phase = NodePhase.READY, consent = Consent(accepted = true))
                    session.onState(ready)
                    session.onState(ready)
                }),
            )
        } finally {
            logger.removeHandler(handler)
        }
        assertEquals(lines.toString(), listOf("The node is ready: phase READY, 0 chats, consent true"), lines.filter { it.startsWith("The node is ready") })
    }
}
