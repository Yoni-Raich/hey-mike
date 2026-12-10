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


package dev.androidagent.desktopapp

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.use
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.platform.win32.Kernel32
import dev.androidagent.core.EngineKind
import dev.androidagent.desktop.theme.MikeFonts
import dev.androidagent.runtime.desktop.DpapiSecretBox
import dev.androidagent.runtime.desktop.EngineProcesses
import dev.androidagent.store.JvmSessionStore
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.http.HttpClient
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.util.ServiceLoader
import javax.accessibility.AccessibilityProvider
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Checks the packaged runtime has what Mike needs; writes "PASS <name>" or "FAIL <name>: <reason>" per line to
 * [run]'s file (a PASS may add ": <detail>"). Touches nothing outside that file's folder: the native libraries JNA,
 * SQLite and Skiko unpack go to `self-check-native` beside it unless the launch already set where they go.
 * Opens no window and sends nothing over the network. Reasons are short: an exception's class and message.
 */
object SelfCheck {
    private class Check(val name: String, val run: (folder: File) -> String?)

    private val checks: List<Check> = listOf(
        Check("version", ::version),
        Check("jna", ::jna),
        Check("dpapi", ::dpapi),
        Check("sqlite", ::sqlite),
        Check("skia", ::skia),
        Check("http", ::http),
        Check("tls", ::tls),
        Check("accessibility", ::accessibility),
    )

    /** The names of the checks, in the order of the lines. */
    val names: List<String> get() = checks.map { it.name }

    fun run(out: File): Boolean {
        val file = out.absoluteFile
        val folder = file.parentFile
        folder.mkdirs()
        val native = File(folder, "self-check-native")
        for (property in listOf("jna.tmpdir", "org.sqlite.tmpdir", "skiko.data.path")) {
            if (System.getProperty(property) == null) {
                native.mkdirs()
                System.setProperty(property, native.path)
            }
        }
        val lines = checks.map { check ->
            try {
                val detail = check.run(folder)
                if (detail == null) "PASS ${check.name}" else "PASS ${check.name}: ${oneLine(detail)}"
            } catch (error: Throwable) {
                "FAIL ${check.name}: ${oneLine("${error.javaClass.simpleName}: ${error.message}")}"
            }
        }
        file.writeText(lines.joinToString("\n", postfix = "\n"), Charsets.UTF_8)
        return lines.all { it.startsWith("PASS ") }
    }

    private fun oneLine(text: String): String = text.replace(Regex("\\s+"), " ").trim().take(300)

    private fun version(folder: File): String {
        val version = AppVersion.current()
        val appPath = System.getProperty("jpackage.app-path") ?: "none"
        return "name ${version.name}, code ${version.code}, package ${version.packageVersion}, " +
            "jpackage.app-path $appPath"
    }

    private interface CLibrary : Library { fun getpid(): Int }

    private fun jna(folder: File): String {
        val expected = ProcessHandle.current().pid()
        val pid = if (EngineProcesses.isWindows) {
            Kernel32.INSTANCE.GetCurrentProcessId().toLong()
        } else {
            Native.load("c", CLibrary::class.java).getpid().toLong()
        }
        check(pid == expected) { "the native call gave process $pid, Java says $expected" }
        return "process $pid"
    }

    private fun dpapi(folder: File): String? {
        if (!EngineProcesses.isWindows) return "not Windows, nothing to check"
        val box = DpapiSecretBox("HeyMike.SelfCheck.v1")
        val plain = "Mike self-check".toByteArray(Charsets.UTF_8)
        check(box.open(box.seal(plain)).contentEquals(plain)) { "the sealed bytes did not open to the same bytes" }
        return null
    }

    private fun sqlite(folder: File): String? {
        val store = File(folder, "self-check-store")
        deleteWithoutFollowing(store)
        try {
            JvmSessionStore(store).use { db ->
                runBlocking { db.createSession(EngineKind.CODEX) }
                check(db.sessions.value.size == 1) { "the store holds ${db.sessions.value.size} chats, not 1" }
            }
        } finally {
            deleteWithoutFollowing(store)
        }
        check(!store.exists()) { "the store's folder could not be deleted" }
        return null
    }

    /** Deletes [file] and what is in it; a link or junction is deleted itself, never followed into another folder. */
    private fun deleteWithoutFollowing(file: File) {
        val path = file.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        val attributes = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        if (attributes.isDirectory && !attributes.isSymbolicLink && !attributes.isOther) {
            Files.newDirectoryStream(path).use { entries -> entries.forEach { deleteWithoutFollowing(it.toFile()) } }
        }
        Files.deleteIfExists(path)
    }

    private fun skia(folder: File): String {
        for (font in MikeFonts.files) {
            val size = SelfCheck::class.java.classLoader.getResourceAsStream(font)?.use { it.readAllBytes().size }
            check(size != null && size > 0) { "the font $font is missing" }
        }
        val pixels = ImageComposeScene(64, 64) {
            Box(Modifier.fillMaxSize().background(Color.White)) {
                BasicText("מ Mike", style = TextStyle(fontFamily = MikeFonts.heebo, fontSize = 22.sp, color = Color.Black))
            }
        }.use { scene ->
            val bitmap = scene.render().toComposeImageBitmap()
            IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }
        }
        val colours = pixels.toSet().size
        check(colours > 2) { "the scene drew $colours colours" }
        return "$colours colours"
    }

    private fun http(folder: File): String? {
        HttpClient.newHttpClient()
        return null
    }

    private fun tls(folder: File): String {
        val parameters = SSLContext.getDefault().supportedSSLParameters
        check("TLSv1.3" in parameters.protocols) { "TLSv1.3 is not supported" }
        check("TLS_AES_128_GCM_SHA256" in parameters.cipherSuites) { "no TLS 1.3 cipher suite" }
        KeyPairGenerator.getInstance("X25519")
        KeyPairGenerator.getInstance("EC").initialize(256)
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        trust.init(null as KeyStore?)
        val roots = trust.trustManagers.filterIsInstance<X509TrustManager>().sumOf { it.acceptedIssuers.size }
        check(roots > 0) { "the runtime trusts no certificate authority" }
        return "$roots trusted roots"
    }

    /** The Java Access Bridge is found by its provider name (JDK 9 and later); it is not started. */
    private fun accessibility(folder: File): String? {
        if (!EngineProcesses.isWindows) return "not Windows, nothing to check"
        val name = "com.sun.java.accessibility.AccessBridge"
        val found = ServiceLoader.load(AccessibilityProvider::class.java, ClassLoader.getSystemClassLoader())
            .any { it.name == name }
        check(found) { "no accessibility provider named $name" }
        val bridge = File(System.getProperty("java.home"), "bin/javaaccessbridge.dll")
        check(bridge.isFile) { "javaaccessbridge.dll is missing from the runtime" }
        return null
    }
}
