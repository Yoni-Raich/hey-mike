package dev.androidagent.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.util.Base64

/** What a probe learned about a computer. */
data class HostProbe(
    val computerName: String,
    val home: String,
    val arch: String,
    /** Where the pinned app-server lives, installed or not. */
    val appServer: String,
    val installed: Boolean,
    /** Windows: OpenSSH's DefaultShell is PowerShell rather than cmd. */
    val powerShellDefault: Boolean = false,
    val codexVersion: String = WindowsHost.CODEX_VERSION,
)

/** One folder level, for the picker. */
data class FolderListing(
    val path: String,
    val parent: String?,
    val folders: List<String>,
    val drives: List<String>,
    /** The folder is a git repository root. */
    val isGitRepo: Boolean,
)

/**
 * Everything Hey Mike runs on a Windows computer, as text.
 *
 * Every script goes through `powershell.exe -EncodedCommand`, which reads the
 * same under OpenSSH's default cmd shell and under PowerShell, and needs no
 * quoting of the script itself. Scripts end with one `HEYMIKE {json}` line so
 * their result is found among whatever else a profile or module prints.
 *
 * The app-server is the official Codex release pinned for the phone, fetched
 * by the computer from GitHub and checked against the hashes below before it
 * is unpacked. It runs as the signed-in user with their own `~/.codex`
 * config, skills and MCP servers. RemoteHub supplies Mike's active ChatGPT
 * account to this app-server over SSH before any Codex call.
 */
object WindowsHost : HostScripts {
    const val CODEX_VERSION = "0.177.3"

    /** sha256 of `codex-app-server-package-<arch>-pc-windows-msvc.tar.gz`, rust-v0.177.3. */
    val PACKAGE_SHA256 = mapOf(
        "x86_64" to "2dd369cfcba5c45c9eac0e7190f470725a5583643e131830968d39d656a39943",
        "aarch64" to "97392dd949fc3d852e845c5d0e72c41a51e2330e48f60f2fd3f5501646045c62",
    )

    private const val MARKER = "HEYMIKE "

    private val PRELUDE = """
        ${'$'}ProgressPreference='SilentlyContinue'
        ${'$'}ErrorActionPreference='Stop'
        ${'$'}v='$CODEX_VERSION'
        ${'$'}arch=if (${'$'}env:PROCESSOR_ARCHITECTURE -eq 'ARM64') {'aarch64'} else {'x86_64'}
        ${'$'}root=Join-Path ${'$'}env:LOCALAPPDATA "HeyMike\codex\${'$'}v"
        ${'$'}exe=Join-Path ${'$'}root 'bin\codex-app-server.exe'
    """.trimIndent()

    fun probeScript(): String = """
        $PRELUDE
        ${'$'}shell=''
        try { ${'$'}shell=(Get-ItemProperty -Path 'HKLM:\SOFTWARE\OpenSSH' -Name DefaultShell -ErrorAction Stop).DefaultShell } catch {}
        ${'$'}o=[ordered]@{computer=${'$'}env:COMPUTERNAME; home=${'$'}env:USERPROFILE; arch=${'$'}arch; exe=${'$'}exe; installed=(Test-Path -LiteralPath ${'$'}exe); shell=${'$'}shell}
        ${asciiJson("ConvertTo-Json -Compress -InputObject ${'$'}o")}
    """.trimIndent()

