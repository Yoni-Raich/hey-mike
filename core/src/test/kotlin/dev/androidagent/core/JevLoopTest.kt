package dev.androidagent.core

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

class JevLoopTest {

    private fun spec(json: String) = JevLoopSpec.parse(Json.parseToJsonElement(json).jsonObject)

    private fun rejects(json: String, fragment: String) {
        try {
            spec(json)
            fail("expected a rejected spec")
        } catch (e: JevSpecException) {
            assertTrue(e.message, e.message!!.contains(fragment))
        }
    }

    private fun obs(sig: String, vararg options: String) =
        JevObservation(sig, buildJsonObject { put("question", sig) }, options.mapIndexed { i, o -> JevCandidate(i, o, o) })

    /** Serves [screens] once each, then nothing. Records what was done. */
    private class FakeSurface(screens: List<JevObservation>, val holdKeeps: Boolean = true, val stillMatches: Boolean = true) : JevSurface {
        val queue = ArrayDeque(screens)
        val done = mutableListOf<JevAction>()
        val holds = mutableListOf<Long>()
        override suspend fun next(last: String?, waitMs: Long): JevObservation? = queue.removeFirstOrNull()
        override suspend fun hold(sig: String, ms: Long): Boolean { holds += ms; return holdKeeps }
        override suspend fun perform(action: JevAction, observation: JevObservation, expectSig: String?): JevPerformed {
            if (expectSig != null && !stillMatches) return JevPerformed(false, "the screen changed before acting")
            done += action
            return JevPerformed(true, action.toString())
        }
    }

    private class FakeJev(val answer: (JsonObject) -> Map<String, JevAnswer>) : JevAsk {
        val asked = mutableListOf<Pair<JsonElement, JsonObject>>()
        override suspend fun ask(model: String, state: JsonElement, questions: JsonObject): JevReply {
            asked += state to questions
            return JevReply(answer(questions), 120, model)
        }
    }

    /** A clock that moves 1 s per read, so an empty surface ends the loop quickly. */
    private fun clock(): () -> Long { var t = 0L; return { t += 1_000_000_000L; t } }

    private val quiz = """{"ask": {"answer": {"type": "choice", "instructions": "pick", "criteria": "candidates"}}, "durationMs": 5000}"""

    @Test
    fun `quiz spec without rules taps the chosen candidate`() = runTest {
        val surface = FakeSurface(listOf(obs("Capital of France?", "A. Rome", "B. Paris")))
        val jev = FakeJev { mapOf("answer" to JevAnswer("choice", choice = "B. Paris", confidence = 0.9)) }
        val report = JevLoop(surface, jev, nanoTime = clock()).run(spec(quiz))
        assertEquals(listOf<JevAction>(JevAction.TapCandidate(1)), surface.done)
        assertEquals(1, report.actions)
        val criteria = jev.asked.single().second["answer"]!!.jsonObject["criteria"]!!.jsonObject
        assertEquals(setOf("A. Rome", "B. Paris"), criteria.keys)
        assertTrue(jev.asked.single().first.toString().contains("candidates"))
    }

    @Test
    fun `turning off during a request prevents the next tap`() = runTest {
        var off = false
        val surface = FakeSurface(listOf(obs("q", "x", "y")))
        val jev = FakeJev {
            off = true
            mapOf("answer" to JevAnswer("choice", choice = "x", confidence = 1.0))
        }
        val report = JevLoop(surface, jev, isRevoked = { off }, nanoTime = clock()).run(spec(quiz))
        assertEquals(1, jev.asked.size)
        assertEquals(0, report.actions)
        assertTrue(surface.done.isEmpty())
    }

    @Test
    fun `low confidence skips the round`() = runTest {
        val surface = FakeSurface(listOf(obs("q", "x", "y")))
        val jev = FakeJev { mapOf("answer" to JevAnswer("choice", choice = "x", confidence = 0.2)) }
        val s = spec(quiz.replace("\"durationMs\"", "\"minConfidence\": 0.5, \"durationMs\""))
        val report = JevLoop(surface, jev, nanoTime = clock()).run(s)
        assertTrue(surface.done.isEmpty())
        assertTrue(report.rounds.single().outcome.startsWith("skipped: confidence"))
    }

