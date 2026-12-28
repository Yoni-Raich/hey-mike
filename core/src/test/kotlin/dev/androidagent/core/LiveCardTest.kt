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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveExprTest {
    private fun eval(text: String, env: Map<String, Double> = emptyMap()) = LiveExpr.parse(text).getOrThrow().eval(env)

    @Test
    fun arithmeticFollowsMathsPrecedence() {
        assertEquals(7.0, eval("1 + 2 * 3"), 0.0)
        assertEquals(9.0, eval("(1 + 2) * 3"), 0.0)
        assertEquals(512.0, eval("2 ^ 3 ^ 2"), 0.0)
        assertEquals(-4.0, eval("-2 ^ 2"), 0.0)
        assertEquals(0.5, eval("2 ^ -1"), 0.0)
        assertEquals(1.0, eval("7 % 3"), 0.0)
        assertEquals(1500.0, eval("1.5e3"), 0.0)
        assertEquals(-6.0, eval("-2 * 3"), 0.0)
    }

    @Test
    fun namesFunctionsAndLogic() {
        val env = mapOf("a" to 3.0, "b" to 4.0)
        assertEquals(5.0, eval("sqrt(a^2 + b^2)", env), 1e-12)
        assertEquals(3.0, eval("min(a, b, 10)", env), 0.0)
        assertEquals(3.14, eval("round(pi, 2)"), 0.0)
        assertEquals(4.0, eval("if(a > b, a, b)", env), 0.0)
        assertEquals(3.0, eval("a < b ? a : b", env), 0.0)
        assertEquals(1.0, eval("a == 3 && !(b == 3)", env), 0.0)
        assertEquals(10.0, eval("clamp(42, 0, 10)"), 0.0)
        assertEquals(setOf("a", "b"), LiveExpr.parse("max(a, b) + pi").getOrThrow().names)
    }

    @Test
    fun badInputIsRefusedNeverThrownLater() {
        listOf("", "1 +", "(1", "foo(1)", "1 ; 2", "a.b", "round(1,2,3)", "\"x\"", "1 = 2").forEach { text ->
            assertTrue("\"$text\" should be refused", LiveExpr.parse(text).isFailure)
        }
        assertTrue(LiveExpr.parse("(".repeat(40) + "1" + ")".repeat(40)).isFailure)
        assertTrue(LiveExpr.parse("1+".repeat(300) + "1").isFailure)
    }

    @Test
    fun divisionByZeroIsNotFiniteNotACrash() {
        assertFalse(eval("1 / 0").isFinite())
        assertTrue(eval("0 / 0").isNaN())
        assertTrue(eval("missing + 1").isNaN())
    }
}

class LiveCardTest {
    private val bill = """
        {"title": "Dinner bill", "subtitle": "Split evenly",
         "blocks": [
          {"type": "number", "id": "bill", "label": "Bill", "value": 340, "prefix": "₪", "min": 0},
          {"type": "slider", "id": "tip", "label": "Tip", "min": 0, "max": 30, "value": 12, "suffix": "%", "presets": [10, 12, 15, 20, 99]},
          {"type": "stepper", "id": "people", "label": "People", "min": 1, "max": 20, "value": 4},
          {"type": "value", "id": "tipAmt", "label": "Tip amount", "expr": "bill * tip / 100", "prefix": "₪", "decimals": 2},
          {"type": "value", "id": "total", "label": "Total", "expr": "bill + tipAmt", "prefix": "₪", "decimals": 2},
          {"type": "value", "id": "each", "label": "Each person pays", "expr": "total / people", "prefix": "₪", "decimals": 2, "hero": true, "tone": "good"},
          {"type": "bar", "label": "Bill and tip", "prefix": "₪", "segments": [{"label": "Dinner", "expr": "bill"}, {"label": "Tip", "expr": "tipAmt"}]}
         ],
         "actions": [{"type": "reset", "label": "Reset"}, {"type": "copy", "label": "Copy breakdown"}, {"type": "open", "label": "x"}]}
    """.trimIndent()

