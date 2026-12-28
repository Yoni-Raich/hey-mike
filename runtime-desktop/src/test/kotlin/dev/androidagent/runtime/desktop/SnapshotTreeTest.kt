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
package dev.androidagent.runtime.desktop

import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The tree without a Job Object: what other systems use, and what Windows falls back to when a job cannot be
 * used. The roots here are started with a plain `ProcessBuilder`, so no job is involved.
 */
class SnapshotTreeTest {
    @get:Rule val temp = TemporaryFolder()

    private val roots = mutableListOf<Process>()
    private val trees = TreeFiles()

    @After
    fun cleanUp() {
        for (root in roots) runCatching { root.destroyForcibly() }
        trees.forceAll()
        for (root in roots) runCatching { root.waitFor(5, TimeUnit.SECONDS) }
    }

    private fun startTree(file: File): Process =
        ProcessBuilder(FakeChild.command("tree", file.path)).directory(temp.root).start().also { roots += it }

    @Test(timeout = 60_000)
    fun `the fallback runs taskkill while the root is alive, and taskkill ends it`() {
        assumeTrue(EngineProcesses.isWindows)
        val taskkill = WindowsJobs.taskkill()
        assertNotNull(taskkill)
        assertTrue(taskkill!!.isFile)
        val out = File(temp.root, "tree.txt")
        val root = startTree(out)
        // Every run of the tool, also one that could not start: nothing is swallowed before the asserts. The
        // tool is waited for to its end here (taskkill takes 0.3 to 2 s on this machine), so that its effect is
        // asserted reliably; the 2 s bound of the real seam has its own test below.
        val runs = mutableListOf<Result<ToolRun>>()
        val tool: (List<String>) -> ToolRun = { command ->
            runCatching { EngineProcesses.runTool(command, waitMillis = 20_000) }
                .also { synchronized(runs) { runs += it } }
                .getOrThrow()
        }
        val process = TreeProcess(root, SnapshotTree(root, taskkill, tool))
        val handles = trees.read(out)
        process.destroy()
        val run = synchronized(runs) { runs.single() }.getOrThrow()
        // taskkill ran while the root was alive and ended it: exit 0 (128 when the root was already gone), and
        // the root's pid in its report.
        assertEquals(run.toString(), 0, run.exitCode)
        assertTrue(run.toString(), Regex("\\b${root.pid()}\\b").containsMatchIn(run.output))
        TreeFiles.assertAllGone(handles)
    }

    @Test(timeout = 60_000)
    fun `a tool is waited for at most 2 s`() {
        val current = ProcessHandle.current()
        val before = current.children().toList().toSet()
        val began = System.nanoTime()
        try {
            val run = EngineProcesses.runTool(FakeChild.command("sleep"))
            val millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - began)
            assertEquals(run.toString(), null, run.exitCode)
            assertTrue("runTool took $millis ms", millis in 1_900..2_900)
        } finally {
            // The tool is left to a daemon thread that forces it after 10 s; end it now.
            current.children().filter { it !in before }.forEach { it.destroyForcibly() }
        }
    }

    @Test(timeout = 60_000)
    fun `a root that exits leaves nothing behind through the snapshot path`() {
        val out = File(temp.root, "tree.txt")
        val root = startTree(out)
        val began = System.nanoTime()
        val tree = SnapshotTree(root, null) { error("no tool on this path") }
        val handles = trees.read(out)
        // Two more looks end after the pids are known, so at least one whole look began after the grandchild
        // existed: the watcher knows it by construction, not by timing.
        val known = tree.counts().first
        while (tree.counts().first < known + 2) Thread.sleep(10)
        val (looks, scans) = tree.counts()
        val millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - began)
        // One scan per look, and at most one look per early pause (50 ms) plus the look's own time.
        assertEquals("scans per look", looks, scans)
        assertTrue("$looks looks in $millis ms", looks <= millis / 50 + 2)
        root.outputStream.close()
        assertTrue(root.waitFor(30, TimeUnit.SECONDS))
        TreeFiles.assertAllGone(handles)
    }
}
