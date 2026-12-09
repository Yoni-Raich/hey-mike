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

package dev.androidagent.desktopapp.node

import dev.androidagent.runtime.desktop.DesktopPaths
import dev.androidagent.runtime.desktop.EngineProcesses
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.FileTime
import java.util.UUID
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

class ChatFolderSweepTest {
    private val base: File = Files.createTempDirectory("mike-e8-sweep").toFile()
    private val root = File(base, "צומת mike").apply { mkdirs() }
    private val paths = DesktopPaths(root.absoluteFile)
    private val chats = File(paths.node, "chats")
    private val claudeChats = File(paths.node, "claude-chats")
    /** Outside Mike's root: what a link points at. */
    private val outside = File(base, "בחוץ outside").apply { mkdirs() }
    private val forgotten = mutableListOf<String>()

    private val now = 1_800_000_000_000L
    private val old = now - 61_000
    private val young = now - 59_000

    @After fun cleanUp() {
        // Links first, as themselves, so cleaning up never reaches through one.
        base.walkBottomUp().forEach { runCatching { Files.deleteIfExists(it.toPath()) } }
        base.deleteRecursively()
    }

    private fun sweep(live: Set<String> = emptySet(), startedAt: Long = now, on: DesktopPaths = paths): Int =
        ChatFolderSweep.sweep(on, live, startedAt) { forgotten += it }

    /** A chat folder with a file in it, last changed at [at]. */
    private fun folder(parent: File, name: String, at: Long): File {
        val dir = File(parent, name).apply { mkdirs() }
        File(dir, "notes.txt").writeText("keep or not")
        touch(dir, at)
        return dir
    }

    private fun touch(file: File, at: Long) {
        Files.getFileAttributeView(file.toPath(), java.nio.file.attribute.BasicFileAttributeView::class.java, LinkOption.NOFOLLOW_LINKS)
            .setTimes(FileTime.fromMillis(at), null, null)
    }