    @Test
    fun `a screen change during the delay cancels the action`() = runTest {
        val surface = FakeSurface(listOf(obs("q", "x", "y")), holdKeeps = false)
        val jev = FakeJev { mapOf("answer" to JevAnswer("choice", choice = "x", confidence = 1.0)) }
        val s = spec(quiz.replace("\"durationMs\"", "\"delay\": {\"minMs\": 500, \"maxMs\": 900}, \"durationMs\""))
        val report = JevLoop(surface, jev, random = Random(1), nanoTime = clock()).run(s)
        assertTrue(surface.done.isEmpty())
        assertTrue(surface.holds.single() in 500L..900L)
        assertEquals("skipped: screen changed during the delay", report.rounds.single().outcome)
    }

    @Test
    fun `uncertainty adds to the delay`() = runTest {
        val surface = FakeSurface(listOf(obs("q", "x", "y")))
        val jev = FakeJev { mapOf("answer" to JevAnswer("choice", choice = "y", confidence = 0.5)) }
        val s = spec(quiz.replace("\"durationMs\"", "\"delay\": {\"minMs\": 1000, \"uncertainExtraMs\": 2000}, \"durationMs\""))
        JevLoop(surface, jev, nanoTime = clock()).run(s)
        assertEquals(listOf(2_000L), surface.holds)
        assertEquals(listOf<JevAction>(JevAction.TapCandidate(1)), surface.done)
    }

    @Test
    fun `a changed screen before acting does nothing`() = runTest {
        val surface = FakeSurface(listOf(obs("q", "x", "y")), stillMatches = false)
        val jev = FakeJev { mapOf("answer" to JevAnswer("choice", choice = "x", confidence = 1.0)) }
        val report = JevLoop(surface, jev, nanoTime = clock()).run(spec(quiz))
        assertTrue(surface.done.isEmpty())
        assertTrue(report.rounds.single().outcome.startsWith("not done"))
    }

    @Test
    fun `rules match by noul and run several actions with a template`() = runTest {
        val s = spec(
            """{"ask": {"spam": {"type": "noul", "instructions": "spam?"},
                        "label": {"type": "choice", "instructions": "label", "criteria": {"work": null, "home": null}}},
                "rules": [
                  {"when": {"question": "spam", "noulAbove": 0.8}, "actions": [{"do": "tap", "target": {"text": "Delete"}}, {"do": "key", "key": "back"}]},
                  {"when": {"question": "label", "is": ["work", "home"]}, "do": "type", "text": "tag {answer:label}", "submit": true},
                  {"do": "stop"}],
                "durationMs": 5000}""",
        )
        val surface = FakeSurface(listOf(obs("a"), obs("b"), obs("c")))
        var n = 0
        val jev = FakeJev {
            n++
            when (n) {
                1 -> mapOf("spam" to JevAnswer("noul", noul = 0.95, confidence = 0.9), "label" to JevAnswer("choice", choice = "work", confidence = 0.9))
                2 -> mapOf("spam" to JevAnswer("noul", noul = 0.1, confidence = 0.8), "label" to JevAnswer("choice", choice = "home", confidence = 0.9))
                else -> mapOf("spam" to JevAnswer("noul", noul = 0.1, confidence = 0.8), "label" to JevAnswer("choice", choice = "other", confidence = 0.9))
            }
        }
        val report = JevLoop(surface, jev, nanoTime = clock()).run(s)
        assertEquals(
            listOf(
                JevAction.Tap(JevTarget(text = "Delete")),
                JevAction.Key("back"),
                JevAction.Type("tag home", null, true),
            ),
            surface.done,
        )
        assertEquals("stop rule", report.ended)
    }

