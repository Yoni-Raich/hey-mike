# Transports module

**Depends on** `:contracts` and `:host-protocol`. Own links to phone processes and saved computers, SSH identity and routes, retained process attachment, host helpers, transfer channels and the `computers` tool contribution. Implement phone process transport using the injected runtime launcher. Own the phone side of the desktop host link (`DesktopHostTransport`), built on `:host-protocol`; the host itself is in [Desktop host](desktop-host.md). Mike Connect has its own host-service capability in `:connect`. `:app` assembles these capabilities. Engine adapters parse their protocols. Session owns turn state, child tasks and their Stop behavior. Evidence `remote/src/main/kotlin/dev/androidagent/remote/SshLink.kt:138-159,211-253`, `remote/src/main/kotlin/dev/androidagent/remote/CodexRelayProcess.kt:19-79`, `remote/src/main/kotlin/dev/androidagent/remote/ComputerToolGateway.kt:83-101,225-259`, `docs/ARCHITECTURE.md:3521-3587`.

## Public API

Implement `TransportProvider.open(TransportRequest)` from `:contracts`. Return the capabilities for the selected `ExecutionTarget`. Put the extensions below and shared request types alongside that provider port. Keep byte framing, host command encoding, script installation, network credentials and Android process handles inside the transport/runtime implementations. A stream lease is tied to the selected route and owner. Host-only capabilities expose validated project and file references.

```kotlin
interface ProcessTransport : ExecutionLink {
    suspend fun start(request: ProcessRequest): Outcome<ProcessLink>
    suspend fun attach(cursor: RelayCursor): Outcome<ProcessLink>
    suspend fun openToolBridge(spec: ToolBridgeSpec): Outcome<ToolBridgeLink>
}

interface ComputerTransport : ProcessTransport {
    fun observeStatus(): StateFlow<HostStatus>
    suspend fun probe(request: HostProbeRequest): Outcome<HostProbeResult>
    suspend fun listFolders(directory: HostDirectoryRef): Outcome<FolderPage>
    suspend fun createFolder(request: CreateHostFolder): Outcome<HostDirectoryRef>
    suspend fun inspectWriter(thread: NativeThreadRef): Outcome<WriterStatus>
    suspend fun desktop(request: DesktopHandoff): Outcome<HandoffReceipt>
    suspend fun openFiles(scope: HostFileScope): Outcome<HostFileLink>
}

interface ComputerDirectory {
    val hosts: StateFlow<List<SavedComputer>>
    suspend fun save(edit: ComputerEdit): Outcome<ComputerId>
    suspend fun setDefault(computer: ComputerId): Outcome<Unit>
    suspend fun remove(computer: ComputerId): Outcome<Unit>
}
```

`ProcessLink` carries ordered input/output, a connection epoch, an optional retained sequence cursor and terminal exit. It distinguishes detach, reconnect, cancellation and lost outcome. `HostFileLink` reports transfer progress and a verified completion receipt. A bridge specification carries a projected schema and a run-scoped gateway callback. Keep the listener and forward loopback-only and make its lease revocable. Unknown optional capabilities return a typed unavailable reason. Evidence `remote/src/main/kotlin/dev/androidagent/remote/SshLink.kt:211-253`, `mcp-loopback/src/main/kotlin/dev/androidagent/mcp/LoopbackMcpServer.kt:64-81,141-159`, `remote/src/main/kotlin/dev/androidagent/remote/SshDeltaPeer.kt:33-113`.

The `computers` contribution registers status, folder/project operations and a native add-computer setup link. Resolve a computer and project from saved records before delegating open-chat, task start/list/wait/cancel and follow-up to the session port. Denied host policy remains denied in the child. Evidence `remote/src/main/kotlin/dev/androidagent/remote/ComputerToolGateway.kt:83-101,146-259`, `remote/src/main/kotlin/dev/androidagent/remote/ComputerTasks.kt:56-71,128-168`.

## States, events and errors

