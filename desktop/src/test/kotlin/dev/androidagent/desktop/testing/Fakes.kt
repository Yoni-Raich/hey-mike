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

package dev.androidagent.desktop.testing

import dev.androidagent.desktop.env.AppControl
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.env.Notification
import dev.androidagent.desktop.env.Notifier
import dev.androidagent.desktop.env.ClipboardKind
import dev.androidagent.desktop.env.Platform
import dev.androidagent.desktop.env.SystemLook
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.env.UiPrefsStore
import dev.androidagent.desktop.env.isOpenableLink
import dev.androidagent.node.Engine
import dev.androidagent.problems.ProblemEntry
import java.io.File
import java.nio.file.Files
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A [Platform] that opens nothing: it answers the pickers with what a test put in [folder] and
 * [files], and records what the app asked for. [openLink] follows the real rule: only http and
 * https links are recorded in [opened] and answer true.
 */
class FakePlatform(
    @Volatile var folder: String? = null,
    @Volatile var files: List<String> = emptyList(),
    /** What [clipboardText] gives. */
    @Volatile var clipboard: String? = null,
    /** The files and the picture on the clipboard. */
    @Volatile var copiedFiles: List<String> = emptyList(),
    @Volatile var copiedPicture: ByteArray? = null,
) : Platform {
    override fun clipboardText(): String? = clipboard

    override fun clipboardKind(): ClipboardKind = when {
        copiedFiles.isNotEmpty() -> ClipboardKind.FILES
        !clipboard.isNullOrEmpty() -> ClipboardKind.TEXT
        copiedPicture != null -> ClipboardKind.PICTURE
        else -> ClipboardKind.NONE
    }

    override suspend fun clipboardFiles(): List<String> = copiedFiles

    override suspend fun clipboardPicture(): ByteArray? = copiedPicture

    val folderStarts = mutableListOf<String?>()
    val shown = mutableListOf<String>()
    val opened = mutableListOf<String>()
    val copied = mutableListOf<String>()
    var filePicks = 0
        private set

    override suspend fun pickFolder(start: String?): String? = synchronized(this) {
        folderStarts += start
        folder
    }

    override suspend fun pickFiles(): List<String> = synchronized(this) {
        filePicks++
        files
    }

    @Synchronized
    override fun showInFolder(path: String) {
        shown += path
    }

    @Synchronized
    override fun openLink(url: String): Boolean {
        if (!isOpenableLink(url)) return false
        opened += url
        return true
    }

    @Synchronized
    override fun copyText(text: String) {
        copied += text
    }
}

/** A [SystemLook] a test sets: dark, text scale 1, motion on, English, unless given. */
class FakeSystemLook(
    dark: Boolean = true,
    textScale: Float = 1f,
    reducedMotion: Boolean = false,
) : SystemLook {
    override val dark = MutableStateFlow(dark)
    override val textScale = MutableStateFlow(textScale)
    override val reducedMotion = MutableStateFlow(reducedMotion)
}

/** A [Notifier] that keeps what it was asked to show, and the chats it was asked to clear. */
class RecordingNotifier : Notifier {
    val shown = mutableListOf<Notification>()
    val cleared = mutableListOf<String>()

    @Synchronized
    override fun show(note: Notification) {
        shown += note
    }

    @Synchronized
    override fun clear(chatId: String) {
        cleared += chatId
    }
}

/**
 * An [AppControl] that records what the UI asked of it. [logsFolder], the diagnostics answer and which engines
 * can sign in in a terminal (and whether opening one works) are set by the test.
 */
class RecordingAppControl(
    @Volatile override var logsFolder: String? = null,
    @Volatile var diagnostics: String? = null,
    @Volatile var terminalEngines: Set<Engine> = emptySet(),
    @Volatile var terminalOpens: Boolean = true,
    @Volatile var problemEntries: List<ProblemEntry> = emptyList(),
) : AppControl {
    override fun problems(): List<ProblemEntry> = problemEntries
    override fun problemReport(): String = "report of ${problemEntries.size}"
    override fun clearProblems() { problemEntries = emptyList() }

    @Volatile
    var quits = 0
        private set
    @Volatile
    var logsOpened = 0
        private set
    @Volatile
    var diagnosticsWritten = 0
        private set
    val terminalsOpened: MutableList<Engine> = java.util.Collections.synchronizedList(mutableListOf())

    @Synchronized
    override fun quit() {
        quits++
    }

    @Synchronized
    override fun openLogsFolder() {
        logsOpened++
    }

    override suspend fun writeDiagnostics(): String? {
        synchronized(this) { diagnosticsWritten++ }
        return diagnostics
    }

    override fun canSignInInTerminal(engine: Engine): Boolean = engine in terminalEngines

    override fun signInInTerminal(engine: Engine): Boolean {
        if (engine !in terminalEngines) return false
        terminalsOpened += engine
        return terminalOpens
    }
}

/** A [UiPrefsStore] in memory. [saves] counts the saves. */
class MemoryPrefsStore(@Volatile var prefs: UiPrefs = UiPrefs()) : UiPrefsStore {
    @Volatile
    var saves = 0
        private set

    override fun load(): UiPrefs = prefs

    @Synchronized
    override fun save(prefs: UiPrefs) {
        this.prefs = prefs
        saves++
    }
}

/**
 * An [AppEnvironment] for a test: fixed time (2026-12-08 12:00 UTC) in Jerusalem, ids that are
 * UUIDs counting from 1 (`00000000-0000-0000-0000-000000000001`), the fakes, and a temporary folder.
 */
fun testEnvironment(
    clock: () -> Long = { TEST_NOW },
    zone: ZoneId = ZoneId.of("Asia/Jerusalem"),
    newId: () -> String = countingIds(),
    platform: Platform = FakePlatform(),
    look: SystemLook = FakeSystemLook(),
    notifier: Notifier = RecordingNotifier(),
    prefs: UiPrefsStore = MemoryPrefsStore(),
    tempDir: File = Files.createTempDirectory("mike-desktop-test").toFile().also { it.deleteOnExit() },
    control: AppControl = AppControl.None,
): AppEnvironment = AppEnvironment(
    clock = clock, zone = zone, newId = newId,
    platform = platform, look = look, notifier = notifier, prefs = prefs, tempDir = tempDir, control = control,
)

/** 2026-12-08 12:00 UTC. */
const val TEST_NOW = 1_796_731_200_000L

/** Ids that are UUIDs counting from 1, so a test can name them. */
fun countingIds(): () -> String {
    val next = AtomicLong()
    return { UUID(0, next.incrementAndGet()).toString() }
}
