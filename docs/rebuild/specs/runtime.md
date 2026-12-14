# Runtime module

**Depends on** `:contracts`. Own phone binary preparation, verified Claude and APK update candidates, process supervision and native-engine network access. `:app` wires its process port into the phone transport and selects the APK feed, requests Android install access and hosts the installer prompt. Engine adapters own protocol parsing and `:accounts` owns sign-in selection. Sources `runtime/src/main/kotlin/dev/androidagent/runtime/AndroidRuntimeHost.kt:135-225`, `runtime/src/main/kotlin/dev/androidagent/runtime/AndroidClaudeHost.kt:119-185`, `app/src/main/java/dev/androidagent/app/update/AppUpdateManager.kt:75-103,192-230`, `docs/ARCHITECTURE.md:891-926`.

## Public API

These are target contracts. Put the launch port and its boundary types in `:contracts`, with the Android implementation here. Launch requests contain a validated engine, private working-directory handle, opaque account scope and engine-generated arguments. The launcher constructs and filters the native environment.

```kotlin
enum class RuntimePhase { Missing, Preparing, Ready, Failed }
enum class RuntimeUpdatePhase {
    Idle, Checking, Current, Available, Downloading, Verifying, ReadyForNextLaunch,
    ApkRequired, Failed
}

data class RuntimeStatus(
    val phase: RuntimePhase,
    val readyVersion: String?,
    val update: RuntimeUpdatePhase,
    val candidateVersion: String?,
    val progress: ByteProgress?,
    val lastCheckedAt: Instant?,
    val problem: AppFailure?,
)

interface LocalProcessLauncher {
    suspend fun launch(request: LocalProcessRequest): Outcome<ProcessLink>
}

interface RuntimeMaintenance {
    fun observe(engine: EngineId): StateFlow<RuntimeStatus>
    suspend fun prepare(engine: EngineId): Outcome<Unit>
    suspend fun check(engine: EngineId): Outcome<Unit>
    suspend fun cancelUpdate(engine: EngineId): Outcome<Unit>
}

interface AppUpdateMaintenance {
    val status: StateFlow<AppUpdateStatus>
    suspend fun check(feed: AppUpdateFeed): Outcome<ReleaseCandidate?>
    suspend fun stage(candidate: ReleaseCandidate): Outcome<VerifiedUpdateApk>
    suspend fun cancel(): Outcome<Unit>
}
```

An `AppUpdateFeed` binds the channel to the installed package. `VerifiedUpdateApk` carries a private candidate reference, package, version and signer verification receipt. The app can pass that reference to the package-scoped installer. Recheck the staged file against its receipt before launching it.

## States, events and errors

| Input | State and effect |
| --- | --- |
| Prepare | `Preparing` while resolving and validating extracted files, CA bundle and private directories. `Ready` only when launch prerequisites pass. Report missing ABI, loader, helper, or storage separately from login errors. |
| Launch | Return a process link and emit its exit fact once. Use the active runtime version at launch. Keep native exit, DNS, refused proxy destination and certificate errors distinct and safe to display. |
| Check update | Codex reports `ApkRequired` for a newer bundled version. Claude reads a verified candidate manifest. Automatic Claude download waits for an unmetered connection. |
| Candidate verified | Probe the runtime in an isolated directory before activation. Switch atomically for the next launch. Keep the previous binary while any process still holds it and while it is needed for rollback. |
| Cancel, fail or restart during update | Close the download, delete its partial output and keep the previous verified version. Recover using the stored active and previous pointers. Show update failure while the working runtime remains ready. |
| Check or stage APK update | Require an HTTPS candidate from the selected channel with declared matching package. Validate actual APK package, higher version code and matching signing certificates before publishing `ReadyToInstall`. Report unavailable, current, downloading, verifying, ready, cancelled and failed without conflating runtime and install readiness. |

Evidence for candidate activation, retained readiness, cancellation and fallback is `runtime/src/main/kotlin/dev/androidagent/runtime/ClaudeRuntimeUpdates.kt:57-163`. Packaging and startup checks are in `tools/prepare_runtime.py:235-271`, `tools/prepare_runtime.py:293-401`, `runtime/src/main/kotlin/dev/androidagent/runtime/AndroidRuntimeHost.kt:139-212`. The current APK candidate checks are in `app/src/main/java/dev/androidagent/app/update/AppUpdateManager.kt:105-188,211-230,248-320`.

## Threading and storage

- Use I/O dispatchers for files, hashes, process streams and sockets. Use a bounded process launch and exit wait, a single activation writer per engine and independent lifetimes for active processes and maintenance. Cancel readers and close the owned process and proxy on teardown. Emit process results before releasing their waiters. Evidence `runtime/src/main/kotlin/dev/androidagent/runtime/AndroidRuntimeHost.kt:271-308`, `runtime/src/main/kotlin/dev/androidagent/runtime/AndroidClaudeHost.kt:177-185`, `9a642f2b`.
- Keep validated runtime versions, verification receipts, active and previous pointers and last-check time in the rebuild's private storage. Stage via temporary siblings and move after verification. Preserve the engine's private auth directory on compatible updates. Bind each process to the correct account directory provided by the owning account port. Evidence `runtime/src/main/kotlin/dev/androidagent/runtime/ClaudeRuntimeInstaller.kt:318-366`, `runtime/src/main/kotlin/dev/androidagent/runtime/ClaudeRuntimeUpdates.kt:57-96`, `docs/ARCHITECTURE.md:1029-1046`.
- Keep the Android grant stores, signing/sealing and privileged operations behind the trusted app boundary. Assumption: a separate runner identity can support both native launch paths with mediated access to the selected workspace and account, the proxy and the tool bridge. Use the existing launcher as a compatibility fixture and prove the new launch and isolation together. Evidence `runtime/src/main/kotlin/dev/androidagent/runtime/AndroidRuntimeHost.kt:229-269,334-351`, `runtime/src/main/kotlin/dev/androidagent/runtime/AndroidClaudeHost.kt:140-169`, `docs/ARCHITECTURE.md:4221-4226`, `docs/rebuild/07-constraints.md:62-71`.
- A localhost CONNECT proxy does Android-side DNS, accepts exact allowlisted hosts and port 443, bounds headers and tunnels TLS bytes end to end. Close all tunnels on teardown. Log safe categories and bounded timings only. Evidence `runtime/src/main/kotlin/dev/androidagent/runtime/LocalhostConnectProxy.kt:48-55`, `runtime/src/main/kotlin/dev/androidagent/runtime/LocalhostConnectProxy.kt:119-226`, `runtime/src/main/kotlin/dev/androidagent/runtime/LocalhostConnectProxy.kt:274-305`.