| Input | Output and effect |
| --- | --- |
| Connect saved host | Report resolving, probing, needs trust, authenticating, connected or unavailable by route. Share the pinned key across LAN and VPN for the same computer. Verify identity before sending credentials. Changed key blocks the connection. A Tailscale repair link is an approved user action and triggers refresh on return. |
| Probe host or load project/history | Coalesce overlapping refreshes by scope. Distinguish reachability, SSH banners, CLI install, sign-in, engine readiness, unsupported route and directory errors. Report host outcomes separately from engine/session state. Windows and Linux use versioned helpers and literal path arguments. |
| Process stream loss | Reattach the retained process using its verified owner and stream cursor. Recover output by sequence without duplicating it. Allow retransmitted frame bytes only under the relay's dedup/receipt contract. If continuity or original action status cannot be proven, report outcome unknown and wait for an explicit next step. |
| External writer or Desktop request | Check native session ownership before dispatch, queued start and handoff. Preserve an external process. Report busy, unknown owner, ready or fork available. Release a Mike-owned idle process before handoff. On Windows, launch Desktop in the signed-in session via the interactive task. After possible launch, a missing receipt is unknown. |
| Transfer or Stop | Run isolated SFTP and host preparation channels so their cancellation does not kill live chat. Stage a copy, verify bytes and hash where required and publish atomically. Respect explicit replacement. Use a dev-only delta option with verified full-content fallback. Pass the verified local file to the device or app updater owner. Transfer itself never installs. |

Sources `remote/src/main/kotlin/dev/androidagent/remote/RemoteHub.kt:391-449,710-760`, `remote/src/main/kotlin/dev/androidagent/remote/CodexRelayProcess.kt:52-78,101-204`, `remote/src/main/kotlin/dev/androidagent/remote/SshDeltaPeer.kt:38-113`, `docs/ARCHITECTURE.md:941-1028,4067-4133`, `b3ff2cda`, `7440c28e`.

Serialize sign-in per host key, and let a waiting attempt be canceled. Other hosts are not held up. Back off only unreachable failures, with jitter, from a one-second ceiling up to 30 seconds. A trust or sign-in error is final and resets the backoff, as does success. Only an unreachable route tries the next address. Keep a retained relay for five minutes after its link breaks. Retry a wrapped reset or failed endpoint check on the same relay, and do not let handshakes renew that budget. When the relay ends or the window expires, report an unknown outcome and start no new task. For Claude on a computer, drop a writer whose write failed without resending, and resume the same native session on the next explicit message. (`remote/src/main/kotlin/dev/androidagent/remote/SshLink.kt:77-112`, `remote/src/main/kotlin/dev/androidagent/remote/CodexRelayProcess.kt:19-31,167-189,271-282`, `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeCodeEngine.kt:903-908,1199-1220`.)

## Threading and persistence

- Use I/O for SSH, SFTP and process streams, bounded per-host attempts and per-link ordered writers. Keep lifecycle waiters separate from frame locks and emit callback events after releasing locks. Use an independently cancellable channel for each transfer and bridge. Evidence `remote/src/main/kotlin/dev/androidagent/remote/SshLink.kt:211-253`, `remote/src/main/kotlin/dev/androidagent/remote/CodexRelayProcess.kt:52-78,101-204`, `f0cb4836`.
- Store computer records, validated projects and pins under stable IDs. Keep credentials in the encrypted computer store and never return them through `SavedComputer`. Changing identity starts a new trust review. Keep host readiness, selected route and retry status live. Reject removal if the host's dependent runs cannot be safely fenced, then revoke stale handles and account cache on confirmed removal. Evidence `remote/src/main/kotlin/dev/androidagent/remote/RemoteStore.kt:40-56,153-195,292-352`, `docs/ARCHITECTURE.md:67-86`.
- Keep relay identity and checkpoints only as needed for verified recovery. Detach the Windows broker from the SSH exec job, bind it to host loopback and attach through SSH `direct-tcpip`. Validate owner and process start time before reclaiming. Under the temporary ID, use a rebuild-specific owner namespace to avoid taking the old app's process. Under the final ID, also recognize current Mike's namespace and adopt or clean up its stale relays and remote processes, with the same owner and start-time checks. Handle PowerShell 5.1 BOM, OEM encoding and literal paths. Evidence `remote/src/main/resources/codex-relay/relay.cs:35-52,132-141`, `remote/src/main/kotlin/dev/androidagent/remote/SshLink.kt:233`, `e81300c7`, `00df8847`, `f3b4cac7`.

## Features and constraints