    @Test
    fun billSplitterComputesOnTheDevice() {
        val card = LiveCard.parse(bill).getOrThrow()
        assertEquals(listOf(10.0, 12.0, 15.0, 20.0), card.inputs.single { it.id == "tip" }.presets)
        val start = card.evaluate()
        assertEquals(40.8, start.getValue("tipAmt"), 1e-9)
        assertEquals(95.2, start.getValue("each"), 1e-9)
        // The ChatGPT check: 20% and 5 people.
        val moved = card.evaluate(mapOf("tip" to 20.0, "people" to 5.0))
        assertEquals(68.0, moved.getValue("tipAmt"), 1e-9)
        assertEquals(408.0, moved.getValue("total"), 1e-9)
        assertEquals(81.6, moved.getValue("each"), 1e-9)
        // Only reset and copy survive; an "open" action is dropped.
        assertEquals(listOf(LiveAction.Kind.RESET, LiveAction.Kind.COPY), card.actions.map { it.kind })
    }

    @Test
    fun inputsStayOnTheirTrack() {
        val card = LiveCard.parse(bill).getOrThrow()
        val env = card.evaluate(mapOf("tip" to 99.0, "people" to 0.0, "bill" to Double.NaN))
        assertEquals(30.0, env.getValue("tip"), 0.0)
        assertEquals(1.0, env.getValue("people"), 0.0)
        assertEquals(340.0, env.getValue("bill"), 0.0)
    }

    @Test
    fun summaryIsPlainLines() {
        val card = LiveCard.parse(bill).getOrThrow()
        val text = card.summary(card.evaluate(mapOf("tip" to 20.0, "people" to 5.0)))
        assertTrue(text, text.contains("Each person pays: ₪81.60"))
        assertTrue(text, text.contains("Tip: 20%"))
        assertTrue(text, text.contains("Bill and tip: Dinner ₪340, Tip ₪68"))
        assertFalse(text.contains("\u2068"))
    }

    @Test
    fun affixKeepsItsSpaceAndAHebrewWordReadsRightToLeft() {
        val card = LiveCard.parse(
            """{"title": "משכנתא", "blocks": [
              {"type": "slider", "id": "years", "label": "שנים", "min": 5, "max": 40, "value": 25, "suffix": " שנים"},
              {"type": "value", "id": "months", "label": "חודשים", "expr": "years * 12", "suffix": " \u202e"}]}""",
        ).getOrThrow()
        val years = card.blocks.filterIsInstance<LiveBlock.Input>().single()
        assertEquals("25 שנים", years.show(25.0))
        // First-strong isolate: the Hebrew suffix makes the run right to left, ₪ alone stays left to right.
        assertEquals("\u206825 שנים\u2069", years.format.showIsolated(25.0))
        assertEquals("\u2068₪5\u2069", LiveFormat(prefix = "₪").showIsolated(5.0))
        // A direction override the model wrote is dropped, the space is kept.
        val months = card.blocks.filterIsInstance<LiveBlock.Value>().single()
        assertEquals(" ", months.format.suffix)
    }

    @Test
    fun mortgageChartRedrawsWithTheYears() {
        val mortgage = """
            {"title": "Mortgage", "blocks": [
              {"type": "slider", "id": "amount", "label": "Amount", "min": 100000, "max": 5000000, "step": 10000, "value": 1200000, "prefix": "₪"},
              {"type": "slider", "id": "rate", "label": "Rate", "min": 0.1, "max": 10, "step": 0.1, "value": 4.5, "suffix": "%"},
              {"type": "slider", "id": "years", "label": "Years", "min": 5, "max": 40, "value": 25},
              {"type": "value", "id": "r", "label": "Monthly rate", "expr": "rate / 1200"},
              {"type": "value", "id": "n", "label": "Payments", "expr": "years * 12"},
              {"type": "value", "id": "pay", "label": "Monthly payment", "expr": "amount * r / (1 - (1 + r) ^ -n)", "prefix": "₪", "decimals": 0, "hero": true},
              {"type": "chart", "kind": "area", "label": "Balance", "prefix": "₪", "x": {"from": 0, "to": "years", "step": 1, "suffix": "y"},
               "y": "amount * ((1 + r) ^ n - (1 + r) ^ (x * 12)) / ((1 + r) ^ n - 1)", "marker": "years / 2"}
            ]}
        """.trimIndent()
        val card = LiveCard.parse(mortgage).getOrThrow()
        val env = card.evaluate()
        assertEquals(6670.0, Math.round(env.getValue("pay")).toDouble(), 0.0)
        val chart = card.blocks.filterIsInstance<LiveBlock.Chart>().single()
        assertEquals(26, chart.xs(env).size)
        val balance = chart.points(env).single()
        assertEquals(1_200_000.0, balance.first(), 1e-6)
        assertEquals(0.0, balance.last(), 1e-6)
        val shorter = card.evaluate(mapOf("years" to 13.0))
        assertEquals(14, chart.xs(shorter).size)
    }

