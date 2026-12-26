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
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AutomationLibraryTest {

    @get:Rule val temp = TemporaryFolder()

    private fun library() = AutomationLibrary(File(temp.root, "automations"))

    private fun ruleJson(id: String, enabled: Boolean = true) = """
        {"id":"$id"${if (enabled) "" else ",\"enabled\":false"},
         "when":{"type":"schedule","at":"19:00"},
         "then":[{"type":"notify","text":"hi"}]}
    """.trimIndent()

    private fun write(id: String, body: String = ruleJson(id)) {
        val dir = File(temp.root, "automations").apply { mkdirs() }
        File(dir, "$id.json").writeText(body)
    }

    @Test fun aRuleIsFoundByItsExactId() {
        write("evening-post")
        assertTrue(library().find("evening-post") is AutomationLibrary.Lookup.Found)
    }

    @Test fun theNameSaidOutLoudStillResolves() {
        write("evening-post")
        for (name in listOf("Evening Post", "evening post", "eveningpost", "evening_post")) {
            assertTrue(name, library().find(name) is AutomationLibrary.Lookup.Found)
        }
    }

    @Test fun anAmbiguousNameIsRefusedRatherThanGuessed() {
        // Deleting or disabling the wrong standing rule is not a mistake the
        // user finds out about quickly.
        write("morning-post")
        write("morning-post-weekend")
        assertTrue(library().find("morning") is AutomationLibrary.Lookup.Ambiguous)
    }

    @Test fun anUnknownNameComesBackWithTheOnesThatExist() {
        write("evening-post")
        val lookup = library().find("nope")
        assertTrue(lookup is AutomationLibrary.Lookup.NotFound)
        assertEquals(listOf("evening-post"), (lookup as AutomationLibrary.Lookup.NotFound).known)
    }

    @Test fun savingAndReadingBackPreservesTheRule() {
        val rule = AutomationRule.parse(Json.parseToJsonElement(ruleJson("x")).jsonObject)
        library().save(rule)
        val read = (library().find("x") as AutomationLibrary.Lookup.Found).definition
        assertEquals(rule.toJson(), read.toJson())
        assertEquals("x.json", read.source)
    }

    @Test fun anUnreadableFileIsNamedRatherThanHidden() {
        // A rule that vanished from the listing is a rule the user thinks is
        // running.
        write("good")
        write("broken", "{ this is not json")
        val library = library()
        assertEquals(listOf("good"), library.all().map { it.id })
        assertEquals(listOf("broken.json"), library.broken().map { it.file })
    }

    @Test fun aFileThatParsesButBreaksTheRulesIsAlsoReportedBroken() {
        write("bad", """{"id":"bad","when":{"type":"notification"},"then":[{"type":"notify","text":"x"}]}""")
        val broken = library().broken().single()
        assertEquals("bad.json", broken.file)
        assertTrue(broken.reason, broken.reason.contains("package"))
    }

    @Test fun theJournalIsNotMistakenForARule() {
        write("real")
        File(temp.root, "automations/${AutomationJournal.FILE_NAME}").writeText("""{"version":1,"fires":{}}""")
        assertEquals(listOf("real"), library().all().map { it.id })
        assertTrue(library().broken().isEmpty())
    }

    @Test fun turningARuleOffRewritesOnlyThatFlag() {
        write("x")
        val off = library().setEnabled("x", false)
        assertFalse(off!!.enabled)
        assertTrue(library().all().single().let { !it.enabled })
        assertTrue(library().enabled().isEmpty())
    }

    @Test fun turningOnARuleThatIsAlreadyOnIsANoOp() {
        write("x")
        assertTrue(library().setEnabled("x", true)!!.enabled)
    }

    @Test fun enablingSomethingThatDoesNotExistReturnsNull() {
        assertNull(library().setEnabled("ghost", true))
    }

    @Test fun watchingListsOnlyTheEnabledRulesOfOneTriggerKind() {
        // A host registers a notification listener only when a rule uses one.
        write("scheduled")
        write("off", ruleJson("off", enabled = false))
        write(
            "notif",
            """{"id":"notif","when":{"type":"notification","package":"com.whatsapp"},"then":[{"type":"notify","text":"x"}]}""",
        )
        val library = library()
        assertEquals(listOf("scheduled"), library.watching(AutomationTriggerKind.SCHEDULE).map { it.id })
        assertEquals(listOf("notif"), library.watching(AutomationTriggerKind.NOTIFICATION).map { it.id })
        assertTrue(library.watching(AutomationTriggerKind.PLACE).isEmpty())
    }

    @Test fun deletingRemovesTheFile() {
        write("x")
        assertTrue(library().delete("x"))
        assertTrue(library().all().isEmpty())
        assertFalse(library().delete("x"))
    }

    @Test fun anOversizedFileIsRefusedRatherThanRead() {
        write("huge", "{\"id\":\"huge\",\"description\":\"" + "x".repeat(200_000) + "\"}")
        assertTrue(library().all().isEmpty())
        assertTrue(library().broken().single().reason.contains("larger"))
    }

    @Test fun changingAMutatingRuleNeedsItsExactId() {
        // "delete morning" must never resolve to "morning-news".
        write("morning-news")
        assertNull(library().get("morning"))
        assertFalse(library().delete("morning"))
        assertEquals("morning-news", library().get("Morning-News")!!.id)
    }

    @Test fun deletingIgnoresAnIdThatCouldEscapeTheDirectory() {
        write("x")
        assertFalse(library().delete("../automations/x"))
        assertEquals(1, library().all().size)
    }

    @Test fun anEditReplacesOnlyTheKeysItNames() {
        write("x")
        val updated = library().update("x", obj("""{"when":{"type":"schedule","at":"20:30"},"description":"later"}"""))
        assertEquals("later", updated.description)
        assertEquals("every day at 20:30", updated.trigger.schedule!!.describe())
        // What it does is untouched.
        assertEquals("notify: hi", library().get("x")!!.actions.single().describe())
    }

    @Test fun anEditCanRemoveAKeyWithNull() {
        write("x", """{"id":"x","when":{"type":"schedule","at":"19:00"},
            "if":[{"type":"day_of_week","days":["mon"]}],"then":[{"type":"notify","text":"hi"}]}""")
        assertTrue(library().update("x", obj("""{"if":null}""")).conditions.isEmpty())
    }

    @Test fun anInvalidEditIsRefusedAndTheOldFileSurvives() {
        write("x")
        val refused = runCatching { library().update("x", obj("""{"then":[]}""")) }.exceptionOrNull()
        assertTrue(refused is AutomationFormatException)
        assertEquals(1, library().get("x")!!.actions.size)
    }

    @Test fun changesFromTwoChatsAtOnceAreBothKept() {
        write("x")
        val shared = library()
        repeat(20) { round ->
            listOf(
                kotlin.concurrent.thread { shared.update("x", obj("""{"description":"round $round"}""")) },
                kotlin.concurrent.thread { shared.setEnabled("x", round % 2 == 1) },
            ).forEach { it.join() }
            val now = shared.get("x")!!
            assertEquals("round $round", now.description)
            assertEquals(round % 2 == 1, now.enabled)
        }
    }

    @Test fun anEditCannotRenameTheRule() {
        write("x")
        val refused = runCatching { library().update("x", obj("""{"id":"y"}""")) }.exceptionOrNull()
        assertEquals("rule_rename_refused", (refused as AutomationFormatException).errorType)
        assertNull(library().get("y"))
    }

    @Test fun editingARuleThatDoesNotExistIsRefused() {
        val refused = runCatching { library().update("ghost", obj("""{"description":"x"}""")) }.exceptionOrNull()
        assertEquals("rule_not_found", (refused as AutomationFormatException).errorType)
    }

    @Test fun aRuleReadFromDiskKnowsWhenItWasSaved() {
        write("x")
        assertTrue(library().get("x")!!.savedAt!! > 0)
    }

    private fun obj(json: String) = Json.parseToJsonElement(json).jsonObject
}
