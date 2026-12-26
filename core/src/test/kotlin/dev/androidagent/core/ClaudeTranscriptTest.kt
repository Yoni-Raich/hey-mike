package dev.androidagent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ClaudeTranscriptTest {
    @get:Rule val temp = TemporaryFolder()
    private val session = "c6a97ade-8859-4601-b99d-12699742efd8"
    private fun record(uuid: String, parent: String) = """{"parentUuid":"$parent","type":"user","uuid":"$uuid","message":{"role":"user","content":"x"}}"""

    @Test fun aNewSessionIsWrittenInTheFolderClaudeCodeNamesForTheCwd() {
        val projects = temp.newFolder("projects")
        assertTrue(ClaudeTranscript.extend(projects, "/data/data/app/files/chat 1", session,
            listOf(record("a", ClaudeTranscript.LEAF), record("b", "a"))))
        val file = File(projects, "-data-data-app-files-chat-1/$session.jsonl")
        assertEquals(
            """{"parentUuid":null,"type":"user","uuid":"a","message":{"role":"user","content":"x"}}""" + "\n" + record("b", "a") + "\n",
            file.readText(),
        )
    }

    @Test fun anExistingSessionIsFoundInAnyFolderAndContinuedFromItsLastMessage() {
        val projects = temp.newFolder("projects")
        val file = File(projects, "elsewhere/$session.jsonl").apply { parentFile.mkdirs() }
        file.writeText(
            """{"type":"user","uuid":"u1","message":{"role":"user","content":"hi"}}""" + "\n" +
                """{"type":"assistant","uuid":"side","isSidechain":true}""" + "\n" +
                """{"type":"queue-operation","operation":"dequeue"}""",
        )
        assertTrue(ClaudeTranscript.extend(projects, "/other", session, listOf(record("n1", ClaudeTranscript.LEAF))))
        val lines = file.readLines()
        assertEquals(4, lines.size)
        assertEquals(record("n1", "u1"), lines.last())
        assertFalse(File(projects, "-other").exists())
    }

    @Test fun aPathTooLongForAPlainFolderNameIsRefused() {
        assertNull(ClaudeTranscript.folderName("/" + "a".repeat(250)))
        assertFalse(ClaudeTranscript.extend(temp.newFolder("projects"), "/" + "a".repeat(250), session, listOf(record("a", ClaudeTranscript.LEAF))))
    }

    @Test fun turnsAreReadBackFromTheLastMessageWithoutClaudesOwnNotes() {
        fun row(id: String, parent: String?, type: String, text: String, more: String = "") =
            """{"uuid":"$id","parentUuid":${parent?.let { "\"$it\"" }},"type":"$type","message":{"content":[{"type":"text","text":"$text"}]}$more}"""
        val lines = sequenceOf(
            """{"type":"summary","summary":"x"}""",
            row("u1", null, "user", "apple"), row("a1", "u1", "assistant", "Looking"), row("a2", "a1", "assistant", "re: apple"),
            // A branch the user went back from, and work of a subagent.
            row("u9", "a2", "user", "gone"), row("s1", null, "assistant", "side", ""","isSidechain":true"""),
            """{"uuid":"c1","parentUuid":null,"logicalParentUuid":"a2","type":"system"}""",
            row("m1", "c1", "user", "This session continues", ""","isCompactSummary":true"""),
            row("u2", "m1", "user", "pear"),
            """{"uuid":"t1","parentUuid":"u2","type":"assistant","message":{"content":[{"type":"tool_use","name":"Bash"}]}}""",
            row("n1", "t1", "user", "task done", ""","origin":{"kind":"task-notification"}"""),
            row("a3", "n1", "assistant", "re: pear"), "{ half a line",
        )
        assertEquals(listOf(EngineTurn("a2", "apple", "re: apple"), EngineTurn("a3", "pear", "re: pear")), ClaudeTranscript.turns(lines))
    }
}
