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

package dev.androidagent.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WorkspaceSeederTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun seedWritesOnlyTheBundledAgentsMd() {
        // An embedded ADB-era copy used to be written after the asset, so the
        // current AGENTS.md never reached a single chat.
        val ws = tempFolder.newFolder("workspace")
        WorkspaceSeeder.seedFrom(ws, bundled)

        assertEquals(BUNDLED_AGENTS, File(ws, "AGENTS.md").readText())
        assertEquals(setOf("AGENTS.md"), ws.list()!!.toSet())
    }

    @Test
    fun theShippedGuidanceIsAccessibilityFirstAndPointsOnlyAtDefaultSkills() {
        val shipped = File(assetRoot(), "AGENTS.md").readText()
        assertTrue(shipped.contains("Observe → Evaluate → Plan → Act → Verify"))
        assertTrue(shipped.contains("ADB being disconnected is normal"))
        // Identity lives in the system instructions only; a second copy is how they drifted apart.
        assertFalse(shipped.contains("Your name is"))
        assertFalse("the ADB-era framing must not come back", shipped.contains("over local Wireless ADB"))

        val shippedSkills = File(assetRoot(), "skills").list()!!.toSet()
        assertEquals(
            setOf(
                "device-capabilities", "device-automation", "app-cards",
                "user-preferences", "quick-actions", "workflows", "automations", "browser",
                "files-across-devices", "media-output-check", "connected-apps", "agent-ui", "jev",
            ),
            shippedSkills,
        )
        // Optional Jev is advertised through its tool definition only after opt-in.
        assertFalse(shipped.contains("jev", ignoreCase = true))
        for (skill in shippedSkills - "jev") assertTrue("AGENTS.md must point at $skill", shipped.contains("`$skill`"))
        assertFalse(shipped.contains("recovery-and-safety"))
    }

    @Test
    fun theShippedPreferencesSkillCarriesThePathPlaceholder() {
        val skill = File(assetRoot(), "skills/user-preferences/SKILL.md").readText()
        assertTrue(skill.contains(WorkspaceSeeder.PREFERENCES_PATH_PLACEHOLDER))
    }

    @Test
    fun theShippedWorkflowsSkillNamesTheDirectoryDefinitionsAreLoadedFrom() {
        // Without the real path, a definition the model writes lands somewhere
        // workflow_runner never looks.
        val skill = File(assetRoot(), "skills/workflows/SKILL.md").readText()
        assertTrue(skill.contains(WorkspaceSeeder.WORKFLOW_DEFINITIONS_DIR_PLACEHOLDER))
    }

    @Test
    fun seedRemovesTheFilesOlderReleasesPlantedButKeepsTheUsersOwn() {
        val ws = tempFolder.newFolder("workspace_legacy")
        File(ws, "RECOVERY.md").writeText("old")
        File(ws, "cards").mkdirs()
        File(ws, "cards/whatsapp.md").writeText("old")
        val mixed = tempFolder.newFolder("workspace_legacy_mixed")
        File(mixed, "cards").mkdirs()
        File(mixed, "cards/whatsapp.md").writeText("old")
        File(mixed, "cards/mine.md").writeText("keep me")

        WorkspaceSeeder.seedFrom(ws, bundled)
        WorkspaceSeeder.seedFrom(mixed, bundled)

        assertFalse(File(ws, "RECOVERY.md").exists())
        assertFalse(File(ws, "cards").exists())
        assertFalse(File(mixed, "cards/whatsapp.md").exists())
        assertEquals("keep me", File(mixed, "cards/mine.md").readText())
    }

    @Test
    fun anUntouchedPerChatPreferencesCopyIsDeletedAndACustomizedOneKept() {
        val untouched = tempFolder.newFolder("ws_untouched")
        File(untouched, "preferences.json").writeText(LEGACY_DEFAULT)
        val customized = tempFolder.newFolder("ws_customized")
        File(customized, "preferences.json").writeText(SIGNAL)

        WorkspaceSeeder.seed(untouched, null)
        WorkspaceSeeder.seed(customized, null)

        assertFalse(File(untouched, "preferences.json").exists())
        assertEquals(SIGNAL, File(customized, "preferences.json").readText())
    }

    @Test
    fun globalPreferencesStartFromTheBundledDefaults() {
        val home = tempFolder.newFolder("home_fresh")
        WorkspaceSeeder.ensureGlobalPreferences(home, tempFolder.newFolder("sessions_empty"), bundled)
        assertEquals(BUNDLED_PREFERENCES, WorkspaceSeeder.preferencesFile(home).readText())
    }

    @Test
    fun globalPreferencesInheritTheNewestCustomizedChatCopy() {
        // A user who taught an older release "I use Signal" must not lose it.
        val sessions = tempFolder.newFolder("sessions")
        chatPreferences(sessions, "a", SIGNAL, modified = 2_000)
        chatPreferences(sessions, "b", WAZE, modified = 1_000)
        chatPreferences(sessions, "c", LEGACY_DEFAULT, modified = 9_000)
        val home = tempFolder.newFolder("home_migrate")

        WorkspaceSeeder.ensureGlobalPreferences(home, sessions, bundled)

        assertEquals(SIGNAL, WorkspaceSeeder.preferencesFile(home).readText())
    }

    @Test
    fun globalPreferencesAreNeverOverwritten() {
        val home = tempFolder.newFolder("home_existing")
        WorkspaceSeeder.preferencesFile(home).writeText(WAZE)
        val sessions = tempFolder.newFolder("sessions_other")
        chatPreferences(sessions, "a", SIGNAL, modified = 5_000)

        WorkspaceSeeder.ensureGlobalPreferences(home, sessions, bundled)

        assertEquals(WAZE, WorkspaceSeeder.preferencesFile(home).readText())
    }

    @Test
    fun installDefaultSkillsWritesThePreferencesPathAndRetiresOldSkills() {
        val home = tempFolder.newFolder("home")
        val legacy = File(home, ".codex/skills/device-automation/SKILL.md")
        legacy.parentFile!!.mkdirs()
        legacy.writeText("legacy")
        val retired = File(home, ".agents/skills/recovery-and-safety/SKILL.md")
        retired.parentFile!!.mkdirs()
        retired.writeText("retired")
        val userOwn = File(home, ".agents/skills/my-skill/SKILL.md")
        userOwn.parentFile!!.mkdirs()
        userOwn.writeText("mine")

        WorkspaceSeeder.installDefaultSkills(home) { relativePath ->
            val name = relativePath.substringBefore('/')
            when {
                relativePath.endsWith(".sh") -> "#!/system/bin/sh\r\nDATA=\"${WorkspaceSeeder.QUICK_ACTIONS_DIR_PLACEHOLDER}\"\r\n"
                relativePath.endsWith(".tsv") -> "a\tb\r\n"
                else -> "---\nname: $name\ndescription: d\n---\n\n$name at ${WorkspaceSeeder.PREFERENCES_PATH_PLACEHOLDER} " +
                    "${WorkspaceSeeder.SKILLS_DIR_PLACEHOLDER}\n"
            }.toByteArray()
        }

        for (name in listOf("device-capabilities", "device-automation", "app-cards", "user-preferences", "quick-actions", "workflows")) {
            assertTrue("$name should be installed", File(home, ".agents/skills/$name/SKILL.md").isFile)
        }
        val script = File(home, ".agents/skills/quick-actions/scripts/act.sh").readText()
        assertFalse("scripts must reach the phone with LF endings", script.contains('\r'))
        assertTrue(script.contains(WorkspaceSeeder.quickActionsDir(home).absolutePath))
        assertTrue(File(home, ".agents/skills/quick-actions/scripts/intents.tsv").isFile)
        assertTrue(
            File(home, ".agents/skills/quick-actions/SKILL.md").readText()
                .contains(File(home, ".agents/skills").absolutePath),
        )
        val preferencesSkill = File(home, ".agents/skills/user-preferences/SKILL.md").readText()
        assertTrue(preferencesSkill.contains(WorkspaceSeeder.preferencesFile(home).absolutePath))
        assertFalse(preferencesSkill.contains(WorkspaceSeeder.PREFERENCES_PATH_PLACEHOLDER))
        assertFalse("retired skill must be removed", retired.exists())
        assertEquals("the user's own skills stay", "mine", userOwn.readText())
        assertFalse("legacy CODEX_HOME skill copy should be removed", legacy.exists())
    }

    @Test
    fun jevSkillFollowsOptInForBothEngines() {
        val home = tempFolder.newFolder("codex")
        val claude = tempFolder.newFolder("claude")
        for (enabled in listOf(false, true, false)) {
            WorkspaceSeeder.seedSkills(home, claude, enabled, fakeSkills)
            assertEquals(enabled, File(home, ".agents/skills/jev/SKILL.md").isFile)
            assertEquals(enabled, File(claude, ".claude/skills/jev/SKILL.md").isFile)
        }
    }

    @Test
    fun installDefaultSkillsAlsoFillsTheClaudeSkillsDir() {
        val home = tempFolder.newFolder("home_both")
        val claudeHome = tempFolder.newFolder("claude_home")
        val claudeSkills = File(claudeHome, ".claude/skills")
        val stale = File(claudeSkills, "device-automation/old-notes.md")
        stale.parentFile!!.mkdirs()
        stale.writeText("stale managed file")
        val retired = File(claudeSkills, "recovery-and-safety/SKILL.md")
        retired.parentFile!!.mkdirs()
        retired.writeText("retired")
        val userOwn = File(claudeSkills, "my-skill/SKILL.md")
        userOwn.parentFile!!.mkdirs()
        userOwn.writeText("mine")

        WorkspaceSeeder.installDefaultSkills(home, claudeHome, fakeSkills)

        for (root in listOf(File(home, ".agents/skills"), claudeSkills)) {
            for (name in listOf("device-capabilities", "device-automation", "app-cards", "user-preferences", "quick-actions", "workflows")) {
                assertTrue("$name should be installed in $root", File(root, "$name/SKILL.md").isFile)
            }
            assertTrue(File(root, "quick-actions/scripts/intents.tsv").isFile)
        }
        // Data paths are shared with Codex; only the skills root is Claude's own.
        val preferencesSkill = File(claudeSkills, "user-preferences/SKILL.md").readText()
        assertTrue(preferencesSkill.contains(WorkspaceSeeder.preferencesFile(home).absolutePath))
        assertFalse(preferencesSkill.contains(WorkspaceSeeder.PREFERENCES_PATH_PLACEHOLDER))
        assertTrue(File(claudeSkills, "quick-actions/SKILL.md").readText().contains(claudeSkills.absolutePath))
        val script = File(claudeSkills, "quick-actions/scripts/act.sh").readText()
        assertFalse(script.contains('\r'))
        assertTrue(script.contains(WorkspaceSeeder.quickActionsDir(home).absolutePath))
        assertFalse("a stale file in a managed skill must go", stale.exists())
        assertFalse("retired skill must be removed", retired.exists())
        assertEquals("the user's own skills stay", "mine", userOwn.readText())
    }

    @Test
    fun withoutAClaudeHomeOnlyTheCodexSkillsAreInstalled() {
        val home = tempFolder.newFolder("home_codex_only")

        WorkspaceSeeder.installDefaultSkills(home, null, fakeSkills)

        assertTrue(File(home, ".agents/skills/device-automation/SKILL.md").isFile)
        assertFalse(File(home, ".claude").exists())
    }

    @Test
    fun seedRemovesOnlyManagedWorkspaceSkillDuplicates() {
        val ws = tempFolder.newFolder("workspace_cleanup")
        val oldManaged = File(ws, ".agents/skills/device-automation/SKILL.md")
        oldManaged.parentFile!!.mkdirs()
        oldManaged.writeText("old managed copy")
        val unrelated = File(ws, ".agents/skills/custom-user-skill/SKILL.md")
        unrelated.parentFile!!.mkdirs()
        unrelated.writeText("keep me")

        WorkspaceSeeder.seed(ws, null)

        assertFalse(oldManaged.exists())
        assertTrue("unrelated skills must remain untouched", unrelated.isFile)
        assertEquals("keep me", unrelated.readText())
    }

    @Test fun seedRemovesALinkUnderAgentsSkillsWithoutFollowingIt() = seedRemovesALinkWithoutFollowingIt(".agents/skills")

    @Test fun seedRemovesALinkUnderCodexSkillsWithoutFollowingIt() = seedRemovesALinkWithoutFollowingIt(".codex/skills")

    @Test fun seedRemovesALinkUnderSkillsWithoutFollowingIt() = seedRemovesALinkWithoutFollowingIt("skills")

    // The agent can write in its workspace, so a link may sit where an old
    // managed skill copy used to be. Removing it must not reach its target.
    private fun seedRemovesALinkWithoutFollowingIt(parent: String) {
        val ws = tempFolder.newFolder("workspace_link")
        val outside = tempFolder.newFolder("outside_link")
        val kept = File(outside, "keep.txt").apply { writeText("keep") }
        val link = File(ws, "$parent/device-automation")
        makeDirectoryLink(link, outside)

        WorkspaceSeeder.seedFrom(ws, bundled)

        assertTrue("$parent: the file the link points to was deleted", kept.isFile)
        assertEquals("keep", kept.readText())
        assertFalse("$parent: the link itself is removed", existsNoFollow(link))
    }

    @Test
    fun seedDoesNotEnterALinkedSkillsFolder() {
        val ws = tempFolder.newFolder("workspace_linked_parent")
        val outside = tempFolder.newFolder("outside_skills")
        val kept = File(outside, "device-automation/SKILL.md").apply { parentFile!!.mkdirs(); writeText("keep") }
        makeDirectoryLink(File(ws, ".agents/skills"), outside)

        WorkspaceSeeder.seedFrom(ws, bundled)

        assertTrue("a skill outside the workspace was deleted through a linked .agents/skills", kept.isFile)
        assertEquals("keep", kept.readText())
    }

    @Test
    fun installRemovesALinkAtASkillNameWithoutFollowingIt() {
        val skills = File(assetRoot(), "skills")
        val home = tempFolder.newFolder("home_link")
        val outside = tempFolder.newFolder("outside_install")
        val kept = File(outside, "keep.txt").apply { writeText("keep") }
        makeDirectoryLink(File(home, ".agents/skills/device-automation"), outside)
        makeDirectoryLink(File(home, ".agents/skills/recovery-and-safety"), outside)

        WorkspaceSeeder.installDefaultSkills(home) { relativePath -> File(skills, relativePath).readBytes() }

        assertTrue("the file the link points to was deleted", kept.isFile)
        assertTrue(File(home, ".agents/skills/device-automation/SKILL.md").isFile)
        assertFalse(existsNoFollow(File(home, ".agents/skills/recovery-and-safety")))
    }

    @Test
    fun seedReplacesALinkAtAgentsMdWithoutWritingThroughIt() {
        // seedFrom is what every workspace(id) call runs. (The workspace
        // module's Robolectric tests have no agent_stack assets, so a store
        // test would write no AGENTS.md at all.)
        val ws = tempFolder.newFolder("workspace_agents_link")
        val outside = File(tempFolder.newFolder("outside_agents"), "notes.md").apply { writeText("outside") }
        val agents = File(ws, "AGENTS.md")
        makeFileLink(agents, outside)

        WorkspaceSeeder.seedFrom(ws, bundled)

        assertEquals("the file the link points to was written", "outside", outside.readText())
        assertTrue(java.nio.file.Files.isRegularFile(agents.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
        assertFalse(java.nio.file.Files.isSymbolicLink(agents.toPath()))
        assertEquals(BUNDLED_AGENTS, agents.readText())
    }

    @Test
    fun globalPreferencesReplaceALinkWithoutWritingThroughIt() {
        val home = tempFolder.newFolder("home_prefs_link")
        val outside = File(tempFolder.newFolder("outside_prefs"), "empty.json").apply { writeText("") }
        val global = WorkspaceSeeder.preferencesFile(home)
        makeFileLink(global, outside)

        WorkspaceSeeder.ensureGlobalPreferences(home, tempFolder.newFolder("sessions_prefs_link"), bundled)

        assertEquals("the file the link points to was written", "", outside.readText())
        assertFalse(java.nio.file.Files.isSymbolicLink(global.toPath()))
        assertEquals(BUNDLED_PREFERENCES, global.readText())
    }

    @Test
    fun installReplacesALinkedSkillsFolderWithARealOne() {
        val skills = File(assetRoot(), "skills")
        val home = tempFolder.newFolder("home_linked_skills")
        val outside = tempFolder.newFolder("outside_linked_skills")
        val kept = File(outside, "device-automation/SKILL.md").apply { parentFile!!.mkdirs(); writeText("keep") }
        val skillsDir = File(home, ".agents/skills")
        makeDirectoryLink(skillsDir, outside)

        WorkspaceSeeder.installDefaultSkills(home) { relativePath -> File(skills, relativePath).readBytes() }

        assertEquals("a folder outside home was written through the linked skills folder", "keep", kept.readText())
        assertEquals(listOf("device-automation"), outside.list()!!.toList())
        assertEquals(skillsDir.toPath().toRealPath(), home.toPath().toRealPath().resolve(".agents").resolve("skills"))
        assertTrue(File(skillsDir, "device-automation/SKILL.md").isFile)
    }

    @Test
    fun installReplacesALinkedAgentsFolderWithARealOne() {
        val skills = File(assetRoot(), "skills")
        val home = tempFolder.newFolder("home_linked_agents")
        val outside = tempFolder.newFolder("outside_linked_agents")
        val kept = File(outside, "skills/device-automation/SKILL.md").apply { parentFile!!.mkdirs(); writeText("keep") }
        makeDirectoryLink(File(home, ".agents"), outside)

        WorkspaceSeeder.installDefaultSkills(home) { relativePath -> File(skills, relativePath).readBytes() }

        assertEquals("a folder outside home was written through a linked .agents", "keep", kept.readText())
        val skillsDir = File(home, ".agents/skills")
        assertEquals(skillsDir.toPath().toRealPath(), home.toPath().toRealPath().resolve(".agents").resolve("skills"))
        assertTrue(File(skillsDir, "device-automation/SKILL.md").isFile)
    }

    @Test
    fun everyShippedSkillFolderIsInstalledWithAllOfItsFiles() {
        // agent-ui and media-output-check shipped as assets but were left out
        // of the install list, so Mike could not find their SKILL.md.
        val skills = File(assetRoot(), "skills")
        val home = tempFolder.newFolder("home_real_assets")
        WorkspaceSeeder.installDefaultSkills(home) { relativePath -> File(skills, relativePath).readBytes() }

        val installed = File(home, ".agents/skills")
        assertEquals(skills.list()!!.toSet(), WorkspaceSeeder.DEFAULT_SKILL_NAMES.toSet())
        for (folder in skills.listFiles()!!) {
            val shipped = folder.walkTopDown().filter { it.isFile }.map { it.relativeTo(folder).invariantSeparatorsPath }.toSet()
            val copied = File(installed, folder.name).walkTopDown().filter { it.isFile }
                .map { it.relativeTo(File(installed, folder.name)).invariantSeparatorsPath }.toSet()
            assertEquals("every file of ${folder.name} is installed", shipped, copied)
        }
    }

    private fun chatPreferences(sessions: File, id: String, content: String, modified: Long) {
        val file = File(sessions, "$id/workspace/preferences.json")
        file.parentFile!!.mkdirs()
        file.writeText(content)
        file.setLastModified(modified)
    }

    private val fakeSkills: (String) -> ByteArray = { relativePath ->
        val name = relativePath.substringBefore('/')
        when {
            relativePath.endsWith(".sh") -> "#!/system/bin/sh\r\nDATA=\"${WorkspaceSeeder.QUICK_ACTIONS_DIR_PLACEHOLDER}\"\r\n"
            relativePath.endsWith(".tsv") -> "a\tb\r\n"
            else -> "---\nname: $name\ndescription: d\n---\n\n$name at ${WorkspaceSeeder.PREFERENCES_PATH_PLACEHOLDER} " +
                "${WorkspaceSeeder.SKILLS_DIR_PLACEHOLDER}\n"
        }.toByteArray()
    }

    private val bundled: (String) -> ByteArray = { path ->
        when (path) {
            "AGENTS.md" -> BUNDLED_AGENTS.toByteArray()
            "preferences.json" -> BUNDLED_PREFERENCES.toByteArray()
            else -> error("unexpected asset $path")
        }
    }

    @Test
    fun noWorkflowDefinitionShipsWithTheApp() {
        // A definition names one phone's screen ids; Settings search on a
        // Nothing phone and on a Xiaomi share none. The agent learns each
        // sequence on the phone it runs on instead.
        assertFalse(File(assetRoot(), "workflows").exists())
    }

    private fun assetRoot(): File =
        generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "app/src/main/assets/agent_stack") }
            .first { it.isDirectory }

    private companion object {
        const val BUNDLED_AGENTS = "# Bundled harness\n"
        const val BUNDLED_PREFERENCES = "{\"apps\":{}}"
        const val SIGNAL = """{"apps":{"messaging":"Signal"}}"""
        const val WAZE = """{"apps":{"maps":"Waze"}}"""
        const val LEGACY_DEFAULT = """{
  "apps": {
    "messaging": "WhatsApp",
    "browser": "Chrome",
    "maps": "Google Maps",
    "music": "YouTube"
  },
  "addresses": {},
  "contacts": {},
  "defaults": {
    "confirm_destructive": true
  }
}"""
    }
}
