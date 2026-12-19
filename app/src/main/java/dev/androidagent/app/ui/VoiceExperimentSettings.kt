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

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.androidagent.app.VoiceExperiment

/**
 * Experiment (exp/gpt-live-1-2), dev builds only: the realtime voice model and
 * the camera offer. Each call writes what the service did into the chat.
 */
@Composable
internal fun VoiceExperimentSettings() {
    if (!VoiceExperiment.enabled) return
    val context = LocalContext.current
    var model by remember { mutableStateOf(VoiceExperiment.model(context).orEmpty()) }
    var camera by remember { mutableStateOf(VoiceExperiment.camera(context)) }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        camera = granted
        VoiceExperiment.setCamera(context, granted)
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Voice experiment (dev)", style = MaterialTheme.typography.titleSmall)
        Text(
            "Ask the voice service for a newer model and share the back camera. " +
                "If a call does not start, Mike tries the Codex default, then audio only. " +
                "Each call writes the result into the chat.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        VoiceExperiment.models.forEach { (id, label) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = model == id, role = Role.RadioButton) {
                        model = id
                        VoiceExperiment.setModel(context, id)
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = model == id, onClick = null)
                Text(label, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(value = camera, role = Role.Switch) { on ->
                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                        PackageManager.PERMISSION_GRANTED
                    if (on && !granted) {
                        askCamera.launch(Manifest.permission.CAMERA)
                    } else {
                        camera = on
                        VoiceExperiment.setCamera(context, on)
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Share the camera in voice", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Back camera, 640×480. Works only while Mike is on screen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = camera, onCheckedChange = null)
        }
    }
}
