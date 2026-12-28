package dev.androidagent.app

import dev.androidagent.app.ui.*
import dev.androidagent.core.*
import dev.androidagent.remote.*
import org.junit.Assert.*
import org.junit.Test

class ChildAgentItemTest {
    @Test fun failedRemoteSetupStillNamesTheRequestedComputerAndProject() {
        val task = SessionAgentTask("task", "key", "root", "Read", "Read notes", EngineKind.CLAUDE,
            createdAt = 0, status = "failed", computer = "pc", project = "C:\\projects\\Project X")
        val remote = RemoteState(computers = listOf(RemoteComputer("pc", "Work PC", "", user = "test")))
        assertEquals("Work PC · Project X", ChildAgentItem.from(task, remote, emptyList()).place)
        assertEquals("This phone", ChildAgentItem.from(task.copy(computer = "phone"), remote, emptyList()).place)
    }

    private fun item(id: String, status: String, parent: String = "root", at: Long = 0, checking: Boolean = false) =
        ChildAgentItem(id, parent, "chat-$id", id, "Do $id", status, "step", "This phone", createdAt = at, checking = checking)

    @Test fun theOverviewPutsWhatNeedsTheUserFirstAndTheLatestEndOnTop() {
        val items = listOf(item("done", "completed", at = 1), item("late", "failed", at = 9), item("run2", "running", at = 5), item("wait", "queued"),
            item("ask", "waiting_for_user", at = 7), item("run1", "running", at = 2), item("lost", "unknown", at = 3, checking = true))
        assertEquals(listOf("Needs you" to listOf("ask"), "Working" to listOf("run1", "lost", "run2"), "Waiting" to listOf("wait"), "Ended" to listOf("late", "done")),
            subagentGroups(items).map { (group, rows) -> group.title to rows.map { it.id } })
        assertEquals("1 needs you · 3 working · 1 waiting", subagentSummary(items))
        assertEquals("2 ended", subagentSummary(items.filter { !it.live }))
    }

    @Test fun aChatsSubagentsIncludeTheirOwn() {
        val items = listOf(item("a", "running"), item("b", "running", parent = "chat-a"), item("c", "running", parent = "chat-b"), item("other", "running", parent = "second"))
        assertEquals(listOf("a", "b", "c"), subagentsOf("root", items).map { it.id })
        assertEquals(4, subagentsOf(null, items).size)
    }

    @Test fun aFailureSaysWhyAndNotWhatTheChildWroteLast() {
        val task = SessionAgentTask("t", "k", "root", "Read", "Read notes", EngineKind.CODEX, createdAt = 0, status = "failed",
            progress = "The sign-in expired", activity = "I am reading the second note")
        fun item(task: SessionAgentTask, stop: LimitStop? = null) = ChildAgentItem.from(task, RemoteState(), emptyList(), stop)
        assertEquals("The sign-in expired", item(task).line(0))
        assertEquals("I am reading the second note", item(task.copy(status = "running")).line(0))
        assertEquals("Which file?", item(task.copy(status = "waiting_for_user", question = "Which file?")).line(0))
        assertTrue(item(task).repeatable); assertFalse(item(task.copy(status = "unknown", checking = true)).repeatable)
        val limit = item(task, LimitStop("c", LimitTarget(EngineKind.CODEX), stoppedAt = 0, phase = LimitPhase.WAITING, continueAt = 60_000))
        assertEquals("Waits for the limit", limit.label); assertEquals(SubagentGroup.WAITING, limit.group); assertTrue(limit.live)
    }

    @Test fun theTimeIsTheTurnsAndNeverAGuess() {
        val run = item("a", "running").copy(startedAt = 1_000)
        assertEquals("5s", run.time(6_000)); assertEquals("5m", run.time(1_000 + 310_000)); assertEquals("1h 05m", run.time(1_000 + 3_900_000))
        assertEquals("5s", run.copy(status = "completed", endedAt = 6_000).time(99_000))
        assertNull(run.copy(status = "completed").time(99_000)); assertNull(item("q", "queued").time(5))
    }
}
