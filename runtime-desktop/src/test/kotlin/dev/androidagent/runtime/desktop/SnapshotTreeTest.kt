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
    fun `the fallback ends a tree with a snapshot and taskkill, and returns promptly`() {
        assumeTrue(EngineProcesses.isWindows)
        val taskkill = WindowsJobs.taskkill()
        assertNotNull(taskkill)
        assertTrue(taskkill!!.isFile)
        val out = File(temp.root, "tree.txt")
        val root = startTree(out)
        val process = TreeProcess(root, SnapshotTree(root, taskkill, EngineProcesses::runTool))
        val handles = trees.read(out)
        val began = System.nanoTime()
        process.destroy()
        val millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - began)
        assertTrue("destroy took $millis ms", millis < 2_000)
        TreeFiles.assertAllGone(handles)
    }

    @Test(timeout = 60_000)
    fun `a root that exits leaves nothing behind through the snapshot path`() {
        val out = File(temp.root, "tree.txt")
        val root = startTree(out)
        val began = System.nanoTime()
        val tree = SnapshotTree(root, null) {}
        val handles = trees.read(out)
        // The watcher looks at most once per early pause (50 ms) plus the look's own time.
        val millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - began)
        assertTrue("${tree.looks} looks in $millis ms", tree.looks <= millis / 50 + 2)
        root.outputStream.close()
        assertTrue(root.waitFor(30, TimeUnit.SECONDS))
        TreeFiles.assertAllGone(handles)
    }
}
