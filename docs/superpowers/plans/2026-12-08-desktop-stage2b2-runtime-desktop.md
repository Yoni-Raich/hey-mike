# Mike Desktop 2B-2: Engine Hosts for Windows Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A new JVM module `:runtime-desktop` that lets the existing `CodexEngine` and `ClaudeCodeEngine` run on a Windows computer: where Mike keeps its files, how an engine process is started and ended, Mike's own pinned Codex runtime, the user's own `claude.exe`, and a secret box.

**Architecture:** The engines already talk to two small interfaces of `:core`, `RuntimeHost` (Codex) and `ClaudeProcessHost` (Claude). This plan implements both for a desktop. Every child process goes through one launcher that gives it an exact environment, no console window, and a Windows Job Object, so a process and everything it started end together, also when Mike itself is killed. Nothing here knows about chats, the node or the UI: plan 2C wires these hosts into the node.

**Tech Stack:** Kotlin 2.1.0 on JVM 17, kotlinx-coroutines 1.9.0, `net.java.dev.jna:jna` and `jna-platform` (same version for both; the newest stable release on Maven Central: look it up, do not guess), `java.net.http.HttpClient`, JUnit 4.13.2, kotlinx-coroutines-test 1.9.0, `com.sun.net.httpserver.HttpServer` in tests.

**Spec:** `docs/superpowers/specs/2026-12-07-mike-desktop-design.md` (sections 1 and 3a, "Constraints"), `docs/superpowers/specs/2026-12-07-mike-node-contract-design.md` ("Desktop runtime rules"), `docs/superpowers/plans/2026-12-07-desktop-stage2-roadmap.md` (rulings 4, 9, 10 and "2B Platform"), `docs/superpowers/specs/2026-09-30-claude-subscription-design.md` (compliance rules 1 to 5). Facts about the existing code, with file and line: `.superpowers/sdd/2b2-facts.md` in the main checkout (the dispatch gives its absolute path).

## Rulings this plan is built on

These settle what the specs left open. They are decided; do not reopen them. If one turns out to be impossible, stop and report.

