package dev.androidagent.remote

import dev.androidagent.core.ChatMessage
import dev.androidagent.core.EngineKind
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ClaudeHistorySyncTest {
    @get:Rule val temp = TemporaryFolder()
    private val thread = "11111111-1111-4111-8111-111111111111"
    private val source = "22222222-2222-4222-8222-222222222222"
    private val history = listOf(ComputerMessage(source, "assistant", "reply", 10))

    @Test fun refreshIsIdempotentAndPreservesLocalNotesAndAttachments() {
        val local = listOf(ChatMessage("note", "chat", "note", "keep me", 20),
            ChatMessage("user", "chat", "user", "question", 30, attachmentPaths = listOf("photo.png")))
        val added = ClaudeHistorySync.additions("chat", "pc", thread, history, local, emptySet())
        assertEquals(1, added.size)
        assertTrue(ClaudeHistorySync.additions("chat", "pc", thread, history + history, local + added, emptySet()).isEmpty())
        assertEquals(listOf("photo.png"), local.last().attachmentPaths)
        assertNotEquals(added.single().id, ClaudeHistorySync.messageId("other-pc", thread, source))
    }

    @Test fun nativeIdsSurviveRestartAndDoNotHideUnsavedOutput() {
        val ledger = ClaudeMessageLedger(temp.root)
        ledger.record("pc", thread, source)
        ledger.record("pc", thread, source)
        val saved = ClaudeMessageLedger(temp.root).ids("pc", thread)
        assertEquals(setOf(source), saved)
        assertTrue(ClaudeHistorySync.additions("chat", "pc", thread, history,
            listOf(ChatMessage("live", "chat", "assistant", "reply", 10)), saved).isEmpty())
        assertEquals(1, ClaudeHistorySync.additions("chat", "pc", thread, history, emptyList(), saved).size)
        assertEquals(1, ClaudeHistorySync.additions("chat", "pc", thread, history,
            listOf(ChatMessage("partial", "chat", "assistant", "re", 10, "streaming")), saved).size)
    }

    @Test fun readersArePackagedAndCommandsRejectInjection() {
        assertTrue(ClaudeSessionFiles.script(HostOs.WINDOWS).contains("ConvertFrom-Json"))
        assertTrue(ClaudeSessionFiles.script(HostOs.LINUX).contains("json.loads"))
        try { ClaudeSessionFiles.command(HostOs.WINDOWS, "C:\\reader.ps1", "read", "'; Get-Content secret") ; fail() }
        catch (_: IllegalArgumentException) { }
        assertTrue(ClaudeSessionFiles.command(HostOs.LINUX, "/a 'project'/reader.py", "read", thread).isNotBlank())
    }

    @Test fun repeatingAnAnswerDoesNotHideUnsavedNewOutputAndTextBlocksAreNotDoubled() {
        val next = "33333333-3333-4333-8333-333333333333"
        val repeated = history + ComputerMessage(next, "assistant", "reply", 20)
        val saved = listOf(ChatMessage("live", "chat", "assistant", "reply", 10))
        assertEquals(listOf(ClaudeHistorySync.messageId("pc", thread, next)),
            ClaudeHistorySync.additions("chat", "pc", thread, repeated, saved, setOf(source, next)).map { it.id })
        val blocks = listOf(ChatMessage("b1", "chat", "assistant", "one", 10), ChatMessage("b2", "chat", "assistant", "two", 11))
        assertTrue(ClaudeHistorySync.additions("chat", "pc", thread,
            listOf(ComputerMessage(source, "assistant", "one\ntwo", 10)), blocks, setOf(source)).isEmpty())
    }

    @Test fun aChatThatWentBackToAnEarlierMessageDoesNotGetItsKeptMessagesTwice() {
        // Claude copies the kept part into the new session with its own ids and times.
        val fork = "44444444-4444-4444-8444-444444444444"
        fun uid(n: Int) = "%08d-1111-4111-8111-111111111111".format(n)
        val inherited = listOf(ComputerMessage(uid(1), "user", "apple", 1_000), ComputerMessage(uid(2), "assistant", "re: apple", 2_000),
            ComputerMessage(uid(3), "user", "apple", 900_000), ComputerMessage(uid(4), "assistant", "one\ntwo", 901_000))
        val history = inherited + ComputerMessage(uid(5), "user", "fig", 9_000_000) + ComputerMessage(uid(6), "assistant", "re: fig", 9_001_000)
        // The first turn came from the computer through the old session, the rest was typed here.
        val local = listOf(ChatMessage(ClaudeHistorySync.messageId("pc", thread, uid(1)), "chat", "user", "apple", 1_000),
            ChatMessage(ClaudeHistorySync.messageId("pc", thread, uid(2)), "chat", "assistant", "re: apple", 2_000),
            ChatMessage("u2", "chat", "user", "apple", 899_000), ChatMessage("a2", "chat", "assistant", "one", 900_500), ChatMessage("a3", "chat", "assistant", "two", 901_000),
            ChatMessage("u3", "chat", "user", "fig", 8_999_000), ChatMessage("a4", "chat", "assistant", "re: fig", 9_001_500))
        val ledger = ClaudeMessageLedger(temp.root)
        ledger.record("pc", fork, uid(6))
        ledger.adoptLocalHistory("pc", fork, history, local)
        assertTrue(ClaudeHistorySync.additions("chat", "pc", fork, history, local, ledger.ids("pc", fork)).isEmpty())
    }

    @Test fun legacyAdoptionRunsOnceAndFutureIdenticalExternalMessagesRemainNew() {
        val ledger = ClaudeMessageLedger(temp.root)
        val local = listOf(ChatMessage("old-mike", "chat", "assistant", "reply", 10))
        ledger.adoptLocalHistory("pc", thread, history, local)
        assertEquals(setOf(source), ledger.ids("pc", thread))
        val next = "33333333-3333-4333-8333-333333333333"
        val newHistory = history + ComputerMessage(next, "assistant", "reply", 20)
        ledger.adoptLocalHistory("pc", thread, newHistory, local)
        assertEquals(setOf(source), ledger.ids("pc", thread))
        assertEquals(1, ClaudeHistorySync.additions("chat", "pc", thread, newHistory, local, ledger.ids("pc", thread)).size)
    }

    @Test fun readerFailuresKeepTheirKindAndHoldersAreToldApart() {
        fun failure(json: String) = try { ClaudeSessionFiles.payload(ExecResult("HEYMIKE $json", "", 0)); null }
            catch (error: ClaudeReaderException) { error }
        assertTrue(failure("""{"error":"Claude session was not found","code":"not_found"}""")!!.missing)
        assertTrue(failure("""{"error":"Malformed complete record","code":"history"}""")!!.history)
        val plain = failure("""{"error":"Claude projects directory is a symlink"}""")!!
        assertFalse(plain.missing || plain.history)
        val mine = ClaudeSessionFiles.payload(ExecResult("""HEYMIKE {"busy":false,"mike":true}""", "", 0))
        assertFalse(ClaudeSessionFiles.heldByOther(mine))
        assertTrue(ClaudeSessionFiles.heldByMike(mine))
        val other = ClaudeSessionFiles.payload(ExecResult("""HEYMIKE {"busy":true,"mike":false}""", "", 0))
        assertTrue(ClaudeSessionFiles.heldByOther(other))
        assertTrue(ClaudeSessionFiles.scriptName(HostOs.WINDOWS).endsWith("-v7.ps1"))
    }

    @Test fun thisPhonesRetainedOwnerSurvivesAnEngineRestartWhileOtherClientsRemainBlocked() {
        fun row(json: String) = Json.parseToJsonElement(json) as kotlinx.serialization.json.JsonObject
        val owned = row("""{"busy":false,"mike":true,"owned":true}""")
        assertFalse(ClaudeSessionFiles.heldElsewhere(owned, holdsSession = false))
        val legacy = row("""{"busy":false,"mike":true}""")
        assertFalse(ClaudeSessionFiles.heldElsewhere(legacy, holdsSession = true))
        assertTrue(ClaudeSessionFiles.heldElsewhere(legacy, holdsSession = false))
        val other = row("""{"busy":true,"mike":false,"owned":false}""")
        assertTrue(ClaudeSessionFiles.heldElsewhere(other, holdsSession = false))
        assertTrue(ClaudeSessionFiles.heldElsewhere(other, holdsSession = true))
        assertFalse(ClaudeSessionFiles.heldElsewhere(row("""{"busy":false,"mike":false}"""), false))
        val client = ClaudeSessionFiles.clientId("saved-pc")
        assertEquals(client, ClaudeSessionFiles.clientId("saved-pc"))
        assertNotEquals(client, ClaudeSessionFiles.clientId("another-phones-pc"))
        try { ClaudeSessionFiles.command(HostOs.LINUX, "/reader.py", "busy", thread, "'; invalid client"); fail() }
        catch (_: IllegalArgumentException) { }
    }

    @Test fun importedSessionsKeepTheirProvider() {
        val item = ClaudeSessionFiles.thread(Json.parseToJsonElement("""{"id":"$thread","cwd":"C:/src","title":"old chat","updatedAt":1,"busy":true}""") as kotlinx.serialization.json.JsonObject)
        assertEquals(EngineKind.CLAUDE, item.engine)
        assertTrue(item.busy)
    }
}