    private fun exists(file: File) = Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)

    private fun id() = UUID.randomUUID().toString()

    @Test fun `a folder with no chat older than the start is removed, in both places`() {
        val a = id()
        val b = id()
        val codexFolder = folder(chats, a, old)
        val claudeFolder = folder(claudeChats, b, old)
        assertEquals(2, sweep())
        assertFalse(exists(codexFolder))
        assertFalse(exists(claudeFolder))
        // The Claude host is told about its own chat folder, and only about that one.
        assertEquals(listOf(b), forgotten)
        assertTrue(chats.isDirectory)
        assertTrue(claudeChats.isDirectory)
    }

    @Test fun `a live chat's folder stays`() {
        val live = id()
        val upper = id()
        val kept = folder(chats, live, old)
        val keptClaude = folder(claudeChats, live, old)
        // Windows names ignore letter case: a live chat is kept in any case.
        val keptUpper = folder(chats, upper.uppercase(), old)
        assertEquals(0, sweep(setOf(live, upper)))
        assertTrue(File(kept, "notes.txt").isFile)
        assertTrue(File(keptClaude, "notes.txt").isFile)
        assertTrue(File(keptUpper, "notes.txt").isFile)
        assertEquals(emptyList<String>(), forgotten)
    }

    @Test fun `a young folder stays`() {
        val a = folder(chats, id(), young)
        val b = folder(claudeChats, id(), now + 5_000)
        assertEquals(0, sweep())
        assertTrue(File(a, "notes.txt").isFile)
        assertTrue(File(b, "notes.txt").isFile)
    }

    @Test fun `a name that is not a chat id stays`() {
        val names = listOf("with space", "-dash first", "x.y", "חדש", "a".repeat(65), "_under")
        val made = names.flatMap { listOf(folder(chats, it, old), folder(claudeChats, it, old)) }
        // A plain file named like a chat id is not a chat folder either.
        val file = File(chats, id()).apply { writeText("a file") }
        touch(file, old)
        assertEquals(0, sweep())
        made.forEach { assertTrue(it.path, File(it, "notes.txt").isFile) }
        assertTrue(file.isFile)
        assertEquals(emptyList<String>(), forgotten)
    }

    @Test fun `a link to an outside folder is removed as a link and the outside folder keeps its file`() {
        val target = File(outside, "target").apply { mkdirs() }
        File(target, "precious.txt").writeText("never delete me")
        val codexLink = File(chats.apply { mkdirs() }, id())
        val claudeLink = File(claudeChats.apply { mkdirs() }, id())
        val made = runCatching {
            Files.createSymbolicLink(codexLink.toPath(), target.toPath())
            Files.createSymbolicLink(claudeLink.toPath(), target.toPath())
        }.isSuccess
        assumeTrue("symbolic links cannot be made here", made)
        touch(codexLink, old)
        touch(claudeLink, old)

        assertEquals(2, sweep())
        assertFalse(exists(codexLink))
        assertFalse(exists(claudeLink))
        assertEquals("never delete me", File(target, "precious.txt").readText())
        // A link is not a chat folder of the host's: nothing to forget there.
        assertEquals(emptyList<String>(), forgotten)
    }

    @Test fun `a junction to an outside folder is removed as itself and the outside folder keeps its file`() {
        assumeTrue(EngineProcesses.isWindows)
        val target = File(outside, "junction target").apply { mkdirs() }
        File(target, "precious.txt").writeText("never delete me")
        val codexJunction = File(chats.apply { mkdirs() }, id())
        val claudeJunction = File(claudeChats.apply { mkdirs() }, id())
        assumeTrue("junctions cannot be made here", junction(codexJunction, target) && junction(claudeJunction, target))
        touch(codexJunction, old)
        touch(claudeJunction, old)

        assertEquals(2, sweep())
        assertFalse(exists(codexJunction))
        assertFalse(exists(claudeJunction))
        assertEquals("never delete me", File(target, "precious.txt").readText())
        assertEquals(emptyList<String>(), forgotten)
    }

    @Test fun `a link inside a chat folder is removed as a link and its target keeps its file`() {
        val target = File(outside, "inner target").apply { mkdirs() }
        File(target, "precious.txt").writeText("never delete me")
        val chat = folder(chats, id(), old)
        val inner = File(chat, "linked")
        val made = runCatching { Files.createSymbolicLink(inner.toPath(), target.toPath()) }.isSuccess ||
            (EngineProcesses.isWindows && junction(inner, target))
        assumeTrue("no link can be made here", made)
        touch(chat, old)

        assertEquals(1, sweep())
        assertFalse(exists(chat))
        assertEquals("never delete me", File(target, "precious.txt").readText())
    }

    @Test fun `a chats folder that is itself a link is not swept into`() {
        val target = File(outside, "other chats").apply { mkdirs() }
        val victim = folder(target, id(), old)
        paths.node.mkdirs()
        val made = runCatching { Files.createSymbolicLink(chats.toPath(), target.toPath()) }.isSuccess ||
            (EngineProcesses.isWindows && junction(chats, target))
        assumeTrue("no link can be made here", made)

        assertEquals(0, sweep())
        assertTrue(File(victim, "notes.txt").isFile)
        assertTrue(exists(chats))
    }

    @Test fun `nothing outside the two chat folders is touched, even with no live chat`() {
        val sentinels = listOf(
            folder(paths.node, id(), old),
            folder(File(paths.node, "memory"), id(), old),
            folder(File(paths.node, "scratch"), id(), old),
            folder(paths.codexHome, id(), old),
            folder(paths.codexAccounts, id(), old),
            folder(root, id(), old),
            folder(base, id(), old),
        )
        val gone = folder(chats, id(), old)
        // Long after every folder was made: everything is old.
        assertEquals(1, sweep(emptySet(), startedAt = now + 3_600_000))
        assertFalse(exists(gone))
        sentinels.forEach { assertTrue(it.path, File(it, "notes.txt").isFile) }
    }

    @Test fun `a root that is a drive root or an empty path does nothing`() {
        val driveRoot = File.listRoots().first()
        assertEquals(0, sweep(emptySet(), startedAt = Long.MAX_VALUE, on = DesktopPaths(driveRoot)))
        // An empty or relative path never reaches the sweep: DesktopPaths refuses it first.
        for (odd in listOf(File(""), File("relative mike"))) {
            try {
                DesktopPaths(odd)
                fail("DesktopPaths took \"${odd.path}\"")
            } catch (_: IllegalArgumentException) {
            }
        }
        assertEquals(emptyList<String>(), forgotten)
    }

    @Test fun `missing chat folders are no failure`() {
        assertEquals(0, sweep())
        assertFalse(chats.exists())
    }

    private fun junction(link: File, target: File): Boolean = runCatching {
        val process = ProcessBuilder("cmd.exe", "/c", "mklink", "/J", link.absolutePath, target.absolutePath)
            .redirectErrorStream(true)
            .start()
        process.inputStream.readBytes()
        process.waitFor(10, TimeUnit.SECONDS) && process.exitValue() == 0 && exists(link)
    }.getOrDefault(false)
}
