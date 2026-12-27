package dev.androidagent.remote

import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put

/** Application-owned helper files only; no transcript or auth token is written to disk. */
internal object CodexRelayScripts {
    data class Instance(val token: String, val folder: String) {
        val script get() = "$folder/relay.ps1"
        val metadata get() = "$folder/connection.json"
    }

    suspend fun install(link: SshLink, probe: HostProbe, scratch: File, clientId: String? = null): Instance {
        clientId?.let(ClaudeSessionFiles::requireId)
        val token = UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "")
        val namespace = clientId?.let { "$it/" }.orEmpty()
        val instance = Instance(token, probe.home.replace('\\', '/') + "/.hey-mike/codex-relay/$namespace$token")
        val local = File(scratch, token).apply { check(mkdirs() || isDirectory) { "Could not prepare Codex relay" } }
        try {
            for (name in listOf("relay.cs", "relay.ps1")) {
                val source = File(local, name)
                CodexRelayScripts::class.java.getResourceAsStream("/codex-relay/$name").use { resource ->
                    checkNotNull(resource) { "Codex relay helper is missing from this build" }
                    source.outputStream().use { resource.copyTo(it) }
                }
                link.upload(source, "${instance.folder}/$name", replace = false)
            }
        } finally {
            // These two files and this directory were created above for this instance.
            listOf("relay.cs", "relay.ps1").forEach { File(local, it).delete() }
            local.delete()
        }
        return instance
    }

    /** No sign-in data is included; callers supply only process arguments and launch settings. */
    fun launchConfig(exe: String, args: List<String>, cwd: String, env: Map<String, String>, owner: String? = null): String {
        require((listOf(exe, cwd) + args + env.values).none { '\u0000' in it })
        require(env.keys.all { it.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) })
        return buildJsonObject {
            put("executable", exe)
            put("arguments", buildJsonArray { args.forEach { add(it) } })
            put("cwd", cwd)
            owner?.let { put("owner", it) }
            put("environment", buildJsonObject { env.forEach { (key, value) -> put(key, value) } })
        }.toString()
    }

    /**
     * [owner] names the lock one relay holds at a time (a launch config carries its own).
     * Taking it over first ends the earlier relay that holds it, so startup may take a little longer.
     */
    fun start(instance: Instance, exe: String? = null, owner: String? = null): String {
        val launch = if (exe == null) "-LaunchConfig \"${instance.folder}/launch.json\"" else "-Executable \"$exe\"" +
            owner?.let { " -Owner \"$it\"" }.orEmpty()
        require('"' !in (exe ?: instance.folder) && '"' !in owner.orEmpty())
        return WindowsHost.powershell("""
        ${'$'}ErrorActionPreference='Stop'
        ${'$'}script=${quote(instance.script)}
        ${'$'}metadata=${quote(instance.metadata)}
        ${'$'}arguments='-NoProfile -NonInteractive -ExecutionPolicy Bypass -WindowStyle Hidden -File "' + ${'$'}script + '" -Mode host ' + ${quote(launch)} + ' -Token ${instance.token} -Metadata "' + ${'$'}metadata + '"'
        Add-Type -Path (Join-Path (Split-Path -Parent ${'$'}script) 'relay.cs') -ReferencedAssemblies 'System.Web.Extensions'
        ${'$'}started=[MikeCodexRelay]::StartDetached((Get-Command powershell.exe).Source, ${'$'}arguments)
        ${'$'}deadline=[DateTime]::UtcNow.AddSeconds(${STARTUP_SECONDS})
        do {
            if (Test-Path -LiteralPath ${'$'}metadata) {
                try {
                    ${'$'}ready=Get-Content -LiteralPath ${'$'}metadata -Raw | ConvertFrom-Json
                    if (${'$'}ready.port -gt 0 -and ${'$'}ready.pid -eq ${'$'}started -and
                        [MikeCodexRelay]::Ready([int]${'$'}ready.port, '${instance.token}')) {
                        'HEYMIKE {"ready":true}'; exit 0
                    }
                    if (${'$'}ready.ended) { throw 'Codex relay ended during startup' }
                } catch { if ([DateTime]::UtcNow -ge ${'$'}deadline) { throw } }
            }
            Start-Sleep -Milliseconds 100
        } while ([DateTime]::UtcNow -lt ${'$'}deadline)
        throw 'Codex relay did not start'
    """.trimIndent())
    }

    /**
     * Ends the relay that holds [owner], and with it the engine that relay started. It is found
     * by the PID and start time the relay itself recorded, so a reused PID is never touched.
     */
    fun end(owner: String): String {
        require(owner.none { it == '"' || it < ' ' })
        return WindowsHost.powershell("""
            ${'$'}ErrorActionPreference='Stop'
            ${'$'}owner=${quote(owner)}
            function Held { if (-not (Test-Path -LiteralPath ${'$'}owner)) { return ${'$'}false }; try { ([IO.File]::Open(${'$'}owner,'Open','ReadWrite','None')).Close(); return ${'$'}false } catch { return ${'$'}true } }
            if (Held) {
                ${'$'}old=Get-Content -LiteralPath ([IO.File]::ReadAllText(${'$'}owner + '.relay').Trim()) -Raw | ConvertFrom-Json
                foreach (${'$'}one in @(${'$'}old.child,${'$'}old.childTicks),@(${'$'}old.pid,${'$'}old.startedTicks)) {
                    if (-not ${'$'}one[0] -or -not ${'$'}one[1]) { continue }
                    try { ${'$'}p=[Diagnostics.Process]::GetProcessById([int]${'$'}one[0]) } catch { continue }
                    if (${'$'}p.StartTime.ToUniversalTime().Ticks -eq [long]${'$'}one[1]) { try { ${'$'}p.Kill() } catch { }; [void]${'$'}p.WaitForExit(5000) }
                }
                ${'$'}end=[DateTime]::UtcNow.AddSeconds(5)
                while ((Held) -and [DateTime]::UtcNow -lt ${'$'}end) { Start-Sleep -Milliseconds 100 }
            }
            'HEYMIKE ' + (ConvertTo-Json -Compress -InputObject @{ended=-not (Held)})
        """.trimIndent())
    }

    fun attach(instance: Instance, after: Long): String {
        require(after >= 0)
        return WindowsHost.powershell("""
            & ${quote(instance.script)} -Mode attach -Token '${instance.token}' -Metadata ${quote(instance.metadata)} -After $after
        """.trimIndent())
    }

    fun endpoint(instance: Instance): String = WindowsHost.powershell("""
        & ${quote(instance.script)} -Mode endpoint -Metadata ${quote(instance.metadata)}
    """.trimIndent())

    fun attach(link: SshLink, instance: Instance, after: Long): Process {
        require(after >= 0)
        val result = try {
            link.run(endpoint(instance), 30_000)
        } catch (error: IllegalStateException) {
            // run() uses this exact error for a command whose SSH streams never
            // finished. This says nothing about the retained process's state.
            if (error.message == "The computer did not answer within 30 s") throw IOException("Relay endpoint timed out", error)
            throw error
        }
        val process = link.loopback(endpointPort(result))
        try {
            process.outputStream.write("H1 ${instance.token} $after\n".toByteArray(Charsets.UTF_8))
            process.outputStream.flush()
            return process
        } catch (error: Exception) {
            process.destroy()
            throw error
        }
    }

    internal fun endpointPort(result: ExecResult): Int {
        if (result.stdout.lineSequence().any { it.trim() == "F Relay ended" }) {
            throw CodexRelayProcess.RelayEnded("Codex relay ended. Task outcome is unknown.")
        }
        if (result.exitCode != 0) throw IOException("Could not read the retained relay endpoint")
        val port = WindowsHost.payload(result)["port"]?.toString()?.toIntOrNull()
        check(port != null && port in 1..65535) { "Invalid retained relay endpoint" }
        return port
    }

    private fun quote(text: String): String = "'" + text.replace("'", "''") + "'"

    /** Taking an owner over from an earlier relay may wait up to 20 s for its lock. */
    const val STARTUP_SECONDS = 40
    /** The SSH command that runs [start] gets a little longer than the script itself. */
    const val START_TIMEOUT_MS = (STARTUP_SECONDS + 15) * 1_000L
}