    @Test
    fun brokenCardsSayWhy() {
        fun reason(json: String) = LiveCard.parse(json).exceptionOrNull()?.message.orEmpty()
        assertTrue(reason("""{"blocks": [{"type": "value", "label": "x", "expr": "nope + 1"}]}""").contains("nope"))
        assertTrue(reason("""{"blocks": [
            {"type": "value", "id": "a", "label": "a", "expr": "b"},
            {"type": "value", "id": "b", "label": "b", "expr": "a"}]}""").contains("reads itself"))
        assertTrue(reason("""{"blocks": [{"type": "html", "label": "x"}]}""").contains("html"))
        assertTrue(reason("""{"blocks": [{"type": "slider", "id": "s", "label": "s", "min": 0, "max": 1000000, "step": 1}]}""").contains("steps"))
        assertTrue(reason("""{"blocks": [{"type": "slider", "id": "min", "label": "s", "min": 0, "max": 1}]}""").contains("reserved"))
        assertTrue(reason("not json").isNotEmpty())
    }

    @Test
    fun choiceAndToggleAreNumbers() {
        val card = LiveCard.parse("""
            {"title": "Convert", "blocks": [
              {"type": "number", "id": "amount", "label": "Amount", "value": 10},
              {"type": "choice", "id": "unit", "label": "To", "value": 1.60934, "options": [{"label": "km", "value": 1.60934}, {"label": "m", "value": 1609.34}]},
              {"type": "toggle", "id": "whole", "label": "Whole", "value": true},
              {"type": "value", "id": "out", "label": "Result", "expr": "whole ? round(amount * unit) : amount * unit"}
            ]}
        """.trimIndent()).getOrThrow()
        assertEquals(16.0, card.evaluate().getValue("out"), 0.0)
        assertEquals(16093.4, card.evaluate(mapOf("unit" to 1609.34, "whole" to 0.0)).getValue("out"), 1e-9)
        assertEquals("m", card.inputs.single { it.id == "unit" }.show(1609.34))
    }
}

class LiveCardsSplitTest {
    private val card = "```mike-card\n{\"title\":\"T\",\"blocks\":[{\"type\":\"text\",\"text\":\"hi\"}]}\n```"

    @Test
    fun cardsSplitTheMessageInOrder() {
        val parts = LiveCards.split("Before\n\n$card\n\nAfter\n\n$card")
        assertEquals(4, parts.size)
        assertEquals(MessagePart.Markdown("Before"), parts[0])
        assertTrue(parts[1] is MessagePart.Card)
        assertEquals(MessagePart.Markdown("\nAfter"), parts[2])
        assertTrue(parts[3] is MessagePart.Card)
    }

    @Test
    fun otherFencesAreLeftAlone() {
        val text = "```json\n{\"a\":1}\n```"
        assertEquals(listOf(MessagePart.Markdown(text)), LiveCards.split(text))
        assertEquals(listOf(MessagePart.Markdown("plain")), LiveCards.split("plain"))
    }

    @Test
    fun streamingFenceIsPendingThenPlainWhenNeverClosed() {
        val open = "Here:\n```mike-card\n{\"title\":"
        assertEquals(listOf(MessagePart.Markdown("Here:"), MessagePart.Pending), LiveCards.split(open, streaming = true))
        assertEquals(listOf(MessagePart.Markdown(open)), LiveCards.split(open, streaming = false))
    }

    @Test
    fun brokenCardKeepsItsSource() {
        val parts = LiveCards.split("```mike-card\n{oops}\n```")
        assertTrue(parts.single() is MessagePart.Broken)
    }

    @Test
    fun plainTextReplacesTheJson() {
        val text = LiveCards.plain("Intro\n$card")
        assertFalse(text.contains("{"))
        assertTrue(text.contains("Intro"))
    }
}
