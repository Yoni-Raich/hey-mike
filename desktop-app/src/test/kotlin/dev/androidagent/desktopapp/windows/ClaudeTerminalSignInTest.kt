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
package dev.androidagent.desktopapp.windows

import dev.androidagent.core.ClaudeEnvScrub
import dev.androidagent.runtime.desktop.ClaudeLocator
import dev.androidagent.runtime.desktop.DesktopEnvironment
import dev.androidagent.runtime.desktop.EngineProcesses
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Base64

/**
 * Nothing here starts `claude`, not even `--version`: the locator's version is a fake and `launch` only records.
 * The one test that runs PowerShell only parses the script; it starts nothing.
 */
class ClaudeTerminalSignInTest {
    private val root = Files.createTempDirectory("mike claude ").toFile()

    /** The user's profile folder: a name with spaces, quotes, `$`, a backtick, `;`, `&`, `%NAME%` and Hebrew. */
    private val profile = File(root, PowerShellTest.TRICKY).apply { mkdirs() }
    private val exe = File(File(File(profile, ".local"), "bin"), "claude.exe")
    private val inherited = linkedMapOf(
        "USERPROFILE" to profile.path,
        "HOME" to profile.path,
        "APPDATA" to "C:\\Users\\u\\AppData\\Roaming",
        "CLAUDE_CONFIG_DIR" to "C:\\Users\\u\\.claude-other",
        "HTTPS_PROXY" to "http://proxy:8080",
        "PATH" to "",
        "SystemRoot" to "C:\\Windows",
        "ANTHROPIC_API_KEY" to "sk-secret",
        "anthropic_base_url" to "http://elsewhere",
        "CLAUDE_CODE_OAUTH_TOKEN" to "token",
        "CLAUDE_CODE_USE_BEDROCK" to "1",
        "CLAUDE_CODE_SIMPLE" to "1",
    )
    private val launches = mutableListOf<Pair<String, Map<String, String>>>()

    private fun signIn(
        env: Map<String, String> = inherited,
        launch: (String, Map<String, String>) -> Unit = { s, e -> launches += s to e },
    ) = ClaudeTerminalSignIn(
        locator = ClaudeLocator(env = { env }, windows = true, version = { "2.1.293" }),
        inherited = { env },
        launch = launch,
    )

    private fun installExe() {
        exe.parentFile.mkdirs()
        exe.writeBytes(ByteArray(0))
    }

    private fun realExe(): File = exe.toPath().toRealPath().toFile()

    @After
    fun clean() {
        root.deleteRecursively()
    }

    @Test
    fun `the script starts the real claude_exe with auth and login in the profile folder`() {
        installExe()
        assertTrue(signIn().open())
        assertEquals(1, launches.size)
        val script = launches.single().first
        assertEquals(
            "Start-Process -FilePath ${PowerShell.quote(realExe().path)} -ArgumentList 'auth','login' " +
                "-WorkingDirectory ${PowerShell.quote(profile.path)}",
            script,
        )
        assertEquals(script, signIn().script(realExe(), profile))
        for (never in listOf(".cmd", ".ps1", "node")) assertFalse(never, script.contains(never, ignoreCase = true))
    }

    @Test
    fun `the environment has no ANTHROPIC_API_KEY and has NO_COLOR, from DesktopEnvironment_claude`() {
        installExe()
        assertTrue(signIn().open())
        val environment = launches.single().second
        assertEquals(DesktopEnvironment.claude(inherited, emptyMap()), environment)
        assertNull(environment["ANTHROPIC_API_KEY"])
        for (name in environment.keys) assertFalse(name, ClaudeEnvScrub.isScrubbed(name))
        for (name in inherited.keys.filter(ClaudeEnvScrub::isScrubbed)) {
            assertFalse(name, environment.keys.any { it.equals(name, ignoreCase = true) })
        }
        assertEquals("1", environment["NO_COLOR"])
        // Mike sets none of the user's own names: each is exactly what was inherited.
        for (name in listOf("HOME", "USERPROFILE", "APPDATA", "CLAUDE_CONFIG_DIR", "HTTPS_PROXY")) {
            assertEquals(name, inherited[name], environment[name])
        }
        val bare = mapOf("USERPROFILE" to profile.path, "PATH" to "")
        launches.clear()
        assertTrue(signIn(env = bare).open())
        val names = launches.single().second.keys.map { it.uppercase() }
        for (name in listOf("HOME", "APPDATA", "CLAUDE_CONFIG_DIR")) assertFalse(name, name in names)
        assertFalse(names.any { it.endsWith("_PROXY") })
    }

