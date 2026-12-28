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

package dev.androidagent.node.testkit

import dev.androidagent.node.FileChange
import dev.androidagent.node.FileEntry
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.testkit.SampleNodes.MINUTE
import dev.androidagent.node.testkit.SampleNodes.NOW
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * Writes sample files under a folder and registers them on a node, so `Query.Files` and
 * `localFile` have something to show.
 *
 * The project folder of [SampleIds.WORKING] gets two sub-folders and eight files, with every
 * value of [FileChange] and one file with no change; among them a 64 by 64 PNG, a text file of
 * 40 KB, a name in Hebrew and a name with spaces. A [FileChange.DELETED] file is listed but not
 * written, so `localFile` answers null for it. The image attached in [SampleIds.EDGE_IMAGE] and
 * the guest list attached to a queued turn of [SampleIds.EDGE_QUEUE_THREE] are written too.
 */
object SampleFiles {
    private class Sample(val path: String, val change: FileChange?, val mimeType: String?, val minutesAgo: Long, val bytes: () -> ByteArray)

    private val folders = listOf("docs", "src")

    private val samples = listOf(
        Sample("README.md", FileChange.MODIFIED, "text/markdown", 3) { readme.toByteArray() },
        Sample("רשימת משימות.md", FileChange.ADDED, "text/markdown", 4) { tasks.toByteArray() },
        Sample("release notes draft.txt", FileChange.UNKNOWN, "text/plain", 5) { "Version 2.5\n\n- The sign-up form accepts an empty age.\n".toByteArray() },
        Sample("src/AgeField.kt", FileChange.MODIFIED, "text/x-kotlin", 1) { ageField.toByteArray() },
        Sample("src/AgeFieldTest.kt", FileChange.ADDED, "text/x-kotlin", 1) { ageFieldTest.toByteArray() },
        Sample("src/OldAgeParser.kt", FileChange.DELETED, "text/x-kotlin", 2) { ByteArray(0) },
        Sample("docs/form screenshot.png", FileChange.ADDED, "image/png", 6) { png() },
        Sample("docs/test-run.log", null, "text/plain", 2) { testLog() },
    )

    /** Write the files under [folder] and make [node] answer for them. */
    fun install(node: ScriptedNode, folder: File) {
        val project = File(folder, SampleChats.recipes.name)
        val entries = mutableListOf<FileEntry>()
        for (name in folders) {
            val dir = File(project, name).apply { mkdirs() }
            val ref = FileRef(chatId = SampleIds.WORKING, root = FileRoot.PROJECT, path = name, name = name, sizeBytes = 0)
            node.putLocalFile(ref, dir)
            entries += FileEntry(ref = ref, isDirectory = true, modifiedAt = NOW - MINUTE)
        }
        for (sample in samples) {
            val bytes = sample.bytes()
            val ref = FileRef(
                chatId = SampleIds.WORKING, root = FileRoot.PROJECT, path = sample.path, name = sample.path.substringAfterLast('/'),
                sizeBytes = bytes.size.toLong(), mimeType = sample.mimeType,
            )
            if (sample.change != FileChange.DELETED) {
                val file = File(project, sample.path)
                file.parentFile.mkdirs()
                file.writeBytes(bytes)
                node.putLocalFile(ref, file)
            }
            entries += FileEntry(ref = ref, isDirectory = false, modifiedAt = NOW - sample.minutesAgo * MINUTE, change = sample.change)
        }
        val image = EdgeChats.image
        val imageFile = File(folder, "${image.chatId}/${image.path}")
        imageFile.parentFile.mkdirs()
        imageFile.writeBytes(png())
        node.putLocalFile(image, imageFile)
        val guests = EdgeChats.guestList
        val guestsFile = File(folder, "${guests.chatId}/${guests.path}")
        guestsFile.parentFile.mkdirs()
        guestsFile.writeBytes(guestList())
        node.putLocalFile(guests, guestsFile)

        val listing = entries.toList()
        node.onQuery { query ->
            if (query !is Query.Files || query.chatId != SampleIds.WORKING || query.root != FileRoot.PROJECT) return@onQuery null
            val inFolder = listing.filter { it.ref.path.substringBeforeLast('/', "") == query.folder }
            if (inFolder.isEmpty()) return@onQuery null
            QueryResult.Files(inFolder.sortedWith(compareBy({ !it.isDirectory }, { it.ref.name })))
        }
    }

    /** A 64 by 64 PNG: a pale sky over green ground. The same bytes on every run. */
    internal fun png(): ByteArray {
        val size = 64
        val raw = ByteArrayOutputStream()
        for (y in 0 until size) {
            raw.write(0) // No filter for this row.
            for (x in 0 until size) {
                val (r, g, b) = if (y < 40) Triple(0xB3, 0xD9, 0xF2) else Triple(0x5A, 0x9E + (x % 8) * 4, 0x4B)
                raw.write(r)
                raw.write(g)
                raw.write(b)
            }
        }
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        deflater.setInput(raw.toByteArray())
        deflater.finish()
        val compressed = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (!deflater.finished()) compressed.write(buffer, 0, deflater.deflate(buffer))
        deflater.end()

        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A))
        val header = ByteArrayOutputStream().also { DataOutputStream(it).apply { writeInt(size); writeInt(size); write(byteArrayOf(8, 2, 0, 0, 0)) } }
        chunk(out, "IHDR", header.toByteArray())
        chunk(out, "IDAT", compressed.toByteArray())
        chunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    /** The guest list of [SampleIds.EDGE_QUEUE_THREE]'s queued turn. The same bytes on every run. */
    internal fun guestList(): ByteArray = guests.toByteArray()

    internal fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun chunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val crc = CRC32().apply { update(type.toByteArray()); update(data) }
        DataOutputStream(out).apply {
            writeInt(data.size)
            write(type.toByteArray())
            write(data)
            writeInt(crc.value.toInt())
        }
    }

    /** 40 KB exactly, of test-run lines. */
    private fun testLog(): ByteArray {
        val size = 40 * 1024
        val text = StringBuilder()
        var n = 1
        while (text.length < size) {
            text.append("12:%02d:%02d  SignupFormTest  case %04d  passed  (%d ms)\n".format((n / 60) % 60, n % 60, n, 3 + n % 17))
            n++
        }
        return text.substring(0, size - 1).plus("\n").toByteArray()
    }

    private val guests = """
        |Guest list, garden party
        |
        |Noa - no nuts
        |Itai
        |Maya - no milk
        |Omer
        |Lior - no eggs
    """.trimMargin() + "\n"

    private val readme = """
        |# recipe-box
        |
        |A small site that keeps the family's recipes in one place.
        |
        |## Run it
        |
        |    ./gradlew run
    """.trimMargin() + "\n"

    private val tasks = """
        |# משימות לשבוע הזה
        |
        |- לתקן את שדה הגיל בטופס ההרשמה
        |- להוסיף בדיקה לשדה ריק
        |- לעדכן את קובץ ה-README
    """.trimMargin() + "\n"

    private val ageField = """
        |package signup
        |
        |/** The age the user typed, or null when the field is empty or not a number. */
        |fun parseAge(text: String): Int? = text.trim().toIntOrNull()
    """.trimMargin() + "\n"

    private val ageFieldTest = """
        |package signup
        |
        |import kotlin.test.Test
        |import kotlin.test.assertNull
        |
        |class AgeFieldTest {
        |    @Test
        |    fun anEmptyFieldIsNoAge() = assertNull(parseAge(""))
        |}
    """.trimMargin() + "\n"
}
