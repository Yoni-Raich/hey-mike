package dev.androidagent.runtime.desktop

import dev.androidagent.core.EngineAccountState
import dev.androidagent.core.EngineErrorException
import dev.androidagent.core.EngineFailureKind
import dev.androidagent.core.RuntimePhase
import dev.androidagent.remote.ExecResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DesktopAntigravityHostTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun locatorFindsRealExeInPathOrLocalAppDataAndRejectsShims() {
        val root = tmp.newFolder()
        val pathBin = File(root, "path-bin").apply { mkdirs() }
        val localAppData = File(root, "local-app-data").apply { mkdirs() }
        // Only a .cmd shim on PATH must be rejected.
        File(pathBin, "agy.cmd").writeText("@echo off")
        val localExe = File(localAppData, "agy/bin/agy.exe").apply {
            parentFile.mkdirs()
            writeText("fake-exe")
        }

        val locator = AntigravityLocator(
            env = { mapOf("PATH" to pathBin.absolutePath, "LOCALAPPDATA" to localAppData.absolutePath) },
            windows = true,
            version = { "1.4.2" },
        )
        val candidates = locator.candidates()
        assertEquals(listOf(localExe.toPath().toRealPath().toFile()), candidates)
        val installed = locator.locate()
        assertNotNull(installed)
        assertEquals("1.4.2", installed!!.version)
    }

    @Test fun hostReportsMissingThenReadyListsModelsReadsUsageAndProbesAccountWithoutLogin() = runBlocking {
        val root = tmp.newFolder()
        val paths = DesktopPaths(root)
        val binDir = File(root, "bin").apply { mkdirs() }
        val exe = File(binDir, "agy.exe")

        var cliMode = "ok"
        val locator = AntigravityLocator(
            env = { mapOf("PATH" to binDir.absolutePath) },
            windows = true,
            version = { "1.5.0" },
        )
        val host = DesktopAntigravityHost(
            paths = paths,
            locator = locator,
            inherited = { mapOf("PATH" to binDir.absolutePath) },
            command = { file, args -> listOf(file.path) + args },
            runOneShot = { _, args, _ ->
                when (cliMode) {
                    "ok" -> when (args.first()) {
                        "models" -> ExecResult(stdout = "gemini-4-neon-high\tGemini 4 Neon (High)\nclaude-sonnet\tClaude Sonnet", stderr = "", exitCode = 0)
                        "-p" -> ExecResult(stdout = """{"status":"SUCCESS","command":{"data":{"groups":[{"name":"Gemini models","buckets":[{"name":"5-hour limit","window":"5h","remaining_fraction":0.8,"reset_time":"2026-12-16T00:00:00Z"}]}]}}}""", stderr = "", exitCode = 0)
                        else -> ExecResult(stdout = "", stderr = "", exitCode = 0)
                    }
                    "sign_out" -> ExecResult(stdout = "", stderr = "Error: Not authenticated. Run agy acp --login.", exitCode = 1)
                    else -> ExecResult(stdout = "", stderr = "Command timed out after 20s", exitCode = 124)
                }
            },
        )

        // Missing before executable exists.
        host.prepare()
        assertEquals(RuntimePhase.MISSING, host.status.value.phase)
        assertEquals(EngineAccountState.Unknown, host.probeAccount())

        // Ready once executable exists.
        exe.writeText("fake-exe")
        host.prepare()
        assertEquals(RuntimePhase.READY, host.status.value.phase)
        assertEquals("1.5.0", host.status.value.version)

        val models = host.listModels()
        assertEquals(listOf("agy/gemini-4-neon-high", "agy/claude-sonnet"), models.map { it.id })
        assertTrue(host.probeAccount() is EngineAccountState.SignedIn)

        val usage = host.readUsage()
        assertEquals(1, usage.limits.size)
        assertEquals(20.0, usage.limits.first().usedPercent!!, 0.5)

        // Explicit sign-out surfaces SignInRequired with host login hint.
        cliMode = "sign_out"
        val signOutState = host.probeAccount()
        assertTrue(signOutState is EngineAccountState.SignInRequired)
        assertTrue((signOutState as EngineAccountState.SignInRequired).actionHint.contains("agy acp --login"))
        val err = runCatching { host.listModels() }.exceptionOrNull() as EngineErrorException
        assertEquals(EngineFailureKind.SIGN_IN_REQUIRED, err.category)

        // Transient timeout returns Unknown rather than falsely claiming sign-out.
        cliMode = "timeout"
        assertEquals(EngineAccountState.Unknown, host.probeAccount())
        host.stopAll()
    }
}