    @Test
    fun `stop ends the loop before anything is asked`() = runTest {
        val surface = FakeSurface(listOf(obs("q", "x", "y")))
        val jev = FakeJev { emptyMap() }
        val report = JevLoop(surface, jev, isRevoked = { true }, nanoTime = clock()).run(spec(quiz))
        assertEquals("stopped", report.ended)
        assertTrue(jev.asked.isEmpty())
    }

    @Test
    fun `an auth error ends the loop`() = runTest {
        val surface = FakeSurface(listOf(obs("q", "x", "y"), obs("r", "x", "y")))
        val jev = JevAsk { _, _, _ -> throw JevFailure("HTTP 401: bad key") }
        val report = JevLoop(surface, jev, nanoTime = clock()).run(spec(quiz))
        assertTrue(report.ended.startsWith("Jev failed: HTTP 401"))
        assertEquals(1, report.rounds.size)
    }

    @Test
    fun `equal candidate names stay apart`() {
        val names = JevLoop.candidateNames(listOf(JevCandidate(0, "Yes", "Yes"), JevCandidate(1, "Yes", "Yes"), JevCandidate(2, "", "")))
        assertEquals(listOf("Yes", "Yes (2)", "option 3"), names)
    }

    @Test
    fun `bad specs are rejected before running`() {
        rejects("""{}""", "spec.ask is required")
        rejects("""{"ask": {"q": {"type": "maybe"}}}""", "type must be")
        rejects("""{"ask": {"q": {"type": "noul", "criteria": "candidates"}}}""", "only fits a choice")
        rejects("""{"ask": {"q": {"type": "score"}}}""", "a score needs criteria")
        rejects("""{"ask": {"q": {"type": "noul"}}}""", "spec.rules is required")
        rejects("""{"ask": {"q": {"type": "noul"}}, "rules": [{"do": "explode"}]}""", "is not one of")
        rejects("""{"ask": {"q": {"type": "noul"}}, "rules": [{"do": "tap"}]}""", "tap needs target")
        rejects("""{"ask": {"q": {"type": "noul"}}, "rules": [{"when": {"question": "z"}, "do": "note"}]}""", "is not in ask")
        rejects("""{"ask": {"q": {"type": "noul"}}, "rules": [{"when": {"noulAbove": 0.5}, "do": "note"}]}""", "needs question")
    }

    @Test
    fun `limits are clamped and the approval text names the actions`() {
        val s = spec(
            """{"ask": {"q": {"type": "noul"}}, "rules": [{"do": "tap", "target": {"text": "OK"}}],
                "durationMs": 9999999, "delay": {"minMs": 100, "maxMs": 99999}}""",
        )
        assertEquals(JevLoopSpec.MAX_DURATION_MS, s.durationMs)
        assertEquals(JevLoopSpec.MAX_DELAY_MS, s.delay.maxMs)
        assertEquals("taps named elements", s.describeActions())
        assertFalse(s.delay.none)
        assertTrue(spec(quiz).delay.none)
    }

    @Test
    fun `parse reads choice and noul answers`() {
        val reply = JevClient.parse(
            """{"model": "jev-1", "answers": {
                 "a": {"choice": "B", "confidence": 0.8, "probabilities": {"A": 0.1, "B": 0.9}},
                 "b": {"noul": 0.1}}}""",
            42,
        )
        assertEquals("jev-1", reply.model)
        assertEquals("B", reply.answers["a"]!!.choice)
        assertEquals(0.9, reply.answers["a"]!!.probabilities["B"]!!, 1e-9)
        assertEquals(0.8, reply.answers["b"]!!.confidence, 1e-9)
    }

    @Test
    fun `render redacts nothing it should not and says how it ended`() {
        val text = JevLoop.render(
            JevLoop.Report(listOf(JevLoop.Round("q?", mapOf("a" to JevAnswer("choice", choice = "B", confidence = 0.9)), 100, 0, "acted", listOf("tapped"))), 1, "time limit", 5),
        )
        assertTrue(text.contains("Ended: time limit"))
        assertTrue(text.contains("a=B (90%)"))
    }
}
