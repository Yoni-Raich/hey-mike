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

package dev.androidagent.desktopapp.qa

import dev.androidagent.desktopapp.AppVersion
import dev.androidagent.desktopapp.update.ReleaseServer

/**
 * A release server on `127.0.0.1` with one release newer than [currentVersion]: a 1 MB `hey-mike-desktop-<version>.msi`
 * (not a real installer) and its `.sha256`. Nothing reaches the network. [latestUrl] is what the updater asks.
 */
class QaReleaseServer(currentVersion: AppVersion) : AutoCloseable {
    private val server = ReleaseServer()

    /** The version the server offers: the first three numbers of [currentVersion], the last one plus 1. */
    val version: String = newerThan(currentVersion.name)

    init {
        server.release(version, ReleaseServer.msiBytes(1_000_000), notes = "https://github.com/Yoni-Raich/hey-mike/releases")
    }

    val latestUrl: String = server.url("/latest")

    override fun close() = server.close()

    private companion object {
        fun newerThan(name: String): String {
            val match = Regex("""^(\d{1,9})\.(\d{1,9})\.(\d{1,9})""").find(name) ?: return "9.9.9"
            val (major, minor, patch) = match.destructured
            return "$major.$minor.${patch.toLong() + 1}"
        }
    }
}
