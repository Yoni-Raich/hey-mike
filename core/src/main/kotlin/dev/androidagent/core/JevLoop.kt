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

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.random.Random

/** One thing on screen the loop may act on: an answer button, a list row, a chip. */
data class JevCandidate(val index: Int, val label: String, val text: String)

/** What a surface saw. [sig] changes exactly when the screen means something new. */
data class JevObservation(val sig: String, val state: JsonObject, val candidates: List<JevCandidate>)

/** An element named by what it shows, for actions that are not "the chosen candidate". */
data class JevTarget(val text: String? = null, val id: String? = null, val description: String? = null, val selector: String? = null) {
    val isEmpty get() = text == null && id == null && description == null && selector == null
    override fun toString() = listOfNotNull(text?.let { "text=$it" }, id?.let { "id=$it" }, description?.let { "desc=$it" }, selector?.let { "selector=$it" }).joinToString(" ")
}

sealed interface JevAction {
    data class TapCandidate(val index: Int) : JevAction
    data class Tap(val target: JevTarget) : JevAction
    data class Type(val text: String, val target: JevTarget?, val submit: Boolean) : JevAction
    data class Key(val key: String) : JevAction
}

data class JevPerformed(val ok: Boolean, val did: String)

/**
 * Where a [JevLoop] reads and acts: the internal browser's page, or the
 * phone's screen through accessibility. The loop owns timing and policy; a
 * surface owns what "the screen", "changed" and "tap" mean there.
 */
interface JevSurface {
    /** The next observation whose sig is not [last], or null when none came within [waitMs]. */
    suspend fun next(last: String?, waitMs: Long): JevObservation?

    /** Waits [ms]. False as soon as the screen no longer matches [sig]: the wait is cancelled. */
    suspend fun hold(sig: String, ms: Long): Boolean

    /**
     * Do [action]. With [expectSig] set, first confirm the screen still matches
     * it and do nothing when it does not: a late tap on a new question is worse
     * than no tap.
     */
    suspend fun perform(action: JevAction, observation: JevObservation, expectSig: String?): JevPerformed

    /** Show the user what the loop is doing, where the surface can. */
    suspend fun note(text: String) {}

    /** False once the loop's page or app is gone: the loop ends rather than act elsewhere. */
    suspend fun stillThere(): Boolean = true
}

class JevSpecException(message: String) : IllegalArgumentException(message)

/**
 * A loop Mike configures per task: observe, ask Jev, decide by rules, wait,
 * act. Validated whole before anything runs.
 */