1. **Mike's Codex runtime has its own folder:** `<root>\runtime\codex\<version>\`. It is not the folder `<root>\codex\` that the SSH path of `:remote` installs and updates on the same computer. — Another program updates that one to "latest"; two owners of one folder is a race. — Costs one extra copy of the package (about one download) on a computer that is both.
2. **Pinned, not latest.** The version and the sha256 values are `WindowsHost.CODEX_VERSION` and `WindowsHost.PACKAGE_SHA256` of `:remote`, read, not copied. An app update brings a new pin. There is no pointer file and no update check in this plan: the pin is the pointer.
3. **Claude on the desktop uses the "computer" path of `ClaudeCodeEngine`** (`computer != null`, `computerChatArgs`, tools over stdio). No loopback server. So `ClaudeProcessHost.homeDirectory` is not split in `:core`: on the desktop it is only Mike's scratch folder for short commands, and Mike's per-chat files go where `startChat` puts them. Claude's own home and configuration folder are never set, read or written by this module, and `extendTranscript` keeps its default (`false`).
4. **Environment of `claude`.** The phone's rule always applies. When Mike itself was started from inside a Claude Code session (the inherited environment has `CLAUDECODE`), that session's variables must not reach the child, so then every inherited `CLAUDE_CODE_*` is dropped too, except `CLAUDE_CODE_GIT_BASH_PATH`. When Mike was started normally, the user's own `CLAUDE_CODE_*` settings pass through, as in their terminal. — A fixed list of session variable names would go stale with every Claude Code release; dropping all of them always would break a user's deliberate settings. — If a session variable ever appears without `CLAUDECODE`, it leaks into a child; that affects only people who start Mike from a Claude Code terminal.
5. **A tree ends as a tree, and ends with Mike.** One Job Object per engine process, with `JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE`. Ending the process ends its job. When the root process exits by itself, what is left of its tree is ended. When Mike's process dies in any way, Windows closes the job handles and every engine process dies. — "Never leave an engine process behind" is a rule of plan 2E, and only the operating system can keep it when Mike crashes. — A program an agent started on purpose to outlive the chat (a dev server) ends when that chat's engine process ends.
6. **Two Codex hosts, one class.** `codexHome = <root>\codex-home` is the account server (Mike's own sign-in). `codexHome = null` is the chat server: it runs with the user's environment untouched, so it uses the user's own Codex home, config, skills and MCP servers, including a `CODEX_HOME` the user has set. Which engine sits on which host, and the tokens between them, are plan 2C.
7. **`claude.exe` is the user's.** It is found, never bundled, downloaded or updated. Only a real `.exe` is started, never `claude.cmd`, `claude.ps1` or `cli.js`. A version below the one the protocol was written for is an error with a clear message, not a warning.
8. **Secrets:** Windows DPAPI, current-user scope, through JNA. Other systems have no secret box in this release.
9. **Words:** "Mike never reads or copies a credential file" means the files of the user's own Codex and Claude installs. `<root>\codex-home` is Mike's own and the node may read and copy its `auth.json` (plan 2C). This module does neither.

## Global Constraints

- The phone app behaves exactly as before. This plan touches phone code in three places only: a new file in `:core` (task 4), `ClaudeEnvironment.kt` in `:runtime`, which then delegates to it with no change of result (task 4), and one new public constant in `:engine-claude` (task 4). `ClaudeEnvironmentTest` is not edited and still passes.
- `:runtime-desktop` is a plain JVM module, package `dev.androidagent.runtime.desktop`: no `android.*`, no `androidx.*`. It depends on `:core` and `:remote` (`api`, for `SecretBox`, the Codex pins and, through it, the engines) and on JNA. No Animal Sniffer here: this module never ships in the APK.
- Nothing in main code reads `System.getenv`, a system property or the user's folders except through a constructor parameter with that default, so every class can be tested with a made-up environment and a temporary root.
- No test starts a real engine, signs in or out of anything, or reads, writes, lists or copies anything under `%USERPROFILE%\.codex`, `%USERPROFILE%\.claude` or any other folder of the user's Codex or Claude installs. The only real binaries ever run are in the live check of task 3 and task 4, and only as written there.
- Tests that need Windows start with `assumeTrue(isWindows)`. Every other test must pass on Linux too: CI runs this module on Ubuntu.
- Paths with spaces and non-ASCII letters must work everywhere: this user's projects live under a folder with a Hebrew name. Never build a command as one string; always a list of arguments.
- Text a host puts in `RuntimeStatus.message` or in an exception a user may see is short English, with no stack trace and no secret.
- Every source file starts with the repository's licence header (copy it from `core/src/main/kotlin/dev/androidagent/core/Contracts.kt`).
- Build with `JAVA_HOME=C:\Program Files\Android\Android Studio\jbr`, `gradlew.bat`, `--no-daemon`. Wait for every build in the foreground.
- Do not edit `.github/workflows/android.yml`, `AGENTS.md`, `docs/ARCHITECTURE.md` or `PROGRESS.md`: other work is changing them. Put what belongs there in your report; the architect adds it at merge.
- In `settings.gradle.kts` add one new line, `include(":runtime-desktop")`, as the last line of the file. Change no other line of it.
- Commits: conventional messages, no `git commit -s`, files staged by path, ending with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` and `Signed-off-by: Claude Opus 5.5 <noreply@anthropic.com>`. No push, no pull request.

## Review Focus

1. Mike is killed (Task Manager, a crash), not closed: within a few seconds no engine process and none of its children is still running. (Task 1.)
2. A root folder, a working folder and an argument with spaces and Hebrew letters: the child starts and receives each argument exactly. (Task 1.)
3. The download breaks in the middle, or the file is wrong, or Mike is closed during unpacking: there is never a version folder with half a package in it, and the next start recovers by itself. (Task 3.)
4. Environment names in another spelling (`Path`, `anthropic_api_key`, `No_Color`): Windows treats them as the same name, so the scrub and the host's own values must too. (Tasks 3 and 4.)
5. `claude.cmd` is the first `claude` on `PATH` (an npm install): Mike starts the real `.exe` behind it, or reports Claude as missing; it never runs the `.cmd`. And `claude update` replaces the file while Mike runs: the next `prepare()` notices. (Task 4.)

---

### Task 1: The module, Mike's folders, and the process launcher

**Files:**
- Modify: `settings.gradle.kts` (one line, see Global Constraints)
- Create: `runtime-desktop/build.gradle.kts`
- Create: `runtime-desktop/src/main/kotlin/dev/androidagent/runtime/desktop/DesktopPaths.kt`, `EngineProcesses.kt`, `ProcessTree.kt` (the `Process` wrapper and the Job Object code; split further if it grows)
- Test: `runtime-desktop/src/test/kotlin/dev/androidagent/runtime/desktop/DesktopPathsTest.kt`, `EngineProcessesTest.kt`, `FakeChild.kt`, `FakeParent.kt`

**Interfaces:**
- Consumes: nothing of this repository.
- Produces:

```kotlin
/** Every folder Mike uses on a computer, derived from one root. Creates nothing by itself. */
class DesktopPaths(val root: File) {              // requires an absolute path
    val node: File            // <root>\node               the session store's root: JvmSessionStore(node)
    val codexScratch: File    // <root>\node\scratch\codex   working folder of Mike's Codex processes
    val claudeScratch: File   // <root>\node\scratch\claude  working folder of short claude commands
    fun claudeChat(chatId: String): File  // <root>\node\claude-chats\<chatId>   Mike's files for one Claude chat
    val codexHome: File       // <root>\codex-home         Mike's own Codex sign-in
    val codexAccounts: File   // <root>\codex-accounts     saved copies of Mike's own sign-ins (plan 2C)
    val codexRuntime: File    // <root>\runtime\codex      one folder per version below it
    val logs: File            // <root>\logs
    companion object {
        /** `%LOCALAPPDATA%\HeyMike`. Throws IllegalStateException when LOCALAPPDATA is not set or the root is inside [tempDir]. */
        fun forUser(env: Map<String, String> = System.getenv(), tempDir: String = System.getProperty("java.io.tmpdir")): DesktopPaths
        /** Returns [chatId] when it matches `[A-Za-z0-9][A-Za-z0-9_-]{0,63}`, else throws IllegalArgumentException("Unexpected chat id"). */
        fun requireChatId(chatId: String): String
    }
}

object EngineProcesses {
    val isWindows: Boolean
    /**
     * Starts [command] in [directory] with exactly [environment]: nothing is inherited beside it.
     * stdin, stdout and stderr are three pipes. No console window appears. Blocking; call it from Dispatchers.IO.
     */
    fun start(command: List<String>, directory: File, environment: Map<String, String>): Process
    /** Ends every tree in [processes], waits up to [graceMillis] in total, then forces what is still alive. Never throws. */
    fun stop(processes: Collection<Process>, graceMillis: Long = 2_000)
}
```

The `Process` that `start` returns keeps these promises, which every later task relies on:
- Streams, `pid()`, `waitFor`, `exitValue`, `isAlive`, `onExit()` are the root process's own.
- `destroy()` and `destroyForcibly()` end the root and everything it started, directly or not, including what a child starts after the call began.
- When the root exits by itself, whatever is left of its tree is ended.
- On Windows, when the JVM that called `start` dies in any way, the tree dies.
- On other systems the tree is ended from a `ProcessHandle.descendants()` snapshot, and the last promise does not hold. Say so in the KDoc.

How (Windows): `start` is one at a time (a lock around `ProcessBuilder.start()`, because Windows pipe handles are inherited by any child started at the same moment). After the start: create a Job Object, set `JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE`, open the process by `pid()` and assign it. Use jna-platform's mappings where they exist and declare what is missing in one private JNA interface. If assigning fails because the process is already gone, that is not an error. If it fails for another reason, fall back to the descendants snapshot plus `%SystemRoot%\System32\taskkill.exe /PID <pid> /T /F` for that process and log it. Close the job handle when the root has exited. A child started in the gap between `start()` and the assignment may escape the job: write that in the KDoc as a known limit.

Environment: `ProcessBuilder.environment()` is cleared and filled with exactly the map given. Names differing only in case are one name on Windows: `start` throws `IllegalArgumentException` when the map holds two such names, so a builder bug cannot hide.

- [ ] **Step 1: The module.** `runtime-desktop/build.gradle.kts` in the shape of `store-jvm/build.gradle.kts`: `kotlin("jvm")`, JVM 17, `api(project(":core"))`, `api(project(":remote"))`, `implementation` of `jna` and `jna-platform`, `testImplementation` of JUnit 4.13.2 and kotlinx-coroutines-test 1.9.0. Add the `settings.gradle.kts` line. Run `gradlew.bat :runtime-desktop:compileKotlin --no-daemon`; expected: BUILD SUCCESSFUL.

- [ ] **Step 2: Failing tests for `DesktopPaths`** (`DesktopPathsTest`):
  - `every folder is under the root`: for `DesktopPaths(File(tmp, "מייק root"))`, each property and `claudeChat("a-1")` has the relative path written in the Interfaces block.
  - `a relative root is refused`: `IllegalArgumentException`.
  - `the user's root is LOCALAPPDATA HeyMike`: `forUser(mapOf("LOCALAPPDATA" to "C:\\Users\\x\\AppData\\Local"), tempDir = "C:\\Users\\x\\AppData\\Local\\Temp").root` ends with `Local\HeyMike` (compare `File`s, so the test passes on Linux).
  - `a root inside the temp folder is refused`: `forUser(mapOf("LOCALAPPDATA" to tmp.path), tempDir = tmp.path)` throws `IllegalStateException`; same when the two differ only in letter case or by a trailing separator.
  - `no LOCALAPPDATA is refused`: `forUser(emptyMap())` throws `IllegalStateException`.
  - `chat ids`: `requireChatId` accepts `"0f8fad5b-d9cb-469f-a165-70867728950e"` and `"a_b-1"`; refuses `""`, `".."`, `"a/b"`, `"a\\b"`, `"a b"`, `"-a"`, a 65-character id, `"con:"`.
- [ ] **Step 3: Run them; expected: they fail to compile. Implement `DesktopPaths`. Run again; expected: PASS.**

- [ ] **Step 4: The fake child.** `FakeChild` and `FakeParent` are objects with `main` in the test sources, started as `[<java.home>\bin\java(.exe), "-cp", System.getProperty("java.class.path"), "<class name>", …]`. `FakeChild` modes (first argument): `echo` (copy stdin lines to stdout until end of input), `args <file>` (write each further argument on its own line, UTF-8, then exit 0), `env <file>` (write `name=value` lines, then wait for end of input), `tree <file>` (start one more `FakeChild echo` as its own child, write both pids to `<file>`, then wait for end of input), `window <file>` (write `true` or `false`: does this process have a console window that is visible, by `GetConsoleWindow` and `IsWindowVisible` through JNA; then exit), `exit <code>`, `version <text>` (print the text, exit 0). `FakeParent` modes: `hold <file>` (call `EngineProcesses.start` on a `FakeChild tree <file>` and sleep forever), `window <file>` (call `EngineProcesses.start` on a `FakeChild window <file>`, wait for it, exit).

- [ ] **Step 5: Failing tests for `EngineProcesses`** (`EngineProcessesTest`; each with a timeout, each ending every process it started in `finally`):
  - `a child talks over its pipes`: write `"hello\n"` to an `echo` child, read `"hello"`, close stdin, exit value 0.
  - `arguments arrive exactly`: arguments `"a b"`, `"שלום עולם"`, `"quote\"inside"`, `"back\\slash\\"`, `""`, `"%PATH%"`, `"a&b|c"` come back line for line.
  - `the working folder may have spaces and Hebrew letters`: start in `File(tmp, "תיקייה עם רווח")`; an `args` file written with a relative name lands there.
  - `the environment is exactly the one given`: with `mapOf("MIKE_ONE" to "1", "SystemRoot" to System.getenv("SystemRoot"))` (Windows; on other systems `PATH` only), the `env` file holds `MIKE_ONE=1`, and no name of the test JVM's own environment that was not given (check `JAVA_HOME` or `USERNAME`, whichever the test JVM has). Windows itself may add a few names; assert on the ones named here.
  - `two names differing only in case are refused`: `mapOf("Path" to "a", "PATH" to "b")` → `IllegalArgumentException`.
  - `destroy ends the tree`: start `tree`, read both pids, `destroy()`; within 5 s `ProcessHandle.of(pid)` is empty or not alive for both.
  - `destroyForcibly ends the tree`: the same with `destroyForcibly()`.
  - `a root that exits leaves nothing behind`: start `tree`, close its stdin so the root exits while its child still waits on its own stdin held open by the child's own pipe; within 5 s the child pid is gone. (If the fake's child would exit by itself in that arrangement, make the fake's child ignore end of input in a `sleep` mode: the point is a child that would outlive the root.)
  - `stop ends several trees and never throws`: three trees, one already exited; `stop(all)` returns, all gone; calling it again is harmless.
  - `when the parent is killed the tree dies` (Windows only): start `FakeParent hold <file>` with a plain `ProcessBuilder`, read the two pids, `destroyForcibly()` the parent; within 5 s both pids are gone.
  - `no console window appears` (Windows only): start `FakeParent window <file>` through `<java.home>\bin\javaw.exe` with a plain `ProcessBuilder` (a parent with no console, as the installed app will be); the file reads `false`.
  - `a missing program is an IOException` naming the program, and no job or handle is left (no assertion possible on handles; assert the exception).
- [ ] **Step 6: Run them; expected: FAIL. Implement `EngineProcesses` and the wrapper. Run `gradlew.bat :runtime-desktop:test --no-daemon`; expected: PASS, with no test skipped on this Windows machine. Run it three times in a row: process tests that pass once and fail once are not done.**

- [ ] **Step 7: Commit** — `feat(runtime-desktop): Mike's folders and a process launcher that ends trees`.

---

### Task 2: The secret box

**Files:**
- Create: `runtime-desktop/src/main/kotlin/dev/androidagent/runtime/desktop/DpapiSecretBox.kt`
- Test: `runtime-desktop/src/test/kotlin/dev/androidagent/runtime/desktop/DpapiSecretBoxTest.kt`

**Interfaces:**
- Consumes: `dev.androidagent.remote.SecretBox` (`fun seal(plain: ByteArray): ByteArray`, `fun open(sealed: ByteArray): ByteArray`), `EngineProcesses.isWindows`.
- Produces:

```kotlin
/** Windows DPAPI, current user. What it seals opens only for the same Windows user on the same computer. */
class DpapiSecretBox(private val purpose: String = "HeyMike.SecretBox.v1") : SecretBox

object SecretBoxes {
    /** The secret box of this system. Throws UnsupportedOperationException("Mike has no secret box for this system yet") when there is none. */
    fun forThisComputer(): SecretBox
}
```

Sealed form: one byte `0x01`, then the DPAPI blob. `purpose` is given to DPAPI as the optional entropy (its UTF-8 bytes), so a blob sealed for another purpose does not open. Both calls pass `CRYPTPROTECT_UI_FORBIDDEN`, so Windows never shows a prompt. `open` throws `java.security.GeneralSecurityException` for anything it cannot open (empty input, another first byte, a changed or cut blob, another purpose); the message says "The saved secret could not be opened" and never includes bytes of the input. The constructor throws `UnsupportedOperationException` off Windows.

- [ ] **Step 1: Failing tests** (`DpapiSecretBoxTest`, all Windows only except the last):
  - `what is sealed opens`: 0, 1, 32 and 100 000 random bytes each round-trip to equal bytes.
  - `the sealed form does not hold the plain text`: seal the UTF-8 bytes of `"correct horse battery staple"`; the result does not contain that byte sequence, and starts with `0x01`.
  - `a changed blob does not open`: flip one bit in the middle → `GeneralSecurityException`.
  - `a cut blob does not open`, `an empty input does not open`, `another first byte does not open` → `GeneralSecurityException`.
  - `another purpose does not open`: sealed by `DpapiSecretBox("a")`, opened by `DpapiSecretBox("b")` → `GeneralSecurityException`.
  - `it works as the box of RemoteStore`: `RemoteStore(File(tmp, "computers.bin"), DpapiSecretBox())`, save one computer through its public API, build a second `RemoteStore` on the same file, read it back. (Read `RemoteStoreTest` in `:remote` for how a store is filled.)
  - `off Windows there is no box` (runs only when not Windows): `SecretBoxes.forThisComputer()` throws `UnsupportedOperationException`.
- [ ] **Step 2: Run; expected: FAIL. Implement with `com.sun.jna.platform.win32.Crypt32Util` (check its current signatures in the JNA documentation before use). Run `gradlew.bat :runtime-desktop:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Commit** — `feat(runtime-desktop): a secret box on Windows DPAPI`.

---

### Task 3: Mike's Codex runtime and the Codex host

**Files:**
- Create: `runtime-desktop/src/main/kotlin/dev/androidagent/runtime/desktop/CodexPackageInstaller.kt` (with `CodexPackagePin`, `CodexInstallException`), `DesktopEnvironment.kt`, `DesktopCodexHost.kt`
- Test: `runtime-desktop/src/test/kotlin/dev/androidagent/runtime/desktop/CodexPackageInstallerTest.kt`, `DesktopEnvironmentTest.kt`, `DesktopCodexHostTest.kt`, `LiveBinariesTest.kt`

**Interfaces:**
- Consumes: `DesktopPaths`, `EngineProcesses` (task 1); `RuntimeHost`, `RuntimeStatus`, `RuntimePhase` of `:core` (`core/src/main/kotlin/dev/androidagent/core/Contracts.kt:139-147`); `WindowsHost.CODEX_VERSION`, `WindowsHost.PACKAGE_SHA256` of `:remote`.
- Produces:

```kotlin
class CodexPackagePin(val version: String, val sha256ByArch: Map<String, String>, val url: (arch: String) -> String) {
    companion object {
        /** WindowsHost.CODEX_VERSION and PACKAGE_SHA256; https://github.com/openai/codex/releases/download/rust-v<version>/codex-app-server-package-<arch>-pc-windows-msvc.tar.gz */
        val WINDOWS: CodexPackagePin
        /** "aarch64" when [osArch] is aarch64 or arm64, else "x86_64". */
        fun hostArch(osArch: String = System.getProperty("os.arch")): String
    }
}
class CodexInstallException(message: String, cause: Throwable? = null) : java.io.IOException(message, cause)

class CodexPackageInstaller(
    private val runtimeRoot: File,                         // DesktopPaths.codexRuntime
    private val pin: CodexPackagePin = CodexPackagePin.WINDOWS,
    private val arch: String = CodexPackagePin.hostArch(),
) {
    val version: String                                    // pin.version
    val executable: File                                   // <runtimeRoot>\<version>\bin\codex-app-server.exe
    fun isInstalled(): Boolean                             // the executable is a file
    /** Returns [executable], installing first when needed. One install at a time, also across hosts. [progress]: 0..1 of the download, null when the size is unknown or the step is not the download. Throws CodexInstallException. */
    suspend fun ensureInstalled(progress: (Float?) -> Unit = {}): File
}

object DesktopEnvironment {
    /** The environment of Mike's Codex process. [codexHome] null: the user's own Codex home, whatever their environment says. */
    fun codex(inherited: Map<String, String>, codexHome: File?): Map<String, String>
    // task 4 adds: fun claude(inherited: Map<String, String>, extraEnv: Map<String, String>): Map<String, String>
}

class DesktopCodexHost(
    private val paths: DesktopPaths,
    private val installer: CodexPackageInstaller,
    private val codexHome: File? = null,
    private val inherited: () -> Map<String, String> = System::getenv,
) : RuntimeHost                                            // homeDirectory = paths.codexScratch
```

Test seams: the installer's unpack step (`(archive: File, into: File) -> Unit`), its check step (`(executable: File) -> String?`, the version text or null), the number of attempts and the timeout, and the host's command (`(executable: File) -> List<String>`) are parameters of `internal` constructors, with the real ones as defaults. Production code outside this module cannot replace them.

**The installer, in order:** (1) if `executable` is a file, return it. (2) Remove a leftover `<version>.part` folder and `*.part` files of earlier runs under `runtimeRoot`. (3) Download `pin.url(arch)` to `<runtimeRoot>\codex-<version>-<arch>.tar.gz.part` with `java.net.http.HttpClient` (follow redirects, connect timeout and a timeout for the whole request of 60 s by default... the body is tens of megabytes: use the 60 s for connect and for "no bytes arrived", not for the whole body), computing sha256 while writing. (4) Compare with `pin.sha256ByArch[arch]`, lower case; on a mismatch delete the file and count the attempt as failed. Up to 3 attempts for steps 3 and 4 together; after the last, throw `CodexInstallException("Could not download Codex: <short reason>")` or `CodexInstallException("The Codex download did not match its checksum.")`. (5) Unpack into `<runtimeRoot>\<version>.part` with `%SystemRoot%\System32\tar.exe -xzf <archive> -C <folder>` (that exact file, never a `tar` found on `PATH`; started through `EngineProcesses.start`; 120 s limit); a non-zero exit → `CodexInstallException("Unpacking Codex failed (tar exit <n>).")`. (6) The `.part` folder must now hold `bin\codex-app-server.exe`, else `CodexInstallException("The Codex package has an unexpected layout.")`. (7) Check: run it with `--version` through `EngineProcesses.start` (10 s limit, working folder the `.part` folder's parent, environment `DesktopEnvironment.codex(inherited, null)`); exit 0 is a pass; otherwise `CodexInstallException("The downloaded Codex did not start (exit <n>).")`. (8) Move `<version>.part` to `<version>` with `Files.move(…, ATOMIC_MOVE)`. (9) Delete the archive. (10) Best effort, never failing the install: delete every other folder under `runtimeRoot` whose name looks like a version, by first renaming it to `<name>.gone` (Windows refuses the rename while a program inside it runs, which is the wanted protection) and then deleting it; also delete leftover `*.gone` folders. On any failure in steps 3 to 8 the `.part` folder and file are removed before the exception leaves. An unknown `arch` (no sha256 in the pin) → `CodexInstallException("Mike has no Codex runtime for this computer (<arch>).")`. `CodexPackagePin.WINDOWS` on a system that is not Windows → `CodexInstallException("Mike's Codex runtime is for Windows only in this release.")`. Cancelling the coroutine stops the download and cleans up the same way.

**`DesktopEnvironment.codex`:** start from `inherited`; remove `CODEX_SANDBOX` in any spelling; set `NO_COLOR=1` replacing any spelling; when `codexHome` is not null set `CODEX_HOME` to its absolute path replacing any spelling, otherwise leave whatever `CODEX_HOME` is there. Nothing else changes. The result never holds two names that differ only in case.

**The host:** `status` starts as `READY` ("Codex <version>", `version` set) when `installer.isInstalled()`, else `MISSING` ("Codex is not downloaded yet"). `prepare()`: `PREPARING` ("Downloading Codex", with the download's progress) → `READY`, or `ERROR` with the exception's message, and the exception is thrown on. When already installed, `prepare()` changes nothing and starts no process. `startAppServer()`, under one mutex per host: end an earlier process of this host first; `prepare()`; create `homeDirectory` and, when not null, `codexHome`; start `[<executable>, "--listen", "stdio://"]` in `homeDirectory` with `DesktopEnvironment.codex(inherited(), codexHome)`; `status` = `RUNNING`; return the process. No `-c features.apps=true`. When that process exits without `stop()`, `status` becomes `READY` again (message "Codex stopped (exit <n>)"), unless a newer process of this host is already running. A start failure → `ERROR` ("Codex did not start: <reason>") and the exception is thrown on. `stop()`: `EngineProcesses.stop` on the current process; `status` = `READY`; safe to call twice and with nothing running. All blocking work runs on `Dispatchers.IO`.

- [ ] **Step 1: Failing tests for `DesktopEnvironment.codex`** (`DesktopEnvironmentTest`):
  - `the user's environment passes through`: `codex(mapOf("Path" to "p", "CODEX_HOME" to "u", "OPENAI_X" to "1"), null)` equals the input plus `NO_COLOR=1`.
  - `Mike's own home replaces the user's in any spelling`: `codex(mapOf("codex_home" to "u"), File(tmp, "h"))` has exactly one name equal to `CODEX_HOME` ignoring case, with the absolute path of `h`.
  - `CODEX_SANDBOX is removed in any spelling`: inputs `CODEX_SANDBOX` and `Codex_Sandbox`.
  - `NO_COLOR replaces another spelling`: input `No_Color=0` → one name, value `1`.
- [ ] **Step 2: Failing tests for the installer** (`CodexPackageInstallerTest`; a local `HttpServer` on `127.0.0.1:0` serves a byte array; the pin is `CodexPackagePin("9.9.9", mapOf("x86_64" to sha256(bytes)), { "http://127.0.0.1:$port/pkg" })`; the unpack seam writes `bin/codex-app-server.exe` with some text; the check seam returns `"9.9.9"`; attempts 3, timeout 2 s):
  - `a first install`: returns `<root>\9.9.9\bin\codex-app-server.exe`, which exists; no `.part` and no archive are left; `isInstalled()` is true; progress saw a value above 0 and at most 1.
  - `an installed version asks the network nothing`: second call, the server counted one request.
  - `a wrong checksum is retried, then refused`: the server always sends other bytes → `CodexInstallException` with message `The Codex download did not match its checksum.`; exactly 3 requests; `root` holds no folder and no file.
  - `a download that breaks is retried`: the first two answers close the connection after half the body (send a `Content-Length` longer than the body), the third is whole → installed, 3 requests.
  - `a server that is down`: the server is stopped → `CodexInstallException` starting with `Could not download Codex:`; nothing left behind.
  - `leftovers of a crash are cleared`: before the call create `<root>\9.9.9.part\bin\x` and `<root>\codex-9.9.9-x86_64.tar.gz.part` → installed, both gone.
  - `a package without the executable`: unpack seam writes nothing → message `The Codex package has an unexpected layout.`; no `9.9.9` folder.
  - `a package that does not start`: check seam returns null → message starting `The downloaded Codex did not start`; no `9.9.9` folder.
  - `two callers, one download`: two coroutines call `ensureInstalled` at once (the server holds its answer until both have called) → one request, both get the file.
  - `an older version is removed, a folder that is not a version is kept`: `<root>\1.0.0\bin\x` and `<root>\notes\x` exist before → after, `1.0.0` is gone and `notes` is there.
  - `an unknown architecture`: `arch = "riscv64"` → message `Mike has no Codex runtime for this computer (riscv64).`, no request.
  - `cancelled in the middle`: cancel while the server holds the body → the coroutine ends with `CancellationException`, nothing left behind.
  - `the real tar unpacks a real archive` (Windows only): build a small `.tar.gz` with `System32\tar.exe -czf` holding `bin\codex-app-server.exe` (any bytes) in a folder with a space in its name, serve it, use the real unpack and a check seam that returns a version → installed.
  - `the Windows pin`: `CodexPackagePin.WINDOWS.version == WindowsHost.CODEX_VERSION`; `sha256ByArch == WindowsHost.PACKAGE_SHA256`; `url("x86_64")` equals `"https://github.com/openai/codex/releases/download/rust-v" + WindowsHost.CODEX_VERSION + "/codex-app-server-package-x86_64-pc-windows-msvc.tar.gz"`; `hostArch("amd64") == "x86_64"`, `hostArch("aarch64") == "aarch64"`, `hostArch("arm64") == "aarch64"`.
- [ ] **Step 3: Run; expected: FAIL. Implement `DesktopEnvironment.codex`, the pin and the installer. Run; expected: PASS.**
- [ ] **Step 4: Failing tests for the host** (`DesktopCodexHostTest`; an installer over the seams above, already "installed" or not as the test needs; the host's command seam returns the `FakeChild` command of task 1):
  - `status before anything`: `MISSING` when not installed; `READY` with `version == "9.9.9"` when installed.
  - `prepare downloads and reports`: collected statuses include `PREPARING` and end in `READY`.
  - `prepare failure is an ERROR status with the message` and the exception reaches the caller.
  - `the app-server starts where and how it should`: with the `env` and `args` fake, the working folder is `paths.codexScratch` (created), `CODEX_HOME` is the given folder (created) for a host with `codexHome`, and is whatever `inherited` holds for a host without; `status` is `RUNNING`.
  - `a second start ends the first`: the first process is not alive after the second start returns.
  - `stop ends the tree and reports READY`: with the `tree` fake, both pids gone within 5 s.
  - `stop twice and stop with nothing running do nothing`.
  - `a process that dies by itself turns the status back to READY`: the `exit 3` fake → `READY`, message `Codex stopped (exit 3)`.
  - `the real command line`: the default command for an executable `X` is `[X, "--listen", "stdio://"]`.
  - `a start failure is an ERROR status`: the command seam names a file that does not exist.
- [ ] **Step 5: Run; expected: FAIL. Implement `DesktopCodexHost`. Run `gradlew.bat :runtime-desktop:test --no-daemon`; expected: PASS.**
- [ ] **Step 6: The live check for Codex** (`LiveBinariesTest`, every test in it begins with `assumeTrue(System.getProperty("mike.live") == "true")` and `assumeTrue(isWindows)`; pass the property from Gradle with `tasks.test { systemProperty("mike.live", System.getProperty("mike.live") ?: "false") }`). Root: `runtime-desktop/build/live` (not a temp folder: Codex refuses a home under `%TEMP%`).
  - `the pinned Codex installs and answers`: `CodexPackageInstaller(paths.codexRuntime).ensureInstalled()` with the real pin, real download, real unpack, real check.
  - `a signed-out app-server starts and stops`: `CodexEngine(DesktopCodexHost(paths, installer, codexHome = paths.codexHome))` (read `engine-codex/.../CodexEngine.kt` for `connect`, `account`, `close`): `connect()`, `account()` reports not signed in, `close()`; afterwards no process whose command is that executable is alive (`ProcessHandle.allProcesses()`). This spends nothing: the private home has no sign-in. Never construct the host with `codexHome = null` in this test: that would run on the user's own Codex home.
  Run `gradlew.bat :runtime-desktop:test --tests "*LiveBinariesTest*" -Dmike.live=true --no-daemon` once; expected: PASS. Put the output lines (version text, timings) in the report. Then delete `runtime-desktop/build/live`.
- [ ] **Step 7: Commit** — `feat(runtime-desktop): the pinned Codex runtime and its host`.

---

### Task 4: The user's Claude Code and the Claude host

**Files:**
- Create: `core/src/main/kotlin/dev/androidagent/core/ClaudeEnvScrub.kt`
- Modify: `runtime/src/main/kotlin/dev/androidagent/runtime/ClaudeEnvironment.kt` (`SCRUBBED_KEYS`, `SCRUBBED_PREFIXES` and `isScrubbed` now come from `ClaudeEnvScrub`; same names, same values, same results)
- Create: `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeCodeVersion.kt`
- Modify: `runtime-desktop/src/main/kotlin/dev/androidagent/runtime/desktop/DesktopEnvironment.kt` (add `claude`)
- Create: `runtime-desktop/src/main/kotlin/dev/androidagent/runtime/desktop/ClaudeLocator.kt`, `DesktopClaudeHost.kt`
- Test: `core/src/test/kotlin/dev/androidagent/core/ClaudeEnvScrubTest.kt`; in `runtime-desktop`: `DesktopEnvironmentTest.kt` (more tests), `ClaudeLocatorTest.kt`, `DesktopClaudeHostTest.kt`, `LiveBinariesTest.kt` (one more test)

**Interfaces:**
- Consumes: `DesktopPaths`, `EngineProcesses` (task 1); `ClaudeProcessHost`, `RuntimeStatus`, `RuntimePhase` of `:core` (`Contracts.kt:221-240`); the shape of `ClaudeComputer.startChat` (`engine-claude/.../ClaudeComputer.kt:50-75`).
- Produces:

```kotlin
// :core — moved from :runtime's ClaudeEnvironment, values unchanged
object ClaudeEnvScrub {
    val SCRUBBED_KEYS: Set<String>          // ANTHROPIC_API_KEY, ANTHROPIC_AUTH_TOKEN, ANTHROPIC_BASE_URL, ANTHROPIC_CUSTOM_HEADERS, CLAUDE_CODE_OAUTH_TOKEN, CLAUDE_CODE_ENTRYPOINT
    val SCRUBBED_PREFIXES: List<String>     // ANTHROPIC_, CLAUDE_CODE_USE_
    fun isScrubbed(key: String): Boolean    // case-insensitive, as today
}

// :engine-claude
object ClaudeCodeVersion {
    /** The Claude Code version this engine's protocol was written for. */
    const val PINNED: String = ClaudeProtocol.PINNED_VERSION
    /** Compares dotted numbers ("2.1.293" < "2.1.1000" < "2.2.0"); text that is not three dotted numbers counts as older than anything. */
    fun isAtLeast(version: String, floor: String = PINNED): Boolean
}

// :runtime-desktop
// DesktopEnvironment gains:
//   fun claude(inherited: Map<String, String>, extraEnv: Map<String, String>): Map<String, String>

data class ClaudeInstall(val executable: File /* real path */, val version: String)

class ClaudeLocator(
    private val env: () -> Map<String, String> = System::getenv,
    private val windows: Boolean = EngineProcesses.isWindows,
    /** Runs `<executable> --version`; the version number, or null. */
    private val version: (File) -> String? = …,
) {
    /** Existing candidates in search order, as real paths, no duplicates. Starts no process. */
    fun candidates(): List<File>
    /** The first candidate whose version reads. */
    fun locate(): ClaudeInstall?
}

class DesktopClaudeHost(
    private val paths: DesktopPaths,
    private val locator: ClaudeLocator = ClaudeLocator(),
    private val inherited: () -> Map<String, String> = System::getenv,
) : ClaudeProcessHost {                     // homeDirectory = paths.claudeScratch
    /** The shape of ClaudeComputer.startChat, for plan 2C to hand to the engine. */
    suspend fun startChat(chatId: String, cwd: String, files: Map<String, String>, env: Map<String, String>, args: (paths: Map<String, String>) -> List<String>): Process
    /** Removes Mike's files for a chat (the folder of [DesktopPaths.claudeChat]). Never follows a link. */
    fun forgetChat(chatId: String)
}
```

**`DesktopEnvironment.claude`, in order:** (1) start from `inherited`; (2) if it has `CLAUDECODE` in any spelling, remove `CLAUDECODE` and every name starting with `CLAUDE_CODE_` except `CLAUDE_CODE_GIT_BASH_PATH` (all without regard to case); (3) put `extraEnv`, each name replacing any other spelling of itself; (4) put `DISABLE_AUTOUPDATER=1` and `NO_COLOR=1`, and `CLAUDE_CODE_MAX_RETRIES=2` only when no spelling of that name is present; (5) remove every name for which `ClaudeEnvScrub.isScrubbed` is true. `HOME`, `USERPROFILE`, `APPDATA`, `CLAUDE_CONFIG_DIR` and every proxy name are never set, changed or removed: `claude` must find the user's own sign-in exactly as it does in their terminal. No telemetry name is set. Before relying on `CLAUDE_CODE_GIT_BASH_PATH`, confirm in the current Claude Code documentation that this is the name of the Windows Git Bash setting; if the documented name differs, use the documented one and say so in the report.

**`ClaudeLocator.candidates`, in order (Windows):** for each folder of `PATH` (the name in any spelling), in order: `claude.exe` if it is a file; else, if `claude.cmd` is a file there, `node_modules\@anthropic-ai\claude-code\bin\claude.exe` under the same folder if it is a file. Then `%USERPROFILE%\.local\bin\claude.exe`. Then `%APPDATA%\npm\node_modules\@anthropic-ai\claude-code\bin\claude.exe`. Each is turned into its real path (`toRealPath()`, which also follows the links WinGet makes); a candidate whose real path does not end in `.exe` is dropped. On other systems: `claude` in each `PATH` folder, then `~/.local/bin/claude`, real paths, must be executable files. Never: `claude.cmd`, `claude.ps1`, `claude.bat`, `cli.js`, a `node` command line. If the checkout `C:\Users\haim0\AppData\Local\Temp\claude\750eca931f5713dc\ca16e58e-c55c-4fae-8cb8-c067b2fb80b4\scratchpad\t3code-src` still exists, read its `ClaudeExecutable.ts` for install layouts this list misses and add any that end in a real `claude.exe`; name them in the report. The default `version` function runs `--version` through `EngineProcesses.start` with `DesktopEnvironment.claude(env(), emptyMap())`, in the executable's own folder, 10 s limit, and takes the first `\d+\.\d+\.\d+` of the output.

**The host:** `prepare()` looks for candidates on every call (file checks only) and runs the version command only when the chosen real path, its size or its modified time differs from the last answer. Results: nothing found → `MISSING`, message `Claude Code is not installed on this computer.`, `runtimeIdentity == ""`; found but `!ClaudeCodeVersion.isAtLeast(v)` → `ERROR`, message ``Claude Code <v> is too old. Mike needs <PINNED> or newer. Run `claude update`.``; found and new enough → `READY`, message `Claude Code <v>`, `version = v`, `runtimeIdentity = "<real path>|<v>"`. The host never reports `RUNNING` (as on the phone). `status` before the first `prepare()` is `MISSING` with message `Claude Code has not been looked for yet`. `start(args, workingDirectory, extraEnv)`: `prepare()` first; not `READY` → `IllegalStateException` with the status message; `workingDirectory` must be an existing folder, else `IllegalArgumentException`; start `[<real path>] + args` there with `DesktopEnvironment.claude(inherited(), extraEnv)`; remember the process until it exits. `stopAll()`: `EngineProcesses.stop` on every remembered process. `startChat`: `DesktopPaths.requireChatId`; every key of `files` must be a plain file name (`[A-Za-z0-9._-]{1,64}`, not `.` or `..`), else `IllegalArgumentException`; create `paths.claudeChat(chatId)`, write each file there as UTF-8 through a temporary file and a move, give `args` the map of name to absolute path, and `start(args(paths), File(cwd), env)`. `homeDirectory` is created on first use. All blocking work on `Dispatchers.IO`. A test seam (`internal` constructor) replaces how a command is built from the executable and the arguments, so tests run `FakeChild`.

- [ ] **Step 1: The move.** Write `ClaudeEnvScrubTest` in `:core` with the scrub assertions of `runtime/src/test/kotlin/dev/androidagent/runtime/ClaudeEnvironmentTest.kt` (the token names, `anthropic_api_key`, and the names that must not be scrubbed), against `ClaudeEnvScrub`. Expected: fails to compile. Create `ClaudeEnvScrub` by moving the three members out of `ClaudeEnvironment`, leaving in `ClaudeEnvironment` `val SCRUBBED_KEYS get() = ClaudeEnvScrub.SCRUBBED_KEYS` and so on. Run `gradlew.bat :core:test :runtime:testDebugUnitTest :core:animalsnifferMain --no-daemon`; expected: PASS, with `ClaudeEnvironmentTest` unedited.
- [ ] **Step 2: `ClaudeCodeVersion`** with a test in `:engine-claude` (`ClaudeCodeVersionTest`): `PINNED == "2.1.293"`; `isAtLeast("2.1.293")`, `isAtLeast("2.1.337")`, `isAtLeast("2.2.0")`, `isAtLeast("2.1.1000")` true; `isAtLeast("2.1.292")`, `isAtLeast("2.0.999")`, `isAtLeast("")`, `isAtLeast("abc")`, `isAtLeast("2.1")` false. Run `gradlew.bat :engine-claude:test :engine-claude:animalsnifferMain --no-daemon`; expected: PASS.
- [ ] **Step 3: Failing tests for `DesktopEnvironment.claude`** (in `DesktopEnvironmentTest`):
  - `a normal start keeps the user's own settings`: inherited `CLAUDE_CODE_MAX_OUTPUT_TOKENS=8000`, `CLAUDE_CODE_MAX_RETRIES=5`, `HOME=h`, `HTTPS_PROXY=p`, `CLAUDE_CONFIG_DIR=c` → all five unchanged; `DISABLE_AUTOUPDATER=1`, `NO_COLOR=1` added.
  - `the retries default`: nothing inherited → `CLAUDE_CODE_MAX_RETRIES=2`.
  - `sign-in overrides never reach the child`: inherited `ANTHROPIC_API_KEY`, `anthropic_auth_token`, `ANTHROPIC_BASE_URL`, `ANTHROPIC_MODEL`, `CLAUDE_CODE_OAUTH_TOKEN`, `CLAUDE_CODE_USE_BEDROCK`, `CLAUDE_CODE_ENTRYPOINT` → none in the result; the same names in `extraEnv` → none in the result.
  - `started from inside a Claude Code session`: inherited `CLAUDECODE=1`, `CLAUDE_CODE_SESSION_ID=x`, `CLAUDE_CODE_MESSAGING_TOKEN=t`, `Claude_Code_ExecPath=p`, `CLAUDE_CODE_GIT_BASH_PATH=g`, `CLAUDE_CODE_MAX_OUTPUT_TOKENS=8000` → only `CLAUDE_CODE_GIT_BASH_PATH=g` of those remains (plus the default `CLAUDE_CODE_MAX_RETRIES=2`).
  - `what the engine asks for survives that`: the same inherited map with `extraEnv = mapOf("CLAUDE_CODE_DISABLE_1M_CONTEXT" to "1", "ENABLE_CLAUDEAI_MCP_SERVERS" to "true", "BROWSER" to "true", "MCP_TIMEOUT" to "30000")` → all four present.
  - `extraEnv replaces another spelling`: inherited `mcp_timeout=1`, extra `MCP_TIMEOUT=30000` → one name, `30000`.
  - `never two spellings of one name` in any of the results above.
- [ ] **Step 4: Failing tests for `ClaudeLocator`** (`ClaudeLocatorTest`; folders and empty files made under a temporary folder; `windows = true` with a fake `version` function, so the tests run on Linux too, comparing `File`s):
  - `claude.exe on PATH wins`, and the order of `PATH` folders is the order of candidates.
  - `PATH in another spelling is read` (`Path`).
  - `a .cmd is never a candidate`: a folder with only `claude.cmd` gives nothing.
  - `an npm shim leads to its exe`: `claude.cmd` beside `node_modules\@anthropic-ai\claude-code\bin\claude.exe` gives that exe.
  - `the known folders are tried after PATH`: `%USERPROFILE%\.local\bin\claude.exe`, then the npm folder under `%APPDATA%`.
  - `the same file reached twice is one candidate`.
  - `a link is followed to the real file` (skip with `assumeTrue` when the system refuses to make a link): a link `claude.exe` to `real\claude.exe` → the candidate is the real file.
  - `locate takes the first candidate whose version reads`: the first returns null, the second `"2.1.337"` → the second.
  - `nothing found is null`, including an empty or missing `PATH`.
  - `version text is parsed`: the default parser gives `2.1.337` for `"2.1.337 (Claude Code)"` and null for `"hello"` (test the parser function directly).
- [ ] **Step 5: Run; expected: FAIL. Implement `DesktopEnvironment.claude` and `ClaudeLocator`. Run; expected: PASS.**
- [ ] **Step 6: Failing tests for the host** (`DesktopClaudeHostTest`; a `ClaudeLocator` over a temporary folder with a fake `version`; the command seam runs `FakeChild`):
  - `not installed`: `prepare()` → `MISSING`, message `Claude Code is not installed on this computer.`, `runtimeIdentity == ""`; `start` throws `IllegalStateException` with that message.
  - `too old`: version `2.1.100` → `ERROR`, message ``Claude Code 2.1.100 is too old. Mike needs 2.1.293 or newer. Run `claude update`.``.
  - `ready`: version `2.1.337` → `READY`, `version == "2.1.337"`, `runtimeIdentity` ends with `|2.1.337` and starts with the real path.
  - `an update is noticed`: after `READY`, rewrite the file with other bytes and a later modified time, fake `version` now `2.1.400` → after `prepare()` the identity ends with `|2.1.400`; with the file untouched, `prepare()` does not call `version` again (count the calls).
  - `installed after Mike started`: `MISSING`, then create the file → `READY` on the next `prepare()`.
  - `a chat process gets its folder, arguments and environment`: `start(listOf("x y", "שלום"), dir, mapOf("MCP_TIMEOUT" to "30000"))` with the `args` and `env` fakes: arguments exact, working folder `dir`, `MCP_TIMEOUT=30000`, `NO_COLOR=1`, no `ANTHROPIC_API_KEY` although `inherited` had one.
  - `a working folder that does not exist is refused`: `IllegalArgumentException`.
  - `startChat writes Mike's files and passes their paths`: `files = mapOf("mcp.json" to "{}", "system-prompt.md" to "שלום")` → both under `paths.claudeChat(id)` with that content in UTF-8; `args` received absolute paths of exactly those files; the process ran in `cwd`.
  - `startChat refuses bad names`: chat id `".."`; file names `"..\\x"`, `"a/b"`, `""`.
  - `stopAll ends every tree`: two `tree` fakes, all four pids gone within 5 s; `stopAll()` again is harmless.
  - `forgetChat removes the chat's folder and nothing else`: another chat's folder stays; a link inside the folder to an outside folder is removed as a link and the outside folder keeps its file (skip with `assumeTrue` when links cannot be made).
  - `homeDirectory is Mike's scratch folder`: `paths.claudeScratch`.
- [ ] **Step 7: Run; expected: FAIL. Implement `DesktopClaudeHost`. Run `gradlew.bat :runtime-desktop:test --no-daemon`; expected: PASS.**
- [ ] **Step 8: The live check for Claude** (in `LiveBinariesTest`, same guards): `the user's claude is found and answers its version`: `ClaudeLocator().locate()` is not null on this machine, its executable ends in `.exe`, its version passes `ClaudeCodeVersion.isAtLeast`. Print path and version. This runs `claude.exe --version` and nothing else: no `auth` command, no chat. Run `gradlew.bat :runtime-desktop:test --tests "*LiveBinariesTest*" -Dmike.live=true --no-daemon`; expected: PASS. Put the printed line in the report.
- [ ] **Step 9: The whole check.** `gradlew.bat :core:test :engine-claude:test :remote:test :runtime:testDebugUnitTest :runtime-desktop:test :core:animalsnifferMain :engine-claude:animalsnifferMain :app:assembleDevDebug :app:lintDevDebug --no-daemon`; expected: BUILD SUCCESSFUL, lint 0 errors. Then `git diff --check <base> HEAD`.
- [ ] **Step 10: Commits** — `refactor(core): the Claude environment scrub rule lives in core` (step 1), `feat(engine-claude): name the Claude Code version the protocol needs` (step 2), `feat(runtime-desktop): find the user's Claude Code and host it` (the rest).

---

## For the report (the architect adds these at merge)

- `AGENTS.md` module list: `:runtime-desktop` (desktop work: Mike's folders on a computer, the process launcher, the pinned Codex runtime and its host, the host of the user's own Claude Code, the DPAPI secret box).
- CI: `:runtime-desktop:test` on the Ubuntu line; a Windows job for `:runtime-desktop:test :store-jvm:test` is still to be added and cannot be checked before something is pushed.
- `docs/ARCHITECTURE.md`: the nine rulings above, the launcher's promises and its known limits.
- `PROGRESS.md`: the commands run with their test counts, the live check output, and the gaps.

## Left for later plans

- **2C:** which engine sits on which Codex host; `PhoneAccountTokens(accountEngine, File(paths.codexHome, "auth.json"))`, `CodexAccountVault(paths.codexHome, paths.codexAccounts)` and `ensureExternalAuth` on the chat engine; the `ClaudeComputer` object built on `DesktopClaudeHost.startChat` (its `permissionMode` is one value per engine today, while the desktop sets permission per chat: 2C decides between one engine per level and a change in the engine); calling `forgetChat` when a chat is deleted; the node's log files under `paths.logs`.
- **2E:** the first-run screen for the Codex download; one instance of Mike per user; JNA's native library inside the packaged runtime; the real sign-in flows; one real turn per engine; a restart rule for a crashed app-server.
- **Later:** macOS and Linux (a secret box, a tree guard that survives Mike's death, a Codex pin per system); Windows on ARM checked on a real device.
