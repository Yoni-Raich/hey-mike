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

package dev.androidagent.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * A live card: an interactive calculator Mike writes inside his answer, as a
 * fenced `mike-card` block of JSON. The app draws it in the message, and its
 * values are computed on the phone each time the user moves a control, with
 * no model turn.
 *
 * Text in a message is not gated the way a tool call is: the model may echo
 * it from a web page or a file. So a card only computes and shows. It has no
 * tool call, no device action, no link and no message to Mike; its only
 * effects are Reset and Copy.
 */
data class LiveCard(
    val title: String,
    val subtitle: String,
    val blocks: List<LiveBlock>,
    val actions: List<LiveAction>,
    /** Computed values in an order where each comes after what it reads. */
    private val order: List<LiveBlock.Value>,
) {
    val inputs: List<LiveBlock.Input> get() = blocks.filterIsInstance<LiveBlock.Input>()

    /** Each input at its start. */
    val initial: Map<String, Double> get() = inputs.associate { it.id to it.start }

    /**
     * Every input and computed value for [inputs]: an input missing from
     * [inputs] is at its start, and each is brought back inside its range.
     */
    fun evaluate(inputs: Map<String, Double> = emptyMap()): Map<String, Double> {
        val env = LinkedHashMap<String, Double>()
        this.inputs.forEach { input -> env[input.id] = input.clamp(inputs[input.id] ?: input.start) }
        order.forEach { value -> env[value.id] = value.expr.eval(env) }
        return env
    }

    /** The card as plain lines, for Copy and for the message's text: "Tip: ₪40.80". */
    fun summary(env: Map<String, Double>): String = buildList {
        add(title)
        if (subtitle.isNotEmpty()) add(subtitle)
        blocks.forEach { block ->
            when (block) {
                is LiveBlock.Input -> add("${block.label}: ${block.show(env[block.id] ?: block.start)}")
                is LiveBlock.Value -> add("${block.label}: ${block.format.show(env[block.id] ?: Double.NaN)}")
                is LiveBlock.Bar -> add(block.label.ifEmpty { "Split" } + ": " +
                    block.segments.joinToString(", ") { "${it.label} ${block.format.show(it.expr.eval(env))}" })
                is LiveBlock.Text, is LiveBlock.Chart, LiveBlock.Divider -> Unit
            }
        }
    }.joinToString("\n")

    companion object {
        /** The fence's info string. */
        const val FENCE = "mike-card"
        const val MAX_JSON = 12_000
        const val MAX_BLOCKS = 24
        const val MAX_ACTIONS = 3
        const val MAX_TEXT = 600
        const val MAX_LABEL = 80
        const val MAX_AFFIX = 8
        const val MAX_OPTIONS = 12
        const val MAX_PRESETS = 8
        const val MAX_SEGMENTS = 6
        const val MAX_POINTS = 400
        const val MAX_STEPS = 2_000
        const val MAX_NUMBER = 1e12
        const val MAX_DECIMALS = 6
        private val ID = Regex("[A-Za-z][A-Za-z0-9_]{0,31}")
        private val JSON = Json { isLenient = false }

        /** The card in [text], or a reason it cannot be drawn. */
        fun parse(text: String): Result<LiveCard> = runCatching {
            require(text.length <= MAX_JSON) { "a card is longer than $MAX_JSON characters" }
            val root = JSON.parseToJsonElement(text) as? JsonObject ?: throw IllegalArgumentException("a card must be a JSON object")
            val title = root.str("title").orEmpty().take(MAX_LABEL)
            val subtitle = root.str("subtitle").orEmpty().take(MAX_TEXT)
            val raw = root["blocks"] as? JsonArray ?: throw IllegalArgumentException("a card needs blocks")
            require(raw.isNotEmpty()) { "a card has no blocks" }
            require(raw.size <= MAX_BLOCKS) { "a card has more than $MAX_BLOCKS blocks" }
            val ids = mutableSetOf<String>()
            fun id(o: JsonObject, required: Boolean): String {
                val value = o.str("id").orEmpty()
                if (value.isEmpty() && !required) return ""
                require(ID.matches(value)) { "id \"$value\": a letter, then letters, digits or _, up to 32" }
                require(value !in LiveExpr.FUNCTIONS && value != "x" && value != "pi" && value != "e") { "id \"$value\" is a reserved name" }
                require(ids.add(value)) { "id \"$value\" is used twice" }
                return value
            }
            val blocks = raw.mapIndexed { index, element ->
                val o = element as? JsonObject ?: throw IllegalArgumentException("block ${index + 1} is not an object")
                runCatching { block(o, index, ::id) }.getOrElse { throw IllegalArgumentException("block ${index + 1}: ${it.message}") }
            }
            val actions = (root["actions"] as? JsonArray).orEmpty().take(MAX_ACTIONS).mapNotNull { element ->
                val o = element as? JsonObject ?: return@mapNotNull null
                val kind = when (o.str("type")?.lowercase()) {
                    "reset" -> LiveAction.Kind.RESET
                    "copy" -> LiveAction.Kind.COPY
                    else -> return@mapNotNull null
                }
                LiveAction(kind, o.str("label").orEmpty().take(MAX_LABEL).ifEmpty { if (kind == LiveAction.Kind.RESET) "Reset" else "Copy" })
            }
            val inputIds = blocks.filterIsInstance<LiveBlock.Input>().map { it.id }.toSet()
            val values = blocks.filterIsInstance<LiveBlock.Value>()
            val known = inputIds + values.map { it.id }
            fun check(expr: LiveExpr, where: String, extra: Set<String> = emptySet()) {
                val unknown = expr.names - known - extra
                require(unknown.isEmpty()) { "$where reads ${unknown.joinToString { "\"$it\"" }}, which no block defines" }
            }
            blocks.forEachIndexed { index, block ->
                val where = "block ${index + 1}"
                when (block) {
                    is LiveBlock.Value -> check(block.expr, where)
                    is LiveBlock.Bar -> block.segments.forEach { check(it.expr, where) }
                    is LiveBlock.Chart -> {
                        check(block.from, where); check(block.to, where); check(block.step, where)
                        block.series.forEach { check(it.expr, where, setOf("x")) }
                        block.marker?.let { check(it, where) }
                    }
                    else -> Unit
                }
            }
            LiveCard(title, subtitle, blocks, actions, order(values))
        }

        /** Values sorted so each comes after the values it reads; a loop is refused. */
        private fun order(values: List<LiveBlock.Value>): List<LiveBlock.Value> {
            val byId = values.associateBy { it.id }
            val done = LinkedHashMap<String, LiveBlock.Value>()
            val visiting = mutableSetOf<String>()
            fun visit(value: LiveBlock.Value) {
                if (value.id in done) return
                require(visiting.add(value.id)) { "value \"${value.id}\" reads itself through other values" }
                value.expr.names.mapNotNull(byId::get).forEach(::visit)
                visiting.remove(value.id)
                done[value.id] = value
            }
            values.forEach(::visit)
            return done.values.toList()
        }

        private fun block(o: JsonObject, index: Int, id: (JsonObject, Boolean) -> String): LiveBlock {
            val type = o.str("type")?.lowercase() ?: throw IllegalArgumentException("type is missing")
            fun label(required: Boolean = true): String {
                val value = o.str("label").orEmpty().take(MAX_LABEL)
                if (required) require(value.isNotEmpty()) { "label is missing" }
                return value
            }
            fun expr(key: String): LiveExpr {
                val text = o.str(key) ?: (o[key] as? JsonPrimitive)?.doubleOrNull?.toString()
                    ?: throw IllegalArgumentException("$key is missing")
                return LiveExpr.parse(text).getOrElse { throw IllegalArgumentException("$key: ${it.message}") }
            }
            return when (type) {
                "text" -> LiveBlock.Text(o.str("text").orEmpty().take(MAX_TEXT).also { require(it.isNotEmpty()) { "text is empty" } }, tone(o))
                "divider" -> LiveBlock.Divider
                "slider", "stepper", "number" -> {
                    val min = o.num("min") ?: if (type == "number") -MAX_NUMBER else throw IllegalArgumentException("min is missing")
                    val max = o.num("max") ?: if (type == "number") MAX_NUMBER else throw IllegalArgumentException("max is missing")
                    require(min < max) { "min must be below max" }
                    val step = o.num("step") ?: 1.0
                    require(step > 0) { "step must be above 0" }
                    if (type != "number") require((max - min) / step <= MAX_STEPS) { "more than $MAX_STEPS steps from min to max; use a bigger step" }
                    val format = format(o, defaultDecimals = decimalsOf(step).coerceAtLeast(decimalsOf(min)))
                    val start = (o.num("value") ?: min).coerceIn(min, max)
                    val presets = (o["presets"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }
                        .filter { it in min..max }.distinct().take(MAX_PRESETS)
                    val kind = when (type) {
                        "slider" -> LiveBlock.Input.Kind.SLIDER
                        "stepper" -> LiveBlock.Input.Kind.STEPPER
                        else -> LiveBlock.Input.Kind.NUMBER
                    }
                    LiveBlock.Input(id(o, true), label(), kind, min, max, step, start, format, presets, emptyList())
                }
                "choice" -> {
                    val options = (o["options"] as? JsonArray).orEmpty().mapNotNull { option ->
                        when (option) {
                            is JsonObject -> {
                                val value = option.num("value") ?: return@mapNotNull null
                                LiveOption(option.str("label").orEmpty().take(MAX_LABEL).ifEmpty { value.toString() }, value)
                            }
                            else -> null
                        }
                    }
                    require(options.size in 2..MAX_OPTIONS) { "a choice needs 2 to $MAX_OPTIONS options, each {label, value}" }
                    val start = o.num("value")?.takeIf { v -> options.any { it.value == v } } ?: options.first().value
                    LiveBlock.Input(
                        id(o, true), label(), LiveBlock.Input.Kind.CHOICE, options.minOf { it.value }, options.maxOf { it.value },
                        0.0, start, LiveFormat(), emptyList(), options,
                    )
                }
                "toggle" -> {
                    val on = (o["value"] as? JsonPrimitive)?.let { it.booleanOrNull ?: it.doubleOrNull?.let { d -> d != 0.0 } } ?: false
                    LiveBlock.Input(
                        id(o, true), label(), LiveBlock.Input.Kind.TOGGLE, 0.0, 1.0, 1.0, if (on) 1.0 else 0.0,
                        LiveFormat(), emptyList(), emptyList(),
                    )
                }
                "value" -> LiveBlock.Value(
                    id(o, false).ifEmpty { "_value$index" },
                    label(), expr("expr"), format(o, defaultDecimals = -1), o.bool("hero"), tone(o),
                    o.str("detail").orEmpty().take(MAX_TEXT),
                )
                "bar" -> {
                    val segments = (o["segments"] as? JsonArray).orEmpty().mapNotNull { s ->
                        val so = s as? JsonObject ?: return@mapNotNull null
                        val text = so.str("expr") ?: return@mapNotNull null
                        LiveSegment(so.str("label").orEmpty().take(MAX_LABEL), LiveExpr.parse(text).getOrElse { throw IllegalArgumentException("segment: ${it.message}") })
                    }
                    require(segments.size in 1..MAX_SEGMENTS) { "a bar needs 1 to $MAX_SEGMENTS segments, each {label, expr}" }
                    LiveBlock.Bar(label(required = false), segments, format(o, defaultDecimals = -1))
                }
                "chart" -> {
                    val kind = when (o.str("kind")?.lowercase()) {
                        null, "", "area" -> LiveBlock.Chart.Kind.AREA
                        "line" -> LiveBlock.Chart.Kind.LINE
                        "bar", "column" -> LiveBlock.Chart.Kind.BAR
                        else -> throw IllegalArgumentException("chart kind is one of area|line|bar")
                    }
                    val x = o["x"] as? JsonObject ?: throw IllegalArgumentException("a chart needs x {from, to, step}")
                    fun xExpr(key: String, default: String?): LiveExpr {
                        val text = x.str(key) ?: (x[key] as? JsonPrimitive)?.doubleOrNull?.toString() ?: default
                            ?: throw IllegalArgumentException("x.$key is missing")
                        return LiveExpr.parse(text).getOrElse { throw IllegalArgumentException("x.$key: ${it.message}") }
                    }
                    val series = when (val y = o["y"]) {
                        is JsonPrimitive -> listOf(LiveSegment(label(required = false), LiveExpr.parse(y.content).getOrElse {
                            throw IllegalArgumentException("y: ${it.message}")
                        }))
                        is JsonArray -> y.mapNotNull { s ->
                            val so = s as? JsonObject ?: return@mapNotNull null
                            val text = so.str("expr") ?: return@mapNotNull null
                            LiveSegment(so.str("label").orEmpty().take(MAX_LABEL), LiveExpr.parse(text).getOrElse { throw IllegalArgumentException("y: ${it.message}") })
                        }
                        else -> emptyList()
                    }
                    require(series.size in 1..3) { "a chart needs y: an expression of x, or 1 to 3 {label, expr}" }
                    LiveBlock.Chart(
                        label(required = false), kind, xExpr("from", "0"), xExpr("to", null), xExpr("step", "1"), series,
                        format(o, defaultDecimals = -1),
                        LiveFormat(prefix = x.affix("prefix").orEmpty().take(MAX_AFFIX), suffix = x.affix("suffix").orEmpty().take(MAX_AFFIX), decimals = -1),
                        o.str("marker")?.let { m -> LiveExpr.parse(m).getOrElse { throw IllegalArgumentException("marker: ${it.message}") } },
                    )
                }
                else -> throw IllegalArgumentException("type \"$type\" is not one of text|divider|slider|stepper|number|choice|toggle|value|bar|chart")
            }
        }

        private fun format(o: JsonObject, defaultDecimals: Int) = LiveFormat(
            prefix = o.affix("prefix").orEmpty().take(MAX_AFFIX),
            suffix = o.affix("suffix").orEmpty().take(MAX_AFFIX),
            decimals = (o.num("decimals")?.toInt() ?: defaultDecimals).coerceIn(-1, MAX_DECIMALS),
        )

        private fun tone(o: JsonObject): Tone = Tone.entries.firstOrNull { it.name.equals(o.str("tone"), ignoreCase = true) } ?: Tone.NEUTRAL

        private fun decimalsOf(value: Double): Int =
            BigDecimal.valueOf(value).stripTrailingZeros().scale().coerceIn(0, MAX_DECIMALS)

        /** A prefix or suffix: its spaces kept (" years"), control characters dropped. */
        private fun JsonObject.affix(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.filterNot { it.isISOControl() || it.category == CharCategory.FORMAT }
        private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()
        private fun JsonObject.num(key: String): Double? {
            val p = this[key] as? JsonPrimitive ?: return null
            val v = p.doubleOrNull ?: p.contentOrNull?.trim()?.toDoubleOrNull() ?: return null
            require(v.isFinite() && abs(v) <= MAX_NUMBER) { "$key is out of range" }
            return v
        }
        private fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false
        private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
    }
}

/** How a number is shown: prefix, grouping, [decimals] places (-1: as needed, up to 2), suffix. */
data class LiveFormat(val prefix: String = "", val suffix: String = "", val decimals: Int = -1) {
    companion object {
        /**
         * [text] wrapped in a first-strong isolate: a number with ₪ or % stays left to right,
         * and one with a Hebrew word ("25 שנים") reads right to left, inside any paragraph.
         */
        fun isolate(text: String): String = "\u2068" + text + "\u2069"
    }

    /** [show] as one run, so ₪ and the digits keep their order inside Hebrew text. */
    fun showIsolated(value: Double): String = isolate(show(value))

    fun show(value: Double): String {
        if (!value.isFinite()) return "\u2014"
        val places = if (decimals >= 0) decimals else if (abs(value - value.roundToLong()) < 1e-9 || abs(value) >= 1e5) 0 else 2
        val rounded = BigDecimal.valueOf(value).setScale(places, RoundingMode.HALF_UP)
        val negative = rounded.signum() < 0
        val digits = String.format(java.util.Locale.ROOT, "%,.${places}f", rounded.abs())
        return (if (negative) "-" else "") + prefix + digits + suffix
    }
}

data class LiveOption(val label: String, val value: Double)
data class LiveSegment(val label: String, val expr: LiveExpr)
data class LiveAction(val kind: Kind, val label: String) {
    enum class Kind { RESET, COPY }
}

sealed interface LiveBlock {
    data class Text(val text: String, val tone: Tone) : LiveBlock
    data object Divider : LiveBlock

    /** A number the user sets: on a track, with − and +, typed, picked from options, or switched (1 or 0). */
    data class Input(
        val id: String, val label: String, val kind: Kind,
        val min: Double, val max: Double, val step: Double, val start: Double,
        val format: LiveFormat, val presets: List<Double>, val options: List<LiveOption>,
    ) : LiveBlock {
        enum class Kind { SLIDER, STEPPER, NUMBER, CHOICE, TOGGLE }

        /** [value] inside the range, on a step for a slider or stepper, one of the options for a choice. */
        fun clamp(value: Double): Double {
            if (!value.isFinite()) return start
            return when (kind) {
                Kind.TOGGLE -> if (value != 0.0) 1.0 else 0.0
                Kind.CHOICE -> options.minByOrNull { abs(it.value - value) }?.value ?: start
                Kind.NUMBER -> value.coerceIn(min, max)
                Kind.SLIDER, Kind.STEPPER -> {
                    val steps = ((value.coerceIn(min, max) - min) / step).roundToLong()
                    BigDecimal.valueOf(min + steps * step).setScale(LiveCard.MAX_DECIMALS, RoundingMode.HALF_UP).toDouble().coerceIn(min, max)
                }
            }
        }

        fun show(value: Double): String = when (kind) {
            Kind.TOGGLE -> if (value != 0.0) "on" else "off"
            Kind.CHOICE -> options.firstOrNull { it.value == value }?.label ?: format.show(value)
            else -> format.show(value)
        }
    }

    /** A computed number. [hero] draws it large, as the card's answer. */
    data class Value(
        val id: String, val label: String, val expr: LiveExpr, val format: LiveFormat,
        val hero: Boolean, val tone: Tone, val detail: String,
    ) : LiveBlock

    /** One bar split into parts, each as wide as its share of the total. */
    data class Bar(val label: String, val segments: List<LiveSegment>, val format: LiveFormat) : LiveBlock

    /** Up to three series of x from [from] to [to] by [step], drawn as an area, a line or bars. */
    data class Chart(
        val label: String, val kind: Kind, val from: LiveExpr, val to: LiveExpr, val step: LiveExpr,
        val series: List<LiveSegment>, val format: LiveFormat, val xFormat: LiveFormat, val marker: LiveExpr?,
    ) : LiveBlock {
        enum class Kind { AREA, LINE, BAR }

        /** The x values for [env], at most [LiveCard.MAX_POINTS]; empty when the range makes no sense. */
        fun xs(env: Map<String, Double>): List<Double> {
            val a = from.eval(env)
            val b = to.eval(env)
            var s = step.eval(env)
            if (!a.isFinite() || !b.isFinite() || !s.isFinite() || s <= 0 || b < a) return emptyList()
            // Too many points for the width: widen the step, never draw thousands.
            val count = ((b - a) / s).toLong() + 1
            if (count > LiveCard.MAX_POINTS) s = (b - a) / (LiveCard.MAX_POINTS - 1)
            val out = ArrayList<Double>()
            var x = a
            while (x <= b + s * 1e-9 && out.size < LiveCard.MAX_POINTS) {
                out += x
                x = a + out.size * s
            }
            return out
        }

        /** Each series' y at each of [xs]. */
        fun points(env: Map<String, Double>, xs: List<Double> = xs(env)): List<List<Double>> = series.map { series ->
            xs.map { x -> series.expr.eval { name -> if (name == "x") x else env[name] ?: Double.NaN } }
        }
    }
}

/** A message's text split around its live cards. */
sealed interface MessagePart {
    data class Markdown(val text: String) : MessagePart
    data class Card(val card: LiveCard, val source: String) : MessagePart
    /** A card fence still streaming: drawn as an empty frame. */
    data object Pending : MessagePart
    /** A card that could not be read: drawn as its code, with why. */
    data class Broken(val source: String, val reason: String) : MessagePart
}

object LiveCards {
    private val OPEN = Regex("^ {0,3}(`{3,}|~{3,})\\s*${Regex.escape(LiveCard.FENCE)}\\s*$")

    /** True when [text] may hold a card: a cheap check before [split]. */
    fun mayHold(text: String): Boolean = text.contains(LiveCard.FENCE)

    /**
     * [text] as Markdown and cards, in order. An unclosed fence is [MessagePart.Pending]
     * while [streaming], and plain Markdown once the message is complete.
     */
    fun split(text: String, streaming: Boolean = false): List<MessagePart> {
        if (!mayHold(text)) return listOf(MessagePart.Markdown(text))
        val lines = text.split('\n')
        val out = mutableListOf<MessagePart>()
        val prose = StringBuilder()
        fun flush() {
            if (prose.isNotBlank()) out += MessagePart.Markdown(prose.toString().trimEnd('\n'))
            prose.setLength(0)
        }
        var i = 0
        while (i < lines.size) {
            val open = OPEN.find(lines[i].trimEnd('\r'))
            if (open == null) {
                prose.append(lines[i]).append('\n'); i++; continue
            }
            val fence = open.groupValues[1]
            val close = Regex("^ {0,3}${Regex.escape(fence.substring(0, 1))}{${fence.length},}\\s*$")
            var j = i + 1
            while (j < lines.size && !close.matches(lines[j].trimEnd('\r'))) j++
            if (j >= lines.size) {
                if (streaming) {
                    flush(); out += MessagePart.Pending
                } else {
                    for (k in i until lines.size) prose.append(lines[k]).append('\n')
                }
                break
            }
            flush()
            val source = lines.subList(i + 1, j).joinToString("\n")
            out += LiveCard.parse(source).fold(
                onSuccess = { MessagePart.Card(it, source) },
                onFailure = { MessagePart.Broken(source, it.message ?: "it could not be read") },
            )
            i = j + 1
        }
        flush()
        return out
    }

    /** [text] with each card as its plain lines at their start values, for copy and the screen reader. */
    fun plain(text: String): String = split(text).joinToString("\n\n") { segment ->
        when (segment) {
            is MessagePart.Markdown -> segment.text
            is MessagePart.Card -> segment.card.summary(segment.card.evaluate())
            is MessagePart.Broken -> segment.source
            MessagePart.Pending -> ""
        }
    }
}
