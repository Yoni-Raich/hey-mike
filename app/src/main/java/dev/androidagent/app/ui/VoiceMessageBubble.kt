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

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.androidagent.app.ui.theme.MikeColors
import dev.androidagent.app.ui.theme.MikeType
import dev.androidagent.core.RecordingShape
import dev.androidagent.core.VoiceNote
import dev.androidagent.core.VoiceNoteState
import dev.androidagent.core.VoiceNotes
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The shapes read so far, so a bubble that comes back into view is whole at once. They never change. */
private val shapes = ConcurrentHashMap<String, RecordingShape>()

/** What a bubble knows of its recording. [shape] is null when only the sound is there. */
private class RecordingFile(val there: Boolean, val shape: RecordingShape?)

private suspend fun readRecording(path: String): RecordingFile = withContext(Dispatchers.IO) {
    val recording = File(path)
    RecordingFile(recording.isFile, shapes[path] ?: VoiceNotes.shape(recording)?.also { shapes[path] = it })
}

/** A voice message that can be played: play, how it sounds, how long it is. */
@Composable
internal fun VoiceMessagePlayer(path: String, onLongPress: () -> Unit, modifier: Modifier = Modifier) {
    val player = LocalVoicePlayer.current
    val now by player.now.collectAsState()
    val mine by remember(path) { derivedStateOf { now?.takeIf { it.path == path } } }
    // Kept by path: a row that turns to another recording never shows the one before.
    var file by remember(path) { mutableStateOf(RecordingFile(true, shapes[path])) }
    LaunchedEffect(path) { file = readRecording(path) }
    val length = file.shape?.millis?.takeIf { it > 0 } ?: mine?.length ?: 0L
    val playing = mine?.playing == true
    val longPress by rememberUpdatedState(onLongPress)
    // Time runs left to right, also in a Hebrew app.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            VoiceRoundButton(
                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                when {
                    !file.there -> "This recording is not on this phone"
                    playing -> "Pause voice message"
                    else -> "Play voice message, ${videoLength(length)}"
                },
                enabled = file.there,
            ) { player.toggle(path) }
            val bars = remember(file.shape) { VoiceNotes.bars(file.shape?.levels.orEmpty()) }
            val part = mine?.part ?: 0f
            Canvas(
                Modifier.weight(1f).height(30.dp).clearAndSetSemantics {}.pointerInput(path, player) {
                    detectTapGestures(onLongPress = { longPress() }) { at -> player.seek(path, at.x / size.width) }
                },
            ) {
                val step = size.width / bars.size
                val width = (step * 0.58f).coerceAtMost(3.dp.toPx())
                bars.forEachIndexed { at, level ->
                    bar(at * step, width, level, if (part > 0f && at < part * bars.size) MikeColors.voice else MikeColors.text3)
                }
            }
            if (file.there) Text(
                videoLength(if (mine != null && mine!!.millis > 0) mine!!.millis else length),
                Modifier.clearAndSetSemantics {},
                style = MikeType.caption.copy(fontFeatureSettings = "tnum"), color = MikeColors.text2, maxLines = 1,
            )
        }
    }
}

/** Under a recording that is not in its chat yet: how far it is, or why it stopped and what to do. */
@Composable
internal fun VoiceNoteProgress(note: VoiceNote, controls: RecordingControls) {
    if (note.state == VoiceNoteState.FAILED) {
        Text(
            note.problem ?: "This voice message was not sent.",
            Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            style = MikeType.body, color = MikeColors.failed,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Action("Try again", MikeColors.primary) { controls.retry(note.id) }
            Action("Delete", MikeColors.text2) { controls.discard(note.id) }
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CircularProgressIndicator(Modifier.size(12.dp).clearAndSetSemantics {}, color = MikeColors.text2, strokeWidth = 1.5.dp)
        Text(if (note.state == VoiceNoteState.TRANSCRIBING) "Transcribing…" else "Sending…", style = MikeType.caption, color = MikeColors.text2)
        if (note.state != VoiceNoteState.SENDING) {
            Spacer(Modifier.weight(1f))
            Action("Delete", MikeColors.text2) { controls.discard(note.id) }
        }
    }
}

@Composable
private fun Action(label: String, color: Color, onClick: () -> Unit) =
    TextButton(onClick, Modifier.semantics { contentDescription = "$label voice message" }) { Text(label, style = MikeType.label, color = color) }