Background memory work uses a side Codex home of its own and the Claude one-shot launch arguments. Each runner has its own 180-second deadline, keeps its sign-in apart from chats and cleans up at the owning port. Native packaging pins and update paths are unchanged. (`app/src/main/java/dev/androidagent/app/UserMemoryConsolidationKeeper.kt:89-90,187-229`, `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeProtocol.kt:228-235`.)

## Features and constraints

Serves P01 preparation, P02 runtime versions and updates, P05 phone engine launch, P21 diagnostics and P22 background runners. Apply [07 app identity, packaging and release](../07-constraints.md#app-identity-android-packaging-and-release), [engine protocol and runtime](../07-constraints.md#engine-protocol-and-runtime) and [build evidence](../07-constraints.md#build-evidence-and-repo-workflow).

- Keep pinned ARM64 and x86_64 Codex inputs, ARM64 musl and CA material verified and reproducible. Stage native files as `lib*.so`. Preserve 16 KiB ZIP and ELF alignment. Patch the Codex helper reference to the exact 20 bytes `libcodex_codemode.so` with its original terminator. Fail staging on changed or ambiguous layout. Keep sources outside the APK. Evidence `AGENTS.md:11`, `tools/prepare_runtime.py:71-108`, `tools/prepare_runtime.py:293-401`, `88e09e01`.
- Launch downloaded Claude through the APK-packaged musl loader in `nativeLibraryDir`. Preserve the current working runtime and account state when a download or compatibility probe fails. Evidence `runtime/src/main/kotlin/dev/androidagent/runtime/AndroidClaudeHost.kt:127-169`, `runtime/src/main/kotlin/dev/androidagent/runtime/AndroidClaudeHost.kt:229-242`, `0d51166b`, `857c670f`.
- Require the separate, exact non-debuggable ARM64 APK check for installed native executables, real provider sign-in and a Codex helper-backed tool call. x86_64 is useful for fixture checks. Evidence `AGENTS.md:29,37`, `docs/TESTING.md:29-38`, `docs/KNOWN_ISSUES.md:9-15`.

## Unit tests

| Fixture or fake | Expected result |
| --- | --- |
| Archive with expected, missing, duplicate and changed members, incompatible ELF and bad checksum | Only the valid archive stages. Patched executable contains the exact helper name. Prepared package audit checks both ABIs and loader names. Port `tools/test_prepare_runtime.py:105-124`. |
| Runtime install with hash or signed-manifest failure, insufficient space, cancellation, and interrupted activation | Candidate never becomes active. A subsequent launch uses the verified prior version. Fresh prepare succeeds after partial cleanup. Port `runtime/src/test/kotlin/dev/androidagent/runtime/ClaudeRuntimeInstallerTest.kt:86-114,153-175` and `runtime/src/test/kotlin/dev/androidagent/runtime/ClaudeRuntimeUpdatesTest.kt:107`. |
| Restore active, previous and packaged fallback after restart | Corrupt active file is refused. A compatible verified previous version survives, along with untouched account files. Port `runtime/src/test/kotlin/dev/androidagent/runtime/ClaudeRuntimeUpgradeTest.kt:262-309`. |
| Stable/nightly APK candidate with wrong package, signer, equal/older version, corrupt bytes or changed staged file | No installer-ready receipt. A valid update from the matching channel returns its verified artifact. Port `app/src/test/java/dev/androidagent/app/update/AppUpdateManagerTest.kt:51-157`, cover `app/src/main/java/dev/androidagent/app/update/AppUpdateManager.kt:211-230`. |
| Fake local process with blocking output, expected exit, timeout and Stop | One exit event, no deadlock, closed handles and correct process/account scope. A candidate switch never kills an earlier process. Evidence `9a642f2b`, `runtime/src/main/kotlin/dev/androidagent/runtime/ClaudeRuntimeUpdates.kt:34-35`. |
| Fake runner requests another account, workspace or app-owned IPC | The request fails before opening a resource. Real signed ARM64 validation separately proves enforcement and native compatibility. Evidence `docs/rebuild/07-constraints.md:62-71`, `docs/ARCHITECTURE.md:4221-4226`. |
| Loopback fixture with valid CONNECT, wrong host/port, malformed head and stalled tunnel | Valid TLS bytes relay opaquely, invalid routes fail and Stop closes live sockets. Port `runtime/src/test/kotlin/dev/androidagent/runtime/LocalhostConnectProxyTest.kt:34-91`. |
