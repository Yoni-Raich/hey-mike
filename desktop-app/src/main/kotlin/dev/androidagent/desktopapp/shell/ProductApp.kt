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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import dev.androidagent.desktopapp.AppVersion
import dev.androidagent.desktopapp.LaunchArgs
import org.jetbrains.skia.Image

/** The app. A stub until task E11: one window titled "Mike <version>" with the Mike icon. */
object ProductApp {
    fun run(args: LaunchArgs) {
        val title = "Mike ${AppVersion.current().name}"
        val icon = ProductApp::class.java.classLoader.getResourceAsStream("icons/mike-256.png")
            ?.use { BitmapPainter(Image.makeFromEncoded(it.readAllBytes()).toComposeImageBitmap()) }
        application {
            Window(onCloseRequest = ::exitApplication, title = title, icon = icon) {
                Box(Modifier.fillMaxSize().background(Color(0xFF141413)), contentAlignment = Alignment.Center) {
                    Text(title, color = Color(0xFFF2F2F2))
                }
            }
        }
    }
}