    fun installScript(): String = """
        $PRELUDE
        [Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12
        ${'$'}sha=@{x86_64='${PACKAGE_SHA256.getValue("x86_64")}';aarch64='${PACKAGE_SHA256.getValue("aarch64")}'}[${'$'}arch]
        if (-not (Test-Path -LiteralPath ${'$'}exe)) {
          ${'$'}tmp=Join-Path ${'$'}env:TEMP "heymike-codex-${'$'}v-${'$'}arch.tar.gz"
          Invoke-WebRequest -UseBasicParsing -Uri "https://github.com/openai/codex/releases/download/rust-v${'$'}v/codex-app-server-package-${'$'}arch-pc-windows-msvc.tar.gz" -OutFile ${'$'}tmp
          ${'$'}got=(Get-FileHash -Algorithm SHA256 -LiteralPath ${'$'}tmp).Hash.ToLower()
          if (${'$'}got -ne ${'$'}sha) { Remove-Item -LiteralPath ${'$'}tmp -Force; throw "The Codex download did not match its checksum (${'$'}got)." }
          ${'$'}stage=${'$'}root + '.part'
          if (Test-Path -LiteralPath ${'$'}stage) { Remove-Item -LiteralPath ${'$'}stage -Recurse -Force }
          New-Item -ItemType Directory -Force -Path ${'$'}stage | Out-Null
          tar.exe -xzf ${'$'}tmp -C ${'$'}stage
          if (${'$'}LASTEXITCODE -ne 0) { throw "Unpacking Codex failed (tar exit ${'$'}LASTEXITCODE)." }
          Remove-Item -LiteralPath ${'$'}tmp -Force
          if (Test-Path -LiteralPath ${'$'}root) { Remove-Item -LiteralPath ${'$'}root -Recurse -Force }
          Move-Item -LiteralPath ${'$'}stage -Destination ${'$'}root
        }
        ${asciiJson("ConvertTo-Json -Compress -InputObject ([ordered]@{exe=${'$'}exe; installed=(Test-Path -LiteralPath ${'$'}exe)})")}
    """.trimIndent()

    override fun probe(): String = powershell(probeScript())

    /** A Codex lock is a file another process has open without sharing. */
    override fun threadBusy(threadId: String): String {
        require(threadId.matches(LinuxHost.THREAD_ID)) { "Unexpected thread id" }
        return powershell(
            """
            ${'$'}h=if (${'$'}env:CODEX_HOME) { ${'$'}env:CODEX_HOME } else { Join-Path ${'$'}env:USERPROFILE '.codex' }
            ${'$'}f=Join-Path ${'$'}h 'thread-writer-locks\$threadId.lock'
            ${'$'}busy=${'$'}false
            if (Test-Path -LiteralPath ${'$'}f) { try { ${'$'}s=[IO.File]::Open(${'$'}f,'Open','Read','None'); ${'$'}s.Close() } catch { ${'$'}busy=${'$'}true } }
            '$MARKER' + (ConvertTo-Json -Compress -InputObject ([ordered]@{busy=${'$'}busy}))
            """.trimIndent(),
        )
    }
    override fun install(): String = powershell(installScript())
    override fun list(path: String, create: Boolean): String = powershell(listScript(path, create))
    override fun appServer(probe: HostProbe): String = appServerCommand(probe)

    /** List the folders in [path] (the home folder when blank); with [create], make the folder first. */
    fun listScript(path: String, create: Boolean = false): String {
        val encoded = Base64.getEncoder().encodeToString(path.toByteArray(Charsets.UTF_8))
        val make = if (create) "New-Item -ItemType Directory -Force -Path ${'$'}p | Out-Null" else ""
        return """
            ${'$'}ErrorActionPreference='Stop'
            ${'$'}p=[Text.Encoding]::UTF8.GetString([Convert]::FromBase64String('$encoded'))
            if (${'$'}p -eq '') { ${'$'}p=${'$'}env:USERPROFILE }
            $make
            ${'$'}p=(Resolve-Path -LiteralPath ${'$'}p).ProviderPath
            ${'$'}d=@(Get-ChildItem -LiteralPath ${'$'}p -Directory -Force -ErrorAction SilentlyContinue | Where-Object { -not (${'$'}_.Attributes -band [IO.FileAttributes]::Hidden) } | Sort-Object Name | Select-Object -First 500 | ForEach-Object { ${'$'}_.Name })
            ${'$'}r=@(Get-PSDrive -PSProvider FileSystem | ForEach-Object { ${'$'}_.Root })
            ${'$'}o=[ordered]@{path=${'$'}p; parent=(Split-Path -Parent ${'$'}p); dirs=${'$'}d; drives=${'$'}r; git=(Test-Path -LiteralPath (Join-Path ${'$'}p '.git'))}
            ${asciiJson("ConvertTo-Json -Compress -InputObject ${'$'}o")}
        """.trimIndent()
    }

