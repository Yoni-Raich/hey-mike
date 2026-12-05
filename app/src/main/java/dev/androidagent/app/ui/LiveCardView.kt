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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.androidagent.core.LiveAction
import dev.androidagent.core.LiveBlock
import dev.androidagent.core.LiveCard
import dev.androidagent.core.LiveFormat
import dev.androidagent.core.Tone
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/**
 * A live card inside Mike's answer. Its inputs live here, on the phone, and
 * every computed value, bar and chart is worked out again on each change,
 * with no model turn. [key] ties the state to one card in one message, so it
 * survives scrolling.
 */
@Composable
internal fun LiveCardView(card: LiveCard, key: String, modifier: Modifier = Modifier) {
    var inputs by rememberSaveable(key) { mutableStateOf(HashMap(card.initial)) }
    val env = remember(card, inputs) { card.evaluate(inputs) }
    fun set(id: String, value: Double) {
        inputs = HashMap(inputs).apply { put(id, value) }
    }
    val clipboard = LocalClipboardManager.current
    // Hebrew or Arabic in the card's words mirrors the whole card, as the reply does.
    val rtl = remember(card) { cardIsRtl(card) }
    val direction = if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (card.title.isNotEmpty() || card.subtitle.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (card.title.isNotEmpty()) {
                            Text(
                                card.title.uppercase(),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.semantics { heading() },
                            )
                        }
                        if (card.subtitle.isNotEmpty()) {
                            Text(card.subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                groups(card.blocks).forEach { group ->
                    when (val block = group.first()) {
                        is LiveBlock.Value -> if (block.hero) HeroValue(block, env) else ValueRows(group.filterIsInstance<LiveBlock.Value>(), env)
                        is LiveBlock.Input -> InputBlock(block, env[block.id] ?: block.start) { set(block.id, block.clamp(it)) }
                        is LiveBlock.Bar -> StackedBar(block, env)
                        is LiveBlock.Chart -> LiveChart(block, env)
                        is LiveBlock.Text -> Text(block.text, style = MaterialTheme.typography.bodyMedium, color = toneInk(block.tone))
                        LiveBlock.Divider -> HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
                if (card.actions.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        card.actions.forEach { action ->
                            TextButton(onClick = {
                                when (action.kind) {
                                    LiveAction.Kind.RESET -> inputs = HashMap(card.initial)
                                    LiveAction.Kind.COPY -> clipboard.setText(AnnotatedString(card.summary(env)))
                                }
                            }) {
                                Icon(
                                    if (action.kind == LiveAction.Kind.RESET) Icons.Outlined.RestartAlt else Icons.Outlined.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(action.label)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A card frame while its JSON still streams in. */
@Composable
internal fun LiveCardSkeleton(modifier: Modifier = Modifier) {
    val bone = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth().semantics { contentDescription = "Building a card" },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.width(120.dp).height(12.dp).clip(RoundedCornerShape(6.dp)).background(bone))
            Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(bone))
            Box(Modifier.fillMaxWidth(0.7f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(bone))
            Box(Modifier.width(160.dp).height(28.dp).clip(RoundedCornerShape(8.dp)).background(bone))
        }
    }
}

/** A card that could not be read: why, then its source as code. */
@Composable
internal fun BrokenLiveCard(reason: String, source: String, textColor: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Card could not be drawn: $reason", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
        MarkdownMessage("```json\n$source\n```", textColor)
    }
}

/** Runs of plain values become one list; every other block stands alone. */
private fun groups(blocks: List<LiveBlock>): List<List<LiveBlock>> = buildList {
    blocks.forEach { block ->
        val last = lastOrNull()?.firstOrNull()
        val joins = block is LiveBlock.Value && !block.hero && last is LiveBlock.Value && !last.hero
        if (joins) set(size - 1, last() + block) else add(listOf(block))
    }
}

private fun cardIsRtl(card: LiveCard): Boolean {
    val words = buildString {
        append(card.title); append(card.subtitle)
        card.blocks.forEach { block ->
            when (block) {
                is LiveBlock.Input -> append(block.label)
                is LiveBlock.Value -> append(block.label)
                is LiveBlock.Text -> append(block.text)
                is LiveBlock.Bar -> append(block.label)
                is LiveBlock.Chart -> append(block.label)
                LiveBlock.Divider -> Unit
            }
        }
    }
    val rtl = words.count { Character.getDirectionality(it).let { d -> d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC } }
    val ltr = words.count { Character.getDirectionality(it) == Character.DIRECTIONALITY_LEFT_TO_RIGHT }
    return rtl > 0 && rtl >= ltr / 3
}

@Composable
private fun toneInk(tone: Tone): Color = when (tone) {
    Tone.NEUTRAL -> MaterialTheme.colorScheme.onSurface
    Tone.GOOD -> LiveGood
    Tone.WARN -> LiveWarn
    Tone.BAD -> MaterialTheme.colorScheme.error
}

@Composable
private fun HeroValue(block: LiveBlock.Value, env: Map<String, Double>) {
    val shown = block.format.showIsolated(env[block.id] ?: Double.NaN)
    val ink = if (block.tone == Tone.NEUTRAL) MaterialTheme.colorScheme.onSurface else toneInk(block.tone)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(ink.copy(alpha = 0.10f))
            .padding(horizontal = 16.dp, vertical = 14.dp)
            // Read again by TalkBack whenever a control changes it.
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(block.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(shown, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold, color = ink)
        if (block.detail.isNotEmpty()) {
            Text(block.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ValueRows(values: List<LiveBlock.Value>, env: Map<String, Double>) {
    Column(Modifier.fillMaxWidth()) {
        values.forEachIndexed { index, value ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(value.label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (value.detail.isNotEmpty()) {
                        Text(value.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(
                    value.format.showIsolated(env[value.id] ?: Double.NaN),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = toneInk(value.tone),
                )
            }
        }
    }
}

@Composable
private fun InputBlock(block: LiveBlock.Input, value: Double, onChange: (Double) -> Unit) {
    when (block.kind) {
        LiveBlock.Input.Kind.SLIDER -> LiveSlider(block, value, onChange)
        LiveBlock.Input.Kind.STEPPER -> LiveStepper(block, value, onChange)
        LiveBlock.Input.Kind.NUMBER -> LiveNumber(block, value, onChange)
        LiveBlock.Input.Kind.CHOICE -> LiveChoice(block, value, onChange)
        LiveBlock.Input.Kind.TOGGLE -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(block.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(checked = value != 0.0, onCheckedChange = { onChange(if (it) 1.0 else 0.0) })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun LiveSlider(block: LiveBlock.Input, value: Double, onChange: (Double) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shown = block.format.showIsolated(value)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(block.label, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(shown, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = value.toFloat(),
            // Snapped as it moves, so the values under it never show a number off the track.
            onValueChange = { onChange(block.clamp(it.toDouble())) },
            valueRange = block.min.toFloat()..block.max.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = scheme.secondary,
                activeTrackColor = scheme.secondary,
                inactiveTrackColor = scheme.outlineVariant,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
            modifier = Modifier.semantics { contentDescription = block.label; stateDescription = block.format.show(value) },
        )
        Row {
            Text(block.format.showIsolated(block.min), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(block.format.showIsolated(block.max), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
        if (block.presets.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                block.presets.forEach { preset ->
                    FilterChip(
                        selected = abs(preset - value) < block.step * 1e-6,
                        onClick = { onChange(preset) },
                        label = { Text(block.format.showIsolated(preset)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = scheme.secondary.copy(alpha = 0.18f),
                            selectedLabelColor = scheme.onSurface,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveStepper(block: LiveBlock.Input, value: Double, onChange: (Double) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(block.label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        FilledTonalIconButton(onClick = { onChange(value - block.step) }, enabled = value > block.min) {
            Icon(Icons.Outlined.Remove, contentDescription = "Less ${block.label}")
        }
        Text(
            block.format.showIsolated(value),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 56.dp).semantics { contentDescription = "${block.label} ${block.format.show(value)}"; liveRegion = LiveRegionMode.Polite },
        )
        FilledTonalIconButton(onClick = { onChange(value + block.step) }, enabled = value < block.max) {
            Icon(Icons.Outlined.Add, contentDescription = "More ${block.label}")
        }
    }
}

@Composable
private fun LiveNumber(block: LiveBlock.Input, value: Double, onChange: (Double) -> Unit) {
    // What the user typed, kept as typed; the card only takes it when it is a number.
    var text by remember(block.id) { mutableStateOf(LiveFormat(decimals = block.format.decimals).show(value).replace(",", "")) }
    val typed = text.replace(",", "").trim().toDoubleOrNull()
    // A Reset moves the value from outside the field; show it there too.
    LaunchedEffect(value) {
        val now = text.replace(",", "").trim().toDoubleOrNull()
        if (now == null || block.clamp(now) != value) text = LiveFormat(decimals = block.format.decimals).show(value).replace(",", "")
    }
    OutlinedTextField(
        value = text,
        onValueChange = { new ->
            text = new
            new.replace(",", "").trim().toDoubleOrNull()?.let { onChange(it) }
        },
        label = { Text(block.label) },
        prefix = block.format.prefix.takeIf { it.isNotEmpty() }?.let { { Text(it) } },
        suffix = block.format.suffix.takeIf { it.isNotEmpty() }?.let { { Text(it) } },
        isError = typed == null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveChoice(block: LiveBlock.Input, value: Double, onChange: (Double) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(block.label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            block.options.forEach { option ->
                FilterChip(
                    selected = option.value == value,
                    onClick = { onChange(option.value) },
                    label = { Text(option.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f),
                        selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                    ),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StackedBar(block: LiveBlock.Bar, env: Map<String, Double>) {
    val parts = block.segments.map { it.label to it.expr.eval(env).takeIf { v -> v.isFinite() && v > 0 } }
    val total = parts.sumOf { it.second ?: 0.0 }
    val words = parts.joinToString(", ") { (label, v) ->
        "$label ${block.format.show(v ?: 0.0)}" + if (total > 0) " (${Math.round((v ?: 0.0) / total * 100)}%)" else ""
    }
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = block.label.ifEmpty { "Split" } + ": " + words },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (block.label.isNotEmpty()) Text(block.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).background(MaterialTheme.colorScheme.outlineVariant)) {
            if (total > 0) {
                parts.forEachIndexed { index, (_, v) ->
                    val share = ((v ?: 0.0) / total).toFloat()
                    if (share > 0f) Box(Modifier.weight(share).height(14.dp).background(LivePalette[index % LivePalette.size]))
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            parts.forEachIndexed { index, (label, v) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(LivePalette[index % LivePalette.size]))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "$label ${block.format.showIsolated(v ?: 0.0)}" + if (total > 0) " · ${Math.round((v ?: 0.0) / total * 100)}%" else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveChart(block: LiveBlock.Chart, env: Map<String, Double>) {
    val xs = remember(block, env) { block.xs(env) }
    val series = remember(block, env, xs) { block.points(env, xs) }
    val finite = series.flatten().filter { it.isFinite() }
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    if (xs.size < 2 || finite.isEmpty()) {
        Text("No data for this range.", style = MaterialTheme.typography.bodySmall, color = ink)
        return
    }
    val low = minOf(0.0, finite.min())
    val high = niceCeil(maxOf(finite.max(), low + 1e-9))
    val ticks = listOf(low, low + (high - low) / 2, high)
    val marker = block.marker?.eval(env)?.takeIf { it.isFinite() && it >= xs.first() && it <= xs.last() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val about = (block.label.ifEmpty { "Chart" }) + ", " + block.series.mapIndexed { i, s ->
        val ys = series[i]
        (s.label.ifEmpty { "value" }) + " from " + block.format.show(ys.first()) + " at " + block.xFormat.show(xs.first()) +
            " to " + block.format.show(ys.last()) + " at " + block.xFormat.show(xs.last())
    }.joinToString("; ")
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = about }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (block.label.isNotEmpty()) Text(block.label, style = MaterialTheme.typography.labelLarge, color = ink)
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.height(160.dp).padding(end = 6.dp), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.End) {
                ticks.reversed().forEach { Text(compact(block.format, it), style = MaterialTheme.typography.labelSmall, color = ink) }
            }
            Canvas(Modifier.weight(1f).height(160.dp)) {
                val w = size.width
                val h = size.height
                fun px(index: Int): Float {
                    val f = index.toFloat() / (xs.size - 1)
                    return if (rtl) w * (1 - f) else w * f
                }
                fun pxAt(x: Double): Float {
                    val f = ((x - xs.first()) / (xs.last() - xs.first())).toFloat()
                    return if (rtl) w * (1 - f) else w * f
                }
                fun py(y: Double): Float = (h - (y - low) / (high - low) * h).toFloat()
                ticks.forEach { t -> drawLine(grid, Offset(0f, py(t)), Offset(w, py(t)), strokeWidth = 1.dp.toPx()) }
                series.forEachIndexed { s, ys ->
                    val color = LivePalette[s % LivePalette.size]
                    when (block.kind) {
                        LiveBlock.Chart.Kind.BAR -> {
                            val slot = w / xs.size
                            val bw = (slot / series.size) * 0.7f
                            ys.forEachIndexed { i, y ->
                                if (!y.isFinite()) return@forEachIndexed
                                val center = if (rtl) w - (i + 0.5f) * slot else (i + 0.5f) * slot
                                val left = center - slot * 0.35f + s * bw
                                val top = minOf(py(y), py(0.0))
                                drawRoundRect(
                                    color, topLeft = Offset(left, top), size = Size(bw, abs(py(y) - py(0.0))),
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()),
                                )
                            }
                        }
                        else -> {
                            val line = Path()
                            var started = false
                            ys.forEachIndexed { i, y ->
                                if (!y.isFinite()) return@forEachIndexed
                                if (!started) { line.moveTo(px(i), py(y)); started = true } else line.lineTo(px(i), py(y))
                            }
                            if (block.kind == LiveBlock.Chart.Kind.AREA && started) {
                                val area = Path().apply {
                                    addPath(line)
                                    lineTo(px(ys.indexOfLast { it.isFinite() }), py(low))
                                    lineTo(px(ys.indexOfFirst { it.isFinite() }), py(low))
                                    close()
                                }
                                drawPath(area, color.copy(alpha = 0.22f))
                            }
                            drawPath(line, color, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
                        }
                    }
                }
                marker?.let { m ->
                    val x = pxAt(m)
                    drawLine(ink, Offset(x, 0f), Offset(x, h), strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 40.dp)) {
            Text(block.xFormat.showIsolated(xs.first()), style = MaterialTheme.typography.labelSmall, color = ink, modifier = Modifier.weight(1f))
            Text(block.xFormat.showIsolated(xs[xs.size / 2]), style = MaterialTheme.typography.labelSmall, color = ink, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            Text(block.xFormat.showIsolated(xs.last()), style = MaterialTheme.typography.labelSmall, color = ink, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
        }
        if (series.size > 1) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                block.series.forEachIndexed { index, s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(LivePalette[index % LivePalette.size]))
                        Spacer(Modifier.width(6.dp))
                        Text(s.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

/** An axis top a little above [value]: 1, 1.5, 2, 2.5, 3, 4, 5, 6 or 8 times a power of ten. */
private fun niceCeil(value: Double): Double {
    if (value <= 0) return 1.0
    val power = 10.0.pow(floor(log10(value)))
    val f = value / power
    val nice = listOf(1.0, 1.5, 2.0, 2.5, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0).first { it >= f - 1e-9 }
    return nice * power
}

/** An axis label: 1.2M, 450K, 12. */
private fun compact(format: LiveFormat, value: Double): String {
    val a = abs(value)
    val (scaled, unit) = when {
        a >= 1e9 -> value / 1e9 to "B"
        a >= 1e6 -> value / 1e6 to "M"
        a >= 1e4 -> value / 1e3 to "K"
        else -> value to ""
    }
    val digits = if (abs(scaled - Math.round(scaled)) < 0.05) Math.round(scaled).toString() else String.format(java.util.Locale.ROOT, "%.1f", scaled)
    return LiveFormat.isolate(format.prefix + digits + unit + format.suffix)
}

// Chart and bar colors: tell apart on the dark chat and for common color blindness (blue, orange, teal, pink, yellow, violet).
private val LivePalette = listOf(
    Color(0xFF5B9BFF), Color(0xFFF59E3B), Color(0xFF3CC8B4), Color(0xFFE86FA0), Color(0xFFE5C64A), Color(0xFFA58BFA),
)
private val LiveGood = Color(0xFF4ADE80)
private val LiveWarn = Color(0xFFF5B83B)