    @Test
    fun `a path with a quote and Hebrew letters is quoted right`() {
        installExe()
        assertTrue(signIn().open())
        val script = launches.single().first
        val decoded = String(Base64.getDecoder().decode(PowerShell.encode(script)), Charsets.UTF_16LE)
        assertEquals(script, decoded)
        val quotedProfile = "'" + profile.path.replace("'", "''").replace("’", "’’") + "'"
        assertTrue(decoded.endsWith("-WorkingDirectory $quotedProfile"))
        assertTrue(decoded.contains("שלום"))
    }

    @Test
    fun `PowerShell reads the paths of the script as data`() {
        assumeTrue(EngineProcesses.isWindows)
        installExe()
        assertTrue(signIn().open())
        val script = launches.single().first
        val out = File(root, "parsed.txt")
        val parse = """
            §tokens = §null; §errors = §null
            §ast = [System.Management.Automation.Language.Parser]::ParseInput(${PowerShell.quote(script)}, [ref]§tokens, [ref]§errors)
            §commands = @(§ast.FindAll({ param(§n) §n -is [System.Management.Automation.Language.CommandAst] }, §true))
            §lines = New-Object System.Collections.Generic.List[string]
            §lines.Add([string]§ast.EndBlock.Statements.Count)
            §lines.Add([string]§commands.Count)
            §lines.Add([string]§errors.Count)
            foreach (§e in §commands[0].CommandElements) {
                if (§e -is [System.Management.Automation.Language.CommandParameterAst]) { §lines.Add('-' + §e.ParameterName) }
                elseif (§e -is [System.Management.Automation.Language.StringConstantExpressionAst]) { §lines.Add(§e.Value) }
                elseif (§e -is [System.Management.Automation.Language.ArrayLiteralAst]) { §lines.Add(((§e.Elements | ForEach-Object { §_.Value }) -join ',')) }
                else { §lines.Add('?' + §e.GetType().Name) }
            }
            Set-Content -LiteralPath ${PowerShell.quote(out.path)} -Value §lines -Encoding UTF8
        """.trimIndent().replace('§', '$')
        PowerShellTest.run(parse)
        assertEquals(
            listOf(
                "1", "1", "0", "Start-Process", "-FilePath", realExe().path, "-ArgumentList", "auth,login",
                "-WorkingDirectory", profile.path,
            ),
            PowerShellTest.readUtf8(out).split("\r\n"),
        )
    }

    @Test
    fun `nothing found - false and no launch`() {
        assertFalse(signIn().open())
        assertFalse(signIn(env = emptyMap()).open())
        assertEquals(emptyList<Any>(), launches)
    }

    @Test
    fun `a folder holding only claude_cmd - false`() {
        val bin = File(root, "bin").apply { mkdirs() }
        File(bin, "claude.cmd").writeText("@echo off\r\n")
        File(bin, "claude.ps1").writeText("")
        File(bin, "claude").writeText("")
        assertFalse(signIn(env = inherited + ("PATH" to bin.path)).open())
        assertEquals(emptyList<Any>(), launches)
    }

    @Test
    fun `a launch that throws gives false`() {
        installExe()
        assertFalse(signIn(launch = { _, _ -> throw java.io.IOException("no PowerShell") }).open())
    }

    @Test
    fun `no USERPROFILE - the folder is user_home`() {
        val other = File(root, "other home").apply { mkdirs() }
        val exeElsewhere = File(File(File(other, ".local"), "bin"), "claude.exe")
        exeElsewhere.parentFile.mkdirs()
        exeElsewhere.writeBytes(ByteArray(0))
        val env = mapOf("PATH" to exeElsewhere.parentFile.path)
        assertTrue(signIn(env = env).open())
        val home = File(System.getProperty("user.home"))
        assertTrue(launches.single().first.endsWith("-WorkingDirectory ${PowerShell.quote(home.path)}"))
    }
}
