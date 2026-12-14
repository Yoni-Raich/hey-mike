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
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.env.Notifier
import dev.androidagent.desktop.env.Platform
import dev.androidagent.desktop.env.SystemLook
import dev.androidagent.desktop.env.UiPrefsStore
import java.io.File
import java.time.ZoneId
import java.util.UUID

/**
 * The one place `:desktop-app` builds an [AppEnvironment], so a change of its parameters touches one line here. The
 * clock, the zone and the ids are the system's unless a test gives its own.
 */
object WindowsEnvironment {
    fun create(
        platform: Platform,
        look: SystemLook,
        notifier: Notifier,
        prefs: UiPrefsStore,
        tempDir: File,
        control: AppControl = AppControl.None,
        clock: () -> Long = System::currentTimeMillis,
        zone: ZoneId = ZoneId.systemDefault(),
        newId: () -> String = { UUID.randomUUID().toString() },
    ): AppEnvironment = AppEnvironment(
        clock = clock,
        zone = zone,
        newId = newId,
        platform = platform,
        look = look,
        notifier = notifier,
        prefs = prefs,
        tempDir = tempDir,
        control = control,
    )
}