Serves P02 computer Codex next-launch update, P03 remote library, P05 routes, P07 Stop/reconnect, P08 remote child targets, P14 saved computers/continuation, P16 files, P21 diagnostics and the phone side of P23. For a paired computer, prefer the desktop host link and keep SSH as the fallback; a run keeps the route it started on. Apply [07 computers over SSH](../07-constraints.md#computers-over-ssh) in full. Keep phone refresh credentials on the phone and preserve validated access policy through child work and reconnect. Apply [07 app packaging and release](../07-constraints.md#app-identity-android-packaging-and-release) to dev transfer verification and the phase 1 separate install, and [07 runs and Stop](../07-constraints.md#runs-screen-control-and-stop) to fencing and unknown outcomes. Evidence `docs/ARCHITECTURE.md:3550-3587,4067-4133`, `remote/src/main/kotlin/dev/androidagent/remote/RemoteInstructions.kt:69-70`, `AGENTS.md:28,32`.

## Unit tests

| Fixture or fake | Expected result |
| --- | --- |
| LAN/VPN routes, missing banner and wrong/changed host key | Pin exactly one host identity, never authenticate to a mismatched endpoint, report route and repair independently. Port `remote/src/test/kotlin/dev/androidagent/remote/SshLinkTest.kt:138-181`, `remote/src/test/kotlin/dev/androidagent/remote/SshRobustnessTest.kt:135`. |
| Lost input ack, replayed output, checksum failure, expired relay and Stop offline | Ordered output once, duplicate input fails closed or uses relay dedup. Unknown host outcome creates no replacement task. Stop wakes waiters and opens no new link. Port `remote/src/test/kotlin/dev/androidagent/remote/CodexRelayProcessTest.kt:18-194`. |
| Old owner, reused PID, active external writer, Windows interactive launch and lost receipt | Reclaim only verified owned processes, preserve external work, and return unknown on uncertain launch. Port `remote/src/test/kotlin/dev/androidagent/remote/CodexRelayWindowsJobTest.kt:62-150`, `remote/src/test/kotlin/dev/androidagent/remote/ClaudeDesktopTest.kt:69`, `remote/src/test/kotlin/dev/androidagent/remote/SshRobustnessTest.kt:98`. |
| Hebrew, spaces, quotes and brackets in Windows/POSIX paths | List and operate on the intended path, reject escape from scope and preserve contents. Port `remote/src/test/kotlin/dev/androidagent/remote/ComputerPlaceTest.kt:35-46`, `remote/src/test/kotlin/dev/androidagent/remote/LinuxHostTest.kt:24,52`, `remote/src/test/kotlin/dev/androidagent/remote/ClaudeDesktopTest.kt:21`. |
| Cancel transfer during chat; protected destination; delta mismatch or fallback | Chat stays connected, partial file is cleared, existing file is unchanged, and verified transfer/installation results are distinct. Port `remote/src/test/kotlin/dev/androidagent/remote/SftpCancellationTest.kt:24-27`, `remote/src/test/kotlin/dev/androidagent/remote/SshDeltaPeerTest.kt:58-108`, `remote/src/test/kotlin/dev/androidagent/remote/SshRobustnessTest.kt:203-255`. |
| Parallel prep, refresh, bridge and chat for two computers | Coalesce same-scope refresh, isolate failures, reject denied delegated host actions and close the dedicated forward on revoke. Port `remote/src/test/kotlin/dev/androidagent/remote/ThreadRefreshGateTest.kt:18-43`, `remote/src/test/kotlin/dev/androidagent/remote/ComputerToolGatewayTest.kt:92-111,167-189`, `remote/src/test/kotlin/dev/androidagent/remote/SshLinkTest.kt:60-106`. |
| Start several sign-ins to one host and two hosts, fail some as unreachable, cancel one, then cut a retained relay and fail a Claude write | One sign-in per host at a time, cancel works, and backoff resets on success or a final error. Wrapped failures retry the same relay within the window, expiry reports unknown, and the failed Claude writer is not reused. Port `remote/src/test/kotlin/dev/androidagent/remote/SshConnectGateTest.kt:15-70`, `remote/src/test/kotlin/dev/androidagent/remote/CodexRelayProcessTest.kt:104-205`, `engine-claude/src/test/kotlin/dev/androidagent/engineclaude/ClaudeCodeEngineTest.kt:689-715`. Keep a real phone outage as separate evidence. |

## Corrections

- Kept transfer independent of the device install and app-update paths.
