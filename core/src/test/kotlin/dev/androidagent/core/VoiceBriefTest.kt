// Hey Mike. Copyright (C) 2025-2026 Yoni Raich. SPDX-License-Identifier: AGPL-3.0-only
package dev.androidagent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceBriefTest {
    private fun total(lines: List<VoiceLine>) = lines.sumOf { VoiceBrief.tokens(it.text) }

    @Test fun guidanceComesFirstAndTheNewestMessagesFillTheRest() {
        val guidance = VoiceLine(VoiceLine.DEVELOPER, "guidance")
        val recent = (1..400).map { VoiceLine(if (it % 2 == 1) VoiceLine.USER else VoiceLine.ASSISTANT, "message $it") }
        val history = VoiceBrief.history(listOf(guidance), recent)
        assertEquals(guidance, history.first())
        assertEquals("message 400", history.last().text)
        assertEquals(VoiceBrief.MAX_ITEMS, history.size)
        assertEquals(recent.takeLast(history.size - 1), history.drop(1))
    }

    @Test fun hebrewIsCountedByItsBytesAndNeverPassesTheLimit() {
        val history = VoiceBrief.history(listOf(VoiceLine(VoiceLine.USER, "ש".repeat(40_000))), listOf(VoiceLine(VoiceLine.USER, "עוד")))
        assertTrue(total(history) <= VoiceBrief.MAX_TOKENS)
        assertTrue(history.first().text.endsWith("…"))
        assertTrue(total(VoiceBrief.history(emptyList(), (1..90).map { VoiceLine(VoiceLine.USER, "שלום 🎻 ".repeat(900)) })) <= VoiceBrief.MAX_TOKENS)
    }

    @Test fun aLongAnswerKeepsItsStartAndLeavesRoomForOthers() {
        val history = VoiceBrief.history(emptyList(), listOf(VoiceLine(VoiceLine.USER, "question"), VoiceLine(VoiceLine.ASSISTANT, "Result. " + "x".repeat(60_000))))
        assertEquals("question", history.first().text)
        assertTrue(history.last().text.startsWith("Result. "))
    }

    @Test fun onlyWhatWasSaidIsRemembered() {
        fun message(role: String, text: String) = ChatMessage("$role$text", "chat", role, text, 1)
        assertEquals(listOf(VoiceLine(VoiceLine.USER, "hi"), VoiceLine(VoiceLine.ASSISTANT, "hello")),
            VoiceBrief.lines(listOf(message("user", " hi "), message("tool", "tap"), message("system", "note"), message("assistant", "hello"), message("assistant", " "))))
        // A model heard this one: the voice is told that something was said.
        val heard = message("user", "").copy(attachmentPaths = listOf("/x/voice-01234567-89ab-cdef-0123-456789abcdef.m4a"))
        assertEquals(listOf(VoiceLine(VoiceLine.USER, VoiceNotes.UNWRITTEN)), VoiceBrief.lines(listOf(heard)))
    }
}
