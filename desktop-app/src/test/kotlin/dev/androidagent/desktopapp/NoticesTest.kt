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

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** `app-resources/common/THIRD_PARTY_NOTICES.txt` against the libraries the build ships (`listShippedLibraries`). */
class NoticesTest {
    private val notices = File("app-resources/common/THIRD_PARTY_NOTICES.txt").readText()

    /** `group:name:version` of every library of the runtime classpath. */
    private val shipped: List<String> = File(
        System.getProperty("mike.shippedLibraries") ?: error("the build passes mike.shippedLibraries"),
    ).readLines().filter { it.isNotBlank() }

    /**
     * Group prefixes and the notice blocks that cover them. A prefix covers its own group and the groups under it;
     * the longest prefix wins. A library of a group not in this map fails the test: write its block first.
     */
    private val blocks: Map<String, List<String>> = mapOf(
        "org.jetbrains.kotlin" to listOf("Kotlin standard library"),
        "org.jetbrains.kotlinx" to listOf("kotlinx libraries"),
        "org.jetbrains" to listOf("JetBrains annotations", "JetBrains Markdown"),
        "org.jetbrains.compose" to listOf("Compose Multiplatform"),
        "org.jetbrains.androidx" to listOf("AndroidX libraries"),
        "androidx" to listOf("AndroidX libraries"),
        "org.jetbrains.skiko" to listOf("Skiko", "Skia"),
        "net.java.dev.jna" to listOf("JNA"),
        "org.xerial" to listOf("sqlite-jdbc", "SQLite"),
        "com.github.mwiede" to listOf("JSch"),
        "com.google.zxing" to listOf("ZXing"),
        "com.squareup.okhttp3" to listOf("OkHttp"),
        "com.squareup.okio" to listOf("Okio"),
        "com.authlete" to listOf("Authlete CBOR"),
        "com.google.code.gson" to listOf("Gson"),
        "org.bouncycastle" to listOf("Bouncy Castle"),
    )

    private fun blocksFor(group: String): List<String>? = blocks.keys
        .filter { group == it || group.startsWith("$it.") }
        .maxByOrNull { it.length }
        ?.let { blocks.getValue(it) }

    @Test
    fun `every shipped library's group is named in the notices`() {
        assertTrue("the list of shipped libraries is empty", shipped.isNotEmpty())
        for (library in shipped) {
            val (group, _, version) = library.split(':')
            val names = blocksFor(group) ?: throw AssertionError("no notice block covers the group $group ($library)")
            for (name in names) assertTrue("no notice block named $name for $library", name in notices)
            assertTrue("the notices do not name version $version of $library", version in notices)
        }
    }

    @Test
    fun `Heebo, JetBrains Mono and the Java runtime are named`() {
        for (name in listOf("Heebo", "JetBrains Mono", "The Java runtime", "SIL Open Font License")) {
            assertTrue("$name is not named", name in notices)
        }
        assertTrue("the runtime's own legal folder is named", """runtime\legal""" in notices)
        // Each licence text is appended once.
        for (title in listOf("[A] Apache License", "[B1] Skia", "[B2] JSch", "[B3] Bouncy Castle", "[C] SIL Open Font License")) {
            assertTrue("$title is not appended once", Regex("(?m)^" + Regex.escape(title)).findAll(notices).count() == 1)
        }
        assertTrue("the Apache text is whole", "END OF TERMS AND CONDITIONS" in notices)
    }

    @Test
    fun `Codex and Claude Code are named as not bundled`() {
        for (name in listOf("Codex app-server", "Claude Code")) {
            assertTrue("$name is not named as not bundled", Regex("(?m)^" + Regex.escape(name) + ".*: not bundled").containsMatchIn(notices))
        }
    }
}