    /**
     * `HEYMIKE ` and the JSON [json] makes, with each letter outside ASCII
     * written as `\uXXXX`. Windows PowerShell prints to the SSH pipe in the
     * console's OEM code page, so a Hebrew folder or user name would reach
     * the phone as other letters.
     */
    internal fun asciiJson(json: String): String =
        "'$MARKER' + [regex]::Replace(($json), '[^\\x00-\\x7F]', { param(${'$'}m) '\\u{0:x4}' -f [int][char]${'$'}m.Value })"

    /** A command line that runs [script] under either Windows default shell. */
    fun powershell(script: String): String {
        val utf16 = script.toByteArray(Charsets.UTF_16LE)
        return "powershell.exe -NoLogo -NoProfile -NonInteractive -ExecutionPolicy Bypass -EncodedCommand " +
            Base64.getEncoder().encodeToString(utf16)
    }

    /**
     * Start the app-server on stdio. The path is quoted for spaces in the user
     * name; cmd keeps a quoted executable path as it is, and PowerShell needs
     * the call operator to run a quoted path rather than print it.
     */
    fun appServerCommand(probe: HostProbe): String {
        require('"' !in probe.appServer && '\'' !in probe.appServer) { "Unexpected quote in the Codex path" }
        return if (probe.powerShellDefault) "& '${probe.appServer}' --listen stdio://"
        else "\"${probe.appServer}\" --listen stdio://"
    }

    fun parseProbe(result: ExecResult): HostProbe {
        val o = payload(result)
        val shell = o.text("shell").orEmpty().lowercase()
        return HostProbe(
            computerName = o.text("computer").orEmpty(),
            home = o.text("home").orEmpty(),
            arch = o.text("arch").orEmpty(),
            appServer = o.text("exe") ?: error("The computer did not say where Codex goes"),
            installed = (o["installed"] as? JsonPrimitive)?.booleanOrNull == true,
            powerShellDefault = shell.endsWith("powershell.exe") || shell.endsWith("pwsh.exe"),
        )
    }

    fun parseBusy(result: ExecResult): Boolean =
        (payload(result)["busy"] as? JsonPrimitive)?.booleanOrNull == true

    fun parseInstall(result: ExecResult): Boolean =
        (payload(result)["installed"] as? JsonPrimitive)?.booleanOrNull == true

    fun parseListing(result: ExecResult): FolderListing {
        val o = payload(result)
        return FolderListing(
            path = o.text("path") ?: error("No folder in the answer"),
            parent = o.text("parent")?.takeIf { it.isNotBlank() },
            folders = o.strings("dirs"),
            drives = o.strings("drives"),
            isGitRepo = (o["git"] as? JsonPrimitive)?.booleanOrNull == true,
        )
    }

    /** The `HEYMIKE` line, or the script's own error in one readable line. */
    internal fun payload(result: ExecResult): JsonObject {
        val line = result.stdout.lineSequence().map { it.trim() }.lastOrNull { it.startsWith(MARKER) }
        if (line == null) {
            val reason = powershellError(result.stderr).ifBlank { result.stdout.trim().take(300) }
            throw HostScriptException(reason.ifBlank { "The computer ran the command but gave no answer (exit ${result.exitCode})." })
        }
        return Json.parseToJsonElement(line.removePrefix(MARKER)).jsonObject
    }

    /**
     * PowerShell writes errors to a redirected stderr as CLIXML. Pull out the
     * error text so the user reads a sentence, not XML.
     */
    internal fun powershellError(stderr: String): String {
        if (!stderr.trimStart().startsWith("#< CLIXML")) return stderr.trim().take(500)
        return Regex("""<S S="Error">(.*?)</S>""", RegexOption.DOT_MATCHES_ALL).findAll(stderr)
            .joinToString("") { it.groupValues[1] }
            .replace("_x000D_", "").replace("_x000A_", " ")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").replace("&quot;", "\"").replace("&apos;", "'")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(500)
    }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    /** PowerShell writes a one-element array as a bare value; accept both. */
    private fun JsonObject.strings(key: String): List<String> = when (val value = this[key]) {
        is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        is JsonPrimitive -> listOfNotNull(value.contentOrNull)
        else -> emptyList()
    }
}
