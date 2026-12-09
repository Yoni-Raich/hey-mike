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
package dev.androidagent.desktopapp.update

import dev.androidagent.desktopapp.AppVersion
import dev.androidagent.desktopapp.update.ReleaseServer.Asset
import dev.androidagent.desktopapp.update.ReleaseServer.Companion.msiBytes
import dev.androidagent.desktopapp.update.ReleaseServer.Companion.releaseJson
import dev.androidagent.desktopapp.update.ReleaseServer.Companion.sha256
import dev.androidagent.node.AppUpdate
import dev.androidagent.node.UpdatePhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket
import java.net.URI
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class DesktopUpdaterTest {
    @get:Rule val tmp = TemporaryFolder()

    private val current = AppVersion("0.17.0-dev.codex171-1232", 1232, "0.17.1232")
    private lateinit var server: ReleaseServer
    private lateinit var folder: File
    /** Each install callback: the file and the hash it was given. */
    private val installs: MutableList<Pair<File, String>> = Collections.synchronizedList(mutableListOf())
    /** Released at the end of every test, so a route that waits on it never outlives the test. */
    private val gate = CountDownLatch(1)

    @Before fun setUp() {
        server = ReleaseServer()
        folder = File(tmp.root, "updates ' ’ \$x עדכון")
    }

    @After fun tearDown() {
        gate.countDown()
        server.close()
    }

    /** Only this test's server, over plain http, is trusted: the GitHub rule itself is GitHubReleasesTest's. */
    private val localOnly: (URI) -> Boolean = { it.scheme == "http" && it.host == "127.0.0.1" && it.port == server.port }

    private fun updater(scope: CoroutineScope, latest: String = server.url("/latest"), trusted: (URI) -> Boolean = localOnly) =
        DesktopUpdater(current, folder, scope, { msi, sha256 -> installs += msi to sha256 }, latest, trusted, DesktopUpdater.httpClient())

    private fun TestScope.ready(msi: ByteArray = msiBytes()): Pair<DesktopUpdater, File> {
        val name = server.release("0.18.0", msi)
        val updater = updater(backgroundScope)
        return updater to File(folder, name)
    }

    private fun files(): List<String> = folder.list().orEmpty().sorted()

    @Test
    fun `a newer release is AVAILABLE with its version and notes`() = runTest {
        server.release("0.18.0", msiBytes())
        val updater = updater(backgroundScope)
        assertEquals(AppUpdate(), updater.state.value)
        updater.check()
        assertEquals(
            AppUpdate(UpdatePhase.AVAILABLE, version = "0.18.0", notesUrl = "https://github.com/Yoni-Raich/hey-mike/releases/tag/v0.18.0"),
            updater.state.value,
        )
        assertEquals(listOf("/latest"), server.requests)
        val (agent, accept) = server.headers.getValue("/latest")
        assertEquals("HeyMike-Desktop/0.17.0-dev.codex171-1232", agent)
        assertEquals("application/vnd.github.v3+json", accept)
    }

    @Test
    fun `the same version is IDLE`() = runTest {
        server.release("0.17.0", msiBytes())
        val updater = updater(backgroundScope)
        updater.check()
        assertEquals(AppUpdate(UpdatePhase.IDLE), updater.state.value)
    }

    @Test
    fun `a release with no desktop installer is IDLE`() = runTest {
        server.text("/latest", releaseJson("v0.18.0", null, listOf(Asset("hey-mike-0.18.0.apk", server.url("/a.apk"), 5))))
        val updater = updater(backgroundScope)
        updater.check()
        assertEquals(AppUpdate(UpdatePhase.IDLE), updater.state.value)
    }

    @Test
    fun `a server that is down is FAILED with the short sentence and no stack`() = runTest {
        val port = ServerSocket(0).use { it.localPort }
        val updater = updater(backgroundScope, latest = "http://127.0.0.1:$port/latest") { it.host == "127.0.0.1" }
        updater.check()
        assertEquals(AppUpdate(UpdatePhase.FAILED, message = "Could not check for updates."), updater.state.value)
    }

    @Test
    fun `an answer that is not 200 or not JSON is FAILED`() = runTest {
        val updater = updater(backgroundScope)
        updater.check() // 404
        assertEquals(AppUpdate(UpdatePhase.FAILED, message = "Could not check for updates."), updater.state.value)
        server.text("/latest", "<html>rate limited</html>")
        updater.check()
        assertEquals(AppUpdate(UpdatePhase.FAILED, message = "Could not check for updates."), updater.state.value)
    }

    @Test
    fun `an untrusted API address is never asked`() = runTest {
        server.release("0.18.0", msiBytes())
        val updater = updater(backgroundScope) { false }
        updater.check()
        assertEquals(UpdatePhase.FAILED, updater.state.value.phase)
        assertEquals(emptyList<String>(), server.requests)
    }

    @Test
    fun `download reports progress and ends READY with the file and no part`() = runTest {
        val msi = msiBytes(300_000)
        val name = "hey-mike-desktop-0.18.0.msi"
        server.text(
            "/latest",
            releaseJson(
                "v0.18.0", null,
                listOf(
                    Asset(name, server.url("/dl/$name"), msi.size.toLong()),
                    Asset("$name.sha256", server.url("/dl/$name.sha256"), 90),
                ),
            ),
        )
        server.text("/dl/$name.sha256", "${sha256(msi).uppercase()} *$name\r\n")
        // Half the file, then a pause until the test has seen the progress, then the rest.
        server.route("/dl/$name") { exchange ->
            exchange.sendResponseHeaders(200, msi.size.toLong())
            exchange.responseBody.write(msi, 0, msi.size / 2)
            exchange.responseBody.flush()
            gate.await(10, TimeUnit.SECONDS)
            exchange.responseBody.write(msi, msi.size / 2, msi.size - msi.size / 2)
        }
        val updater = updater(backgroundScope)
        updater.check()
        val done = launch { updater.download() }
        val partway = updater.state.first { it.phase == UpdatePhase.DOWNLOADING && (it.progress ?: 0f) >= 0.4f }
        assertEquals("0.18.0", partway.version)
        assertTrue(partway.progress!! < 1f)
        assertTrue(files().contains("$name.part"))
        assertFalse(files().contains(name))
        gate.countDown()
        done.join()
        assertEquals(AppUpdate(UpdatePhase.READY, version = "0.18.0"), updater.state.value)
        assertEquals(listOf(name), files())
        assertTrue(msi.contentEquals(File(folder, name).readBytes()))
        assertEquals(listOf("/latest", "/dl/$name.sha256", "/dl/$name"), server.requests)
    }

    @Test
    fun `a checksum that does not match is FAILED and nothing is left`() = runTest {
        server.release("0.18.0", msiBytes(), checksumOf = msiBytes(10))
        val updater = updater(backgroundScope)
        updater.check()
        updater.download()
        assertEquals(AppUpdate(UpdatePhase.FAILED, message = "The update did not match its checksum."), updater.state.value)
        assertEquals(emptyList<String>(), files())
        updater.install()
        assertEquals(emptyList<Pair<File, String>>(), installs)
    }

    @Test
    fun `a checksum file that names another file, is malformed or too long is FAILED`() = runTest {
        val msi = msiBytes()
        val name = server.release("0.18.0", msi)
        for (text in listOf(
            "${sha256(msi)}  hey-mike-desktop-0.17.0.msi\n",
            "${sha256(msi).dropLast(1)}  $name\n",
            "${sha256(msi)}x  $name\n",
            "",
            "${sha256(msi)}  $name\n" + " ".repeat(2_000),
        )) {
            server.text("/dl/$name.sha256", text)
            val updater = updater(backgroundScope)
            updater.check()
            updater.download()
            assertEquals(text, AppUpdate(UpdatePhase.FAILED, message = "Could not download the update."), updater.state.value)
            assertEquals(emptyList<String>(), files())
        }
    }

    @Test
    fun `a redirect to a host that is not trusted is refused`() = runTest {
        val name = server.release("0.18.0", msiBytes())
        // Same server, but named "localhost": the trust rule is by host, so this hop is refused before any request.
        server.redirect("/dl/$name", "http://localhost:${server.port}/elsewhere/$name")
        server.bytes("/elsewhere/$name", msiBytes())
        val updater = updater(backgroundScope)
        updater.check()
        updater.download()
        assertEquals(AppUpdate(UpdatePhase.FAILED, message = "Could not download the update."), updater.state.value)
        assertFalse(server.requests.any { it.startsWith("/elsewhere") })
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `a trusted redirect is followed, and more than five are refused`() = runTest {
        val msi = msiBytes()
        val name = server.release("0.18.0", msi)
        server.redirect("/dl/$name", server.url("/hop1"), 301)
        server.redirect("/hop1", "/hop2", 307)
        server.redirect("/hop2", "hop3", 308)
        server.redirect("/hop3", server.url("/final"), 303)
        server.bytes("/final", msi)
        val updater = updater(backgroundScope)
        updater.check()
        updater.download()
        assertEquals(UpdatePhase.READY, updater.state.value.phase)

        for (i in 1..6) server.redirect("/loop$i", server.url("/loop${i + 1}"))
        server.bytes("/loop7", msi)
        server.redirect("/dl/$name", server.url("/loop1"))
        val second = updater(backgroundScope)
        second.check()
        second.download()
        assertEquals(AppUpdate(UpdatePhase.FAILED, message = "Could not download the update."), second.state.value)
        // Five redirects are followed (to /loop5); the sixth is refused before it is asked.
        assertTrue(server.requests.contains("/loop5"))
        assertFalse(server.requests.contains("/loop6"))
    }

    @Test
    fun `an asset address on a host that is not trusted is never asked`() = runTest {
        val msi = msiBytes()
        server.release("0.18.0", msi, msiUrl = "http://localhost:${server.port}/dl/other.msi")
        val updater = updater(backgroundScope)
        updater.check()
        updater.download()
        assertEquals(AppUpdate(UpdatePhase.FAILED, message = "Could not download the update."), updater.state.value)
        assertFalse(server.requests.contains("/dl/other.msi"))
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `a download larger than the stated size is stopped`() = runTest {
        val msi = msiBytes(1_000)
        val name = server.release("0.18.0", msi)
        val bigger = msi + ByteArray(5_000) { 1 }
        // A Content-Length over the size: refused before the body is read.
        server.bytes("/dl/$name", bigger)
        val first = updater(backgroundScope)
        first.check()
        first.download()
        assertEquals(AppUpdate(UpdatePhase.FAILED, message = "Could not download the update."), first.state.value)
        assertEquals(emptyList<String>(), files())
        // No Content-Length (chunked), and no end: only the cap can stop it.
        server.route("/dl/$name") { exchange ->
            exchange.sendResponseHeaders(200, 0)
            val chunk = ByteArray(8_192) { 2 }
            while (gate.count > 0) exchange.responseBody.write(chunk)
        }
        val second = updater(backgroundScope)
        second.check()
        second.download()
        assertEquals(AppUpdate(UpdatePhase.FAILED, message = "Could not download the update."), second.state.value)
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `a download cut short leaves no part and no file`() = runTest {
        val msi = msiBytes()
        val name = server.release("0.18.0", msi)
        server.route("/dl/$name") { exchange ->
            exchange.sendResponseHeaders(200, msi.size.toLong())
            exchange.responseBody.write(msi, 0, msi.size / 2)
            exchange.responseBody.flush()
        }
        val updater = updater(backgroundScope)
        updater.check()
        updater.download()
        assertEquals(AppUpdate(UpdatePhase.FAILED, message = "Could not download the update."), updater.state.value)
        assertEquals(emptyList<String>(), files())
    }

    /** Waits on real time once: the stall limit is set to 300 ms, and the server sends nothing more. */
    @Test
    fun `a download that stops sending is FAILED and leaves no part`() = runTest {
        val msi = msiBytes()
        val name = server.release("0.18.0", msi)
        server.route("/dl/$name") { exchange ->
            exchange.sendResponseHeaders(200, msi.size.toLong())
            exchange.responseBody.write(msi, 0, 1_000)
            exchange.responseBody.flush()
            gate.await(30, TimeUnit.SECONDS)
        }
        val updater = updater(backgroundScope)
        updater.stallMillis = 300
        updater.check()
        val started = System.nanoTime()
        updater.download()
        assertTrue("the stall limit ended it, not the server", System.nanoTime() - started < TimeUnit.SECONDS.toNanos(5))
        assertEquals(AppUpdate(UpdatePhase.FAILED, message = "Could not download the update."), updater.state.value)
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `install from READY calls install with the file and its verified hash once`() = runTest {
        val msi = msiBytes()
        val (updater, file) = ready(msi)
        updater.check()
        updater.download()
        assertEquals(UpdatePhase.READY, updater.state.value.phase)
        updater.install()
        assertEquals(listOf(file to sha256(msi)), installs)
        assertEquals(AppUpdate(UpdatePhase.READY, version = "0.18.0"), updater.state.value)
    }

    @Test
    fun `an install callback that throws reaches the caller and leaves READY`() = runTest {
        server.release("0.18.0", msiBytes())
        var calls = 0
        val updater = DesktopUpdater(
            current, folder, backgroundScope, { _, _ -> calls++; throw IllegalStateException("no PowerShell") },
            server.url("/latest"), localOnly, DesktopUpdater.httpClient(),
        )
        updater.check()
        updater.download()
        val thrown = runCatching { updater.install() }.exceptionOrNull()
        assertTrue(thrown is IllegalStateException)
        assertEquals(1, calls)
        assertEquals(UpdatePhase.READY, updater.state.value.phase)
        updater.check() // the updater still works: the failure did not end its scope
        assertEquals(UpdatePhase.AVAILABLE, updater.state.value.phase)
    }

    @Test
    fun `a ready file changed before install is deleted and not installed`() = runTest {
        val (updater, file) = ready()
        updater.check()
        updater.download()
        file.writeBytes(msiBytes(5))
        updater.install()
        assertEquals(emptyList<Pair<File, String>>(), installs)
        assertEquals(AppUpdate(UpdatePhase.FAILED, message = "The update did not match its checksum."), updater.state.value)
        assertFalse(file.exists())
    }

    @Test
    fun `download and install in other phases do nothing`() = runTest {
        val (updater, _) = ready()
        updater.download()
        updater.install()
        assertEquals(AppUpdate(), updater.state.value)
        assertEquals(emptyList<String>(), server.requests)

        server.release("0.17.0", msiBytes())
        updater.check()
        assertEquals(UpdatePhase.IDLE, updater.state.value.phase)
        updater.download()
        updater.install()
        assertEquals(AppUpdate(UpdatePhase.IDLE), updater.state.value)

        server.route("/latest") { it.sendResponseHeaders(500, -1) }
        updater.check()
        assertEquals(UpdatePhase.FAILED, updater.state.value.phase)
        updater.download()
        updater.install()
        assertEquals(UpdatePhase.FAILED, updater.state.value.phase)

        server.release("0.18.0", msiBytes())
        updater.check()
        assertEquals(UpdatePhase.AVAILABLE, updater.state.value.phase)
        updater.install()
        assertEquals(UpdatePhase.AVAILABLE, updater.state.value.phase)
        assertEquals(emptyList<Pair<File, String>>(), installs)
        assertEquals(listOf("/latest", "/latest", "/latest"), server.requests)
    }

    @Test
    fun `check during a download is ignored`() = runTest {
        val msi = msiBytes()
        val name = server.release("0.18.0", msi)
        server.route("/dl/$name") { exchange ->
            exchange.sendResponseHeaders(200, msi.size.toLong())
            exchange.responseBody.write(msi, 0, 10)
            exchange.responseBody.flush()
            gate.await(10, TimeUnit.SECONDS)
            exchange.responseBody.write(msi, 10, msi.size - 10)
        }
        val updater = updater(backgroundScope)
        updater.check()
        val done = launch { updater.download() }
        updater.state.first { it.phase == UpdatePhase.DOWNLOADING }
        updater.check()
        updater.download()
        assertEquals(UpdatePhase.DOWNLOADING, updater.state.value.phase)
        assertEquals(1, server.requests.count { it == "/latest" })
        gate.countDown()
        done.join()
        assertEquals(UpdatePhase.READY, updater.state.value.phase)
        assertEquals(listOf(name), files())
    }

    @Test
    fun `a caller that gives up does not stop the download`() = runTest {
        val msi = msiBytes()
        val name = server.release("0.18.0", msi)
        server.route("/dl/$name") { exchange ->
            exchange.sendResponseHeaders(200, msi.size.toLong())
            exchange.responseBody.write(msi, 0, 10)
            exchange.responseBody.flush()
            gate.await(10, TimeUnit.SECONDS)
            exchange.responseBody.write(msi, 10, msi.size - 10)
        }
        val updater = updater(backgroundScope)
        updater.check()
        val caller = launch { updater.download() }
        updater.state.first { it.phase == UpdatePhase.DOWNLOADING }
        caller.cancel()
        gate.countDown()
        val end = updater.state.first { it.phase != UpdatePhase.DOWNLOADING }
        assertEquals(UpdatePhase.READY, end.phase)
    }

    @Test
    fun `an older msi in the folder is deleted at check`() = runTest {
        folder.mkdirs()
        File(folder, "hey-mike-desktop-0.16.0.msi").writeText("old")
        File(folder, "hey-mike-desktop-0.18.0.msi.part").writeText("half")
        File(folder, "keep me.txt").writeText("not ours")
        File(folder, "hey-mike-desktop-dir.msi").mkdirs()
        server.release("0.17.0", msiBytes())
        val updater = updater(backgroundScope)
        updater.check()
        assertEquals(listOf("hey-mike-desktop-dir.msi", "keep me.txt"), files())
    }

    @Test
    fun `a file name that would leave the folder is refused`() {
        val base = File(tmp.root, "u ’ עדכון")
        assertEquals(File(base, "hey-mike-desktop-0.18.0.msi"), DesktopUpdater.safeFile(base, "hey-mike-desktop-0.18.0.msi"))
        for (name in listOf(
            "..", ".", "", "../x.msi", "..\\x.msi", "a/b.msi", "a\\b.msi", "C:x.msi", "C:\\x.msi", "/x.msi",
            "x.msi:stream", "CON", "con.msi", "NUL.txt", "COM1.msi", "LPT9", "AUX", "PRN.msi", "x.msi.", "x.msi ",
            "x\u0000.msi", "x\n.msi", "x*.msi", "x?.msi", "x<.msi", "x>.msi", "x|.msi", "x\".msi",
        )) {
            assertNull(name, DesktopUpdater.safeFile(base, name))
        }
    }

    @Test
    fun `the client follows no redirect by itself`() {
        val client = DesktopUpdater.httpClient()
        assertEquals(java.net.http.HttpClient.Redirect.NEVER, client.followRedirects())
        val redirecting = java.net.http.HttpClient.newBuilder().followRedirects(java.net.http.HttpClient.Redirect.NORMAL).build()
        assertThrows(IllegalArgumentException::class.java) {
            DesktopUpdater(current, folder, CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined), { _, _ -> }, server.url("/latest"), localOnly, redirecting)
        }
        assertNotNull(DesktopUpdater(current, folder, CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)) { _, _ -> })
    }
}