data class JevLoopSpec(
    val model: String,
    /** Question name to its TypeSafe question. Criteria `"candidates"` become the live candidate texts. */
    val ask: Map<String, JsonObject>,
    val rules: List<Rule>,
    val minConfidence: Double,
    val delay: Delay,
    val durationMs: Long,
    val maxActions: Int,
    val maxRounds: Int,
    val waitMs: Long,
    val cooldownMs: Long,
    val watch: JsonObject,
) {
    data class Delay(val minMs: Long, val maxMs: Long, val uncertainExtraMs: Long, val cancelOnChange: Boolean) {
        val none get() = maxMs == 0L && uncertainExtraMs == 0L
    }

    data class When(
        val question: String?,
        val isAny: List<String>,
        val noulAbove: Double?,
        val noulBelow: Double?,
        val scoreAtLeast: Double?,
        val scoreAtMost: Double?,
        val minConfidence: Double?,
    )

    data class Step(val kind: String, val pick: String?, val target: JevTarget?, val text: String?, val key: String?, val submit: Boolean)

    data class Rule(val whenever: When?, val steps: List<Step>)

    /** The choice questions whose options are the candidates. */
    val candidateQuestions: Set<String> = ask.filterValues { it["criteria"].isCandidates() }.keys

    fun describeActions(): String {
        val kinds = rules.flatMap { r -> r.steps.map { it.kind } }.distinct().filter { it != "note" && it != "stop" }
        return if (kinds.isEmpty()) "only notes what Jev says, without acting" else kinds.joinToString(", ") { ACTION_WORDS[it] ?: it }
    }

    companion object {
        const val DEFAULT_DURATION_MS = 240_000L
        /** Under Claude Code's 600 s ceiling for one tool call. */
        const val MAX_DURATION_MS = 540_000L
        const val MAX_DELAY_MS = 30_000L
        const val MAX_QUESTIONS = 8
        const val MAX_RULES = 16
        const val MAX_STEPS = 6
        private val KINDS = setOf("tap_choice", "tap", "type", "key", "note", "stop")
        private val ACTION_WORDS = mapOf(
            "tap_choice" to "taps the answer Jev picks",
            "tap" to "taps named elements",
            "type" to "types text",
            "key" to "presses keys",
        )

        private fun JsonElement?.isCandidates() = (this as? JsonPrimitive)?.contentOrNull == "candidates"

        fun parse(spec: JsonObject): JevLoopSpec {
            fun bad(message: String): Nothing = throw JevSpecException(message)
            val ask = spec["ask"] as? JsonObject ?: bad("spec.ask is required: question name to {type, instructions, criteria}.")
            if (ask.isEmpty() || ask.size > MAX_QUESTIONS) bad("spec.ask needs 1-$MAX_QUESTIONS questions.")
            val questions = ask.mapValues { (name, value) ->
                val q = value as? JsonObject ?: bad("ask.$name must be an object.")
                val type = q.str("type") ?: bad("ask.$name needs type: choice, noul or score.")
                if (type !in setOf("choice", "noul", "score")) bad("ask.$name type must be choice, noul or score.")
                val criteria = q["criteria"]
                if (criteria.isCandidates() && type != "choice") bad("ask.$name: criteria \"candidates\" only fits a choice.")
                if (type == "choice" && criteria == null) bad("ask.$name: a choice needs criteria, an object or \"candidates\".")
                if (type == "score" && criteria !is JsonArray) bad("ask.$name: a score needs criteria, an array of 2-10 levels.")
                q
            }
            val candidateQuestions = questions.filterValues { it["criteria"].isCandidates() }.keys

            fun target(o: JsonObject?): JevTarget? = o?.let {
                JevTarget(it.str("text"), it.str("id"), it.str("description"), it.str("selector")).takeUnless { t -> t.isEmpty }
            }

            fun step(o: JsonObject, where: String): Step {
                val kind = o.str("do") ?: bad("$where needs do: one of ${KINDS.joinToString(", ")}.")
                if (kind !in KINDS) bad("$where: do \"$kind\" is not one of ${KINDS.joinToString(", ")}.")
                val pick = o.str("pick")
                val tgt = target(o["target"] as? JsonObject)
                when (kind) {
                    "tap_choice" -> {
                        val q = pick ?: candidateQuestions.singleOrNull()
                            ?: bad("$where: tap_choice needs pick, a choice question whose criteria is \"candidates\".")
                        if (q !in candidateQuestions) bad("$where: pick \"$q\" is not a choice over \"candidates\".")
                        return Step(kind, q, null, null, null, false)
                    }
                    "tap" -> if (tgt == null) bad("$where: tap needs target {text, id, description or selector}.")
                    "type" -> if (o.str("text") == null) bad("$where: type needs text. {choice} inserts the chosen candidate.")
                    "key" -> if (o.str("key") == null) bad("$where: key needs key, e.g. enter or back.")
                }
                if (pick != null && pick !in questions) bad("$where: pick \"$pick\" is not in ask.")
                return Step(kind, pick, tgt, o.str("text"), o.str("key"), o["submit"].bool() ?: false)
            }

            val rawRules = spec["rules"] as? JsonArray
            val rules = if (rawRules == null || rawRules.isEmpty()) {
                // No rules: the quiz shape. Tap what the one candidate question picks.
                val q = candidateQuestions.singleOrNull()
                    ?: bad("spec.rules is required unless exactly one choice question has criteria \"candidates\".")
                listOf(Rule(null, listOf(Step("tap_choice", q, null, null, null, false))))
            } else {
                if (rawRules.size > MAX_RULES) bad("spec.rules allows at most $MAX_RULES rules.")
                rawRules.mapIndexed { i, element ->
                    val r = element as? JsonObject ?: bad("rules[$i] must be an object.")
                    val w = (r["when"] as? JsonObject)?.let { w ->
                        val q = w.str("question")
                        if (q != null && q !in questions) bad("rules[$i].when.question \"$q\" is not in ask.")
                        val isAny = when (val v = w["is"]) {
                            null, is JsonNull -> emptyList()
                            is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                            else -> listOfNotNull((v as? JsonPrimitive)?.contentOrNull)
                        }
                        if (q == null && (isAny.isNotEmpty() || w.num("noulAbove") != null || w.num("noulBelow") != null ||
                                w.num("scoreAtLeast") != null || w.num("scoreAtMost") != null))
                            bad("rules[$i].when needs question to test.")
                        When(q, isAny, w.num("noulAbove"), w.num("noulBelow"), w.num("scoreAtLeast"), w.num("scoreAtMost"), w.num("minConfidence"))
                    }
                    val steps = when (val a = r["actions"]) {
                        is JsonArray -> a.mapIndexed { j, s -> step(s as? JsonObject ?: bad("rules[$i].actions[$j] must be an object."), "rules[$i].actions[$j]") }
                        else -> listOf(step(r, "rules[$i]"))
                    }
                    if (steps.isEmpty() || steps.size > MAX_STEPS) bad("rules[$i] needs 1-$MAX_STEPS actions.")
                    Rule(w, steps)
                }
            }

            val d = spec["delay"] as? JsonObject
            val minMs = (d.long("minMs") ?: 0L).coerceIn(0, MAX_DELAY_MS)
            val delay = Delay(
                minMs = minMs,
                maxMs = (d.long("maxMs") ?: minMs).coerceIn(minMs, MAX_DELAY_MS),
                uncertainExtraMs = (d.long("uncertainExtraMs") ?: 0L).coerceIn(0, MAX_DELAY_MS),
                cancelOnChange = d?.get("cancelOnChange").bool() ?: true,
            )
            return JevLoopSpec(
                model = spec.str("model") ?: JevClient.DEFAULT_MODEL,
                ask = questions,
                rules = rules,
                minConfidence = (spec.num("minConfidence") ?: 0.0).coerceIn(0.0, 1.0),
                delay = delay,
                durationMs = (spec.long("durationMs") ?: DEFAULT_DURATION_MS).coerceIn(5_000, MAX_DURATION_MS),
                maxActions = (spec.long("maxActions") ?: 200L).toInt().coerceIn(1, 1_000),
                maxRounds = (spec.long("maxRounds") ?: 500L).toInt().coerceIn(1, 2_000),
                waitMs = (spec.long("pollMs") ?: 1_500L).coerceIn(200, 5_000),
                cooldownMs = (spec.long("cooldownMs") ?: 0L).coerceIn(0, MAX_DELAY_MS),
                watch = spec["watch"] as? JsonObject ?: JsonObject(emptyMap()),
            )
        }

        private fun JsonObject?.str(name: String) = (this?.get(name) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        private fun JsonObject?.num(name: String) = (this?.get(name) as? JsonPrimitive)?.doubleOrNull
        private fun JsonObject?.long(name: String) = (this?.get(name) as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
        private fun JsonElement?.bool() = (this as? JsonPrimitive)?.booleanOrNull
    }
}

/**
 * Runs a [JevLoopSpec] on a [JevSurface]. The whole loop is code: no model
 * turn per round, which is the point. A Jev call is a fraction of a second; a
 * model turn is seconds.
 *
 * Safety rules:
 *  - Stop ([isRevoked]) and coroutine cancellation are checked every round and
 *    inside every wait.
 *  - The first action of a round re-checks that the screen still matches what
 *    Jev judged. A changed screen skips the round instead of acting late.
 *  - Bounded by time, rounds and actions. Leaving the page or app ends it.
 */
class JevLoop(
    private val surface: JevSurface,
    private val jev: JevAsk,
    private val isRevoked: () -> Boolean = { false },
    private val random: Random = Random.Default,
    private val nanoTime: () -> Long = System::nanoTime,
) {
    data class Round(
        val state: String,
        val answers: Map<String, JevAnswer>,
        val jevMs: Long,
        val delayMs: Long,
        val outcome: String,
        val did: List<String>,
    )

    data class Report(val rounds: List<Round>, val actions: Int, val ended: String, val seconds: Long)

    suspend fun run(spec: JevLoopSpec): Report {
        val rounds = mutableListOf<Round>()
        val started = nanoTime()
        val deadline = started + spec.durationMs * 1_000_000
        var last: String? = null
        var actions = 0
        var failures = 0
        var ended = "time limit"
        surface.note("Jev מחכה למסך…")
        loop@ while (true) {
            currentCoroutineContext().ensureActive()
            when {
                isRevoked() -> { ended = "stopped"; break@loop }
                nanoTime() >= deadline -> { ended = "time limit"; break@loop }
                rounds.size >= spec.maxRounds -> { ended = "maxRounds"; break@loop }
                actions >= spec.maxActions -> { ended = "maxActions"; break@loop }
                !surface.stillThere() -> { ended = "left the page or app"; break@loop }
            }
            val seen = surface.next(last, spec.waitMs) ?: continue
            last = seen.sig
            val (questions, names) = questionsFor(spec, seen)
            if (questions == null) continue
            val stateJson = buildJsonObject {
                seen.state.forEach { (k, v) -> put(k, v) }
                if (seen.candidates.isNotEmpty()) put("candidates", buildJsonArray { seen.candidates.forEach { add(JsonPrimitive(it.text)) } })
            }
            val stateLine = SecretRedactor.redactUiText(summary(seen.state)).take(140)
            if (isRevoked()) { ended = "stopped"; break@loop }
            val reply = try {
                jev.ask(spec.model, stateJson, questions).also { failures = 0 }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                failures++
                val message = failure.message.orEmpty().take(120)
                surface.note("Jev לא ענה: ${message.take(60)}")
                rounds += Round(stateLine, emptyMap(), 0, 0, "jev failed: $message", emptyList())
                if (failures >= 3 || message.startsWith("HTTP 401") || message.startsWith("HTTP 403") || message.startsWith("HTTP 422") || message.startsWith("HTTP 400")) {
                    ended = "Jev failed: $message"; break@loop
                }
                continue
            }
            if (isRevoked()) { ended = "stopped"; break@loop }
            val match = spec.rules.firstOrNull { matches(it.whenever, reply.answers) }
            if (match == null) {
                rounds += Round(stateLine, reply.answers, reply.ms, 0, "no rule matched", emptyList())
                continue
            }
            val gated = gateQuestion(match)
            val confidence = gated?.let { reply.answers[it]?.confidence } ?: 1.0
            val needed = match.whenever?.minConfidence ?: spec.minConfidence
            if (gated != null && confidence < needed) {
                surface.note("Jev לא בטוח (${pct(confidence)}), מדלג")
                rounds += Round(stateLine, reply.answers, reply.ms, 0, "skipped: confidence ${pct(confidence)} < ${pct(needed)}", emptyList())
                continue
            }
            if (match.steps.all { it.kind == "note" }) {
                rounds += Round(stateLine, reply.answers, reply.ms, 0, "noted", emptyList())
                continue
            }
            val waitMs = delayFor(spec.delay, confidence)
            val headline = headline(match, reply.answers, names, seen)
            if (waitMs > 0) {
                surface.note("$headline · עוד ${"%.1f".format(waitMs / 1000.0)}s")
                val kept = if (spec.delay.cancelOnChange) surface.hold(seen.sig, waitMs) else { delay(waitMs); true }
                if (!kept) {
                    rounds += Round(stateLine, reply.answers, reply.ms, waitMs, "skipped: screen changed during the delay", emptyList())
                    continue
                }
                if (isRevoked()) { ended = "stopped"; break@loop }
            }
            val did = mutableListOf<String>()
            var outcome = "acted"
            var stop = false
            for ((i, step) in match.steps.withIndex()) {
                if (isRevoked()) { ended = "stopped"; break@loop }
                val action = when (step.kind) {
                    "tap_choice" -> chosenIndex(step.pick!!, reply.answers, names)?.let { JevAction.TapCandidate(it) }
                    "tap" -> JevAction.Tap(step.target!!)
                    "type" -> JevAction.Type(fill(step.text!!, step.pick, reply.answers, names, seen), step.target, step.submit)
                    "key" -> JevAction.Key(step.key!!)
                    "stop" -> { stop = true; null }
                    else -> null
                } ?: continue
                if (i == 0 || did.isEmpty()) surface.note(headline)
                val result = surface.perform(action, seen, if (did.isEmpty()) seen.sig else null)
                if (!result.ok) { outcome = "not done: ${result.did}"; break }
                did += result.did
                actions++
                if (actions >= spec.maxActions) break
            }
            if (did.isEmpty() && outcome == "acted") outcome = if (stop) "stop rule" else "nothing to do"
            rounds += Round(stateLine, reply.answers, reply.ms, waitMs, outcome, did)
            if (stop) { ended = "stop rule"; break@loop }
            if (spec.cooldownMs > 0 && did.isNotEmpty()) delay(spec.cooldownMs)
        }
        val seconds = (nanoTime() - started) / 1_000_000_000
        runCatching { surface.note("Jev סיים · $actions פעולות") }
        return Report(rounds, actions, ended, seconds)
    }

    /** The round's questions, with "candidates" criteria filled from the screen; null when a candidate question has too few. */
    private fun questionsFor(spec: JevLoopSpec, seen: JevObservation): Pair<JsonObject?, List<String>> {
        val names = candidateNames(seen.candidates)
        if (spec.candidateQuestions.isNotEmpty() && names.size < 2) return null to names
        val questions = buildJsonObject {
            spec.ask.forEach { (name, q) ->
                if (name in spec.candidateQuestions) {
                    put(name, buildJsonObject {
                        q.forEach { (k, v) -> if (k != "criteria") put(k, v) }
                        put("criteria", buildJsonObject { names.forEach { put(it, JsonNull) } })
                    })
                } else put(name, q)
            }
        }
        return questions to names
    }

    private fun matches(w: JevLoopSpec.When?, answers: Map<String, JevAnswer>): Boolean {
        if (w?.question == null) return true
        val a = answers[w.question] ?: return false
        if (w.isAny.isNotEmpty() && a.choice !in w.isAny) return false
        w.noulAbove?.let { if ((a.noul ?: return false) <= it) return false }
        w.noulBelow?.let { if ((a.noul ?: return false) >= it) return false }
        w.scoreAtLeast?.let { if ((a.score ?: return false) < it) return false }
        w.scoreAtMost?.let { if ((a.score ?: return false) > it) return false }
        return true
    }

    /** Whose confidence gates a rule: the question it tests, else the one it taps by. */
    private fun gateQuestion(rule: JevLoopSpec.Rule): String? =
        rule.whenever?.question ?: rule.steps.firstNotNullOfOrNull { it.pick }

    private fun delayFor(d: JevLoopSpec.Delay, confidence: Double): Long {
        if (d.none) return 0
        val base = if (d.maxMs > d.minMs) d.minMs + random.nextLong(d.maxMs - d.minMs + 1) else d.minMs
        val extra = (d.uncertainExtraMs * (1.0 - confidence.coerceIn(0.0, 1.0))).toLong()
        return (base + extra).coerceAtMost(JevLoopSpec.MAX_DELAY_MS)
    }

    private fun chosenIndex(question: String, answers: Map<String, JevAnswer>, names: List<String>): Int? =
        answers[question]?.choice?.let { names.indexOf(it) }?.takeIf { it >= 0 }

    /** `{choice}` is the candidate the rule picks; `{choice:q}` / `{answer:q}` name a question. */
    private fun fill(template: String, pick: String?, answers: Map<String, JevAnswer>, names: List<String>, seen: JevObservation): String {
        fun chosen(q: String?): String {
            val a = q?.let { answers[it] } ?: answers.values.firstOrNull { it.choice != null } ?: return ""
            val i = a.choice?.let { names.indexOf(it) } ?: -1
            return if (i >= 0) seen.candidates[i].text else a.choice.orEmpty()
        }
        return Regex("\\{(choice|answer)(?::([^}]+))?}").replace(template) { m ->
            val q = m.groupValues[2].ifBlank { pick }
            if (m.groupValues[1] == "answer") {
                val a = q?.let { answers[it] }
                a?.choice ?: a?.noul?.let { "%.2f".format(it) } ?: a?.score?.let { "%.2f".format(it) } ?: ""
            } else chosen(q)
        }
    }

    private fun headline(rule: JevLoopSpec.Rule, answers: Map<String, JevAnswer>, names: List<String>, seen: JevObservation): String {
        val q = gateQuestion(rule) ?: return "Jev"
        val a = answers[q] ?: return "Jev"
        val i = a.choice?.let { names.indexOf(it) } ?: -1
        val what = when {
            i >= 0 -> seen.candidates[i].label.take(40)
            a.choice != null -> a.choice.take(40)
            a.noul != null -> "כן ${pct(a.noul)}"
            a.score != null -> "ציון ${"%.1f".format(a.score)}"
            else -> ""
        }
        return "Jev: $what · ${pct(a.confidence)}"
    }

    private fun summary(state: JsonObject): String =
        (state["question"] as? JsonPrimitive)?.contentOrNull
            ?: (state["text"] as? JsonPrimitive)?.contentOrNull
            ?: state.values.joinToString(" | ") { (it as? JsonPrimitive)?.contentOrNull ?: it.toString() }

    companion object {
        fun pct(value: Double) = "${(value * 100).toInt()}%"

        /** Choice criteria are keyed by name; two equal names would merge, so repeats get their position. */
        fun candidateNames(candidates: List<JevCandidate>): List<String> = candidates.mapIndexed { i, c ->
            val base = c.text.ifBlank { c.label.ifBlank { "option ${i + 1}" } }.take(200)
            if (candidates.take(i).any { it.text.ifBlank { it.label } == c.text.ifBlank { c.label } }) "$base (${i + 1})" else base
        }

        /** The run's log for the model: one line per round, newest last, capped. */
        fun render(report: Report, maxLines: Int = 60): String {
            val lines = report.rounds.takeLast(maxLines).map { r ->
                val answers = r.answers.entries.joinToString("; ") { (k, a) ->
                    val v = a.choice?.take(50) ?: a.noul?.let { "noul ${"%.2f".format(it)}" } ?: a.score?.let { "score ${"%.2f".format(it)}" } ?: "?"
                    "$k=${SecretRedactor.redactUiText(v)} (${pct(a.confidence)})"
                }
                buildString {
                    append("- ").append(r.outcome)
                    if (r.did.isNotEmpty()) append(" [").append(r.did.joinToString(", ") { SecretRedactor.redactUiText(it).take(60) }).append(']')
                    if (answers.isNotEmpty()) append(" | ").append(answers)
                    if (r.jevMs > 0) append(" | jev ").append(r.jevMs).append("ms")
                    if (r.delayMs > 0) append(" | delay ").append(r.delayMs).append("ms")
                    append(" | ").append(r.state)
                }
            }
            val skipped = report.rounds.size - lines.size
            return "ok: true\ndid: the Jev loop ran ${report.seconds}s, saw ${report.rounds.size} screens and did ${report.actions} actions. " +
                "Ended: ${report.ended}. Whether an answer was right shows on the screen, not here.\n" +
                (if (skipped > 0) "($skipped earlier rounds not listed)\n" else "") +
                lines.joinToString("\n").ifEmpty { "Nothing new appeared on the screen." }
        }
    }
}
