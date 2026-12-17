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


package dev.androidagent.desktop.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.SignIn

private const val DEVICE_PAGE = "https://auth.openai.com/codex/device"

// Never encode a device code, a token or an arbitrary URL from a node.
internal fun codexDevicePage(signIn: SignIn.InProgress): String? = when {
    signIn.needsPastedCode -> null
    signIn.loginUrl?.removeSuffix("/") == DEVICE_PAGE -> DEVICE_PAGE
    signIn.loginUrl.isNullOrBlank() && !signIn.userCode.isNullOrBlank() -> DEVICE_PAGE
    else -> null
}

@Composable
internal fun PhoneSignIn(url: String) {
    require(url == DEVICE_PAGE)
    val colors = LocalMikeColors.current
    val matrix = remember(url) { QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 0, 0) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SelectionContainer { Text(url, style = MikeType.caption, color = colors.text2) }
        Text("Scan with your phone and enter the code above. Confirm the account for this PC.",
            style = MikeType.caption, color = colors.text2)
        Canvas(Modifier.size(152.dp).testTag("codex:qr")) {
            drawRect(Color.White)
            val step = (size.minDimension / matrix.width).toInt().coerceAtLeast(1).toFloat()
            val pad = ((size.width - step * matrix.width) / 2).toInt().toFloat()
            for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
                if (matrix[x, y]) drawRect(Color.Black, Offset(pad + x * step, pad + y * step), Size(step, step))
            }
        }
    }
}
