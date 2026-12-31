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

import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.androidagent.app.AgentApplication
import dev.androidagent.app.panels.PanelOpenActivity
import dev.androidagent.app.ui.theme.MikeShapes
import dev.androidagent.app.ui.theme.MikeType
import dev.androidagent.core.PanelActionState
import dev.androidagent.core.PanelBind
import dev.androidagent.core.PanelBlock
import dev.androidagent.core.PanelEffect
import dev.androidagent.core.PanelFace
import dev.androidagent.core.PanelHost
import dev.androidagent.core.PanelOp
import dev.androidagent.core.PanelSurface
import dev.androidagent.core.Tone
import dev.androidagent.uilogic.expiredReceiptRtl
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The live cards of one chat: what Mike put there with `show_ui`, surface
 * chat and a lifetime. They read their own values and run their own taps, so
 * nothing here waits for Mike or starts a turn.
 */
@Composable
internal fun LivePanelCards(sessionId: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val host = remember(context) { (context.applicationContext as? AgentApplication)?.graph?.panels } ?: return
    val panels by host.panels.collectAsState()
    val mine = panels.filter { it.sessionId == sessionId && it.placement?.surface == PanelSurface.CHAT }
    if (mine.isEmpty()) return
    val live by host.live.collectAsState()
    val states by host.states.collectAsState()
    val faces = PanelFace.on(PanelSurface.CHAT, mine, live, states)
    if (faces.isEmpty()) return
    val scope = rememberCoroutineScope()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        faces.forEach { face ->
            androidx.compose.runtime.key(face.id) {
                LifecycleResumeEffect(face.id) {
                    ShownCards.add(host, face.id)
                    onPauseOrDispose { ShownCards.remove(host, face.id) }
                }
                LivePanelCard(
                    face = face,
                    actions = host.get(face.id)?.panel?.actions.orEmpty(),
                    states = live[face.id]?.actions.orEmpty(),
                    startOpen = faces.size == 1,
                    onRun = { action, on -> runTap(context, host, face.id, action, on) },
                    onOp = { op -> host.edit(face.id, op) },
                    onClose = {
                        scope.launch {
                            // One the user approved to keep waits in Saved panels; a passing one goes.
                            if (host.get(face.id)?.panel?.needsApproval == true) host.setHidden(face.id, true) else host.remove(face.id)
                        }
                    },
                )
            }
        }
    }
}

private fun runTap(context: Context, host: PanelHost, panelId: String, action: PanelBlock.Action, on: Boolean) {
    if (action.effect is PanelEffect.Open) {
        runCatching { context.startActivity(PanelOpenActivity.intent(context, panelId, action.id)) }
    } else {
        host.runAction(panelId, action.id, if (action.switch) on else null)
    }
}

/** The chat and voice mode may both hold a card for a moment while one replaces the other. Main thread only. */
private object ShownCards {
    private val counts = mutableMapOf<String, Int>()

    fun add(host: PanelHost, id: String) {
        counts[id] = (counts[id] ?: 0) + 1
        host.setShown(id, true)
    }

    fun remove(host: PanelHost, id: String) {
        val left = (counts[id] ?: 1) - 1
        if (left > 0) counts[id] = left else {
            counts.remove(id)
            host.setShown(id, false)
        }
    }
}

/** One live card. Closed to its first line while the keyboard is up, so the chat keeps its room. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LivePanelCard(
    face: PanelFace,
    actions: List<PanelBlock.Action>,
    states: Map<String, PanelActionState>,
    startOpen: Boolean = true,
    onRun: (PanelBlock.Action, Boolean) -> Unit = { _, _ -> },
    onOp: (PanelOp) -> Unit = {},
    onClose: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    var open by rememberSaveable(face.id) { mutableStateOf(startOpen) }
    val expanded = open && !WindowInsets.isImeVisible
    val motion = animationsEnabled()
    // Hebrew or Arabic in the title mirrors the whole card, as a reply's own card does.
    val direction = if (expiredReceiptRtl(face.title)) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides direction) { Surface(
        shape = MikeShapes.sheet,
        color = scheme.surface,
        contentColor = scheme.onSurface,
        shadowElevation = 4.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(if (motion) Modifier.animateContentSize() else Modifier) {
            Row(
                Modifier.fillMaxWidth()
                    .clickable(onClickLabel = if (open) "Fold" else "Unfold", role = Role.Button) { open = !open }
                    .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text(face.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when {
                            face.stale -> "Not up to date"
                            face.updatedAtMs != null -> "Live · updated ${PanelBind.hour(face.updatedAtMs!!, ZoneId.systemDefault())}"
                            else -> "Live"
                        },
                        style = MikeType.labelSm,
                        color = if (face.stale) Tone.WARN.ink() else scheme.secondary,
                    )
                }
                if (!expanded) Headline(face)
                Icon(
                    if (open) PulseIcons.ExpandMore else PulseIcons.ExpandLess, contentDescription = null,
                    tint = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp).size(20.dp),
                )
                IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                    Icon(PulseIcons.Close, contentDescription = "Close ${face.title}", tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
            }
            if (expanded) Column(
                Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                segments(face.rows).forEach { rows ->
                    when (val row = rows.first()) {
                        is PanelFace.Row.Tile -> {
                            val shown = rows.mapNotNull { tile -> actions.firstOrNull { it.id == (tile as PanelFace.Row.Tile).actionId } }
                            PanelActionGrid(shown, states, onRun)
                        }
                        is PanelFace.Row.Reading, is PanelFace.Row.Clock -> Readings(rows, onOp)
                        is PanelFace.Row.Note -> Text(row.text, style = MaterialTheme.typography.bodyMedium, color = row.tone.ink())
                        is PanelFace.Row.Checks -> Checks(row, onOp)
                        is PanelFace.Row.Count -> Count(row, onOp)
                        is PanelFace.Row.Bar -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (row.label.isNotBlank()) Text(row.label, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                            LinearProgressIndicator(progress = { row.fraction }, modifier = Modifier.fillMaxWidth())
                        }
                        // The parser keeps sliders and notes off a chat card.
                        is PanelFace.Row.Track, is PanelFace.Row.Memo -> Unit
                    }
                }
            }
        }
    } }
}

/** Rows that belong in one box: readings and times together, tiles together. */
private fun segments(rows: List<PanelFace.Row>): List<List<PanelFace.Row>> = buildList {
    fun kind(row: PanelFace.Row) = when (row) {
        is PanelFace.Row.Tile -> 1
        is PanelFace.Row.Reading, is PanelFace.Row.Clock -> 2
        else -> 0
    }
    rows.forEach { row ->
        if (kind(row) != 0 && lastOrNull()?.first()?.let(::kind) == kind(row)) set(size - 1, last() + row) else add(listOf(row))
    }
}

