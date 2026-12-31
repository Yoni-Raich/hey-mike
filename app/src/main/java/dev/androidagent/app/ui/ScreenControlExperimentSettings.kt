/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.androidagent.a11y.A11yServiceHandle
import dev.androidagent.app.AgentApplication
import dev.androidagent.app.GeminiVoiceStatus
import dev.androidagent.app.JevStatus
import dev.androidagent.app.ScreenBenchmarkReport
import dev.androidagent.app.ScreenControlExperiment
import dev.androidagent.voice.GeminiComputerUseClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Dev-only settings and live phone A/B lab for Experiment A (Fast Jev System-1 Pilot + Vision `box`)
 * and Experiment B (Skydive-style Gemini Live Screen Control).
 */
@Composable
internal fun ScreenControlExperimentSettings() {
    if (!ScreenControlExperiment.enabled) return
    val context = LocalContext.current
    val app = context.applicationContext as? AgentApplication ?: return
    val graph = app.graph
    val geminiStatus by graph.geminiVoice.status.collectAsState()
    val jevStatus by graph.jev.status.collectAsState()
    val a11yService by A11yServiceHandle.service.collectAsState()
    val scope = rememberCoroutineScope()

    var liveScreen by remember { mutableStateOf(ScreenControlExperiment.liveScreenControl(context)) }
    var highlights by remember { mutableStateOf(ScreenControlExperiment.visualHighlights(context)) }
    var jevVision by remember { mutableStateOf(ScreenControlExperiment.jevVisionBox(context)) }
    var geminiFallback by remember { mutableStateOf(ScreenControlExperiment.geminiVisualFallback(context)) }
    var grounderModel by remember { mutableStateOf(ScreenControlExperiment.geminiGrounderModel(context)) }

    var benchQuery by remember { mutableStateOf("Search") }
    var benchRunning by remember { mutableStateOf(false) }
    var benchReport by remember { mutableStateOf<ScreenBenchmarkReport?>(null) }
    var benchError by remember { mutableStateOf("") }

    Spacer(Modifier.height(12.dp))
    HorizontalDivider()
    SectionTitle("Fast screen control (dev experiment)")
    Text(
        "Experiment A+B: stream your screen at ~1 FPS + numbered Accessibility elements straight into " +
            "Gemini Live for instant voice-steered control, and run TypeSafe Jev (A11y + experimental vision box) " +
            "as a ~200ms System-1 pilot.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        "Readiness: Accessibility ${if (a11yService != null) "on" else "off"} · " +
            "Gemini key ${if (geminiStatus == GeminiVoiceStatus.ON || geminiStatus == GeminiVoiceStatus.OFF) "saved" else "missing"} · " +
            "Jev ${if (jevStatus == JevStatus.ON) "on" else "off"}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    ExperimentSwitchRow(
        title = "Live screen control in Gemini calls (Exp B)",
        detail = "Streams scaled JPEG frames + numbered UI targets into Gemini Live and enables direct fast screen taps/scrolls/marks during voice calls.",
        checked = liveScreen,
        onToggle = {
            liveScreen = it
            ScreenControlExperiment.setLiveScreenControl(context, it)
        },
    )
    ExperimentSwitchRow(
        title = "Visual tap & callout rings",
        detail = "Briefly draws a non-touchable pulse ring where Mike taps or highlights.",
        checked = highlights,
        onToggle = {
            highlights = it
            ScreenControlExperiment.setVisualHighlights(context, it)
        },
    )
    ExperimentSwitchRow(
        title = "Jev Vision box fallback (Exp A)",
        detail = "Lets Jev pilot send a scaled JPEG with TypeSafe-Danger-Zone-Images when Accessibility nodes are missing.",
        checked = jevVision,
        onToggle = {
            jevVision = it
            ScreenControlExperiment.setJevVisionBox(context, it)
        },
    )
    ExperimentSwitchRow(
        title = "Gemini Flash visual fallback",
        detail = "If a descriptive target is not in Accessibility, locate it on a 0..1000 grid with Gemini Flash.",
        checked = geminiFallback,
        onToggle = {
            geminiFallback = it
            ScreenControlExperiment.setGeminiVisualFallback(context, it)
        },
    )

    Text("Gemini visual grounder model", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
    GeminiComputerUseClient.MODELS.forEach { (id, label) ->
        Row(
            Modifier
                .fillMaxWidth()
                .selectable(selected = grounderModel == id, role = Role.RadioButton) {
                    grounderModel = id
                    ScreenControlExperiment.setGeminiGrounderModel(context, id)
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = grounderModel == id, onClick = null)
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
    }

    Spacer(Modifier.height(8.dp))
    Text("Phone A/B Benchmark (Jev A11y vs Jev box vs Gemini)", style = MaterialTheme.typography.titleSmall)
    Text(
        "Tap Run, then switch to any app during the 3-second countdown. Mike captures one screen and compares " +
            "latency and target hits side by side (flashes rings only, does not click).",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        value = benchQuery,
        onValueChange = { benchQuery = it },
        singleLine = true,
        label = { Text("Target element to find (e.g. Search, Settings, Like)") },
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        enabled = !benchRunning && benchQuery.isNotBlank() && a11yService != null,
        onClick = {
            benchRunning = true
            benchError = ""
            scope.launch {
                try {
                    benchReport = graph.screenBenchmark.run(benchQuery.trim(), countdownSec = 3)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    benchError = e.message ?: "Benchmark failed."
                } finally {
                    benchRunning = false
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(if (benchRunning) "Running 3s countdown & A/B…" else "Run 3s A/B test on live screen")
    }
    if (benchRunning) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (benchError.isNotEmpty()) {
        Text(benchError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    benchReport?.let { report ->
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Target: \"${report.query}\" · ${report.appPackage ?: "unknown"} (${report.a11yCount} nodes, ${report.frameKb} KB JPEG)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                )
                report.rows.forEach { row ->
                    val status = if (row.ok) "${row.totalMs}ms (obs ${row.observeMs} + api ${row.modelMs})" else "failed"
                    val detail = row.error ?: buildString {
                        append(row.targetText)
                        row.confidence?.let { append(" · ${(it * 100).toInt()}%") }
                    }
                    Column {
                        Text(
                            "${row.engine}: $status",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (row.ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                        )
                        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExperimentSwitchRow(
    title: String,
    detail: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onToggle)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
