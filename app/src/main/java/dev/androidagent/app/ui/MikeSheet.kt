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

package dev.androidagent.app.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetDefaults
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** A keyboard that does not report its end must not keep the sheet away. */
private const val KEYBOARD_LEAVES_MS = 450L

/**
 * Every bottom sheet of the app. A sheet measures its way up from the space above the keyboard, so one
 * opened while the keyboard was up started in the middle of the screen and then slid down. The keyboard
 * leaves first; and because the field lets go of the focus, it does not jump back when the sheet closes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MikeSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    properties: ModalBottomSheetProperties = ModalBottomSheetDefaults.properties,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!keyboardHasLeft()) return
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        containerColor = containerColor,
        properties = properties,
        content = content,
    )
}

/**
 * For a pick inside [sheet]: the sheet goes the way it came, and then the pick is made, because it can
 * open the next sheet or leave the app. A second tap on the way down does nothing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun pickAfterClosing(sheet: SheetState, onClosed: () -> Unit): (() -> Unit) -> Unit {
    val scope = rememberCoroutineScope()
    val closed by rememberUpdatedState(onClosed)
    var picked by remember(sheet) { mutableStateOf(false) }
    return { pick ->
        if (!picked) {
            picked = true
            scope.launch {
                try {
                    sheet.hide()
                } catch (stopped: CancellationException) {
                    // A finger on the sheet ends the animation, not the pick. A screen that is gone ends both.
                    ensureActive()
                }
                closed()
                pick()
            }
        }
    }
}

/**
 * True once the keyboard is on its way out, and from then on, also when a field of the sheet brings it back.
 * The sheet's window takes a few frames to appear: asked for in the keyboard's last third, it rises right
 * behind the keyboard instead of after a pause.
 */
@Composable
private fun keyboardHasLeft(): Boolean {
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var left by remember { mutableStateOf(Snapshot.withoutReadObservation { ime.getBottom(density) } == 0) }
    if (!left) LaunchedEffect(Unit) {
        val start = ime.getBottom(density)
        focus.clearFocus()
        keyboard?.hide()
        withTimeoutOrNull(KEYBOARD_LEAVES_MS) { snapshotFlow { ime.getBottom(density) }.first { it <= start / 3 } }
        left = true
    }
    return left
}