/** The one value worth seeing on a folded card: the first time running down, else the first reading. */
@Composable
private fun Headline(face: PanelFace) {
    val clock = face.rows.firstNotNullOfOrNull { row -> (row as? PanelFace.Row.Clock)?.takeIf { it.running } }
    val text = clock?.let { left(it.endsAtMs!!) } ?: (face.rows.firstOrNull { it is PanelFace.Row.Reading } as? PanelFace.Row.Reading)?.value ?: return
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium, maxLines = 1)
}

/** What is left until [endsAt], redrawn each second only here: m:ss within the hour, the hour itself before that. */
@Composable
private fun left(endsAt: Long): String {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(endsAt) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000 - now % 1_000)
        }
    }
    val left = endsAt - now
    return when {
        left <= 0 -> "Now"
        left < 3_600_000 -> PanelBind.clock(left)
        else -> PanelBind.hour(endsAt, ZoneId.systemDefault())
    }
}

@Composable
private fun Readings(rows: List<PanelFace.Row>, onOp: (PanelOp) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(MikeShapes.large).background(panelInsetColor())) {
        rows.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(color = panelTileColor(), modifier = Modifier.padding(horizontal = 16.dp))
            val clock = row as? PanelFace.Row.Clock
            val reading = row as? PanelFace.Row.Reading
            val value = when {
                reading != null -> reading.value.ifBlank { "—" }
                clock!!.running -> left(clock.endsAtMs!!)
                clock.done -> "Done"
                else -> PanelBind.clock(clock.leftMs)
            }
            // A sentence, such as what to do next, gets the whole width under its label.
            if (reading != null && value.length > LONG_VALUE) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(reading.label, style = MikeType.labelSm, color = scheme.onSurfaceVariant)
                    Text(value, style = MaterialTheme.typography.bodyLarge, color = reading.tone.ink())
                }
                return@forEachIndexed
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    reading?.label ?: clock!!.label, style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    value,
                    style = if (clock != null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium, color = reading?.tone?.ink() ?: scheme.onSurface,
                )
                if (clock?.own == true) TextButton(onClick = {
                    onOp(PanelOp(if (clock.running) "pause" else if (clock.done) "reset" else "start", clock.blockId))
                }) { Text(if (clock.running) "Pause" else if (clock.done) "Again" else "Start") }
            }
        }
    }
}

@Composable
private fun Checks(row: PanelFace.Row.Checks, onOp: (PanelOp) -> Unit) {
    Column {
        if (row.label.isNotBlank()) Text(row.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        row.items.forEach { item ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(item.checked, role = Role.Checkbox) {
                    onOp(PanelOp(if (it) "check" else "uncheck", row.blockId, item = item.id))
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = item.checked, onCheckedChange = null)
                Spacer(Modifier.width(12.dp))
                Text(item.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Count(row: PanelFace.Row.Count, onOp: (PanelOp) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(row.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        TextButton(
            onClick = { onOp(PanelOp("dec", row.blockId)) }, enabled = row.count > row.min,
            modifier = Modifier.semantics { contentDescription = "${row.label} down" },
        ) { Text("−") }
        Text(row.goal?.let { "${row.count} of $it" } ?: "${row.count}", style = MaterialTheme.typography.titleMedium)
        TextButton(
            onClick = { onOp(PanelOp("inc", row.blockId)) }, enabled = row.count < row.max,
            modifier = Modifier.semantics { contentDescription = "${row.label} up" },
        ) { Text("+") }
    }
}

private const val LONG_VALUE = 22
